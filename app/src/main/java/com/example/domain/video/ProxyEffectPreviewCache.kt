package com.example.domain.video

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.math.abs

data class PreRenderProgressState(
    val isRendering: Boolean = false,
    val completedClips: Int = 0,
    val totalClips: Int = 0,
    val currentClipName: String = "",
    val currentClipPercent: Int = 0,
    val overallPercent: Int = 0,
    val cacheSizeBytes: Long = 0L,
    val cachedClipCount: Int = 0,
    val totalEligibleClips: Int = 0,
    val statusLabel: String = "Ready to pre-render",
) {
    fun formattedCacheSize(): String = when {
        cacheSizeBytes >= 1024L * 1024L * 1024L ->
            String.format(Locale.US, "%.2f GB", cacheSizeBytes / (1024.0 * 1024.0 * 1024.0))
        cacheSizeBytes >= 1024L * 1024L ->
            String.format(Locale.US, "%.1f MB", cacheSizeBytes / (1024.0 * 1024.0))
        cacheSizeBytes >= 1024L ->
            "${cacheSizeBytes / 1024L} KB"
        else -> "0 MB"
    }

    fun isFullyCached(): Boolean = !isRendering && totalEligibleClips > 0 && cachedClipCount >= totalEligibleClips
}

/**
 * Proxy Pre-Renderer for heavy effects, Timeslice sections, and optionally raw 4K/high-fps clips.
 * Renders affected clips once to H.264 cache (360p/540p/720p) so playback streams cached frames
 * smoothly without frame drops. Export always bypasses this cache and uses original full-res media.
 */
@UnstableApi
object ProxyEffectPreviewCache {

    private const val TAG = "ProxyEffectPreviewCache"
    private const val CACHE_DIR_NAME = "proxy_effect_cache"
    private const val PROGRESS_POLL_MS = 150L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

    private val _cachedProxyUris = MutableStateFlow<Map<String, String>>(emptyMap())
    val cachedProxyUris: StateFlow<Map<String, String>> = _cachedProxyUris.asStateFlow()

    private val _isCaching = MutableStateFlow(false)
    val isCaching: StateFlow<Boolean> = _isCaching.asStateFlow()

    private val _progressState = MutableStateFlow(PreRenderProgressState())
    val progressState: StateFlow<PreRenderProgressState> = _progressState.asStateFlow()

    private val clipSignatureByClipId = mutableMapOf<String, String>()
    private var scheduledJob: Job? = null
    @Volatile
    private var activeRenderJob: Job? = null

    fun invalidateClip(clipId: String) {
        synchronized(this) {
            clipSignatureByClipId.remove(clipId)
        }
        val cur = _cachedProxyUris.value
        if (cur.containsKey(clipId)) {
            val next = cur - clipId
            _cachedProxyUris.value = next
            _progressState.value = _progressState.value.copy(cachedClipCount = next.size)
        }
    }

    fun invalidateAll() {
        cancelPreRender()
        synchronized(this) {
            clipSignatureByClipId.clear()
        }
        _cachedProxyUris.value = emptyMap()
        _isCaching.value = false
        _progressState.value = _progressState.value.copy(
            isRendering = false,
            completedClips = 0,
            currentClipPercent = 0,
            overallPercent = 0,
            cachedClipCount = 0,
            statusLabel = "Cache invalidated • tap Pre-render",
        )
    }

    fun cancelPreRender() {
        scheduledJob?.cancel()
        scheduledJob = null
        activeRenderJob?.cancel()
        activeRenderJob = null
        _isCaching.value = false
        val cur = _progressState.value
        if (cur.isRendering) {
            _progressState.value = cur.copy(
                isRendering = false,
                currentClipName = "",
                currentClipPercent = 0,
                statusLabel = "Pre-render cancelled",
            )
        }
    }

    suspend fun clearDiskCache(context: Context): Long = withContext(Dispatchers.IO) {
        cancelPreRender()
        val cacheDir = File(context.applicationContext.cacheDir, CACHE_DIR_NAME)
        var freed = 0L
        if (cacheDir.exists()) {
            cacheDir.listFiles()?.forEach { file ->
                if (file.isFile) {
                    val len = file.length()
                    if (runCatching { file.delete() }.getOrDefault(false)) {
                        freed += len
                    }
                }
            }
        }
        synchronized(this@ProxyEffectPreviewCache) {
            clipSignatureByClipId.clear()
        }
        _cachedProxyUris.value = emptyMap()
        _progressState.value = PreRenderProgressState(
            isRendering = false,
            cacheSizeBytes = computeCacheSizeBytes(cacheDir),
            cachedClipCount = 0,
            statusLabel = "Pre-render cache cleared",
        )
        freed
    }

