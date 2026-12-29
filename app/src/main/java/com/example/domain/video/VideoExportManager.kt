package com.example.domain.video

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.example.data.model.AdjustSettings
import com.example.data.model.CcPreset
import com.example.data.model.ExportRecord
import com.example.data.model.OverlayTrackItem
import com.example.data.model.SpeedMode
import com.example.data.model.TextTrackItem
import com.example.data.model.TransitionSpec
import com.example.data.model.VideoClipSegment
import com.example.data.model.VideoEffectLayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@UnstableApi
class VideoExportManager(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeTransformer: Transformer? = null
    private var progressRunnable: Runnable? = null
    @Volatile
    private var exportCancelled = false

    fun startCapCutExport(
        sourceVideoUri: Uri,
        snapshot: com.example.data.model.TimelineSnapshot,
        aspectPreset: com.example.data.model.AspectPreset = com.example.data.model.AspectPreset.RATIO_9_16,
        canvasFitMode: com.example.data.model.CanvasFitMode = com.example.data.model.CanvasFitMode.FIT,
        config: ExportConfig,
        onProgress: (Int) -> Unit,
        onSuccess: (ExportRecord, savedLocationLabel: String) -> Unit,
        onError: (String) -> Unit,
        onWarning: (String) -> Unit = {},
    ) {
        cancelExport()
        exportCancelled = false
        ExportEffectWarningTracker.reset()

        val enforcedConfig = if (config.isPreviewTest) {
            config.copy(codec = ExportCodec.H264)
        } else {
            config.copy(
                resolution = ExportResolution.FHD_1080P,
                frameRate = 60,
                codec = ExportCodec.H264,
            )
        }

        val visibleClips = snapshot.clips.filter { !snapshot.isVideoTrackHidden(it.trackIndex) }
        val activeVisibleClips = visibleClips.ifEmpty { snapshot.clips }
        val timesliceTargets = activeVisibleClips.filter { it.timeslice.isNodeModeActive() }
        val distinctTracks = activeVisibleClips
            .filter { !it.effectiveUriString().isNullOrBlank() || it.id.isNotBlank() }
            .map { it.trackIndex }
            .distinct()
            .sorted()
        val needsMultiTrackComposite = distinctTracks.size > 1
        val needsPerClipCcPrebake = needsMultiTrackComposite && snapshot.ccEnabled &&
            activeVisibleClips.any { snapshot.effectiveCcFor(it)?.hasAnyVisualEffect() == true }

        if (timesliceTargets.isEmpty() && !needsMultiTrackComposite) {
            launchTransformerComposition(
                sourceVideoUri = sourceVideoUri,
                snapshot = snapshot,
                compositedVideoClip = null,
                audioSourceClips = activeVisibleClips,
                config = enforcedConfig,
                progressMin = 0,
                onProgress = onProgress,
                onSuccess = onSuccess,
                onError = onError,
                onWarning = onWarning,
            )
            return
        }

        Thread {
            try {
                var currentProgressMax = 0
                val totalTs = timesliceTargets.size
                var tsDone = 0
                val updatedClips = snapshot.clips.map { clip ->
                    if (exportCancelled) throw IllegalStateException("Export cancelled")
                    var nextClip = clip
                    if (!snapshot.isVideoTrackHidden(clip.trackIndex) && clip.timeslice.isNodeModeActive()) {
                        val baseUri = clip.effectiveUriString()?.let { runCatching { Uri.parse(it) }.getOrNull() }
                            ?: sourceVideoUri
                        val effStart = clip.effectiveTrimStartMs()
                        val effEnd = clip.effectiveTrimEndMs()
                        val tsRes = TimesliceProcessor.renderTimesliceClipMp4Blocking(
                            context = context,
                            sourceUri = baseUri,
                            clipId = clip.id,
                            trimStartMs = effStart,
                            trimEndMs = effEnd,
                            targetWidth = clip.width,
                            targetHeight = enforcedConfig.resolution.targetHeight ?: clip.height.takeIf { it > 0 } ?: 1080,
                            targetFps = enforcedConfig.frameRate,
                            settings = clip.timeslice,
                            isCancelled = { exportCancelled },
                            onProgress = { clipPct ->
                                val tsWeight = if (needsMultiTrackComposite) 0.25f else 0.35f
                                val overall = ((tsDone * 100f + clipPct) / totalTs.coerceAtLeast(1).toFloat())
                                val mapped = (overall * tsWeight).toInt().coerceIn(0, (tsWeight * 100).toInt())
                                mainHandler.post { if (!exportCancelled) onProgress(mapped) }
                            },
                        ).getOrThrow()
                        tsDone++
                        nextClip = nextClip.copy(
                            sourceUriString = tsRes.outputUri.toString(),
                            reversedUriString = null,
                            isReversed = false,
                            trimStartMs = 0L,
                            trimEndMs = tsRes.durationMs,
                            sourceDurationMs = tsRes.durationMs,
                            timeslice = clip.timeslice.copy(enabled = false),
                        )
                    }
                    // If multi-track composition has per-clip CCs, bake each clip's effective CC before compositing tracks
                    val perClipCc = snapshot.effectiveCcFor(nextClip)
                    if (needsPerClipCcPrebake && !snapshot.isVideoTrackHidden(nextClip.trackIndex) && perClipCc != null) {
                        val bakedUri = prebakeSingleClipCcBlocking(
                            sourceVideoUri = sourceVideoUri,
                            clip = nextClip,
                            snapshot = snapshot,
                            cc = perClipCc,
                            ccIntensity = snapshot.effectiveCcIntensityFor(nextClip),
                            config = enforcedConfig,
                        )
                        if (bakedUri != null) {
                            nextClip = nextClip.copy(
                                sourceUriString = bakedUri.toString(),
                                reversedUriString = null,
                                isReversed = false,
                                trimStartMs = 0L,
                                trimEndMs = nextClip.baseDurationMs(),
                                sourceDurationMs = nextClip.baseDurationMs(),
                                ccPreset = null,
                            )
                        }
                    }
                    nextClip
                }
                if (exportCancelled) return@Thread

                val updatedSnapshot = if (needsPerClipCcPrebake) {
                    snapshot.copy(clips = updatedClips, activePreset = CcPreset(), ccEnabled = false)
                } else {
                    snapshot.copy(clips = updatedClips)
                }
                val updatedVisible = updatedClips.filter { !updatedSnapshot.isVideoTrackHidden(it.trackIndex) }
                val updatedDistinctTracks = updatedVisible.map { it.trackIndex }.distinct().sorted()

                var compositedClip: VideoClipSegment? = null
                if (updatedDistinctTracks.size > 1) {
                    val basePct = if (totalTs > 0) 25 else 0
                    val mtHeight = enforcedConfig.resolution.targetHeight ?: updatedVisible.firstOrNull()?.height?.takeIf { it > 0 } ?: 1080
                    val compRes = MultiTrackExportRenderer.compositeVideoTracksBlocking(
                        context = context,
                        sourceVideoUri = sourceVideoUri,
                        snapshot = updatedSnapshot,
                        aspectPreset = aspectPreset,
                        canvasFitMode = canvasFitMode,
                        targetHeight = mtHeight,
                        targetFps = enforcedConfig.frameRate,
                        maxDurationMs = enforcedConfig.maxDurationMs,
                        isCancelled = { exportCancelled },
                        onProgress = { mtPct ->
                            val mapped = basePct + ((mtPct / 100f) * (65 - basePct)).toInt()
                            mainHandler.post { if (!exportCancelled) onProgress(mapped.coerceIn(basePct, 65)) }
                        },
                    ).getOrThrow()
                    currentProgressMax = 65
                    compositedClip = VideoClipSegment(
                        id = "mt_composite",
                        sourceUriString = compRes.outputUri.toString(),
                        displayName = "Multi-Track Composite",
                        trackIndex = 0,
                        width = compRes.width,
                        height = compRes.height,
                        timelineStartMs = 0L,
                        trimStartMs = 0L,
                        trimEndMs = compRes.durationMs,
                        sourceDurationMs = compRes.durationMs,
                        isMuted = true, // Video track audio is mixed separately per original track
                    )
                } else {
                    currentProgressMax = if (totalTs > 0) 35 else 0
                }

                if (exportCancelled) return@Thread
                mainHandler.post {
                    if (exportCancelled) return@post
                    launchTransformerComposition(
                        sourceVideoUri = sourceVideoUri,
                        snapshot = updatedSnapshot,
                        compositedVideoClip = compositedClip,
                        audioSourceClips = updatedVisible,
                        config = enforcedConfig,
                        progressMin = currentProgressMax,
                        onProgress = onProgress,
                        onSuccess = onSuccess,
                        onError = onError,
                        onWarning = onWarning,
                    )
                }
            } catch (e: Exception) {
                if (!exportCancelled) {
                    mainHandler.post {
                        onError(e.localizedMessage ?: "Multi-track export rendering failed.")
                    }
                }
            }
        }.start()
    }

    private fun launchTransformerComposition(
        sourceVideoUri: Uri,
        snapshot: com.example.data.model.TimelineSnapshot,
        compositedVideoClip: VideoClipSegment?,
        audioSourceClips: List<VideoClipSegment>,
        config: ExportConfig,
        progressMin: Int,
        onProgress: (Int) -> Unit,
        onSuccess: (ExportRecord, savedLocationLabel: String) -> Unit,
        onError: (String) -> Unit,
        onWarning: (String) -> Unit = {},
        retriedVideoOnly: Boolean = false,
    ) {
        val safeBase = config.fileName
            .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            .trim('_')
            .ifBlank { "LUNA_Render" }
        val timestampTag = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val finalFileName = "${safeBase}_$timestampTag.mp4"

        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val tempFile = File(exportDir, finalFileName)
        if (tempFile.exists()) tempFile.delete()

        val activePreset = snapshot.activePreset
        val filterIntensity = snapshot.filterIntensity
        val visibleTexts = if (snapshot.isTextTrackHidden()) emptyList() else snapshot.textTracks
        val effectLayers = snapshot.effectLayers
        val overlays = snapshot.overlays
        val transitions = snapshot.transitions

        val videoClipsForSeq: List<VideoClipSegment> = if (compositedVideoClip != null) {
            listOf(compositedVideoClip)
        } else {
            val singleTrackIdx = audioSourceClips.firstOrNull()?.trackIndex ?: 0
            audioSourceClips.filter { it.trackIndex == singleTrackIdx }.sortedBy { it.timelineStartMs }
        }
        val rawSpans = VideoEffectsEngine.computeClipSpans(videoClipsForSeq)
        val clampedSpans = clampSpansToMaxDuration(rawSpans, config.maxDurationMs)
        val totalVideoDurationMs = clampedSpans.maxOfOrNull { it.endMs }?.coerceAtLeast(300L) ?: 1_000L

        // Keep video sequence purely C.TRACK_TYPE_VIDEO so video-only/reversed/muted clips never cause
        // audio track mismatches inside the video sequence; mix validated audio tracks cleanly below.
        val seqBuilder = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_VIDEO))
        var cursorMs = 0L
        clampedSpans.forEach { clamped ->
            val clip = clamped.span.clip
            if (clamped.startMs > cursorMs + 40L) {
                seqBuilder.addGap((clamped.startMs - cursorMs) * 1_000L)
                cursorMs = clamped.startMs
            }
            val clipUri = clip.effectiveUriString()?.let { runCatching { Uri.parse(it) }.getOrNull() }
                ?: sourceVideoUri
            val mediaBuilder = MediaItem.Builder().setUri(clipUri)

            val trimStart = clamped.trimStartMs
            val trimEnd = clamped.trimEndMs
            val effSrcDur = clamped.fullSourceDurationMs
            if (trimStart > 30L || trimEnd < effSrcDur - 30L || clamped.wasClamped) {
                mediaBuilder.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(trimStart)
                        .setEndPositionMs(trimEnd)
                        .build()
                )
            }

            val clipEffectiveCc = snapshot.effectiveCcFor(clip) ?: CcPreset()
            val clipEffectiveCcInt = snapshot.effectiveCcIntensityFor(clip)
            val effects = VideoEffectsEngine.buildExportEffectsForClip(
                context = context,
                clip = clip,
                clipStartInTimelineMs = clamped.startMs,
                allClips = if (compositedVideoClip != null) snapshot.clips else videoClipsForSeq,
                transitions = transitions,
                effectLayers = effectLayers,
                overlays = overlays,
                texts = visibleTexts,
                adjust = clip.adjust,
                filterPreset = clipEffectiveCc,
                filterIntensity = clipEffectiveCcInt,
                config = config,
                bones = snapshot.bones,
                ccTracks = if (snapshot.ccEnabled) snapshot.ccTracks else emptyList(),
                ccEnabled = snapshot.ccEnabled,
            )

            val itemBuilder = EditedMediaItem.Builder(mediaBuilder.build())
                .setRemoveAudio(true)
                .setEffects(androidx.media3.transformer.Effects(emptyList(), effects.videoEffects))

            if (clip.isFrozen) {
                itemBuilder.setDurationUs(clamped.freezeDurationMs * 1_000L)
            }

            val baseDurUs = clip.baseDurationMs() * 1_000L
            val normalSpd = clip.speed.normalSpeed
            if (clip.speed.mode == SpeedMode.NORMAL && abs(normalSpd - 1.0f) > 0.02f) {
                val clamped = normalSpd.coerceIn(0.1f, 20f)
                itemBuilder.setSpeed(object : SpeedProvider {
                    override fun getSpeed(presentationTimeUs: Long): Float = clamped
                    override fun getNextSpeedChangeTimeUs(inputTimeUs: Long): Long = C.TIME_UNSET
                })
            } else if (clip.speed.mode != SpeedMode.NORMAL) {
                val segmentCount = 24
                val segUs = (baseDurUs / segmentCount).coerceAtLeast(16_667L)
                itemBuilder.setSpeed(object : SpeedProvider {
                    override fun getSpeed(presentationTimeUs: Long): Float {
                        val prog = (presentationTimeUs.toFloat() / baseDurUs.toFloat()).coerceIn(0f, 1f)
                        return clip.speed.speedAtProgress(prog).coerceIn(0.1f, 16f)
                    }

                    override fun getNextSpeedChangeTimeUs(inputTimeUs: Long): Long {
                        val nextIdx = (inputTimeUs / segUs) + 1L
                        val nextBoundary = nextIdx * segUs
                        return if (nextBoundary < baseDurUs) nextBoundary else C.TIME_UNSET
                    }
                })
            }
            seqBuilder.addItem(itemBuilder.build())
            cursorMs = maxOf(cursorMs, clamped.endMs)
        }

        val sequences = mutableListOf(seqBuilder.build())

        // Mix validated unmuted clip audio (strictly skipping reversed-without-reversed-audio / missing audio tracks)
        // + A1/A2 AudioTrackItems, trimmed safely to totalVideoDurationMs so Audio == Video length.
        if (!config.removeAudio) {
            val clipAudioTracks = audioSourceClips
                .filter { clip ->
                    !snapshot.isVideoTrackHidden(clip.trackIndex) &&
                        !snapshot.isVideoTrackMuted(clip.trackIndex) &&
                        !clip.isMuted &&
                        !clip.isFrozen &&
                        (!clip.isReversed || clip.reverseAudio) &&
                        (clip.volumePercent > 0 || clip.volumeKeyframes.isNotEmpty())
                }
                .groupBy { it.trackIndex }

            clipAudioTracks.values.forEach { clipsOnTrack ->
                val audioSeqBuilder = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
                var audioCursor = 0L
                var hasAdded = false
                clipsOnTrack.sortedBy { it.timelineStartMs }.forEach { clip ->
                    val u = clip.effectiveUriString()?.let { runCatching { Uri.parse(it) }.getOrNull() }
                        ?: sourceVideoUri
                    if (!hasAudioTrack(context, u)) return@forEach

                    val rawStart = clip.timelineStartMs.coerceAtLeast(audioCursor)
                    val rawEnd = rawStart + clip.timelineDurationMs()
                    val clampedWin = clampAudioWindowToVideoDuration(rawStart, rawEnd, totalVideoDurationMs)
                        ?: return@forEach
                    val start = clampedWin.first
                    val clampedTimelineDur = (clampedWin.second - start).coerceAtLeast(100L)

                    if (start > audioCursor + 30L) {
                        audioSeqBuilder.addGap((start - audioCursor) * 1_000L)
                    }
                    val tStart = clip.effectiveTrimStartMs()
                    val fullSrcEnd = clip.effectiveTrimEndMs()
                    val spd = clip.speed.effectiveSpeedMultiplier().coerceAtLeast(0.1f)
                    val maxSrcSpan = if (clip.speed.mode == SpeedMode.NORMAL) {
                        (clampedTimelineDur * spd).toLong().coerceAtLeast(100L)
                    } else {
                        (fullSrcEnd - tStart).coerceAtLeast(100L)
                    }
                    val tEnd = (tStart + maxSrcSpan).coerceAtMost(fullSrcEnd)
                    val mb = MediaItem.Builder().setUri(u)
                    if (tStart > 30L || tEnd < clip.effectiveSourceDurationMs() - 30L) {
                        mb.setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(tStart)
                                .setEndPositionMs(tEnd)
                                .build()
                        )
                    }
                    val procs = mutableListOf<androidx.media3.common.audio.AudioProcessor>()
                    if (clip.speed.changeAudioPitch && abs(spd - 1f) > 0.03f && clip.speed.mode == SpeedMode.NORMAL) {
                        procs.add(
                            androidx.media3.common.audio.SonicAudioProcessor().apply {
                                setPitch(spd.coerceIn(0.45f, 2.2f))
                            }
                        )
                    }
                    if (clip.volumeKeyframes.isNotEmpty() || clip.volumePercent != 100) {
                        procs.add(KeyframeVolumeAudioProcessor(clip.volumeKeyframes, clip.volumePercent))
                    }
                    val auItemBuilder = EditedMediaItem.Builder(mb.build())
                        .setRemoveVideo(true)
                        .setEffects(androidx.media3.transformer.Effects(procs, emptyList()))
                    if (clip.speed.mode == SpeedMode.NORMAL && abs(spd - 1.0f) > 0.02f) {
                        val clampedSpd = spd.coerceIn(0.1f, 8f)
                        auItemBuilder.setSpeed(object : SpeedProvider {
                            override fun getSpeed(presentationTimeUs: Long): Float = clampedSpd
                            override fun getNextSpeedChangeTimeUs(inputTimeUs: Long): Long = C.TIME_UNSET
                        })
                    }
                    audioSeqBuilder.addItem(auItemBuilder.build())
                    audioCursor = clampedWin.second
                    hasAdded = true
                }
                if (hasAdded) sequences.add(audioSeqBuilder.build())
            }

            // A1 (Music) & A2 (Sound / Voiceover)
            snapshot.audioTracks
                .filter { au ->
                    !au.uriString.isNullOrBlank() &&
                        !snapshot.isAudioTrackHidden(au.trackIndex) &&
                        !snapshot.isAudioTrackMuted(au.trackIndex) &&
                        (au.volumePercent > 0 || au.volumeKeyframes.isNotEmpty()) &&
                        au.endMs > au.startMs + 100L
                }
                .forEach { au ->
                    val uri = runCatching { Uri.parse(au.uriString) }.getOrNull() ?: return@forEach
                    if (!hasAudioTrack(context, uri)) return@forEach
                    val clampedWin = clampAudioWindowToVideoDuration(au.startMs, au.endMs, totalVideoDurationMs)
                        ?: return@forEach
                    val auSeqBuilder = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
                    if (clampedWin.first > 30L) {
                        auSeqBuilder.addGap(clampedWin.first * 1_000L)
                    }
                    val clipStart = au.sourceStartMs.coerceAtLeast(0L)
                    val clipEnd = clipStart + (clampedWin.second - clampedWin.first).coerceAtLeast(100L)
                    val mb = MediaItem.Builder().setUri(uri)
                        .setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(clipStart)
                                .setEndPositionMs(clipEnd)
                                .build()
                        )
                    val procs = mutableListOf<androidx.media3.common.audio.AudioProcessor>()
                    if (au.volumeKeyframes.isNotEmpty() || au.volumePercent != 100) {
                        procs.add(KeyframeVolumeAudioProcessor(au.volumeKeyframes, au.volumePercent))
                    }
                    val editedAu = EditedMediaItem.Builder(mb.build())
                        .setRemoveVideo(true)
                        .setEffects(androidx.media3.transformer.Effects(procs, emptyList()))
                        .build()
                    auSeqBuilder.addItem(editedAu)
                    sequences.add(auSeqBuilder.build())
                }
        }

        val composition = Composition.Builder(sequences).build()

        val videoEncoderSettings = VideoEncoderSettings.Builder()
            .setBitrate(config.bitrateMbps.coerceIn(4, 120) * 1_000_000)
            .build()

        val encoderFactory = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(videoEncoderSettings)
            .setEnableFallback(true)
            .build()

        val transformer = Transformer.Builder(context)
            .setVideoMimeType(config.codec.mimeType)
            .setEncoderFactory(encoderFactory)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    stopProgressPolling()
                    activeTransformer = null
                    persistToLocalDrive(
                        tempFile = tempFile,
                        finalFileName = finalFileName,
                        preset = activePreset,
                        config = config,
                        exportResult = exportResult,
                        expectedDurationMs = totalVideoDurationMs,
                        onSuccess = onSuccess,
                        onError = onError,
                        onWarning = onWarning,
                    )
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    Log.e(
                        TAG,
                        "Transformer export error (retriedVideoOnly=$retriedVideoOnly, removeAudio=${config.removeAudio}, code=${exportException.errorCodeName})",
                        exportException,
                    )
                    stopProgressPolling()
                    activeTransformer = null
                    tempFile.delete()
                    if (!retriedVideoOnly && !exportCancelled) {
                        Log.w(TAG, "Retrying export with safe video-only H.264 MP4 fallback after encoder/muxer failure")
                        launchTransformerComposition(
                            sourceVideoUri = sourceVideoUri,
                            snapshot = snapshot,
                            compositedVideoClip = compositedVideoClip,
                            audioSourceClips = audioSourceClips,
                            config = config.copy(removeAudio = true, codec = ExportCodec.H264),
                            progressMin = progressMin,
                            onProgress = onProgress,
                            onSuccess = onSuccess,
                            onError = onError,
                            onWarning = onWarning,
                            retriedVideoOnly = true,
                        )
                        return
                    }
                    onError(exportException.localizedMessage ?: "Hardware encoder export failed.")
                }
            })
            .build()

        activeTransformer = transformer
        transformer.start(composition, tempFile.absolutePath)

        val progressHolder = ProgressHolder()
        val poller = object : Runnable {
            override fun run() {
                val current = activeTransformer ?: return
                val state = current.getProgress(progressHolder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    val mapped = progressMin + ((progressHolder.progress / 99f) * (99 - progressMin)).toInt()
                    onProgress(mapped.coerceIn(progressMin, 99))
                }
                if (state != Transformer.PROGRESS_STATE_NOT_STARTED) {
                    mainHandler.postDelayed(this, 140L)
                }
            }
        }
        progressRunnable = poller
        mainHandler.postDelayed(poller, 140L)
    }

    fun cancelExport() {
        exportCancelled = true
        stopProgressPolling()
        activeTransformer?.cancel()
        activeTransformer = null
    }

    private fun stopProgressPolling() {
        progressRunnable?.let { mainHandler.removeCallbacks(it) }
        progressRunnable = null
    }

    private fun prebakeSingleClipCcBlocking(
        sourceVideoUri: Uri,
        clip: VideoClipSegment,
        snapshot: com.example.data.model.TimelineSnapshot,
        cc: CcPreset,
        ccIntensity: Float,
        config: ExportConfig,
    ): Uri? {
        val clipUri = clip.effectiveUriString()?.let { runCatching { Uri.parse(it) }.getOrNull() } ?: sourceVideoUri
        val dir = File(context.cacheDir, "cc_prebake").apply { mkdirs() }
        val outFile = File(dir, "cc_${clip.id}_${System.currentTimeMillis()}.mp4")
        val latch = java.util.concurrent.CountDownLatch(1)
        var succeeded = false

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
        val effects = VideoEffectsEngine.buildExportEffectsForClip(
            context = context,
            clip = clip,
            clipStartInTimelineMs = clip.timelineStartMs,
            allClips = snapshot.clips,
            transitions = emptyList(),
            effectLayers = emptyList(),
            overlays = emptyList(),
            texts = emptyList(),
            adjust = AdjustSettings(),
            filterPreset = cc,
            filterIntensity = ccIntensity,
            config = config,
            bones = emptyList(),
            includeClipTransformInGl = false,
            includeOverlaysAndTexts = false,
            ccTracks = if (snapshot.ccEnabled) snapshot.ccTracks else emptyList(),
            ccEnabled = snapshot.ccEnabled,
            previewSpeedFactor = clip.speed.effectiveSpeedMultiplier(),
        )
        val editedItem = EditedMediaItem.Builder(mediaBuilder.build())
            .setRemoveAudio(true)
            .setEffects(androidx.media3.transformer.Effects(emptyList(), effects.videoEffects))
            .build()

        mainHandler.post {
            try {
                val encoderFactory = DefaultEncoderFactory.Builder(context)
                    .setRequestedVideoEncoderSettings(
                        VideoEncoderSettings.Builder()
                            .setBitrate(config.bitrateMbps.coerceIn(4, 120) * 1_000_000)
                            .build()
                    )
                    .setEnableFallback(true)
                    .build()
                val t = Transformer.Builder(context)
                    .setVideoMimeType(config.codec.mimeType)
                    .setEncoderFactory(encoderFactory)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            succeeded = true
                            latch.countDown()
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException,
                        ) {
                            Log.w(TAG, "CC prebake skipped for ${clip.id}", exportException)
                            latch.countDown()
                        }
                    })
                    .build()
                t.start(editedItem, outFile.absolutePath)
            } catch (_: Throwable) {
                latch.countDown()
            }
        }
        runCatching { latch.await(90L, java.util.concurrent.TimeUnit.SECONDS) }
        return if (succeeded && outFile.exists() && outFile.length() > 4096L) Uri.fromFile(outFile) else null
    }

    private fun persistToLocalDrive(
        tempFile: File,
        finalFileName: String,
        preset: CcPreset,
        config: ExportConfig,
        exportResult: ExportResult,
        expectedDurationMs: Long,
        onSuccess: (ExportRecord, String) -> Unit,
        onError: (String) -> Unit,
        onWarning: (String) -> Unit = {},
    ) {
        Thread {
            try {
                val sizeBytes = tempFile.length()
                val probedMs = probeEncodedMp4DurationMs(tempFile)
                val rawDurationMs = if (probedMs > 0L) probedMs else exportResult.approximateDurationMs.coerceAtLeast(0L)
                val durationCheck = validateExportDuration(
                    expectedDurationMs = expectedDurationMs,
                    actualDurationMs = rawDurationMs,
                    isPreviewTest = config.isPreviewTest,
                )
                val durationMs = durationCheck.getOrElse { err ->
                    tempFile.delete()
                    mainHandler.post {
                        onError(err.message ?: "Exported video duration check failed.")
                    }
                    return@Thread
                }
                if (config.isPreviewTest) {
                    val record = ExportRecord(
                        presetId = preset.id.ifBlank { "luna_preview_test" },
                        presetName = "${preset.name} • 3s Test",
                        outputFileName = finalFileName,
                        resolutionLabel = "${config.resolution.shortLabel} ${config.frameRate}fps",
                        codecLabel = config.codec.label,
                        bitrateMbps = config.bitrateMbps.toLong(),
                        fileSizeBytes = sizeBytes,
                        durationMs = durationMs,
                        localUriString = Uri.fromFile(tempFile).toString(),
                    )
                    val warning = ExportEffectWarningTracker.drainWarnings()
                    mainHandler.post {
                        if (!warning.isNullOrBlank()) onWarning(warning)
                        onSuccess(record, "Cache (3s Preview Test)")
                    }
                    return@Thread
                }

                val (localUri, locationLabel) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, finalFileName)
                        put(MediaStore.Downloads.MIME_TYPE, "video/mp4")
                        put(
                            MediaStore.Downloads.RELATIVE_PATH,
                            "${Environment.DIRECTORY_DOWNLOADS}/LUNA"
                        )
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val resolver = context.contentResolver
                    val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    val itemUri = resolver.insert(collection, values)
                        ?: throw IllegalStateException("Unable to create file in Downloads/LUNA.")

                    resolver.openOutputStream(itemUri)?.use { out ->
                        FileInputStream(tempFile).use { input ->
                            input.copyTo(out)
                        }
                    } ?: throw IllegalStateException("Unable to write MP4 bytes to Downloads.")

                    val completeValues = ContentValues().apply {
                        put(MediaStore.Downloads.IS_PENDING, 0)
                    }
                    resolver.update(itemUri, completeValues, null, null)
                    tempFile.delete()
                    itemUri to "Downloads/LUNA/$finalFileName"
                } else {
                    val moviesDir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
                        ?: context.filesDir
                    val destFile = File(moviesDir, finalFileName)
                    tempFile.copyTo(destFile, overwrite = true)
                    tempFile.delete()
                    Uri.fromFile(destFile) to destFile.absolutePath
                }

                val record = ExportRecord(
                    presetId = preset.id.ifBlank { "luna_capcut" },
                    presetName = "${preset.name} • ${config.frameRate}fps",
                    outputFileName = finalFileName,
                    resolutionLabel = "${config.resolution.shortLabel} ${config.frameRate}fps",
                    codecLabel = config.codec.label,
                    bitrateMbps = config.bitrateMbps.toLong(),
                    fileSizeBytes = sizeBytes,
                    durationMs = durationMs,
                    localUriString = localUri.toString(),
                )
                val warning = ExportEffectWarningTracker.drainWarnings()
                mainHandler.post {
                    if (!warning.isNullOrBlank()) onWarning(warning)
                    onSuccess(record, locationLabel)
                }
            } catch (e: Exception) {
                mainHandler.post {
                    onError("Rendered video could not be saved locally: ${e.localizedMessage}")
                }
            }
        }.start()
    }

    data class ClampedExportSpan(
        val span: com.example.data.model.ClipTimelineSpan,
        val startMs: Long,
        val endMs: Long,
        val trimStartMs: Long,
        val trimEndMs: Long,
        val fullSourceDurationMs: Long,
        val freezeDurationMs: Long,
        val wasClamped: Boolean,
    )

    companion object {
        private const val TAG = "VideoExportManager"

        fun validateExportDuration(
            expectedDurationMs: Long,
            actualDurationMs: Long,
            isPreviewTest: Boolean = false,
        ): Result<Long> {
            if (actualDurationMs <= 0L) {
                return Result.failure(
                    IllegalStateException("Export failed: rendered MP4 has invalid 0ms duration.")
                )
            }
            if (expectedDurationMs <= 0L) {
                return Result.success(actualDurationMs)
            }
            if (isPreviewTest) {
                return if (actualDurationMs < 200L) {
                    Result.failure(
                        IllegalStateException(
                            "Preview export too short (${actualDurationMs}ms vs expected ${expectedDurationMs}ms)."
                        )
                    )
                } else {
                    Result.success(actualDurationMs)
                }
            }
            val toleranceMs = maxOf(500L, (expectedDurationMs * 0.15).toLong())
            val deltaMs = abs(actualDurationMs - expectedDurationMs)
            return if (deltaMs > toleranceMs) {
                Result.failure(
                    IllegalStateException(
                        "Export duration mismatch: got ${actualDurationMs}ms, expected ~${expectedDurationMs}ms."
                    )
                )
            } else {
                Result.success(actualDurationMs)
            }
        }

        private fun probeEncodedMp4DurationMs(file: File): Long {
            if (!file.exists() || file.length() <= 0L) return 0L
            val retriever = MediaMetadataRetriever()
            var durationMs = 0L
            try {
                retriever.setDataSource(file.absolutePath)
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
            } catch (_: Exception) {
            } finally {
                runCatching { retriever.release() }
            }
            if (durationMs > 0L) return durationMs
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(file.absolutePath)
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("video/") && fmt.containsKey(MediaFormat.KEY_DURATION)) {
                        val us = fmt.getLong(MediaFormat.KEY_DURATION)
                        if (us > 0L) durationMs = maxOf(durationMs, us / 1_000L)
                    }
                }
            } catch (_: Exception) {
            } finally {
                runCatching { extractor.release() }
            }
            return durationMs
        }

        fun clampSpansToMaxDuration(
            spans: List<com.example.data.model.ClipTimelineSpan>,
            maxDurationMs: Long?,
        ): List<ClampedExportSpan> {
            val limit = maxDurationMs?.takeIf { it > 0L }
            val result = mutableListOf<ClampedExportSpan>()
            for (sp in spans) {
                val clip = sp.clip
                val fullSrcDur = clip.effectiveSourceDurationMs()
                val effStart = clip.effectiveTrimStartMs()
                val effEnd = clip.effectiveTrimEndMs()
                if (limit == null) {
                    result.add(
                        ClampedExportSpan(
                            span = sp,
                            startMs = sp.startMs,
                            endMs = sp.endMs,
                            trimStartMs = effStart,
                            trimEndMs = effEnd,
                            fullSourceDurationMs = fullSrcDur,
                            freezeDurationMs = clip.freezeDurationMs,
                            wasClamped = false,
                        )
                    )
                    continue
                }
                if (sp.startMs >= limit - 80L) break
                val cappedEnd = sp.endMs.coerceAtMost(limit)
                val clampedTimelineDur = (cappedEnd - sp.startMs).coerceAtLeast(100L)
                val needsClamp = sp.endMs > limit
                if (!needsClamp) {
                    result.add(
                        ClampedExportSpan(
                            span = sp,
                            startMs = sp.startMs,
                            endMs = sp.endMs,
                            trimStartMs = effStart,
                            trimEndMs = effEnd,
                            fullSourceDurationMs = fullSrcDur,
                            freezeDurationMs = clip.freezeDurationMs,
                            wasClamped = false,
                        )
                    )
                } else if (clip.isFrozen) {
                    result.add(
                        ClampedExportSpan(
                            span = sp,
                            startMs = sp.startMs,
                            endMs = sp.startMs + clampedTimelineDur,
                            trimStartMs = effStart,
                            trimEndMs = effEnd,
                            fullSourceDurationMs = fullSrcDur,
                            freezeDurationMs = clampedTimelineDur,
                            wasClamped = true,
                        )
                    )
                } else {
                    val spd = clip.speed.effectiveSpeedMultiplier().coerceAtLeast(0.1f)
                    val allowedSrcSpan = (clampedTimelineDur * spd).toLong().coerceAtLeast(150L)
                    val clampedTrimEnd = (effStart + allowedSrcSpan).coerceAtMost(effEnd)
                    result.add(
                        ClampedExportSpan(
                            span = sp,
                            startMs = sp.startMs,
                            endMs = sp.startMs + clampedTimelineDur,
                            trimStartMs = effStart,
                            trimEndMs = clampedTrimEnd,
                            fullSourceDurationMs = fullSrcDur,
                            freezeDurationMs = clip.freezeDurationMs,
                            wasClamped = true,
                        )
                    )
                }
            }
            return result
        }

        fun clampAudioWindowToVideoDuration(
            startMs: Long,
            endMs: Long,
            totalVideoDurationMs: Long,
        ): Pair<Long, Long>? {
            val safeTotal = totalVideoDurationMs.coerceAtLeast(100L)
            val s = startMs.coerceAtLeast(0L)
            if (s >= safeTotal - 80L) return null
            val e = endMs.coerceAtMost(safeTotal)
            if (e - s < 80L) return null
            return s to e
        }

        fun hasAudioTrack(context: Context, uri: Uri): Boolean {
            val extractor = MediaExtractor()
            return try {
                extractor.setDataSource(context, uri, null)
                var found = false
                for (i in 0 until extractor.trackCount) {
                    val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/")) {
                        found = true
                        break
                    }
                }
                found
            } catch (e: Exception) {
                Log.w(TAG, "hasAudioTrack check failed for $uri", e)
                false
            } finally {
                runCatching { extractor.release() }
            }
        }
        suspend fun readVideoMetadata(context: Context, uri: Uri): VideoMetadata =
            withContext(Dispatchers.IO) {
                val displayName = queryDisplayName(context, uri) ?: "Selected_Clip.mp4"
                val retriever = MediaMetadataRetriever()
                var width = 1920
                var height = 1080
                var durationMs = 0L
                try {
                    retriever.setDataSource(context, uri)
                    width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                        ?.toIntOrNull() ?: 1920
                    height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                        ?.toIntOrNull() ?: 1080
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull() ?: 0L
                } catch (_: Exception) {
                } finally {
                    runCatching { retriever.release() }
                }
                if (durationMs <= 0L) {
                    val extractor = MediaExtractor()
                    try {
                        extractor.setDataSource(context, uri, null)
                        for (i in 0 until extractor.trackCount) {
                            val fmt = extractor.getTrackFormat(i)
                            val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                            if (mime.startsWith("video/") && fmt.containsKey(MediaFormat.KEY_DURATION)) {
                                val us = fmt.getLong(MediaFormat.KEY_DURATION)
                                if (us > 0L) durationMs = maxOf(durationMs, us / 1_000L)
                            }
                        }
                    } catch (_: Exception) {
                    } finally {
                        runCatching { extractor.release() }
                    }
                }
                VideoMetadata(
                    uri = uri,
                    displayName = displayName,
                    width = width,
                    height = height,
                    durationMs = durationMs,
                )
            }

        suspend fun extractFilmstripThumbnails(
            context: Context,
            uri: Uri,
            durationMs: Long,
            trimStartMs: Long = 0L,
            trimEndMs: Long = durationMs,
            isReversed: Boolean = false,
            count: Int = ((trimEndMs - trimStartMs).coerceAtLeast(durationMs.coerceAtLeast(1_000L)) / 1_000L).toInt().coerceIn(3, 28),
            ffxPreset: com.example.domain.ffx.FfxPreset? = null,
        ): List<ImageBitmap> = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            val results = mutableListOf<ImageBitmap>()
            try {
                retriever.setDataSource(context, uri)
                val safeStartMs = trimStartMs.coerceAtLeast(0L)
                val safeEndMs = trimEndMs.coerceAtLeast(safeStartMs + 250L)
                val spanUs = (safeEndMs - safeStartMs).coerceAtLeast(250L) * 1_000L
                val safeCount = count.coerceIn(1, 32)
                for (i in 0 until safeCount) {
                    val frac = if (safeCount <= 1) 0.5f else i.toFloat() / safeCount.toFloat()
                    val effectiveMs = com.example.domain.ffx.FFXEngine.computeSourceTimeMs(
                        currentMs = ((safeEndMs - safeStartMs) * frac).toLong(),
                        durationMs = (safeEndMs - safeStartMs).coerceAtLeast(250L),
                        chain = ffxPreset?.effects.orEmpty(),
                        enableReverse = isReversed || (ffxPreset?.shouldReversePlayback() == true),
                    )
                    val timeUs = safeStartMs * 1_000L + effectiveMs * 1_000L
                    val frame: Bitmap? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        retriever.getScaledFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            120,
                            90,
                        )
                    } else {
                        retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            ?.let { Bitmap.createScaledBitmap(it, 120, 90, true) }
                    }
                    if (frame != null) {
                        val processed = com.example.domain.ffx.FFXEngine.renderFrame(
                            source = frame,
                            preset = ffxPreset,
                            timeNorm = frac,
                            tSec = (effectiveMs / 1000f),
                        )
                        results.add(processed.asImageBitmap())
                    }
                }
            } catch (_: Exception) {
            } finally {
                runCatching { retriever.release() }
            }
            results
        }

        fun queryDisplayName(context: Context, uri: Uri): String? {
            return runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) cursor.getString(idx) else null
                        } else {
                            null
                        }
                    }
            }.getOrNull() ?: uri.lastPathSegment
        }

        suspend fun copyUriToDestination(
            context: Context,
            sourceUri: Uri,
            destUri: Uri,
        ): Result<Unit> = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    context.contentResolver.openOutputStream(destUri)?.use { output ->
                        input.copyTo(output)
                    } ?: error("Could not open destination output stream")
                } ?: error("Could not open source video stream")
                Unit
            }
        }
    }
}
