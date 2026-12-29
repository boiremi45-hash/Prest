package com.example.domain.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.MetricAffectingSpan
import android.text.style.StyleSpan
import androidx.core.content.res.ResourcesCompat
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.SingleColorLut
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.TimestampWrapper
import androidx.media3.transformer.Effects
import com.example.data.model.AdjustSettings
import com.example.data.model.AspectPreset
import com.example.data.model.CanvasFitMode
import com.example.data.model.CcPreset
import com.example.data.model.CcTrackItem
import com.example.data.model.ClipTimelineSpan
import com.example.data.model.KeyframeEvaluator
import com.example.data.model.MotionBlurSettings
import com.example.data.model.OverlayTrackItem
import com.example.data.model.RigBone
import com.example.data.model.StabilizeMode
import com.example.data.model.TextKeyframeEvaluator
import com.example.data.model.TextTrackItem
import com.example.data.model.TransitionSpec
import com.example.data.model.VideoClipSegment
import com.example.data.model.VideoEffectLayer
import com.example.data.model.VolumeKeyframeEvaluator
import com.example.data.model.VolumeKeyframeNode
import com.example.domain.lut.CubeLutParser
import com.example.ui.theme.lunaFontResIdFor
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

@UnstableApi
class KeyframeVolumeAudioProcessor(
    private val volumeKeyframes: List<VolumeKeyframeNode>,
    private val baseVolumePercent: Int,
) : BaseAudioProcessor() {
    private var processedFrames: Long = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun onQueueEndOfStream() {
        super.onQueueEndOfStream()
    }

    override fun onFlush() {
        processedFrames = 0L
    }

    override fun onReset() {
        processedFrames = 0L
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(1)
        val out = replaceOutputBuffer(remaining)
        val bytesPerFrame = channels * 2
        val totalFrames = remaining / bytesPerFrame
        for (f in 0 until totalFrames) {
            val timeMs = (processedFrames * 1_000L) / sampleRate
            val gain = (VolumeKeyframeEvaluator.evaluate(volumeKeyframes, timeMs, baseVolumePercent) / 100f)
                .coerceIn(0f, 4f)
            for (c in 0 until channels) {
                val sample = inputBuffer.short.toInt()
                val scaled = (sample * gain).roundToInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    .toShort()
                out.putShort(scaled)
            }
            processedFrames++
        }
        // Drain any trailing bytes safely
        while (inputBuffer.hasRemaining()) {
            out.put(inputBuffer.get())
        }
        out.flip()
    }
}

@UnstableApi
object VideoEffectsEngine {

    fun computeClipSpans(clips: List<VideoClipSegment>): List<ClipTimelineSpan> {
        return clips.sortedBy { it.timelineStartMs }.map { clip ->
            val start = clip.timelineStartMs.coerceAtLeast(0L)
            val dur = clip.timelineDurationMs()
            ClipTimelineSpan(clip = clip, startMs = start, endMs = start + dur)
        }
    }

    data class BoneTransformDelta(
        val offsetX: Float = 0f,
        val offsetY: Float = 0f,
        val rotationDeg: Float = 0f,
    )

    fun computeBoneTransformForItem(itemId: String, bones: List<RigBone>): BoneTransformDelta {
        val attached = bones.firstOrNull { it.attachedItemId == itemId } ?: return BoneTransformDelta()
        var rotSum = attached.spinDeg
        var dx = (attached.jointX - 0.5f) * 0.45f
        var dy = (0.5f - attached.jointY) * 0.45f
        var cursorParent = attached.parentId
        var guard = 0
        while (!cursorParent.isNullOrBlank() && guard < 12) {
            val parent = bones.firstOrNull { it.id == cursorParent } ?: break
            rotSum += parent.spinDeg * 0.65f
            dx += (parent.jointX - 0.5f) * 0.25f
            dy += (0.5f - parent.jointY) * 0.25f
            cursorParent = parent.parentId
            guard++
        }
        return BoneTransformDelta(offsetX = dx, offsetY = dy, rotationDeg = rotSum)
    }

    fun buildCapCutGhostWindows(
        allClips: List<VideoClipSegment>,
        trackIndex: Int,
        forPreview: Boolean,
    ): List<CapCutGhostWindow> {
        val trackSpans = com.example.data.model.computeTrackSpans(allClips, trackIndex)
        val out = mutableListOf<CapCutGhostWindow>()
        allClips.forEach { c ->
            val ts = c.timeslice
            if (!ts.isCapCutModeActive()) return@forEach
            if (forPreview && !ts.previewEnabled) return@forEach
            if (c.trackIndex != trackIndex && !ts.capcutApplyToAllVideos) return@forEach
            val ownerSpans = if (c.trackIndex == trackIndex) {
                trackSpans
            } else {
                com.example.data.model.computeTrackSpans(allClips, c.trackIndex)
            }
            val span = ownerSpans.firstOrNull { it.clip.id == c.id } ?: return@forEach
            val halfMs = (ts.clampedCapCutStretchSec() * 1000f).roundToLong().coerceIn(300L, 500L)
            out.add(
                CapCutGhostWindow(
                    cutMs = span.endMs,
                    halfWindowMs = halfMs,
                    amount = ts.clampedCapCutAmount(),
                    speed = ts.clampedCapCutSpeed(),
                    rotateDeg = ts.clampedCapCutRotateDeg(),
                )
            )
        }
        return out
    }