    fun refreshCacheStats(context: Context, totalEligibleClips: Int? = null) {
        val appContext = context.applicationContext
        scope.launch {
            val cacheDir = File(appContext.cacheDir, CACHE_DIR_NAME)
            val bytes = computeCacheSizeBytes(cacheDir)
            val cur = _progressState.value
            val cachedCount = _cachedProxyUris.value.size
            val eligible = totalEligibleClips ?: cur.totalEligibleClips
            _progressState.value = cur.copy(
                cacheSizeBytes = bytes,
                cachedClipCount = cachedCount,
                totalEligibleClips = eligible,
            )
        }
    }

    private fun computeCacheSizeBytes(cacheDir: File): Long {
        if (!cacheDir.exists()) return 0L
        return cacheDir.listFiles()
            ?.filter { it.isFile && (it.name.startsWith("px_") || it.name.startsWith("tmp_")) }
            ?.sumOf { it.length() }
            ?: 0L
    }

    fun buildClipEffectSignature(
        clip: VideoClipSegment,
        spanStartMs: Long,
        allClips: List<VideoClipSegment>,
        snapshot: TimelineSnapshot,
        bypassEffects: Boolean,
        proxyHeight: Int,
        proxyFps: Int,
        includeUnmodifiedClips: Boolean = false,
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

        val hasFfx = clip.ffxPreset?.hasAnyActiveVisualWork() == true

        val hasAnyWork = hasNodeTs || hasCapCutGhost || overlappingEffects.isNotEmpty() ||
            localTransitions.isNotEmpty() || hasPreset || hasClipFx || hasFfx
        if (!hasAnyWork && !includeUnmodifiedClips) {
            return null
        }

        val speedFactor = clip.speed.effectiveSpeedMultiplier().coerceIn(0.1f, 20f)
        val sb = StringBuilder()
        sb.append("v7|").append(src).append('|')
            .append(clip.isReversed).append('|')
            .append(String.format(Locale.US, "%.4f", speedFactor)).append('|')
            .append(clip.ffxPreset?.contentHash().orEmpty()).append('|')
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
            .append(effectiveCc?.keyframesJson?.hashCode() ?: 0).append(':')
            .append(effectiveCc?.durationMs ?: 0L).append(':')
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
            val key = fx.resolvedShaderKey()
            val extHash = if (key.startsWith(DynamicEffectExtension.EXT_PREFIX)) {
                LunaDynamicEffectRegistry.findByShaderKey(key)?.contentHash() ?: "missing"
            } else ""
            sb.append("fx:").append(key).append(':').append(extHash).append(':')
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
        debounceMs: Long = 450L,
        includeUnmodifiedClips: Boolean = false,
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
                includeUnmodifiedClips = includeUnmodifiedClips,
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
        includeUnmodifiedClips: Boolean = false,
        onlyClipId: String? = null,
    ): Int = withContext(Dispatchers.IO) {
        activeRenderJob = coroutineContext[Job]
        val safeProxyH = ((proxyHeight.coerceIn(240, 720)) / 2) * 2
        val safeProxyFps = proxyFps.coerceIn(15, 30)
        val cacheDir = File(context.applicationContext.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
        val activeIds = snapshot.clips.map { it.id }.toSet()

        // Evict deleted clips immediately
        val currentMap = _cachedProxyUris.value.toMutableMap()
        val staleKeys = currentMap.keys.filter { it !in activeIds }
        if (staleKeys.isNotEmpty()) {
            staleKeys.forEach { currentMap.remove(it) }
            _cachedProxyUris.value = currentMap.toMap()
        }

        if (bypassEffects) {
            _progressState.value = _progressState.value.copy(
                isRendering = false,
                cacheSizeBytes = computeCacheSizeBytes(cacheDir),
                cachedClipCount = _cachedProxyUris.value.size,
                statusLabel = "Bypass mode active",
            )
            return@withContext 0
        }

        val trackIndices = snapshot.clips.map { it.trackIndex }.distinct()
        val spanStartMap = mutableMapOf<String, Long>()
        trackIndices.forEach { tidx ->
            computeTrackSpans(snapshot.clips, tidx).forEach { sp ->
                spanStartMap[sp.clip.id] = sp.startMs
            }
        }

        data class RenderWorkItem(
            val clip: VideoClipSegment,
            val clipUri: Uri,
            val spanStartMs: Long,
            val sig: String,
            val outFile: File,
        )

        val candidateClips = snapshot.clips.filter { onlyClipId == null || it.id == onlyClipId }
        val workQueue = mutableListOf<RenderWorkItem>()
        var eligibleCount = 0
        var alreadyCachedCount = 0

        for (clip in candidateClips) {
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
                includeUnmodifiedClips = includeUnmodifiedClips,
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

            eligibleCount++
            val outFile = File(cacheDir, "px_${sig}.mp4")
            if (outFile.exists() && outFile.length() > 4096L) {
                synchronized(this@ProxyEffectPreviewCache) {
                    clipSignatureByClipId[clip.id] = sig
                }
                val uriStr = Uri.fromFile(outFile).toString()
                if (_cachedProxyUris.value[clip.id] != uriStr) {
                    _cachedProxyUris.value = _cachedProxyUris.value + (clip.id to uriStr)
                }
                alreadyCachedCount++
                continue
            }

            val prevSig = synchronized(this@ProxyEffectPreviewCache) { clipSignatureByClipId[clip.id] }
            if (prevSig != sig && _cachedProxyUris.value.containsKey(clip.id)) {
                _cachedProxyUris.value = _cachedProxyUris.value - clip.id
            }
            workQueue += RenderWorkItem(clip, clipUri, spanStartMs, sig, outFile)
        }

        if (workQueue.isEmpty()) {
            _isCaching.value = false
            _progressState.value = PreRenderProgressState(
                isRendering = false,
                completedClips = eligibleCount,
                totalClips = eligibleCount,
                currentClipPercent = 100,
                overallPercent = if (eligibleCount > 0) 100 else 0,
                cacheSizeBytes = computeCacheSizeBytes(cacheDir),
                cachedClipCount = _cachedProxyUris.value.size,
                totalEligibleClips = eligibleCount,
                statusLabel = if (eligibleCount == 0) {
                    "No effects yet — enable \"Include raw clips\" to cache 4K media"
                } else {
                    "All $eligibleCount clip(s) cached (${safeProxyH}p/${safeProxyFps}fps)"
                },
            )
            return@withContext 0
        }

        var renderedCount = 0
        val totalToRender = workQueue.size
        _isCaching.value = true
        _progressState.value = PreRenderProgressState(
            isRendering = true,
            completedClips = 0,
            totalClips = totalToRender,
            currentClipName = workQueue.first().clip.displayName,
            currentClipPercent = 0,
            overallPercent = 0,
            cacheSizeBytes = computeCacheSizeBytes(cacheDir),
            cachedClipCount = _cachedProxyUris.value.size,
            totalEligibleClips = eligibleCount,
            statusLabel = "Pre-rendering 1/$totalToRender (${safeProxyH}p)...",
        )

        try {
            workQueue.forEachIndexed { index, item ->
                coroutineContext.ensureActive()
                val clipLabel = item.clip.displayName.ifBlank { "Clip ${index + 1}" }
                _progressState.value = _progressState.value.copy(
                    isRendering = true,
                    completedClips = index,
                    totalClips = totalToRender,
                    currentClipName = clipLabel,
                    currentClipPercent = 0,
                    overallPercent = ((index * 100) / totalToRender.coerceAtLeast(1)).coerceIn(0, 99),
                    statusLabel = "Pre-rendering ${index + 1}/$totalToRender: $clipLabel",
                )

                val success = renderClipToProxyFile(
                    context = context,
                    clip = item.clip,
                    clipUri = item.clipUri,
                    spanStartMs = item.spanStartMs,
                    snapshot = snapshot,
                    outFile = item.outFile,
                    proxyHeight = safeProxyH,
                    proxyFps = safeProxyFps,
                    onClipProgress = { pct ->
                        val clamped = pct.coerceIn(0, 100)
                        val overall = (((index * 100) + clamped) / totalToRender.coerceAtLeast(1)).coerceIn(0, 99)
                        _progressState.value = _progressState.value.copy(
                            currentClipPercent = clamped,
                            overallPercent = overall,
                            statusLabel = "Pre-rendering ${index + 1}/$totalToRender ($clamped%)",
                        )
                    },
                )
                if (success && item.outFile.exists() && item.outFile.length() > 4096L) {
                    synchronized(this@ProxyEffectPreviewCache) {
                        clipSignatureByClipId[item.clip.id] = item.sig
                    }
                    _cachedProxyUris.value = _cachedProxyUris.value + (item.clip.id to Uri.fromFile(item.outFile).toString())
                    renderedCount++
                }
            }
            pruneOldCacheFiles(cacheDir, maxFiles = 32)
            _progressState.value = PreRenderProgressState(
                isRendering = false,
                completedClips = totalToRender,
                totalClips = totalToRender,
                currentClipName = "",
                currentClipPercent = 100,
                overallPercent = 100,
                cacheSizeBytes = computeCacheSizeBytes(cacheDir),
                cachedClipCount = _cachedProxyUris.value.size,
                totalEligibleClips = eligibleCount,
                statusLabel = "Cached ${alreadyCachedCount + renderedCount}/$eligibleCount clip(s) (${safeProxyH}p/${safeProxyFps}fps)",
            )
        } catch (ce: CancellationException) {
            _progressState.value = _progressState.value.copy(
                isRendering = false,
                cacheSizeBytes = computeCacheSizeBytes(cacheDir),
                cachedClipCount = _cachedProxyUris.value.size,
                statusLabel = "Pre-render cancelled",
            )
            throw ce
        } finally {
            if (activeRenderJob === coroutineContext[Job]) {
                activeRenderJob = null
            }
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
        onClipProgress: (Int) -> Unit,
    ): Boolean {
        val tempFile = File(outFile.parentFile, "tmp_${UUID.randomUUID()}.mp4")
        val cancelledFlag = AtomicBoolean(false)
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
                    isCancelled = { cancelledFlag.get() },
                    onProgress = { pct -> onClipProgress(pct) },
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
                    onClipProgress = onClipProgress,
                )
                if (ok && tempFile.exists() && tempFile.length() > 4096L) {
                    if (outFile.exists()) outFile.delete()
                    tempFile.renameTo(outFile)
                } else {
                    false
                }
            }
        } catch (ce: CancellationException) {
            cancelledFlag.set(true)
            throw ce
        } catch (t: Throwable) {
            runCatching { Log.w(TAG, "Proxy cache render skipped for ${clip.id}: ${t.message}") }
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
        onClipProgress: (Int) -> Unit = {},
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
            abs(clipRatio - 16f / 9f) < 0.12f -> AspectPreset.RATIO_16_9
            abs(clipRatio - 1f) < 0.12f -> AspectPreset.RATIO_1_1
            abs(clipRatio - 9f / 16f) < 0.12f -> AspectPreset.RATIO_9_16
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
            previewSpeedFactor = clip.speed.effectiveSpeedMultiplier().coerceIn(0.1f, 20f),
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
            val progressHolder = ProgressHolder()
            val finished = AtomicBoolean(false)
            lateinit var pollRunnable: Runnable
            pollRunnable = Runnable {
                if (finished.get() || !cont.isActive) return@Runnable
                val t = activeTransformer
                if (t != null) {
                    val state = runCatching { t.getProgress(progressHolder) }.getOrDefault(Transformer.PROGRESS_STATE_NOT_STARTED)
                    if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onClipProgress(progressHolder.progress.coerceIn(0, 99))
                    }
                    mainHandler.postDelayed(pollRunnable, PROGRESS_POLL_MS)
                }
            }

