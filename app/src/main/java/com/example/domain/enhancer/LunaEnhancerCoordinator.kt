package com.example.domain.enhancer

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.util.UUID

sealed class EnhancerPreCheck {
    data object Ready : EnhancerPreCheck()
    data object NoVideoSelected : EnhancerPreCheck()
    data object MissingToken : EnhancerPreCheck()
    data class Exceeds60s(val durationSec: Long) : EnhancerPreCheck()
}

@UnstableApi
class LunaEnhancerCoordinator private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val tokenStore = SecureTokenStore(appContext)
    private val cloudClient = HuggingFaceCloudClient(appContext)

    val maskedToken: StateFlow<String> = tokenStore.maskedToken
    val hasToken: StateFlow<Boolean> = tokenStore.hasToken
    val appSettings: StateFlow<EnhancerAppSettings> = tokenStore.settings
    val savedProjects: StateFlow<List<EnhancedProjectRecord>> = tokenStore.projects

    private val _selectedSourceUri = MutableStateFlow<Uri?>(null)
    val selectedSourceUri: StateFlow<Uri?> = _selectedSourceUri.asStateFlow()

    private val _selectedSourceName = MutableStateFlow("No video selected")
    val selectedSourceName: StateFlow<String> = _selectedSourceName.asStateFlow()

    private val _selectedSourceInfo = MutableStateFlow<ProbedVideoInfo?>(null)
    val selectedSourceInfo: StateFlow<ProbedVideoInfo?> = _selectedSourceInfo.asStateFlow()

    private val _enhanceSettings = MutableStateFlow(EnhancerPresets.ALL.first().settings)
    val enhanceSettings: StateFlow<EnhanceSettings> = _enhanceSettings.asStateFlow()

    private val _activeResult = MutableStateFlow<EnhancedProjectRecord?>(null)
    val activeResult: StateFlow<EnhancedProjectRecord?> = _activeResult.asStateFlow()

    private val _queue = MutableStateFlow<List<EnhanceQueueItem>>(emptyList())
    val queue: StateFlow<List<EnhanceQueueItem>> = _queue.asStateFlow()

    private val _isQueueRunning = MutableStateFlow(false)
    val isQueueRunning: StateFlow<Boolean> = _isQueueRunning.asStateFlow()

    private val _globalBanner = MutableStateFlow(GlobalEnhancerBannerState())
    val globalBanner: StateFlow<GlobalEnhancerBannerState> = _globalBanner.asStateFlow()

    private val _statusFeedback = MutableStateFlow<String?>(null)
    val statusFeedback: StateFlow<String?> = _statusFeedback.asStateFlow()

    @Volatile
    private var cancelRequested = false
    private var activeQueueJob: Job? = null

    @Volatile
    private var hasPlayedOpeningThisLaunch = false

    fun consumeOpeningSplashForThisLaunch(): Boolean {
        if (hasPlayedOpeningThisLaunch) return false
        hasPlayedOpeningThisLaunch = true
        return appSettings.value.showOpeningAnimation
    }

    fun resetOpeningSplashForNextColdStart() {
        hasPlayedOpeningThisLaunch = false
    }

    fun clearStatusFeedback() {
        _statusFeedback.value = null
    }

    fun dismissGlobalDoneBanner() {
        val current = _globalBanner.value
        if (current.isDone) {
            _globalBanner.value = GlobalEnhancerBannerState()
        }
    }

    fun setComputeMode(mode: EnhancerComputeMode) {
        tokenStore.updateSettings { it.copy(mode = mode) }
    }

    fun updateSpaceId(spaceId: String) {
        tokenStore.updateSettings { it.copy(spaceId = spaceId.trim().ifBlank { huggingface_config.SPACE_ID }) }
    }

    fun updateCloudModel(model: CloudModelChoice) {
        tokenStore.updateSettings { it.copy(cloudModel = model) }
    }

    fun setChristmasThemeEnabled(enabled: Boolean) {
        tokenStore.updateSettings { it.copy(christmasThemeEnabled = enabled) }
    }

    fun setAnimatedBackgroundEnabled(enabled: Boolean) {
        tokenStore.updateSettings { it.copy(animatedBackgroundEnabled = enabled) }
    }

    fun setReduceMotionEnabled(enabled: Boolean) {
        tokenStore.updateSettings { it.copy(reduceMotionEnabled = enabled) }
    }

    fun setShowOpeningAnimation(enabled: Boolean) {
        tokenStore.updateSettings { it.copy(showOpeningAnimation = enabled) }
    }

    fun setSelectedOpenRouterModel(modelId: String) {
        val cleaned = modelId.trim().ifBlank { "openrouter/free" }
        tokenStore.updateSettings { it.copy(selectedOpenRouterModelId = cleaned) }
    }

    fun setAutoPreRenderEnabled(enabled: Boolean) {
        tokenStore.updateSettings { it.copy(autoPreRenderEnabled = enabled) }
    }

    fun setPreRenderAllClipsEnabled(enabled: Boolean) {
        tokenStore.updateSettings { it.copy(preRenderAllClipsEnabled = enabled) }
    }

    fun saveHuggingFaceToken(rawToken: String): Result<String> {
        val res = tokenStore.saveToken(rawToken)
        if (res.isSuccess) {
            _statusFeedback.value = "Hugging Face token saved (${res.getOrNull()})"
        } else {
            _statusFeedback.value = res.exceptionOrNull()?.message ?: "Failed to save token"
        }
        return res
    }

    fun deleteHuggingFaceToken() {
        tokenStore.deleteToken()
        _statusFeedback.value = "Hugging Face token deleted"
    }

    suspend fun testHuggingFaceConnection(
        spaceIdOverride: String? = null,
        tokenOverride: String? = null,
    ): Result<String> = withContext(Dispatchers.IO) {
        val tokenToTest = tokenOverride?.trim()?.takeIf { it.isNotEmpty() }
            ?: tokenStore.getRawToken().orEmpty()
        val spaceToTest = spaceIdOverride?.trim()?.takeIf { it.isNotEmpty() }
            ?: appSettings.value.spaceId
        cloudClient.testConnection(spaceToTest, tokenToTest)
    }

    fun selectSourceVideo(uri: Uri, displayName: String? = null) {
        appScope.launch {
            val copiedUri = copyInputLocally(uri) ?: uri
            val info = EnhancerVideoProcessor.probeVideo(appContext, copiedUri)
            val resolvedName = displayName?.takeIf { it.isNotBlank() }
                ?: copiedUri.lastPathSegment?.substringAfterLast('/')
                ?: "Video Clip"
            _selectedSourceUri.value = copiedUri
            _selectedSourceName.value = resolvedName
            _selectedSourceInfo.value = info
            _activeResult.value = null
        }
    }

    fun applyPreset(preset: EnhancePreset) {
        _enhanceSettings.value = preset.settings
    }

    fun updateEnhanceSettings(transform: (EnhanceSettings) -> EnhanceSettings) {
        _enhanceSettings.value = transform(_enhanceSettings.value)
    }

    fun selectProjectAsActive(record: EnhancedProjectRecord) {
        _activeResult.value = record
        runCatching { Uri.parse(record.sourceUriString) }.getOrNull()?.let { src ->
            _selectedSourceUri.value = src
            _selectedSourceName.value = record.name
        }
        _enhanceSettings.value = record.settings
    }

    fun checkSingleEnhanceLaunch(): EnhancerPreCheck {
        val uri = _selectedSourceUri.value ?: return EnhancerPreCheck.NoVideoSelected
        val info = _selectedSourceInfo.value ?: EnhancerVideoProcessor.probeVideo(appContext, uri)
        if (appSettings.value.mode == EnhancerComputeMode.CLOUD_HF) {
            if (!hasToken.value || tokenStore.getRawToken().isNullOrBlank()) {
                return EnhancerPreCheck.MissingToken
            }
            if (info.durationMs > huggingface_config.MAX_CLOUD_DURATION_MS) {
                return EnhancerPreCheck.Exceeds60s((info.durationMs / 1000L).coerceAtLeast(61L))
            }
        }
        return EnhancerPreCheck.Ready
    }

    fun enqueueCurrentVideo(
        modeOverride: EnhancerComputeMode? = null,
        splitCloud60s: Boolean = false,
        startImmediately: Boolean = true,
    ) {
        val uri = _selectedSourceUri.value ?: run {
            _statusFeedback.value = "Pick a video first"
            return
        }
        val info = _selectedSourceInfo.value ?: EnhancerVideoProcessor.probeVideo(appContext, uri)
        val effectiveMode = modeOverride ?: appSettings.value.mode
        val item = EnhanceQueueItem(
            id = UUID.randomUUID().toString(),
            title = _selectedSourceName.value,
            sourceUriString = uri.toString(),
            durationMs = info.durationMs,
            width = info.width,
            height = info.height,
            mode = effectiveMode,
            settings = _enhanceSettings.value,
            status = EnhanceQueueStatus.QUEUED,
            progressPercent = 0,
            statusDetail = if (effectiveMode == EnhancerComputeMode.CLOUD_HF) {
                "Queued for Hugging Face Cloud AI"
            } else {
                "Queued for On-Device GPU"
            },
            splitCloud60s = splitCloud60s,
        )
        _queue.value = _queue.value + item
        if (startImmediately) {
            startBatchQueueIfIdle()
        } else {
            _statusFeedback.value = "Added \"${item.title}\" to Batch Queue"
        }
    }

    fun addMultipleVideosToQueue(uris: List<Uri>) {
        if (uris.isEmpty()) return
        appScope.launch {
            val currentMode = appSettings.value.mode
            val currentSettings = _enhanceSettings.value
            val newItems = uris.mapIndexed { idx, uri ->
                val localUri = copyInputLocally(uri) ?: uri
                val info = EnhancerVideoProcessor.probeVideo(appContext, localUri)
                val name = localUri.lastPathSegment?.substringAfterLast('/')
                    ?.ifBlank { "Batch Clip ${idx + 1}" } ?: "Batch Clip ${idx + 1}"
                if (_selectedSourceUri.value == null && idx == 0) {
                    _selectedSourceUri.value = localUri
                    _selectedSourceName.value = name
                    _selectedSourceInfo.value = info
                }
                EnhanceQueueItem(
                    id = UUID.randomUUID().toString(),
                    title = name,
                    sourceUriString = localUri.toString(),
                    durationMs = info.durationMs,
                    width = info.width,
                    height = info.height,
                    mode = currentMode,
                    settings = currentSettings,
                    status = EnhanceQueueStatus.QUEUED,
                    progressPercent = 0,
                    statusDetail = "Queued (${currentMode.label})",
                    splitCloud60s = info.durationMs > huggingface_config.MAX_CLOUD_DURATION_MS,
                )
            }
            _queue.value = _queue.value + newItems
            _statusFeedback.value = "Added ${newItems.size} clip(s) to Batch Queue"
        }
    }

    fun removeQueueItem(id: String) {
        _queue.value = _queue.value.filterNot { it.id == id && !it.status.isTerminal && _isQueueRunning.value }
    }

    fun clearCompletedQueueItems() {
        _queue.value = _queue.value.filterNot { it.status.isTerminal }
    }

    fun cancelActiveProcessing() {
        cancelRequested = true
        activeQueueJob?.cancel()
        _isQueueRunning.value = false
        _globalBanner.value = GlobalEnhancerBannerState()
        _statusFeedback.value = "Enhancement cancelled"
    }

    fun startBatchQueueIfIdle() {
        if (_isQueueRunning.value) return
        cancelRequested = false
        _isQueueRunning.value = true
        activeQueueJob = appScope.launch {
            try {
                while (true) {
                    if (cancelRequested) break
                    val nextItem = _queue.value.firstOrNull { it.status == EnhanceQueueStatus.QUEUED } ?: break
                    processQueueItem(nextItem)
                }
            } catch (_: CancellationException) {
            } finally {
                _isQueueRunning.value = false
            }
        }
    }

    private suspend fun processQueueItem(item: EnhanceQueueItem) {
        val startWallMs = System.currentTimeMillis()
        val srcUri = Uri.parse(item.sourceUriString)
        val originalInfo = EnhancerVideoProcessor.probeVideo(appContext, srcUri)
        val tempWorkFiles = mutableListOf<File>()

        fun updateItem(
            status: EnhanceQueueStatus,
            pct: Int,
            detail: String,
            usedCloud: Boolean = item.usedCloudAi,
            fallbackBanner: String? = null,
            outputId: String? = null,
        ) {
            _queue.value = _queue.value.map { q ->
                if (q.id == item.id) {
                    q.copy(
                        status = status,
                        progressPercent = pct.coerceIn(0, 100),
                        statusDetail = detail,
                        usedCloudAi = usedCloud,
                        fallbackBanner = fallbackBanner ?: q.fallbackBanner,
                        outputProjectId = outputId ?: q.outputProjectId,
                    )
                } else q
            }
            val bannerPrefix = if (usedCloud || (item.mode == EnhancerComputeMode.CLOUD_HF && fallbackBanner == null)) {
                "Hugging Face AI"
            } else {
                "On-Device AI"
            }
            if (!status.isTerminal) {
                val pillText = when (status) {
                    EnhanceQueueStatus.WAKING_SPACE -> {
                        if (detail.startsWith("Waking up Space", ignoreCase = true)) {
                            detail
                        } else {
                            "Waking up Space... ($detail)"
                        }
                    }
                    EnhanceQueueStatus.EXTRACTING_FRAMES -> detail
                    else -> "$bannerPrefix: ${pct.coerceIn(0, 100)}%"
                }
                _globalBanner.value = GlobalEnhancerBannerState(
                    isActive = true,
                    pillText = pillText,
                    isDone = false,
                    usedCloudAi = bannerPrefix == "Hugging Face AI",
                    fallbackMessage = fallbackBanner,
                )
            }
        }

        try {
            val token = tokenStore.getRawToken().orEmpty()
            val wantCloud = item.mode == EnhancerComputeMode.CLOUD_HF
            var cloudFailureReason: String? = null
            var processed: ProcessedEnhancerVideo? = null
            var usedCloudSuccessfully = false
            var modelLabelUsed = "LUNA GPU On-Device GL"

            if (wantCloud) {
                if (token.isBlank()) {
                    cloudFailureReason = "Add Hugging Face Token to unlock Cloud AI"
                } else if (!cloudClient.isNetworkAvailable()) {
                    cloudFailureReason = "Cloud Error: No internet connection • Hugging Face Cloud failed - using On-Device"
                } else {
                    val isSplit = originalInfo.durationMs > huggingface_config.MAX_CLOUD_DURATION_MS && item.splitCloud60s
                    val cloudSourceUri: Uri?
                    val cloudSegmentInfo: ProbedVideoInfo

                    if (isSplit) {
                        val first60File = File(appContext.cacheDir, "hf_seg60_${item.id}.mp4").also { tempWorkFiles.add(it) }
                        updateItem(EnhanceQueueStatus.EXTRACTING_FRAMES, 2, "Preparing first 60s segment for Cloud AI...", usedCloud = true)
                        val trimRes = EnhancerVideoProcessor.trimClipBlocking(
                            context = appContext,
                            sourceUri = srcUri,
                            startMs = 0L,
                            endMs = huggingface_config.MAX_CLOUD_DURATION_MS,
                            destFile = first60File,
                            isCancelled = { cancelRequested },
                        )
                        if (trimRes.isFailure) {
                            cloudSourceUri = null
                            cloudSegmentInfo = originalInfo
                            cloudFailureReason = "${GradioApiMathAndParser.formatCloudError(trimRes.exceptionOrNull()?.message)} • Hugging Face Cloud failed - using On-Device"
                        } else {
                            cloudSourceUri = Uri.fromFile(first60File)
                            cloudSegmentInfo = EnhancerVideoProcessor.probeVideo(appContext, cloudSourceUri)
                        }
                    } else if (originalInfo.durationMs > huggingface_config.MAX_CLOUD_DURATION_MS) {
                        cloudSourceUri = null
                        cloudSegmentInfo = originalInfo
                        cloudFailureReason = "Cloud Error: Clip exceeds 60s Cloud limit • Hugging Face Cloud failed - using On-Device"
                    } else {
                        cloudSourceUri = srcUri
                        cloudSegmentInfo = originalInfo
                    }

                    if (cloudSourceUri != null) {
                        val cloudWorkDir = File(appContext.cacheDir, "hf_frames_${item.id}_${System.currentTimeMillis()}").apply { mkdirs() }
                        tempWorkFiles.add(cloudWorkDir)

                        val inFramesDir = File(cloudWorkDir, "in").apply { mkdirs() }
                        val outFramesDir = File(cloudWorkDir, "out").apply { mkdirs() }

                        updateItem(
                            EnhanceQueueStatus.EXTRACTING_FRAMES,
                            3,
                            "Extracting video frames at ${cloudSegmentInfo.fps}fps...",
                            usedCloud = true,
                        )
                        val extractedRes = EnhancerVideoProcessor.extractFramesAsJpegBlocking(
                            context = appContext,
                            sourceUri = cloudSourceUri,
                            originalInfo = cloudSegmentInfo,
                            outDir = inFramesDir,
                            isCancelled = { cancelRequested },
                            onProgress = { count, total ->
                                updateItem(
                                    EnhanceQueueStatus.EXTRACTING_FRAMES,
                                    3 + ((count * 5) / total.coerceAtLeast(1)),
                                    "Extracting frames: $count / $total JPGs",
                                    usedCloud = true,
                                )
                            },
                        )

                        if (extractedRes.isFailure) {
                            val errMsg = extractedRes.exceptionOrNull()?.message ?: "Frame extraction failed"
                            cloudFailureReason = "${GradioApiMathAndParser.formatCloudError(errMsg)} • Hugging Face Cloud failed - using On-Device"
                        } else {
                            val extractedFrames = extractedRes.getOrThrow()
                            val cloudRes = cloudClient.runCloudFramesEnhancement(
                                inputFrames = extractedFrames,
                                appSettings = appSettings.value,
                                enhanceSettings = item.settings,
                                token = token,
                                outputDir = outFramesDir,
                                isCancelled = { cancelRequested },
                                onStatus = { st, pct, detail ->
                                    updateItem(st, pct, detail, usedCloud = true)
                                },
                            )

                            if (cloudRes.isSuccess) {
                                val resultData = cloudRes.getOrThrow()
                                val rebuiltVideoOnly = File(cloudWorkDir, "rebuilt_video.mp4").also { tempWorkFiles.add(it) }
                                val (targetW, targetH) = EnhancerVideoProcessor.computeTargetDimensions(
                                    srcWidth = cloudSegmentInfo.width,
                                    srcHeight = cloudSegmentInfo.height,
                                    resolution = item.settings.resolution,
                                )
                                val rebuildFps = item.settings.interpolation.targetFps ?: cloudSegmentInfo.fps

                                updateItem(
                                    EnhanceQueueStatus.REBUILDING,
                                    86,
                                    "Rebuilding ${targetW}x${targetH} @ ${rebuildFps}fps...",
                                    usedCloud = true,
                                )
                                val encodeRes = EnhancerVideoProcessor.encodeEnhancedFramesToMp4Blocking(
                                    frames = resultData.enhancedFrames,
                                    durationMs = cloudSegmentInfo.durationMs,
                                    fps = rebuildFps,
                                    targetWidth = targetW,
                                    targetHeight = targetH,
                                    destFile = rebuiltVideoOnly,
                                    isCancelled = { cancelRequested },
                                    onProgress = { pct ->
                                        updateItem(
                                            EnhanceQueueStatus.REBUILDING,
                                            86 + (pct * 7) / 100,
                                            "Rebuilding frames ($pct%)...",
                                            usedCloud = true,
                                        )
                                    },
                                )

                                if (encodeRes.isFailure) {
                                    val encErr = encodeRes.exceptionOrNull()?.message ?: "Frame MP4 rebuild failed"
                                    cloudFailureReason = "${GradioApiMathAndParser.formatCloudError(encErr)} • Hugging Face Cloud failed - using On-Device"
                                } else {
                                    // Combine rebuilt Cloud frames video with ORIGINAL audio + optional slider GL filters
                                    val cloudSettingsForRebuild = item.settings.copy(
                                        // Cloud Space already ran upscale & optional GFPGAN; apply only explicit user slider polish + exact target size/audio
                                        denoise = item.settings.denoise,
                                        sharpen = item.settings.sharpen,
                                        colorRestore = item.settings.colorRestore,
                                        motionDeblur = item.settings.motionDeblur,
                                    )
                                    if (isSplit) {
                                        val part1Processed = EnhancerVideoProcessor.processWithTransformerBlocking(
                                            context = appContext,
                                            projectId = "${item.id}_p1",
                                            videoSourceUri = Uri.fromFile(rebuiltVideoOnly),
                                            audioSourceUri = srcUri,
                                            originalInfo = cloudSegmentInfo,
                                            settings = cloudSettingsForRebuild,
                                            isCancelled = { cancelRequested },
                                            onProgress = { pct ->
                                                updateItem(EnhanceQueueStatus.REBUILDING, 93 + (pct / 30), "Finalizing Cloud audio $pct%", usedCloud = true)
                                            },
                                        )
                                        val tailRawFile = File(appContext.cacheDir, "hf_tail_${item.id}.mp4").also { tempWorkFiles.add(it) }
                                        val tailTrim = EnhancerVideoProcessor.trimClipBlocking(
                                            context = appContext,
                                            sourceUri = srcUri,
                                            startMs = huggingface_config.MAX_CLOUD_DURATION_MS,
                                            endMs = originalInfo.durationMs,
                                            destFile = tailRawFile,
                                            isCancelled = { cancelRequested },
                                        )
                                        val part2Processed = if (tailTrim.isSuccess) {
                                            EnhancerVideoProcessor.processWithTransformerBlocking(
                                                context = appContext,
                                                projectId = "${item.id}_p2",
                                                videoSourceUri = Uri.fromFile(tailRawFile),
                                                audioSourceUri = Uri.fromFile(tailRawFile),
                                                originalInfo = originalInfo.copy(durationMs = originalInfo.durationMs - huggingface_config.MAX_CLOUD_DURATION_MS),
                                                settings = item.settings,
                                                isCancelled = { cancelRequested },
                                                onProgress = {},
                                            )
                                        } else {
                                            Result.failure(tailTrim.exceptionOrNull() ?: IllegalStateException("Tail trim failed"))
                                        }

                                        if (part1Processed.isSuccess && part2Processed.isSuccess) {
                                            val p1File = part1Processed.getOrThrow().outputFile.also { tempWorkFiles.add(it) }
                                            val p2File = part2Processed.getOrThrow().outputFile.also { tempWorkFiles.add(it) }
                                            val mergedRes = EnhancerVideoProcessor.concatenateSegmentsBlocking(
                                                context = appContext,
                                                projectId = item.id,
                                                segmentFiles = listOf(p1File, p2File),
                                                originalAudioUri = srcUri,
                                                totalDurationMs = originalInfo.durationMs,
                                                targetHeight = item.settings.resolution.targetHeight,
                                                isCancelled = { cancelRequested },
                                                onProgress = { pct ->
                                                    updateItem(EnhanceQueueStatus.REBUILDING, 96 + (pct / 25), "Merging 60s Cloud + On-Device tail...", usedCloud = true)
                                                },
                                            )
                                            if (mergedRes.isSuccess) {
                                                val finalFile = mergedRes.getOrThrow()
                                                val finalInfo = EnhancerVideoProcessor.probeVideo(appContext, Uri.fromFile(finalFile))
                                                val thumb = EnhancerVideoProcessor.saveThumbnail(appContext, item.id, Uri.fromFile(finalFile))
                                                processed = ProcessedEnhancerVideo(
                                                    outputFile = finalFile,
                                                    inputResolution = "${originalInfo.width}x${originalInfo.height}",
                                                    outputResolution = "${finalInfo.width}x${finalInfo.height}",
                                                    durationMs = originalInfo.durationMs,
                                                    framesProcessed = finalInfo.frameCountEstimate,
                                                    detectedFacesCount = part1Processed.getOrThrow().detectedFacesCount,
                                                    thumbnailPath = thumb,
                                                )
                                                usedCloudSuccessfully = true
                                                modelLabelUsed = "${resultData.modelUsed} + LUNA GPU Tail"
                                            } else {
                                                val mergeErr = mergedRes.exceptionOrNull()?.message ?: "Merge failed"
                                                cloudFailureReason = "${GradioApiMathAndParser.formatCloudError(mergeErr)} • Hugging Face Cloud failed - using On-Device"
                                            }
                                        } else {
                                            cloudFailureReason = "Cloud Error: Tail segment merge failed • Hugging Face Cloud failed - using On-Device"
                                        }
                                    } else {
                                        val rebuilt = EnhancerVideoProcessor.processWithTransformerBlocking(
                                            context = appContext,
                                            projectId = item.id,
                                            videoSourceUri = Uri.fromFile(rebuiltVideoOnly),
                                            audioSourceUri = srcUri,
                                            originalInfo = originalInfo,
                                            settings = cloudSettingsForRebuild,
                                            isCancelled = { cancelRequested },
                                            onProgress = { pct ->
                                                val overall = 93 + (pct * 7) / 100
                                                updateItem(EnhanceQueueStatus.REBUILDING, overall, "Muxing original audio ($pct%)", usedCloud = true)
                                            },
                                        )
                                        if (rebuilt.isSuccess) {
                                            processed = rebuilt.getOrThrow()
                                            usedCloudSuccessfully = true
                                            modelLabelUsed = resultData.modelUsed
                                        } else {
                                            val rebErr = rebuilt.exceptionOrNull()?.message ?: "Final audio mux failed"
                                            cloudFailureReason = "${GradioApiMathAndParser.formatCloudError(rebErr)} • Hugging Face Cloud failed - using On-Device"
                                        }
                                    }
                                }
                            } else {
                                val exactErr = cloudRes.exceptionOrNull()?.message ?: "Hugging Face Space error"
                                cloudFailureReason = "${GradioApiMathAndParser.formatCloudError(exactErr)} • Hugging Face Cloud failed - using On-Device"
                            }
                        }
                    }
                }
            }

            // Real On-Device GPU Fallback or Direct On-Device Execution
            if (processed == null && !cancelRequested) {
                val fallbackBannerMsg = cloudFailureReason
                if (fallbackBannerMsg != null) {
                    _statusFeedback.value = fallbackBannerMsg
                }
                updateItem(
                    status = EnhanceQueueStatus.ON_DEVICE_PROCESSING,
                    pct = 5,
                    detail = fallbackBannerMsg ?: "Enhancing with On-Device GPU GL pipeline...",
                    usedCloud = false,
                    fallbackBanner = fallbackBannerMsg,
                )
                val onDeviceRes = EnhancerVideoProcessor.processWithTransformerBlocking(
                    context = appContext,
                    projectId = item.id,
                    videoSourceUri = srcUri,
                    audioSourceUri = srcUri,
                    originalInfo = originalInfo,
                    settings = item.settings,
                    isCancelled = { cancelRequested },
                    onProgress = { pct ->
                        updateItem(
                            status = EnhanceQueueStatus.ON_DEVICE_PROCESSING,
                            pct = pct,
                            detail = "${fallbackBannerMsg ?: "On-Device GPU"} ($pct%)",
                            usedCloud = false,
                            fallbackBanner = fallbackBannerMsg,
                        )
                    },
                )
                if (onDeviceRes.isFailure) {
                    val err = onDeviceRes.exceptionOrNull()?.localizedMessage ?: "Enhancement failed"
                    updateItem(EnhanceQueueStatus.FAILED, 0, err, usedCloud = false)
                    _globalBanner.value = GlobalEnhancerBannerState()
                    _statusFeedback.value = err
                    return
                }
                processed = onDeviceRes.getOrThrow()
                val extras = buildList {
                    if (item.settings.faceRecovery) {
                        add(if (processed.detectedFacesCount > 0) "Face Recovery (${processed.detectedFacesCount})" else "Face Clarity")
                    }
                    item.settings.interpolation.targetFps?.let { add("${it}fps") }
                }
                modelLabelUsed = if (extras.isEmpty()) {
                    "LUNA GPU On-Device GL"
                } else {
                    "LUNA GPU On-Device (${extras.joinToString(", ")})"
                }
            }

            if (processed != null) {
                val elapsedMs = (System.currentTimeMillis() - startWallMs).coerceAtLeast(100L)
                val record = EnhancedProjectRecord(
                    id = item.id,
                    name = item.title,
                    sourceUriString = item.sourceUriString,
                    enhancedUriString = Uri.fromFile(processed.outputFile).toString(),
                    thumbnailPath = processed.thumbnailPath,
                    inputResolution = processed.inputResolution,
                    outputResolution = processed.outputResolution,
                    durationMs = processed.durationMs,
                    framesProcessed = processed.framesProcessed,
                    timeTakenMs = elapsedMs,
                    modelUsed = modelLabelUsed,
                    usedCloudAi = usedCloudSuccessfully,
                    fallbackNote = cloudFailureReason,
                    createdAtMs = System.currentTimeMillis(),
                    settings = item.settings,
                )
                tokenStore.addProjectRecord(record)
                _activeResult.value = record

                val finalStatus = if (cloudFailureReason != null) {
                    EnhanceQueueStatus.FALLBACK_DONE
                } else {
                    EnhanceQueueStatus.DONE
                }
                updateItem(
                    status = finalStatus,
                    pct = 100,
                    detail = if (usedCloudSuccessfully) "Hugging Face AI DONE" else cloudFailureReason ?: "On-Device AI DONE",
                    usedCloud = usedCloudSuccessfully,
                    fallbackBanner = cloudFailureReason,
                    outputId = record.id,
                )
                val doneLabel = if (usedCloudSuccessfully) {
                    "Hugging Face AI DONE - Tap to view"
                } else {
                    "On-Device AI DONE - Tap to view"
                }
                _globalBanner.value = GlobalEnhancerBannerState(
                    isActive = true,
                    pillText = doneLabel,
                    isDone = true,
                    usedCloudAi = usedCloudSuccessfully,
                    fallbackMessage = cloudFailureReason,
                    completedProjectId = record.id,
                )
            }
        } finally {
            tempWorkFiles.forEach { file ->
                runCatching {
                    if (file.exists()) {
                        if (file.isDirectory) file.deleteRecursively() else file.delete()
                    }
                }
            }
        }
    }

    suspend fun exportEnhancedVideoToUri(record: EnhancedProjectRecord, destUri: Uri): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val srcUri = Uri.parse(record.enhancedUriString)
                val outStream = appContext.contentResolver.openOutputStream(destUri)
                    ?: throw IllegalStateException("Cannot write destination MP4")
                outStream.use { out ->
                    if (srcUri.scheme == "file") {
                        FileInputStream(File(srcUri.path!!)).use { it.copyTo(out) }
                    } else {
                        appContext.contentResolver.openInputStream(srcUri)?.use { it.copyTo(out) }
                            ?: throw IllegalStateException("Source enhanced MP4 not readable")
                    }
                    out.flush()
                }
            }
        }

    private fun copyInputLocally(uri: Uri): Uri? {
        if (uri.scheme == "file") return uri
        val dir = File(appContext.filesDir, "luna_enhancer_sources").apply { mkdirs() }
        val out = File(dir, "src_${UUID.randomUUID()}.mp4")
        return if (copyUriToFile(uri, out).isSuccess) Uri.fromFile(out) else null
    }

    private fun copyUriToFile(uri: Uri, destFile: File): Result<File> {
        return runCatching {
            if (uri.scheme == "file" && uri.path != null) {
                File(uri.path!!).copyTo(destFile, overwrite = true)
            } else {
                appContext.contentResolver.openInputStream(uri)?.use { input ->
                    destFile.outputStream().use { output -> input.copyTo(output) }
                } ?: throw IllegalStateException("Unable to read source video")
            }
            destFile
        }
    }

    companion object {
        @Volatile
        private var instance: LunaEnhancerCoordinator? = null

        fun getInstance(context: Context): LunaEnhancerCoordinator {
            return instance ?: synchronized(this) {
                instance ?: LunaEnhancerCoordinator(context.applicationContext).also { instance = it }
            }
        }
    }
}
