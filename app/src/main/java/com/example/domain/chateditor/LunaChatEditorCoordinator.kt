package com.example.domain.chateditor

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import com.example.data.model.AspectPreset
import com.example.data.model.CanvasFitMode
import com.example.data.repository.PresetRepository
import com.example.domain.enhancer.SecureTokenStore
import com.example.domain.video.ExportCodec
import com.example.domain.video.ExportConfig
import com.example.domain.video.ExportResolution
import com.example.domain.video.VideoExportManager
import com.example.domain.video.VideoReverseProcessor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume

@UnstableApi
class LunaChatEditorCoordinator private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val tokenStore = SecureTokenStore(appContext)
    private val repository = PresetRepository(appContext)
    private val exportManager = VideoExportManager(appContext)

    val hasGeminiKey: StateFlow<Boolean> = tokenStore.hasGeminiKey

    private val _attachedClips = MutableStateFlow<List<AttachedClipInfo>>(emptyList())
    val attachedClips: StateFlow<List<AttachedClipInfo>> = _attachedClips.asStateFlow()

    private val _attachedMusic = MutableStateFlow<AttachedMusicInfo?>(null)
    val attachedMusic: StateFlow<AttachedMusicInfo?> = _attachedMusic.asStateFlow()

    private val _messages = MutableStateFlow(initialWelcomeMessages())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _activeRecipe = MutableStateFlow<EditRecipe?>(null)
    val activeRecipe: StateFlow<EditRecipe?> = _activeRecipe.asStateFlow()

    private val _activeCompiledEdit = MutableStateFlow<LunaRecipeCompiler.CompiledChatEdit?>(null)
    val activeCompiledEdit: StateFlow<LunaRecipeCompiler.CompiledChatEdit?> = _activeCompiledEdit.asStateFlow()

    private val _lastVideoResult = MutableStateFlow<RenderedChatVideoResult?>(null)
    val lastVideoResult: StateFlow<RenderedChatVideoResult?> = _lastVideoResult.asStateFlow()

    private val _isPlanning = MutableStateFlow(false)
    val isPlanning: StateFlow<Boolean> = _isPlanning.asStateFlow()

    private val _isGenerating = MutableStateFlow(false)
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    private val _generateProgress = MutableStateFlow(0)
    val generateProgress: StateFlow<Int> = _generateProgress.asStateFlow()

    private val _generateStage = MutableStateFlow("")
    val generateStage: StateFlow<String> = _generateStage.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private var activeRenderJob: Job? = null

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun addClipsFromUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                uris.mapNotNull { uri ->
                    runCatching {
                        val localUri = repository.persistMediaLocally(appContext, uri, subDir = "chat_clips")
                        val meta = VideoExportManager.readVideoMetadata(appContext, localUri)
                        AttachedClipInfo(
                            id = UUID.randomUUID().toString(),
                            uriString = localUri.toString(),
                            displayName = meta.displayName.ifBlank { "Clip.mp4" },
                            durationMs = meta.durationMs.coerceAtLeast(500L),
                            width = meta.width.takeIf { it > 0 } ?: 1080,
                            height = meta.height.takeIf { it > 0 } ?: 1920,
                        )
                    }.getOrNull()
                }
            }
            if (loaded.isEmpty()) {
                _snackbarMessage.value = "Could not load selected video clip(s)."
                return@launch
            }
            _attachedClips.value = (_attachedClips.value + loaded).take(20)
            _snackbarMessage.value = "Added ${loaded.size} clip(s) to LUNA Chat Editor"
        }
    }

    fun removeClip(clipId: String) {
        _attachedClips.value = _attachedClips.value.filterNot { it.id == clipId }
    }

    fun attachMusicFromUri(uri: Uri) {
        scope.launch {
            val info = withContext(Dispatchers.IO) {
                runCatching {
                    val localUri = repository.persistMediaLocally(appContext, uri, subDir = "chat_audio")
                    val title = VideoExportManager.queryDisplayName(appContext, uri)
                        ?.substringBeforeLast('.')
                        ?.ifBlank { "Music Track" }
                        ?: "Music Track"
                    val durMs = readAudioDurationMs(localUri).coerceAtLeast(5_000L)
                    AttachedMusicInfo(
                        uriString = localUri.toString(),
                        title = title,
                        durationMs = durMs,
                    )
                }.getOrNull()
            }
            if (info != null) {
                _attachedMusic.value = info
                _snackbarMessage.value = "Attached audio: ${info.title}"
            } else {
                _snackbarMessage.value = "Could not load audio file."
            }
        }
    }

    fun removeMusic() {
        _attachedMusic.value = null
    }

    fun sendPrompt(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty() || _isPlanning.value) return

        val userMsg = ChatMessage(
            role = ChatRole.USER,
            text = prompt,
        )
        _messages.value = _messages.value + userMsg
        _isPlanning.value = true

        scope.launch {
            val response = LunaChatAiBrain.generateRecipe(
                apiKey = tokenStore.getRawGeminiKey(),
                userPrompt = prompt,
                clips = _attachedClips.value,
                hasMusic = _attachedMusic.value != null,
                previousRecipe = _activeRecipe.value,
                recentHistory = _messages.value,
            )
            _isPlanning.value = false
            _activeRecipe.value = response.recipe

            val noticeLine = response.usedFallbackNotice?.let { "\n\n$it" }.orEmpty()
            val planMsg = ChatMessage(
                role = ChatRole.ASSISTANT,
                text = "Here is your custom edit plan:\n\n${response.recipe.formattedPlanSummary()}$noticeLine",
                recipe = response.recipe,
                isPlanReady = true,
                isFallbackNotice = !response.usedGemini,
                showConnectGeminiAction = !tokenStore.hasGeminiKey.value,
            )
            _messages.value = _messages.value + planMsg
        }
    }

    fun selectBasicPreset(preset: BasicFallbackPreset) {
        if (_isPlanning.value || _isGenerating.value) return
        val userMsg = ChatMessage(
            role = ChatRole.USER,
            text = "Preset: ${preset.name}",
        )
        val clean = preset.recipe.normalized()
        _activeRecipe.value = clean
        val planMsg = ChatMessage(
            role = ChatRole.ASSISTANT,
            text = "Loaded basic preset **${preset.name}**:\n\n${clean.formattedPlanSummary()}",
            recipe = clean,
            isPlanReady = true,
            showConnectGeminiAction = !tokenStore.hasGeminiKey.value,
        )
        _messages.value = _messages.value + userMsg + planMsg
    }

    fun generateEdit(recipeOverride: EditRecipe? = null, export4K: Boolean = false) {
        if (_isGenerating.value) return
        val recipe = (recipeOverride ?: _activeRecipe.value)?.normalized()
        if (recipe == null) {
            _snackbarMessage.value = "Describe an edit style or pick a chip first."
            return
        }
        val clips = _attachedClips.value
        if (clips.isEmpty()) {
            _messages.value = _messages.value + ChatMessage(
                role = ChatRole.ASSISTANT,
                text = "Please add at least one video clip (+ Add Clips) first, then tap Generate!",
            )
            return
        }

        _activeRecipe.value = recipe
        activeRenderJob?.cancel()
        activeRenderJob = scope.launch {
            _isGenerating.value = true
            _generateProgress.value = 3
            _generateStage.value = "Building edit timeline..."

            try {
                val compiled = withContext(Dispatchers.Default) {
                    LunaRecipeCompiler.compile(
                        recipe = recipe,
                        clips = clips,
                        music = _attachedMusic.value,
                        aspectPreset = AspectPreset.RATIO_9_16,
                    )
                }

                // Step A: Run real frame-by-frame reversal for any reversed cuts in the recipe
                var finalSnapshot = compiled.snapshot
                val reverseTargets = compiled.reverseCandidateClipIds
                if (reverseTargets.isNotEmpty()) {
                    val toReverse = finalSnapshot.clips.filter { it.id in reverseTargets && !it.sourceUriString.isNullOrBlank() }
                    val reversedMap = mutableMapOf<String, String>()
                    for ((idx, clip) in toReverse.withIndex()) {
                        _generateStage.value = "Reversing bounce clip ${idx + 1}/${toReverse.size}..."
                        val res = VideoReverseProcessor.generateReversedClipMp4(
                            context = appContext,
                            sourceUri = Uri.parse(clip.sourceUriString!!),
                            clipId = clip.id,
                            trimStartMs = clip.trimStartMs,
                            trimEndMs = clip.trimEndMs,
                            reverseAudio = false,
                            targetWidth = 720,
                            targetHeight = 1280,
                            minFrameGapUs = 33_000L,
                        ) { pct, _ ->
                            val base = (idx * 25) / toReverse.size.coerceAtLeast(1)
                            _generateProgress.value = (4 + base + (pct * 0.25f).toInt()).coerceIn(4, 30)
                        }
                        res.getOrNull()?.let { r ->
                            reversedMap[clip.id] = r.reversedUri.toString()
                        }
                    }
                    if (reversedMap.isNotEmpty()) {
                        finalSnapshot = finalSnapshot.copy(
                            clips = finalSnapshot.clips.map { clip ->
                                val revUri = reversedMap[clip.id]
                                if (revUri != null) clip.copy(reversedUriString = revUri) else clip
                            }
                        )
                    } else {
                        // Fallback gracefully to forward if device failed reverse
                        finalSnapshot = finalSnapshot.copy(
                            clips = finalSnapshot.clips.map { it.copy(isReversed = false) }
                        )
                    }
                }

                val updatedCompiled = compiled.copy(snapshot = finalSnapshot)
                _activeCompiledEdit.value = updatedCompiled

                // Step B: Render via existing LUNA VideoExportManager engine
                val sourceUri = Uri.parse(clips.first().uriString)
                val targetRes = if (export4K) ExportResolution.UHD_4K else ExportResolution.FHD_1080P
                val targetFps = if (export4K) 60 else 30
                val targetBitrate = if (export4K) 48 else 22
                val safeTitle = recipe.styleName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(28).ifBlank { "LUNA_Edit" }
                val fileName = "${safeTitle}_${if (export4K) "4K" else "Chat"}"

                _generateStage.value = if (export4K) "Rendering 4K UHD master..." else "Rendering ${recipe.styleName}..."
                val minProgress = if (reverseTargets.isNotEmpty()) 30 else 8

                val exportConfig = ExportConfig(
                    fileName = fileName,
                    resolution = targetRes,
                    frameRate = targetFps,
                    opticalFlow = false,
                    codec = ExportCodec.H264,
                    bitrateMbps = targetBitrate,
                    removeAudio = false,
                    aspectPreset = AspectPreset.RATIO_9_16,
                    canvasFitMode = CanvasFitMode.FILL,
                    customWidth = if (export4K) 2160 else 1080,
                    customHeight = if (export4K) 3840 else 1920,
                )

                val exportOutcome = suspendCancellableCoroutine<Result<RenderedChatVideoResult>> { cont ->
                    exportManager.startCapCutExport(
                        sourceVideoUri = sourceUri,
                        snapshot = finalSnapshot,
                        aspectPreset = AspectPreset.RATIO_9_16,
                        canvasFitMode = CanvasFitMode.FILL,
                        config = exportConfig,
                        onProgress = { pct ->
                            val mapped = minProgress + ((pct / 100f) * (100 - minProgress)).toInt()
                            _generateProgress.value = mapped.coerceIn(minProgress, 99)
                        },
                        onSuccess = { record, locationLabel ->
                            scope.launch {
                                repository.recordExport(record)
                            }
                            val rendered = RenderedChatVideoResult(
                                uriString = record.localUriString,
                                outputFilePath = Uri.parse(record.localUriString).path ?: locationLabel,
                                durationMs = record.durationMs.coerceAtLeast(compiled.totalDurationMs),
                                width = if (export4K) 2160 else 1080,
                                height = if (export4K) 3840 else 1920,
                                recipe = recipe,
                                is4KExport = export4K,
                            )
                            if (cont.isActive) cont.resume(Result.success(rendered))
                        },
                        onError = { errMsg ->
                            if (cont.isActive) cont.resume(Result.failure(IllegalStateException(errMsg)))
                        },
                    )
                    cont.invokeOnCancellation {
                        exportManager.cancelExport()
                    }
                }

                exportOutcome.fold(
                    onSuccess = { result ->
                        _generateProgress.value = 100
                        _lastVideoResult.value = result
                        val label = if (export4K) {
                            "Exported 4K UHD (${recipe.styleName}) and saved to Exports!"
                        } else {
                            "Final result: ${recipe.styleName} ready! Play below, edit in Timeline, or export 4K."
                        }
                        _messages.value = _messages.value + ChatMessage(
                            role = ChatRole.ASSISTANT,
                            text = label,
                            recipe = recipe,
                            videoResult = result,
                        )
                        if (export4K) {
                            _snackbarMessage.value = "4K UHD video saved to Gallery & Exports!"
                        }
                    },
                    onFailure = { err ->
                        _messages.value = _messages.value + ChatMessage(
                            role = ChatRole.ASSISTANT,
                            text = "Render failed: ${err.message ?: "Unknown export error"}. You can tap Edit in Timeline to tweak layers directly.",
                        )
                    },
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _messages.value = _messages.value + ChatMessage(
                    role = ChatRole.ASSISTANT,
                    text = "Could not generate edit: ${e.message ?: "Unexpected error"}",
                )
            } finally {
                _isGenerating.value = false
                _generateStage.value = ""
            }
        }
    }

    fun export4KFromTopBar() {
        val targetRecipe = _activeRecipe.value ?: _lastVideoResult.value?.recipe
        if (targetRecipe == null) {
            _snackbarMessage.value = "Create an edit plan first, then export 4K."
            return
        }
        generateEdit(recipeOverride = targetRecipe, export4K = true)
    }

    fun clearChat() {
        activeRenderJob?.cancel()
        exportManager.cancelExport()
        _isPlanning.value = false
        _isGenerating.value = false
        _generateProgress.value = 0
        _generateStage.value = ""
        _activeRecipe.value = null
        _activeCompiledEdit.value = null
        _lastVideoResult.value = null
        _messages.value = initialWelcomeMessages()
    }

    private fun readAudioDurationMs(uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(appContext, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 10_000L
        } catch (_: Exception) {
            10_000L
        } finally {
            runCatching { retriever.release() }
        }
    }

    companion object {
        @Volatile
        private var instance: LunaChatEditorCoordinator? = null

        fun getInstance(context: Context): LunaChatEditorCoordinator {
            return instance ?: synchronized(this) {
                instance ?: LunaChatEditorCoordinator(context.applicationContext).also { instance = it }
            }
        }

        private fun initialWelcomeMessages(): List<ChatMessage> = listOf(
            ChatMessage(
                role = ChatRole.ASSISTANT,
                text = "Hello! I'm **LUNA AI**, your Editing Assistant.\n\nAdd your clips (or one long video) below, then tell me any edit style you want — velocity, dark emotional, aura glitch, shake + blur, or clean highlights.",
            )
        )
    }
}