            fun stopPolling() {
                finished.set(true)
                mainHandler.removeCallbacks(pollRunnable)
            }

            try {
                val targetBitrate = when {
                    proxyHeight <= 360 -> 2_200_000
                    proxyHeight <= 540 -> 3_500_000
                    else -> 5_000_000
                }
                val encoderFactory = DefaultEncoderFactory.Builder(context)
                    .setRequestedVideoEncoderSettings(
                        VideoEncoderSettings.Builder()
                            .setBitrate(targetBitrate)
                            .build()
                    )
                    .setEnableFallback(true)
                    .build()
                fun startWith(item: EditedMediaItem, allowAudioRetry: Boolean) {
                    val listener = object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            stopPolling()
                            onClipProgress(100)
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException,
                        ) {
                            runCatching {
                                Log.w(TAG, "Proxy Transformer error (allowAudioRetry=$allowAudioRetry): ${exportException.errorCodeName}", exportException)
                            }
                            if (allowAudioRetry && cont.isActive) {
                                runCatching { if (tempFile.exists()) tempFile.delete() }
                                val videoOnlyItem = EditedMediaItem.Builder(mediaBuilder.build())
                                    .setEffects(androidx.media3.transformer.Effects(emptyList(), effects.videoEffects))
                                    .setRemoveAudio(true)
                                    .build()
                                startWith(videoOnlyItem, allowAudioRetry = false)
                            } else {
                                stopPolling()
                                if (cont.isActive) cont.resume(false)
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
                    mainHandler.removeCallbacks(pollRunnable)
                    mainHandler.postDelayed(pollRunnable, PROGRESS_POLL_MS)
                }
                cont.invokeOnCancellation {
                    mainHandler.post {
                        stopPolling()
                        runCatching { activeTransformer?.cancel() }
                    }
                }
                startWith(editedItem, allowAudioRetry = !shouldRemoveAudio)
            } catch (e: Throwable) {
                stopPolling()
                runCatching { Log.w(TAG, "Failed starting proxy Transformer: ${e.message}") }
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
