package com.example.domain.video

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.example.data.model.AdjustSettings
import com.example.data.model.AspectPreset
import com.example.data.model.CanvasFitMode
import com.example.data.model.CcPreset
import com.example.data.model.ClipAnimationType
import com.example.data.model.MaskShape
import com.example.data.model.StabilizeMode
import com.example.data.model.TimelineSnapshot
import com.example.data.model.TransitionType
import com.example.data.model.VideoClipSegment
import com.example.data.model.computeTrackSpans
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * Background 540p/30fps Proxy Pre-Renderer for heavy effects & Timeslice sections.
 * Renders affected clips once to cache so playback streams cached H.264 frames smoothly
 * instead of recalculating GLSL shaders or Node Timeslice every frame.
 * Export always bypasses this cache and uses original full-res source media.
 */
@UnstableApi
object ProxyEffectPreviewCache {

    private const val TAG = "ProxyEffectPreviewCache"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _cachedProxyUris = MutableStateFlow<Map<String, String>>(emptyMap())
    val cachedProxyUris: StateFlow<Map<String, String>> = _cachedProxyUris.asStateFlow()

    private val _isCaching = MutableStateFlow(false)
    val isCaching: StateFlow<Boolean> = _isCaching.asStateFlow()

    private val clipSignatureByClipId = mutableMapOf<String, String>()
    private var scheduledJob: Job? = null

    fun invalidateClip(clipId: String) {
        synchronized(this) {
            clipSignatureByClipId.remove(clipId)
        }
        val cur = _cachedProxyUris.value
        if (cur.containsKey(clipId)) {
            _cachedProxyUris.value = cur - clipId
        }
    }

    fun invalidateAll() {
        scheduledJob?.cancel()
        synchronized(this) {
            clipSignatureByClipId.clear()
        }
        _cachedProxyUris.value = emptyMap()
        _isCaching.value = false
    }