    internal fun pivotOffsetToNdc(pivotX: Float, pivotY: Float): Pair<Float, Float> {
        val x = pivotX.coerceIn(-0.5f, 0.5f) * 2f
        val y = pivotY.coerceIn(-0.5f, 0.5f) * 2f
        return x to y
    }

    private fun presentationLayoutFor(fitMode: CanvasFitMode?): Int = when (fitMode) {
        CanvasFitMode.STRETCH -> Presentation.LAYOUT_STRETCH_TO_FIT
        CanvasFitMode.FILL, CanvasFitMode.WIDE_CINEMA -> Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
        CanvasFitMode.FIT, null -> Presentation.LAYOUT_SCALE_TO_FIT
    }

    internal fun buildCanvasPresentation(
        activeClip: VideoClipSegment,
        exportConfig: ExportConfig?,
        targetHeight: Int?,
    ): Pair<Presentation, Float>? {
        val customW = exportConfig?.customWidth ?: 0
        val customH = exportConfig?.customHeight ?: 0
        val layout = presentationLayoutFor(exportConfig?.canvasFitMode)
        if (exportConfig?.aspectPreset == AspectPreset.CUSTOM && customW >= 240 && customH >= 240) {
            val scale = if (targetHeight != null && targetHeight > 0 && customH > targetHeight) {
                targetHeight.toFloat() / customH.toFloat()
            } else {
                1f
            }
            val evenW = (((customW * scale).roundToInt().coerceIn(240, 3840)) / 2) * 2
            val evenH = (((customH * scale).roundToInt().coerceIn(240, 3840)) / 2) * 2
            return Presentation.createForWidthAndHeight(evenW, evenH, layout) to (evenW.toFloat() / evenH.toFloat())
        }
        if (targetHeight != null && targetHeight > 0) {
            val safeAspect = (exportConfig?.aspectPreset ?: AspectPreset.RATIO_9_16).ratio.coerceIn(0.3f, 3f)
            val (evenW, evenH) = computeEvenExportDimensions(
                targetShortOrHeight = targetHeight,
                aspectRatio = safeAspect,
                clipWidth = activeClip.width,
                clipHeight = activeClip.height,
            )
            return Presentation.createForWidthAndHeight(evenW, evenH, layout) to (evenW.toFloat() / evenH.toFloat())
        }
        return null
    }

    private fun createClipMatrixTransformation(
        activeClip: VideoClipSegment,
        filterPreset: CcPreset,
        filterIntensity: Float,
        shaderParamsProvider: () -> LunaShaderParams,
        includeClipTransformInGl: Boolean,
        bones: List<RigBone>,
        frameAspect: Float,
    ): MatrixTransformation {
        return MatrixTransformation { presentationTimeUs ->
            val p = shaderParamsProvider()
            val speedScale = p.previewSpeedFactor.coerceIn(0.1f, 20f).toDouble()
            val effectiveUs = (presentationTimeUs.toDouble() / speedScale).toLong().coerceAtLeast(0L)
            val timeMs = effectiveUs / 1_000L
            val eval = KeyframeEvaluator.evaluate(
                keyframes = p.keyframes,
                localTimeMs = timeMs,
                baseTransform = p.baseTransform,
                baseOpacity = p.baseOpacity,
                baseAdjust = p.adjust,
                baseFilterIntensity = filterIntensity,
            )
            val matrix = Matrix()
            val stabilizeZoom = when (activeClip.stabilize) {
                StabilizeMode.OFF -> 1.0f
                StabilizeMode.MINIMAL -> 1.06f
                StabilizeMode.RECOMMENDED -> 1.12f
                StabilizeMode.MOST_STABLE -> 1.20f
            }

            val tSec = effectiveUs / 1_000_000.0
            val fxZoom = if (filterPreset.zoomPulse > 0.02) {
                (filterPreset.zoomPulse * filterIntensity * 0.16).toFloat() *
                    (0.5f + 0.5f * sin(tSec * 2.0 * PI * 1.25).toFloat())
            } else 0f
            val shake = (filterPreset.shakeIntensity * filterIntensity).toFloat()
            val boneDelta = computeBoneTransformForItem(activeClip.id, p.bones.ifEmpty { bones })

            val cutPunch = if (!p.bypass && p.cutFlashPunchOnStart && timeMs in 0L..55L) {
                0.16f * (1f - timeMs / 55f).coerceIn(0f, 1f)
            } else 0f

            if (includeClipTransformInGl) {
                val zoomScale = ((eval.zoomPercent / 100f).coerceIn(0.10f, 3.8f) + cutPunch) *
                    activeClip.crop.scaleCrop * stabilizeZoom
                val mirrorX = if (activeClip.transform.mirrorHorizontal) -1f else 1f
                val flipY = if (activeClip.transform.flipVertical) -1f else 1f
                val sxExtra = if (activeClip.transform.scaleXLinked) 1f else (activeClip.transform.scaleXPercent / 100f).coerceIn(0.2f, 4f)
                val syExtra = if (activeClip.transform.scaleXLinked) 1f else (activeClip.transform.scaleYPercent / 100f).coerceIn(0.2f, 4f)
                val totalRot = eval.rotateDeg + activeClip.crop.rotateDeg + filterPreset.rotationDegrees.toFloat() + boneDelta.rotationDeg
                val finalScaleX = (zoomScale + fxZoom + shake * 0.10f) * sxExtra * mirrorX
                val finalScaleY = (zoomScale + fxZoom + shake * 0.10f) * syExtra * flipY

                val (pvNdcX, pvNdcY) = pivotOffsetToNdc(activeClip.transform.pivotX, activeClip.transform.pivotY)
                matrix.postTranslate(-pvNdcX, -pvNdcY)
                matrix.postScale(finalScaleX, finalScaleY)
                if (abs(totalRot) > 0.001f) {
                    if (abs(frameAspect - 1f) > 0.001f) {
                        matrix.postScale(frameAspect, 1f)
                        matrix.postRotate(-totalRot)
                        matrix.postScale(1f / frameAspect, 1f)
                    } else {
                        matrix.postRotate(-totalRot)
                    }
                }
                matrix.postTranslate(pvNdcX, pvNdcY)

                var tx = (eval.posX + boneDelta.offsetX).coerceIn(-1.5f, 1.5f)
                var ty = (eval.posY + boneDelta.offsetY).coerceIn(-1.5f, 1.5f)
                if (shake > 0.02f) {
                    val amp = shake * 0.055f
                    tx += (sin(tSec * 23.0) * 0.6 + sin(tSec * 41.0) * 0.4).toFloat() * amp
                    ty += (sin(tSec * 29.0 + 1.1) * 0.6 + sin(tSec * 47.0) * 0.4).toFloat() * amp
                }
                matrix.postTranslate(tx, ty)
            } else {
                val previewGlScale = stabilizeZoom + fxZoom + cutPunch + shake * 0.10f
                matrix.postScale(previewGlScale, previewGlScale)
                if (abs(filterPreset.rotationDegrees) > 0.01) {
                    val rot = filterPreset.rotationDegrees.toFloat()
                    if (abs(frameAspect - 1f) > 0.001f) {
                        matrix.postScale(frameAspect, 1f)
                        matrix.postRotate(-rot)
                        matrix.postScale(1f / frameAspect, 1f)
                    } else {
                        matrix.postRotate(-rot)
                    }
                }
                if (shake > 0.02f) {
                    val amp = shake * 0.055f
                    val sx = (sin(tSec * 23.0) * 0.6 + sin(tSec * 41.0) * 0.4).toFloat() * amp
                    val sy = (sin(tSec * 29.0 + 1.1) * 0.6 + sin(tSec * 47.0) * 0.4).toFloat() * amp
                    matrix.postTranslate(sx, sy)
                }
            }
            matrix
        }
    }