    fun buildClipEffectSignature(
        clip: VideoClipSegment,
        spanStartMs: Long,
        allClips: List<VideoClipSegment>,
        snapshot: TimelineSnapshot,
        bypassEffects: Boolean,
        proxyHeight: Int,
        proxyFps: Int,
    ): String? {
        if (bypassEffects || clip.isFrozen) return null
        val src = clip.effectiveUriString() ?: return null
        val spanEndMs = spanStartMs + clip.timelineDurationMs()

        val hasNodeTs = clip.timeslice.isNodeModeActive() && clip.timeslice.previewEnabled
        val ghostWindows = VideoEffectsEngine.buildCapCutGhostWindows(
            allClips = allClips,
            trackIndex = clip.trackIndex,
            forPreview = true,
        ).filter { gw ->
            val localCut = gw.cutMs - spanStartMs
            localCut in -gw.halfWindowMs..(clip.timelineDurationMs() + gw.halfWindowMs)
        }
        val hasCapCutGhost = ghostWindows.isNotEmpty()

        val overlappingEffects = snapshot.effectLayers.filter { fx ->
            fx.isEnabled &&
                (clip.trackIndex == 0 || fx.applyToAllVideos) &&
                fx.endMs > spanStartMs && fx.startMs < spanEndMs
        }

        val spans = computeTrackSpans(allClips, clip.trackIndex)
        val localTransitions = VideoEffectsEngine.buildTransitionWindows(spans, snapshot.transitions)
            .filter { tr ->
                val localB = tr.boundaryMs - spanStartMs
                tr.type != TransitionType.NONE && localB in -tr.durationMs..(clip.timelineDurationMs() + tr.durationMs)
            }

        val activeCcTracks = if (snapshot.ccEnabled) {
            snapshot.ccTracks.filter { it.isEnabled && it.intensity > 0.01f && it.endMs > spanStartMs && it.startMs < spanEndMs }
        } else emptyList()
        val effectiveCc = snapshot.effectiveCcFor(clip)
        val effectiveCcInt = snapshot.effectiveCcIntensityFor(clip)
        val hasPreset = activeCcTracks.isNotEmpty() || (effectiveCc != null && effectiveCcInt > 0.01f && effectiveCc.hasAnyVisualEffect())

        val hasClipFx = clip.adjust != AdjustSettings() ||
            clip.stabilize != StabilizeMode.OFF ||
            clip.removeBackground ||
            clip.depthAmount > 0.01f ||
            clip.motionBlur.enabled ||
            clip.mask.shape != MaskShape.NONE ||
            clip.animation.inType != ClipAnimationType.NONE ||
            clip.animation.outType != ClipAnimationType.NONE ||
            clip.animation.comboType != ClipAnimationType.NONE

        if (!hasNodeTs && !hasCapCutGhost && overlappingEffects.isEmpty() && localTransitions.isEmpty() && !hasPreset && !hasClipFx) {
            return null
        }

        val sb = StringBuilder()
        sb.append("v5|").append(src).append('|')
            .append(clip.effectiveTrimStartMs()).append('|')
            .append(clip.effectiveTrimEndMs()).append('|')
            .append(proxyHeight).append('x').append(proxyFps).append('|')
            .append(clip.adjust.hashCode()).append('|')
            .append(clip.stabilize.name).append('|')
            .append(clip.removeBackground).append('|').append(clip.depthAmount).append('|')
            .append(clip.motionBlur.hashCode()).append('|')
            .append(clip.mask.hashCode()).append('|')
            .append(clip.animation.hashCode()).append('|')
            .append(snapshot.ccEnabled).append(':')
            .append(effectiveCc?.id.orEmpty()).append(':')
            .append(effectiveCcInt).append(':')
            .append(effectiveCc?.brightness).append(':')
            .append(effectiveCc?.exposure).append(':')
            .append(effectiveCc?.contrast).append(':')
            .append(effectiveCc?.saturation).append(':')
            .append(effectiveCc?.temperature).append(':')
            .append(effectiveCc?.tint).append(':')
            .append(effectiveCc?.highlights).append(':')
            .append(effectiveCc?.shadows).append(':')
            .append(effectiveCc?.blurRadius).append(':')
            .append(effectiveCc?.glowIntensity).append(':')
            .append(effectiveCc?.vignetteIntensity).append(':')
            .append(effectiveCc?.grainAmount).append(':')
            .append(effectiveCc?.shakeIntensity).append(':')
            .append(effectiveCc?.zoomPulse).append(':')
            .append(effectiveCc?.rotationDegrees).append(':')
            .append(effectiveCc?.curvesJson?.hashCode() ?: 0).append(':')
            .append(effectiveCc?.hslJson?.hashCode() ?: 0).append(':')
            .append(effectiveCc?.layersJson?.hashCode() ?: 0).append(':')
            .append(effectiveCc?.lutData?.hashCode() ?: 0).append('|')

        activeCcTracks.forEach { cct ->
            sb.append("ccTrack:").append(cct.id).append(':')
                .append(cct.startMs).append(':').append(cct.endMs).append(':')
                .append(cct.intensity).append(':').append(cct.layers.hashCode()).append('|')
        }

        if (hasNodeTs) {
            sb.append("nodeTsV2:")
                .append(clip.timeslice.clampedSliceCount()).append(':')
                .append(clip.timeslice.clampedAngleDeg()).append(':')
                .append(clip.timeslice.freezeAtLocalMs).append(':')
                .append(clip.timeslice.clampedSliceDurationSec()).append(':')
                .append(clip.timeslice.clampedIntervalMs()).append(':')
                .append(clip.timeslice.clampedSliceOffset()).append(':')
                .append(clip.timeslice.direction.name).append('|')
        }
        ghostWindows.forEach { gw ->
            sb.append("gw:").append(gw.cutMs - spanStartMs).append(':')
                .append(gw.halfWindowMs).append(':')
                .append(gw.amount).append(':').append(gw.speed).append(':').append(gw.rotateDeg).append('|')
        }
        overlappingEffects.forEach { fx ->
            sb.append("fx:").append(fx.resolvedShaderKey()).append(':')
                .append(fx.isEnabled).append(':')
                .append(fx.applyToAllVideos).append(':')
                .append((fx.startMs - spanStartMs).coerceAtLeast(0L)).append(':')
                .append((fx.endMs - spanStartMs).coerceAtMost(clip.timelineDurationMs())).append(':')
                .append(fx.intensity).append(':').append(fx.speed).append(':').append(fx.rotateDeg).append(':')
                .append(fx.param1).append(':').append(fx.param2).append(':').append(fx.param3).append(':').append(fx.param4).append('|')
        }
        localTransitions.forEach { tr ->
            sb.append("tr:").append(tr.type.name).append(':')
                .append(tr.boundaryMs - spanStartMs).append(':').append(tr.durationMs).append('|')
        }

        val digest = MessageDigest.getInstance("SHA-256").digest(sb.toString().toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(28)
    }

    fun schedulePreRenderForTimeline(
        context: Context,
        snapshot: TimelineSnapshot,
        fallbackSourceUri: Uri?,
        bypassEffects: Boolean,
        proxyHeight: Int = 540,
        proxyFps: Int = 30,
        debounceMs: Long = 300L,
    ) {
        val appContext = context.applicationContext
        scheduledJob?.cancel()
        scheduledJob = scope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            preRenderAffectedClips(
                context = appContext,
                snapshot = snapshot,
                fallbackSourceUri = fallbackSourceUri,
                bypassEffects = bypassEffects,
                proxyHeight = proxyHeight,
                proxyFps = proxyFps,
            )
        }
    }