    fun buildPreviewEffects(
        context: Context,
        activeClip: VideoClipSegment,
        allClips: List<VideoClipSegment>,
        transitions: List<TransitionSpec>,
        effectLayers: List<VideoEffectLayer>,
        overlays: List<OverlayTrackItem>,
        texts: List<TextTrackItem>,
        adjust: AdjustSettings,
        filterPreset: CcPreset,
        filterIntensity: Float,
        shaderParamsProvider: () -> LunaShaderParams,
        bypass: Boolean,
        bones: List<RigBone> = emptyList(),
        targetHeight: Int = 540,
        targetFps: Int = 30,
        ccTracks: List<CcTrackItem> = emptyList(),
        ccEnabled: Boolean = true,
        aspectPreset: AspectPreset = AspectPreset.RATIO_9_16,
        canvasFitMode: CanvasFitMode = CanvasFitMode.FIT,
        customCanvasWidth: Int = 1080,
        customCanvasHeight: Int = 1920,
        isBakedProxy: Boolean = false,
    ): List<Effect> {
        val safeProxyH = ((targetHeight.coerceIn(240, 720)) / 2) * 2
        val safeProxyFps = targetFps.coerceIn(12, 30)
        val previewCanvasConfig = ExportConfig(
            aspectPreset = aspectPreset,
            canvasFitMode = canvasFitMode,
            customWidth = customCanvasWidth,
            customHeight = customCanvasHeight,
        )
        val presAndAspect = buildCanvasPresentation(
            activeClip = activeClip,
            exportConfig = previewCanvasConfig,
            targetHeight = safeProxyH,
        )
        if (bypass) {
            return listOfNotNull(
                FrameDropEffect.createDefaultFrameDropEffect(safeProxyFps.toFloat()),
                presAndAspect?.first ?: Presentation.createForHeight(safeProxyH),
            )
        }
        if (isBakedProxy) {
            val frameAspect = presAndAspect?.second ?: aspectPreset.ratio.coerceIn(0.3f, 3f)
            return listOfNotNull(
                FrameDropEffect.createDefaultFrameDropEffect(safeProxyFps.toFloat()),
                presAndAspect?.first ?: Presentation.createForHeight(safeProxyH),
                createClipMatrixTransformation(
                    activeClip = activeClip,
                    filterPreset = CcPreset(),
                    filterIntensity = 0f,
                    shaderParamsProvider = shaderParamsProvider,
                    includeClipTransformInGl = true,
                    bones = bones,
                    frameAspect = frameAspect,
                ),
            )
        }
        return buildPipelineEffects(
            context = context,
            activeClip = activeClip,
            effectLayers = effectLayers,
            overlays = overlays,
            texts = texts,
            adjust = adjust,
            filterPreset = filterPreset,
            filterIntensity = filterIntensity,
            shaderParamsProvider = shaderParamsProvider,
            includeClipTransformInGl = true,
            includeOverlaysAndTexts = false,
            targetHeight = safeProxyH,
            targetFps = safeProxyFps,
            applyProxyDownscaleFirst = true,
            bones = bones,
            exportConfig = previewCanvasConfig,
            ccTracks = ccTracks,
            ccEnabled = ccEnabled,
        )
    }

    fun buildExportEffectsForClip(
        context: Context,
        clip: VideoClipSegment,
        clipStartInTimelineMs: Long,
        allClips: List<VideoClipSegment>,
        transitions: List<TransitionSpec>,
        effectLayers: List<VideoEffectLayer>,
        overlays: List<OverlayTrackItem>,
        texts: List<TextTrackItem>,
        adjust: AdjustSettings,
        filterPreset: CcPreset,
        filterIntensity: Float,
        config: ExportConfig,
        bones: List<RigBone> = emptyList(),
        includeClipTransformInGl: Boolean = true,
        includeOverlaysAndTexts: Boolean = true,
        overrideTargetHeight: Int? = null,
        ccTracks: List<CcTrackItem> = emptyList(),
        ccEnabled: Boolean = true,
        previewSpeedFactor: Float = 1f,
    ): Effects {
        val spans = com.example.data.model.computeTrackSpans(allClips, clip.trackIndex)
        val transitionWindows = buildTransitionWindows(spans, transitions)
        val clipDuration = clip.timelineDurationMs()

        // Shift timeline-global effect/transition windows into this clip's local presentation time
        val localEffects = effectLayers
            .filter { clip.trackIndex == 0 || it.applyToAllVideos }
            .mapNotNull { fx ->
                val s = (fx.startMs - clipStartInTimelineMs).coerceAtLeast(0L)
                val e = (fx.endMs - clipStartInTimelineMs).coerceAtMost(clipDuration)
                if (e > s) fx.copy(startMs = s, endMs = e) else null
            }
        val localTransitions = transitionWindows.mapNotNull { tr ->
            val localBoundary = tr.boundaryMs - clipStartInTimelineMs
            if (localBoundary in -tr.durationMs..(clipDuration + tr.durationMs)) {
                tr.copy(boundaryMs = localBoundary)
            } else {
                null
            }
        }
        val localOverlays = if (includeOverlaysAndTexts) {
            overlays.mapNotNull { ov ->
                val s = (ov.startMs - clipStartInTimelineMs).coerceAtLeast(0L)
                val e = (ov.endMs - clipStartInTimelineMs).coerceAtMost(clipDuration)
                if (e > s) ov.copy(startMs = s, endMs = e) else null
            }
        } else emptyList()
        val localTexts = if (includeOverlaysAndTexts) {
            texts.mapNotNull { tx ->
                val s = (tx.startMs - clipStartInTimelineMs).coerceAtLeast(0L)
                val e = (tx.endMs - clipStartInTimelineMs).coerceAtMost(clipDuration)
                if (e > s) tx.copy(startMs = s, endMs = e) else null
            }
        } else emptyList()

        val ghostWindows = buildCapCutGhostWindows(
            allClips = allClips,
            trackIndex = clip.trackIndex,
            forPreview = false,
        )
        val localGhostWindows = ghostWindows.mapNotNull { gw ->
            val localCut = gw.cutMs - clipStartInTimelineMs
            if (localCut in -gw.halfWindowMs..(clipDuration + gw.halfWindowMs)) {
                gw.copy(cutMs = localCut)
            } else null
        }

        val clipAdjust = clip.adjust
        val frozenParams = makeShaderParams(
            clip = clip,
            adjust = clipAdjust,
            filterPreset = filterPreset,
            filterIntensity = filterIntensity,
            effectLayers = localEffects,
            transitionWindows = localTransitions,
            capcutGhostWindows = localGhostWindows,
            bypass = false,
            timelineOffsetMs = clipStartInTimelineMs,
            bones = bones,
            ccEnabled = ccEnabled,
            ccTracks = ccTracks,
            previewSpeedFactor = previewSpeedFactor,
        )

        val resolvedHeight = overrideTargetHeight ?: config.resolution.targetHeight
        val videoEffects = buildPipelineEffects(
            context = context,
            activeClip = clip,
            effectLayers = localEffects,
            overlays = localOverlays,
            texts = localTexts,
            adjust = clipAdjust,
            filterPreset = filterPreset,
            filterIntensity = filterIntensity,
            shaderParamsProvider = { frozenParams },
            includeClipTransformInGl = includeClipTransformInGl,
            includeOverlaysAndTexts = includeOverlaysAndTexts,
            targetHeight = resolvedHeight,
            targetFps = if (overrideTargetHeight != null) {
                config.frameRate.coerceIn(15, 30)
            } else if (clip.speed.smoothSlowMo && clip.speed.smoothSlowMoBetterQuality) {
                maxOf(config.frameRate, 60)
            } else {
                config.frameRate
            },
            applyProxyDownscaleFirst = overrideTargetHeight != null,
            bones = bones,
            exportConfig = config,
            ccTracks = ccTracks,
            ccEnabled = ccEnabled,
        )

        val audioProcessors = mutableListOf<AudioProcessor>()
        val speedFactor = clip.speed.effectiveSpeedMultiplier()
        // When ChangeAudioPitch is ON, SonicAudioProcessor applies tempo speed AND matching pitch shift.
        if (clip.speed.changeAudioPitch && kotlin.math.abs(speedFactor - 1f) > 0.03f) {
            val pitchRatio = speedFactor.coerceIn(0.45f, 2.2f)
            audioProcessors.add(
                SonicAudioProcessor().apply {
                    setPitch(pitchRatio)
                }
            )
        }
        if (clip.volumeKeyframes.isNotEmpty() || clip.volumePercent != 100) {
            audioProcessors.add(
                KeyframeVolumeAudioProcessor(
                    volumeKeyframes = clip.volumeKeyframes,
                    baseVolumePercent = clip.volumePercent,
                )
            )
        }

        return Effects(audioProcessors, videoEffects)
    }