    suspend fun preRenderAffectedClips(
        context: Context,
        snapshot: TimelineSnapshot,
        fallbackSourceUri: Uri?,
        bypassEffects: Boolean,
        proxyHeight: Int = 540,
        proxyFps: Int = 30,
    ): Int = withContext(Dispatchers.IO) {
        val safeProxyH = ((proxyHeight.coerceIn(240, 720)) / 2) * 2
        val safeProxyFps = proxyFps.coerceIn(15, 30)
        val cacheDir = File(context.cacheDir, "proxy_effect_cache").apply { mkdirs() }
        val activeIds = snapshot.clips.map { it.id }.toSet()

        // Evict deleted clips immediately
        val currentMap = _cachedProxyUris.value.toMutableMap()
        val staleKeys = currentMap.keys.filter { it !in activeIds }
        if (staleKeys.isNotEmpty()) {
            staleKeys.forEach { currentMap.remove(it) }
            _cachedProxyUris.value = currentMap.toMap()
        }

        if (bypassEffects) {
            return@withContext 0
        }

        var renderedCount = 0
        _isCaching.value = true
        try {
            val trackIndices = snapshot.clips.map { it.trackIndex }.distinct()
            val spanStartMap = mutableMapOf<String, Long>()
            trackIndices.forEach { tidx ->
                computeTrackSpans(snapshot.clips, tidx).forEach { sp ->
                    spanStartMap[sp.clip.id] = sp.startMs
                }
            }

            for (clip in snapshot.clips) {
                val clipUri = clip.effectiveUriString()?.let { runCatching { Uri.parse(it) }.getOrNull() }
                    ?: fallbackSourceUri
                    ?: continue
                val spanStartMs = spanStartMap[clip.id] ?: clip.timelineStartMs
                val sig = buildClipEffectSignature(
                    clip = clip,
                    spanStartMs = spanStartMs,
                    allClips = snapshot.clips,
                    snapshot = snapshot,
                    bypassEffects = false,
                    proxyHeight = safeProxyH,
                    proxyFps = safeProxyFps,
                )

                if (sig == null) {
                    synchronized(this@ProxyEffectPreviewCache) {
                        clipSignatureByClipId.remove(clip.id)
                    }
                    if (_cachedProxyUris.value.containsKey(clip.id)) {
                        _cachedProxyUris.value = _cachedProxyUris.value - clip.id
                    }
                    continue
                }

                val outFile = File(cacheDir, "px_${sig}.mp4")
                if (outFile.exists() && outFile.length() > 4096L) {
                    synchronized(this@ProxyEffectPreviewCache) {
                        clipSignatureByClipId[clip.id] = sig
                    }
                    val uriStr = Uri.fromFile(outFile).toString()
                    if (_cachedProxyUris.value[clip.id] != uriStr) {
                        _cachedProxyUris.value = _cachedProxyUris.value + (clip.id to uriStr)
                    }
                    continue
                }

                val prevSig = synchronized(this@ProxyEffectPreviewCache) { clipSignatureByClipId[clip.id] }
                if (prevSig != sig && _cachedProxyUris.value.containsKey(clip.id)) {
                    _cachedProxyUris.value = _cachedProxyUris.value - clip.id
                }

                val success = renderClipToProxyFile(
                    context = context,
                    clip = clip,
                    clipUri = clipUri,
                    spanStartMs = spanStartMs,
                    snapshot = snapshot,
                    outFile = outFile,
                    proxyHeight = safeProxyH,
                    proxyFps = safeProxyFps,
                )
                if (success && outFile.exists() && outFile.length() > 4096L) {
                    synchronized(this@ProxyEffectPreviewCache) {
                        clipSignatureByClipId[clip.id] = sig
                    }
                    _cachedProxyUris.value = _cachedProxyUris.value + (clip.id to Uri.fromFile(outFile).toString())
                    renderedCount++
                }
            }
            pruneOldCacheFiles(cacheDir, maxFiles = 24)
        } finally {
            _isCaching.value = false
        }
        renderedCount
    }