    fun makeShaderParams(
        clip: VideoClipSegment,
        adjust: AdjustSettings,
        filterPreset: CcPreset,
        filterIntensity: Float,
        effectLayers: List<VideoEffectLayer>,
        transitionWindows: List<TimedTransitionWindow>,
        bypass: Boolean,
        timelineOffsetMs: Long = 0L,
        bones: List<RigBone> = emptyList(),
        capcutGhostWindows: List<CapCutGhostWindow> = emptyList(),
        ccEnabled: Boolean = true,
        ccTracks: List<CcTrackItem> = emptyList(),
        previewSpeedFactor: Float = 1f,
    ): LunaShaderParams {
        val fi = filterIntensity.coerceIn(0f, 1f)
        val effectiveMotionBlur = if (
            clip.speed.smoothSlowMo &&
            clip.speed.smoothSlowMoBetterQuality &&
            !clip.motionBlur.enabled
        ) {
            MotionBlurSettings(enabled = true, blurAmount = 0.20f, blendAmount = 0.35f)
        } else {
            clip.motionBlur
        }
        return LunaShaderParams(
            bypass = bypass,
            adjust = adjust,
            presetBrightness = (filterPreset.brightness * fi).toFloat(),
            presetExposure = (filterPreset.exposure * fi).toFloat(),
            presetContrast = (filterPreset.contrast * fi).toFloat(),
            presetSaturation = (filterPreset.saturation * fi).toFloat(),
            presetHueDeg = (filterPreset.hueShift * fi).toFloat(),
            presetTemperature = (filterPreset.temperature * fi).toFloat(),
            presetTint = (filterPreset.tint * fi).toFloat(),
            presetVignette = (filterPreset.vignetteIntensity * fi).toFloat(),
            presetGlow = (filterPreset.glowIntensity * fi).toFloat(),
            presetGrain = (filterPreset.grainAmount * fi).toFloat(),
            presetBlur = (filterPreset.blurRadius * fi).toFloat(),
            effectLayers = effectLayers,
            keyframes = clip.keyframes,
            baseTransform = clip.transform,
            baseOpacity = clip.opacity,
            maskShape = clip.mask.shape,
            maskFeather = clip.mask.feather,
            maskInvert = clip.mask.invert,
            maskScale = clip.mask.sizeScale,
            motionBlur = effectiveMotionBlur,
            clipDurationMs = clip.timelineDurationMs(),
            animation = clip.animation,
            transitions = transitionWindows,
            capcutGhostWindows = capcutGhostWindows,
            timelineOffsetMs = timelineOffsetMs,
            cutFlashPunchOnStart = clip.cutFlashPunchOnStart,
            useChainPasses = true,
            removeBackground = clip.removeBackground,
            depthAmount = clip.depthAmount,
            bones = bones,
            ccEnabled = ccEnabled,
            ccTracks = ccTracks,
            fallbackCcPreset = filterPreset,
            fallbackCcIntensity = fi,
            previewSpeedFactor = previewSpeedFactor,
            ffxPreset = clip.ffxPreset,
        )
    }