    private suspend fun renderClipToProxyFile(
        context: Context,
        clip: VideoClipSegment,
        clipUri: Uri,
        spanStartMs: Long,
        snapshot: TimelineSnapshot,
        outFile: File,
        proxyHeight: Int,
        proxyFps: Int,
    ): Boolean {
        val tempFile = File(outFile.parentFile, "tmp_${UUID.randomUUID()}.mp4")
        return try {
            if (clip.timeslice.isNodeModeActive() && clip.timeslice.previewEnabled) {
                val res = TimesliceProcessor.renderTimesliceClipMp4Blocking(
                    context = context,
                    sourceUri = clipUri,
                    clipId = clip.id,
                    trimStartMs = clip.effectiveTrimStartMs(),
                    trimEndMs = clip.effectiveTrimEndMs(),
                    targetWidth = clip.width,
                    targetHeight = proxyHeight,
                    targetFps = proxyFps,
                    settings = clip.timeslice,
                    isCancelled = { false },
                    onProgress = {},
                )
                val tsFile = res.getOrNull()?.outputFile
                if (tsFile != null && tsFile.exists() && tsFile.length() > 4096L) {
                    tsFile.copyTo(tempFile, overwrite = true)
                    if (outFile.exists()) outFile.delete()
                    tempFile.renameTo(outFile)
                } else {
                    false
                }
            } else {
                val ok = renderGlProxyViaTransformer(
                    context = context,
                    clip = clip,
                    clipUri = clipUri,
                    spanStartMs = spanStartMs,
                    snapshot = snapshot,
                    tempFile = tempFile,
                    proxyHeight = proxyHeight,
                    proxyFps = proxyFps,
                )
                if (ok && tempFile.exists() && tempFile.length() > 4096L) {
                    if (outFile.exists()) outFile.delete()
                    tempFile.renameTo(outFile)
                } else {
                    false
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Proxy cache render skipped for ${clip.id}: ${t.message}")
            false
        } finally {
            runCatching { if (tempFile.exists()) tempFile.delete() }
        }
    }

    private suspend fun renderGlProxyViaTransformer(
        context: Context,
        clip: VideoClipSegment,
        clipUri: Uri,
        spanStartMs: Long,
        snapshot: TimelineSnapshot,
        tempFile: File,
        proxyHeight: Int,
        proxyFps: Int,
        forceRemoveAudio: Boolean = false,
    ): Boolean = suspendCancellableCoroutine { cont ->
        val mediaBuilder = MediaItem.Builder().setUri(clipUri)
        val trimStart = clip.effectiveTrimStartMs()
        val trimEnd = clip.effectiveTrimEndMs()
        val effSrcDur = clip.effectiveSourceDurationMs()
        if (trimStart > 30L || trimEnd < effSrcDur - 30L) {
            mediaBuilder.setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(trimStart)
                    .setEndPositionMs(trimEnd)
                    .build()
            )
        }

        val srcW = clip.width.coerceAtLeast(240)
        val srcH = clip.height.coerceAtLeast(240)
        val clipRatio = (srcW.toFloat() / srcH.toFloat()).coerceIn(0.35f, 3.0f)
        val proxyAspect = when {
            kotlin.math.abs(clipRatio - 16f / 9f) < 0.12f -> AspectPreset.RATIO_16_9
            kotlin.math.abs(clipRatio - 1f) < 0.12f -> AspectPreset.RATIO_1_1
            kotlin.math.abs(clipRatio - 9f / 16f) < 0.12f -> AspectPreset.RATIO_9_16
            else -> AspectPreset.CUSTOM
        }
        val (evenProxyW, evenProxyH) = VideoEffectsEngine.computeEvenExportDimensions(
            targetShortOrHeight = proxyHeight,
            aspectRatio = clipRatio,
            clipWidth = srcW,
            clipHeight = srcH,
        )
        val proxyConfig = ExportConfig(
            fileName = "proxy",
            resolution = ExportResolution.SD_480P,
            frameRate = proxyFps,
            bitrateMbps = 4,
            aspectPreset = proxyAspect,
            canvasFitMode = CanvasFitMode.FIT,
            customWidth = evenProxyW,
            customHeight = evenProxyH,
        )

        val effects = VideoEffectsEngine.buildExportEffectsForClip(
            context = context,
            clip = clip,
            clipStartInTimelineMs = spanStartMs,
            allClips = snapshot.clips,
            transitions = snapshot.transitions,
            effectLayers = snapshot.effectLayers,
            overlays = emptyList(),
            texts = emptyList(),
            adjust = clip.adjust,
            filterPreset = snapshot.effectiveCcFor(clip) ?: CcPreset(),
            filterIntensity = snapshot.effectiveCcIntensityFor(clip),
            config = proxyConfig,
            bones = snapshot.bones,
            includeClipTransformInGl = false,
            includeOverlaysAndTexts = false,
            overrideTargetHeight = evenProxyH,
            ccTracks = if (snapshot.ccEnabled) snapshot.ccTracks else emptyList(),
            ccEnabled = snapshot.ccEnabled,
        )

        val shouldRemoveAudio = forceRemoveAudio ||
            clip.isMuted ||
            (clip.isReversed && !clip.reverseAudio) ||
            !VideoExportManager.hasAudioTrack(context, clipUri)

        val editedItem = EditedMediaItem.Builder(mediaBuilder.build())
            .setEffects(androidx.media3.transformer.Effects(emptyList(), effects.videoEffects))
            .setRemoveAudio(shouldRemoveAudio)
            .build()

        mainHandler.post {
            if (!cont.isActive) return@post
            var activeTransformer: Transformer? = null
            try {
                val encoderFactory = DefaultEncoderFactory.Builder(context)
                    .setRequestedVideoEncoderSettings(
                        VideoEncoderSettings.Builder()
                            .setBitrate(3_500_000)
                            .build()
                    )
                    .setEnableFallback(true)
                    .build()
                fun startWith(item: EditedMediaItem, allowAudioRetry: Boolean) {
                    val listener = object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException,
                        ) {
                            Log.w(TAG, "Proxy Transformer error (allowAudioRetry=$allowAudioRetry): ${exportException.errorCodeName}", exportException)
                            if (allowAudioRetry && cont.isActive) {
                                runCatching { if (tempFile.exists()) tempFile.delete() }
                                val videoOnlyItem = EditedMediaItem.Builder(mediaBuilder.build())
                                    .setEffects(androidx.media3.transformer.Effects(emptyList(), effects.videoEffects))
                                    .setRemoveAudio(true)
                                    .build()
                                startWith(videoOnlyItem, allowAudioRetry = false)
                            } else if (cont.isActive) {
                                cont.resume(false)
                            }
                        }
                    }
                    val transformer = Transformer.Builder(context)
                        .setLooper(Looper.getMainLooper())
                        .setEncoderFactory(encoderFactory)
                        .setVideoMimeType("video/avc")
                        .addListener(listener)
                        .build()
                    activeTransformer = transformer
                    transformer.start(item, tempFile.absolutePath)
                }
                cont.invokeOnCancellation {
                    mainHandler.post { runCatching { activeTransformer?.cancel() } }
                }
                startWith(editedItem, allowAudioRetry = !shouldRemoveAudio)
            } catch (e: Throwable) {
                Log.w(TAG, "Failed starting proxy Transformer: ${e.message}")
                if (cont.isActive) cont.resume(false)
            }
        }
    }

    private fun pruneOldCacheFiles(cacheDir: File, maxFiles: Int) {
        val files = cacheDir.listFiles()?.filter { it.isFile && it.name.startsWith("px_") } ?: return
        if (files.size <= maxFiles) return
        files.sortedBy { it.lastModified() }
            .take(files.size - maxFiles)
            .forEach { runCatching { it.delete() } }
    }
}