    fun buildTransitionWindows(
        spans: List<ClipTimelineSpan>,
        transitions: List<TransitionSpec>,
    ): List<TimedTransitionWindow> {
        return transitions.mapNotNull { tr ->
            val span = spans.firstOrNull { it.clip.id == tr.afterClipId } ?: return@mapNotNull null
            TimedTransitionWindow(
                boundaryMs = span.endMs,
                type = tr.type,
                durationMs = (tr.durationSec * 1000f).toLong().coerceIn(100L, 800L),
            )
        }
    }

    private fun buildPipelineEffects(
        context: Context,
        activeClip: VideoClipSegment,
        effectLayers: List<VideoEffectLayer>,
        overlays: List<OverlayTrackItem>,
        texts: List<TextTrackItem>,
        adjust: AdjustSettings,
        filterPreset: CcPreset,
        filterIntensity: Float,
        shaderParamsProvider: () -> LunaShaderParams,
        includeClipTransformInGl: Boolean,
        includeOverlaysAndTexts: Boolean,
        targetHeight: Int?,
        targetFps: Int?,
        applyProxyDownscaleFirst: Boolean = false,
        bones: List<RigBone> = emptyList(),
        exportConfig: ExportConfig? = null,
        ccTracks: List<CcTrackItem> = emptyList(),
        ccEnabled: Boolean = true,
    ): List<Effect> {
        val pipeline = mutableListOf<Effect>()

        val canvasPres = buildCanvasPresentation(
            activeClip = activeClip,
            exportConfig = exportConfig,
            targetHeight = targetHeight,
        )
        val resolvedFrameAspect = canvasPres?.second
            ?: exportConfig?.let {
                if (it.aspectPreset == AspectPreset.CUSTOM && it.customHeight > 0) {
                    (it.customWidth.toFloat() / it.customHeight.toFloat()).coerceIn(0.3f, 3f)
                } else {
                    it.aspectPreset.ratio.coerceIn(0.3f, 3f)
                }
            }
            ?: (activeClip.width.coerceAtLeast(1).toFloat() / activeClip.height.coerceAtLeast(1).toFloat())

        // 0. Establish Canvas Resolution & Aspect FIRST so GL MatrixTransformation & Overlays share identical NDC space
        if (applyProxyDownscaleFirst) {
            if (targetFps != null && targetFps > 0) {
                pipeline.add(FrameDropEffect.createDefaultFrameDropEffect(targetFps.coerceIn(1, 60).toFloat()))
            }
            if (canvasPres != null) {
                pipeline.add(canvasPres.first)
            } else if (targetHeight != null && targetHeight > 0) {
                pipeline.add(Presentation.createForHeight((targetHeight / 2) * 2))
            }
        } else {
            if (targetFps != null && targetFps in 1..54) {
                pipeline.add(FrameDropEffect.createDefaultFrameDropEffect(targetFps.toFloat()))
            }
            if (canvasPres != null) {
                pipeline.add(canvasPres.first)
            }
        }

        // 1. Keyframed + Stabilized + Crop + Bones + Filter MatrixTransformation
        pipeline.add(
            createClipMatrixTransformation(
                activeClip = activeClip,
                filterPreset = filterPreset,
                filterIntensity = filterIntensity,
                shaderParamsProvider = shaderParamsProvider,
                includeClipTransformInGl = includeClipTransformInGl,
                bones = bones,
                frameAspect = resolvedFrameAspect,
            )
        )

        // 2. Hardware 3D LUT for .cube Preset AND/OR RGB Curves + Highlights/Shadows/HSL/ColorWheel + XML CC Curves/HSL
        val presetCube = if (ccEnabled && filterPreset.lutSize >= 2 && filterPreset.lutData.isNotBlank()) {
            CubeLutParser.decodeToCubeArray(filterPreset.lutSize, filterPreset.lutData)
        } else {
            null
        }
        val effectiveLutAdjust = if (ccEnabled) {
            RgbCurveLutBuilder.mergeCcTracksIntoAdjust(
                adjust = adjust,
                ccTracks = ccTracks,
                fallbackCc = filterPreset,
                fallbackIntensity = filterIntensity,
            )
        } else {
            adjust
        }
        if (!RgbCurveLutBuilder.isNeutral(effectiveLutAdjust, presetCube)) {
            val combinedCube = RgbCurveLutBuilder.buildCombinedLut(
                adjust = effectiveLutAdjust,
                baseCube = presetCube,
                baseCubeIntensity = if (ccEnabled) filterIntensity.coerceIn(0f, 1f) else 0f,
            )
            pipeline.add(SingleColorLut.createFromCube(combinedCube))
        }

        // 3. Base Real-time Custom GLSL Multi-Shader (Adjust + Mask + Motion Blur + Animations + Transitions + Delay Glitch)
        pipeline.add(LunaGlEffect(shaderParamsProvider))

        // 3a. LUNA FFX Preset Chain Shader (S_Sharpen, S_BlurMoCurves, S_Shake, S_Flicker, Twitch, Curves, Levels, Colour)
        pipeline.add(FfxGlEffect(shaderParamsProvider))

        // 3b. Ordered top-to-bottom Effect Chain passes (built-in + AI-installed runtime extensions)
        effectLayers
            .filter { fx ->
                val key = fx.resolvedShaderKey()
                fx.isEnabled && key.isNotBlank() && key != "delay_glitch" && key != "time_slice"
            }
            .forEach { fx ->
                val key = fx.resolvedShaderKey()
                if (key.startsWith(DynamicEffectExtension.EXT_PREFIX)) {
                    val ext = LunaDynamicEffectRegistry.findByShaderKey(key)
                    if (ext != null && ext.mode == DynamicEffectMode.CUSTOM_GLSL) {
                        pipeline.add(DynamicCustomGlEffect(ext, layerId = fx.id, paramsProvider = shaderParamsProvider))
                    } else if (ext != null) {
                        val subLayers = ext.compositeLayers.ifEmpty {
                            listOf(CompositeLayerTemplate(shaderKey = ext.fallbackShaderKey, intensity = ext.defaultIntensity))
                        }
                        subLayers.forEach { sub ->
                            val subKey = sub.shaderKey.trim()
                            if (subKey.isNotBlank() && !subKey.startsWith(DynamicEffectExtension.EXT_PREFIX)) {
                                pipeline.add(
                                    LunaChainGlEffect(
                                        layerId = fx.id,
                                        paramsProvider = {
                                            val base = shaderParamsProvider()
                                            base.copy(
                                                effectLayers = base.effectLayers.map { item ->
                                                    if (item.id == fx.id) {
                                                        item.copy(
                                                            shaderKey = subKey,
                                                            intensity = (item.intensity * sub.intensity).coerceIn(0f, 1f),
                                                            param1 = sub.p1.coerceIn(0f, 1f),
                                                            param2 = sub.p2.coerceIn(0f, 1f),
                                                            param3 = sub.p3.coerceIn(0f, 1f),
                                                            param4 = sub.p4.coerceIn(0f, 1f),
                                                        )
                                                    } else item
                                                }
                                            )
                                        },
                                    )
                                )
                            }
                        }
                    }
                } else {
                    pipeline.add(LunaChainGlEffect(layerId = fx.id, paramsProvider = shaderParamsProvider))
                }
            }

        // 4 & 5. Image/Video Overlays and Text Overlays (used in hardware MP4 Export; Preview renders them interactively in Compose above PlayerView)
        if (includeOverlaysAndTexts) {
            overlays.forEach { ov ->
                val bmp = decodeOverlayBitmap(context, ov)
                if (bmp != null && ov.endMs > ov.startMs) {
                    val settings = StaticOverlaySettings.Builder()
                        .setBackgroundFrameAnchor(ov.posX.coerceIn(-1f, 1f), ov.posY.coerceIn(-1f, 1f))
                        .setOverlayFrameAnchor(0f, 0f)
                        .setScale(ov.scale.coerceIn(0.12f, 2.5f), ov.scale.coerceIn(0.12f, 2.5f))
                        .setRotationDegrees(-ov.rotationDeg)
                        .setAlphaScale(ov.opacity.coerceIn(0.05f, 1f))
                        .build()
                    val ovEffect = OverlayEffect(
                        listOf(BitmapOverlay.createStaticBitmapOverlay(bmp, settings))
                    )
                    pipeline.add(
                        TimestampWrapper(
                            ovEffect,
                            ov.startMs.coerceAtLeast(0L) * 1_000L,
                            ov.endMs.coerceAtLeast(ov.startMs + 100L) * 1_000L,
                        )
                    )
                }
            }

            texts.forEach { t ->
                if (t.text.isNotBlank() && t.endMs > t.startMs) {
                    val customTypeface = runCatching {
                        ResourcesCompat.getFont(context, lunaFontResIdFor(t.fontName))
                    }.getOrNull()
                    val spannable = SpannableString(" ${t.text.trim()} ").apply {
                        setSpan(ForegroundColorSpan(t.colorArgb.toInt()), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        setSpan(AbsoluteSizeSpan(t.fontSizeSp.roundToInt().coerceIn(10, 96), true), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        if (customTypeface != null) {
                            setSpan(CustomTypefaceSpan(customTypeface), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                        if (t.isCaption) {
                            setSpan(BackgroundColorSpan(0xBB0A0C14.toInt()), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                        if (t.bold) {
                            setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                    }
                    if (t.keyframes.isEmpty()) {
                        val scaleVal = t.scale.coerceIn(0.35f, 3.5f)
                        val settings = StaticOverlaySettings.Builder()
                            .setBackgroundFrameAnchor(t.posX.coerceIn(-0.95f, 0.95f), t.posY.coerceIn(-0.95f, 0.95f))
                            .setOverlayFrameAnchor(0f, 0f)
                            .setScale(scaleVal, scaleVal)
                            .setRotationDegrees(-t.rotationDeg)
                            .setAlphaScale(t.opacity.coerceIn(0f, 1f))
                            .build()
                        val textFx = OverlayEffect(listOf(TextOverlay.createStaticTextOverlay(spannable, settings)))
                        pipeline.add(
                            TimestampWrapper(
                                textFx,
                                t.startMs.coerceAtLeast(0L) * 1_000L,
                                t.endMs.coerceAtLeast(t.startMs + 100L) * 1_000L,
                            )
                        )
                    } else {
                        val spanMs = (t.endMs - t.startMs).coerceAtLeast(100L)
                        val stepMs = (spanMs / 24L).coerceAtLeast(100L)
                        var cursor = t.startMs
                        while (cursor < t.endMs) {
                            val sliceEnd = (cursor + stepMs).coerceAtMost(t.endMs)
                            val localMid = ((cursor - t.startMs) + (sliceEnd - t.startMs)) / 2L
                            val ev = TextKeyframeEvaluator.evaluate(t.keyframes, localMid, t)
                            val scaleVal = ev.scale.coerceIn(0.35f, 3.5f)
                            val settings = StaticOverlaySettings.Builder()
                                .setBackgroundFrameAnchor(ev.posX.coerceIn(-0.95f, 0.95f), ev.posY.coerceIn(-0.95f, 0.95f))
                                .setOverlayFrameAnchor(0f, 0f)
                                .setScale(scaleVal, scaleVal)
                                .setRotationDegrees(-ev.rotationDeg)
                                .setAlphaScale(ev.opacity.coerceIn(0f, 1f))
                                .build()
                            val textFx = OverlayEffect(listOf(TextOverlay.createStaticTextOverlay(spannable, settings)))
                            pipeline.add(
                                TimestampWrapper(
                                    textFx,
                                    cursor.coerceAtLeast(0L) * 1_000L,
                                    sliceEnd.coerceAtLeast(cursor + 30L) * 1_000L,
                                )
                            )
                            cursor = sliceEnd
                        }
                    }
                }
            }
        }

        return pipeline
    }

    fun computeEvenExportDimensions(
        targetShortOrHeight: Int,
        aspectRatio: Float,
        clipWidth: Int = 1080,
        clipHeight: Int = 1920,
    ): Pair<Int, Int> {
        val ratio = aspectRatio.coerceIn(0.3f, 3f)
        val clampedH = targetShortOrHeight.coerceIn(240, 3840)
        val rawH = if (ratio >= 1f) {
            clampedH
        } else {
            // For portrait exports (e.g. 9:16), interpret targetHeight cleanly while preserving even WxH
            clampedH
        }
        val evenH = (rawH / 2) * 2
        val targetRatio = if (ratio > 0f) ratio else (clipWidth.coerceAtLeast(240).toFloat() / clipHeight.coerceAtLeast(240).toFloat())
        val evenW = (((evenH * targetRatio).roundToInt().coerceIn(240, 3840)) / 2) * 2
        return evenW.coerceAtLeast(240) to evenH.coerceAtLeast(240)
    }

    private class CustomTypefaceSpan(private val typeface: Typeface) : MetricAffectingSpan() {
        override fun updateDrawState(ds: TextPaint) {
            ds.typeface = Typeface.create(typeface, ds.typeface?.style ?: Typeface.NORMAL)
        }

        override fun updateMeasureState(paint: TextPaint) {
            paint.typeface = Typeface.create(typeface, paint.typeface?.style ?: Typeface.NORMAL)
        }
    }

    fun decodeOverlayBitmap(context: Context, item: OverlayTrackItem, timeMs: Long = 0L): Bitmap? {
        val uri = runCatching { Uri.parse(item.uriString) }.getOrNull() ?: return null
        val raw = runCatching {
            if (item.isVideo) {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(context, uri)
                    r.getFrameAtTime((timeMs.coerceAtLeast(0L)) * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: r.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } finally {
                    runCatching { r.release() }
                }
            } else {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }
        }.getOrNull() ?: return null

        return OverlayMatteProcessor.processBitmapMatte(
            src = raw,
            autoRemoveBg = item.autoRemoveBg,
            chromaEnabled = item.chromaEnabled,
            chromaColorArgb = item.chromaColorArgb,
            chromaIntensity = item.chromaIntensity,
            chromaShadow = item.chromaShadow,
            opacity = item.opacity,
        )
    }
}
