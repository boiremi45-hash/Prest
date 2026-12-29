package com.example.domain.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.opengl.GLES20
import android.util.Log
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.example.data.model.AdjustSettings
import com.example.data.model.AnimationSettings
import com.example.data.model.CcPreset
import com.example.data.model.CcTrackItem
import com.example.data.model.ClipAnimationType
import com.example.data.model.KeyframeEvaluator
import com.example.data.model.KeyframeNode
import com.example.data.model.MaskShape
import com.example.data.model.MotionBlurSettings
import com.example.data.model.TransformSettings
import com.example.data.model.TransitionType
import com.example.data.model.VideoEffectLayer
import com.example.domain.cc.CcLayerEvaluator
import com.example.domain.cc.EvaluatedCcFrame
import kotlin.math.abs

object ExportEffectWarningTracker {
    private val skippedEffects = linkedSetOf<String>()

    @Synchronized
    fun reset() {
        skippedEffects.clear()
    }

    @Synchronized
    fun recordSkippedEffect(name: String) {
        val clean = name.trim().ifBlank { "Effect" }
        skippedEffects.add(clean)
    }

    @Synchronized
    fun drainWarnings(): String? {
        if (skippedEffects.isEmpty()) return null
        val summary = "Skipped ${skippedEffects.joinToString(", ")} on unsupported frame(s)."
        skippedEffects.clear()
        return summary
    }
}

data class TimedTransitionWindow(
    val boundaryMs: Long,
    val type: TransitionType,
    val durationMs: Long,
)

data class CapCutGhostWindow(
    val cutMs: Long,
    val halfWindowMs: Long = 400L,
    val amount: Float = 35f,
    val speed: Float = 60f,
    val rotateDeg: Float = 15f,
)

data class LunaShaderParams(
    val bypass: Boolean = false,
    val adjust: AdjustSettings = AdjustSettings(),
    val presetBrightness: Float = 0f,
    val presetExposure: Float = 0f,
    val presetContrast: Float = 0f,
    val presetSaturation: Float = 0f,
    val presetHueDeg: Float = 0f,
    val presetTemperature: Float = 0f,
    val presetTint: Float = 0f,
    val presetVignette: Float = 0f,
    val presetGlow: Float = 0f,
    val presetGrain: Float = 0f,
    val presetBlur: Float = 0f,
    val effectLayers: List<VideoEffectLayer> = emptyList(),
    val keyframes: List<KeyframeNode> = emptyList(),
    val baseTransform: TransformSettings = TransformSettings(),
    val baseOpacity: Float = 1f,
    val maskShape: MaskShape = MaskShape.NONE,
    val maskFeather: Float = 0.08f,
    val maskInvert: Boolean = false,
    val maskScale: Float = 0.72f,
    val motionBlur: MotionBlurSettings = MotionBlurSettings(),
    val clipDurationMs: Long = 8_000L,
    val animation: AnimationSettings = AnimationSettings(),
    val transitions: List<TimedTransitionWindow> = emptyList(),
    val capcutGhostWindows: List<CapCutGhostWindow> = emptyList(),
    val opacityScale: Float = 1f,
    val timelineOffsetMs: Long = 0L,
    val cutFlashPunchOnStart: Boolean = false,
    val useChainPasses: Boolean = true,
    val removeBackground: Boolean = false,
    val depthAmount: Float = 0f,
    val bones: List<com.example.data.model.RigBone> = emptyList(),
    val ccEnabled: Boolean = true,
    val ccTracks: List<CcTrackItem> = emptyList(),
    val fallbackCcPreset: CcPreset = CcPreset(),
    val fallbackCcIntensity: Float = 1f,
    val previewSpeedFactor: Float = 1f,
    val ffxPreset: com.example.domain.ffx.FfxPreset? = null,
)

@UnstableApi
class LunaGlEffect(
    private val paramsProvider: () -> LunaShaderParams,
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return LunaShaderProgram(useHdr = useHdr, paramsProvider = paramsProvider)
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false
}

@UnstableApi
private class LunaShaderProgram(
    useHdr: Boolean,
    private val paramsProvider: () -> LunaShaderParams,
) : BaseGlShaderProgram(useHdr, 1) {

    private var glProgram: GlProgram? = null
    private var passthroughProgram: GlProgram? = null
    private var width = 1
    private var height = 1

    // Clean 3-previous-frame ring buffer (never stores recursive output -> zero purple smear)
    private val prevTexIds = IntArray(3)
    private val prevValid = BooleanArray(3)
    private var ringWriteIdx = 0
    private var ringTexW = 0
    private var ringTexH = 0
    private var copyFboId = 0
    private var lastPtsUs = Long.MIN_VALUE
    private var frameCounter = 0

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        width = inputWidth.coerceAtLeast(1)
        height = inputHeight.coerceAtLeast(1)
        runCatching { ensureRingBuffer(width, height) }
        if (passthroughProgram == null) {
            runCatching {
                passthroughProgram = GlProgram(VERTEX_SHADER, PASSTHROUGH_FRAGMENT_SHADER).apply {
                    setBufferAttribute(
                        "aFramePosition",
                        GlUtil.getNormalizedCoordinateBounds(),
                        GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
                    )
                }
            }.onFailure { e ->
                Log.e("LunaGlEffect", "Passthrough program compile failed", e)
            }
        }
        if (glProgram == null) {
            try {
                glProgram = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER).apply {
                    setBufferAttribute(
                        "aFramePosition",
                        GlUtil.getNormalizedCoordinateBounds(),
                        GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
                    )
                }
            } catch (e: Exception) {
                Log.e("LunaGlEffect", "Main effect shader compile failed; falling back to passthrough", e)
                ExportEffectWarningTracker.recordSkippedEffect("Base Effect Shader")
                glProgram = null
            }
        }
        return Size(width, height)
    }

    private fun ensureRingBuffer(w: Int, h: Int) {
        if (ringTexW == w && ringTexH == h && prevTexIds.all { it != 0 } && copyFboId != 0) {
            return
        }
        deleteRingResources()
        val fbos = IntArray(1)
        GLES20.glGenFramebuffers(1, fbos, 0)
        copyFboId = fbos[0]

        GLES20.glGenTextures(3, prevTexIds, 0)
        for (i in 0 until 3) {
            val tid = prevTexIds[i]
            if (tid != 0) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tid)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexImage2D(
                    GLES20.GL_TEXTURE_2D,
                    0,
                    GLES20.GL_RGBA,
                    w,
                    h,
                    0,
                    GLES20.GL_RGBA,
                    GLES20.GL_UNSIGNED_BYTE,
                    null,
                )
            }
            prevValid[i] = false
        }
        ringTexW = w
        ringTexH = h
        ringWriteIdx = 0
    }

    private fun deleteRingResources() {
        if (prevTexIds.any { it != 0 }) {
            runCatching { GLES20.glDeleteTextures(3, prevTexIds, 0) }
            for (i in 0 until 3) {
                prevTexIds[i] = 0
                prevValid[i] = false
            }
        }
        if (copyFboId != 0) {
            runCatching { GLES20.glDeleteFramebuffers(1, intArrayOf(copyFboId), 0) }
            copyFboId = 0
        }
        ringTexW = 0
        ringTexH = 0
    }

    private fun drawPassthrough(inputTexId: Int) {
        val copyProg = passthroughProgram ?: return
        runCatching {
            copyProg.use()
            copyProg.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            copyProg.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }.onFailure { err ->
            Log.e("LunaGlEffect", "Passthrough fallback draw error", err)
        }
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        frameCounter++
        val program = glProgram
        if (program == null) {
            drawPassthrough(inputTexId)
            return
        }
        val params = paramsProvider()
        val speedScale = params.previewSpeedFactor.coerceIn(0.1f, 20f).toDouble()
        val effectiveTimeUs = (presentationTimeUs.toDouble() / speedScale).toLong().coerceAtLeast(0L)
        val timeMs = (effectiveTimeUs / 1_000L).coerceAtLeast(0L)
        val tSec = (effectiveTimeUs / 1_000_000.0).toFloat()

        val evaluated = KeyframeEvaluator.evaluate(
            keyframes = params.keyframes,
            localTimeMs = timeMs,
            baseTransform = params.baseTransform,
            baseOpacity = params.baseOpacity,
            baseAdjust = params.adjust,
            baseFilterIntensity = 1f,
        )

        val timelineMs = (timeMs + params.timelineOffsetMs).coerceAtLeast(0L)
        val activeFx = if (params.bypass) {
            null
        } else {
            params.effectLayers.lastOrNull { fx ->
                val key = fx.resolvedShaderKey()
                val allowedInBase = if (params.useChainPasses) {
                    fx.isEnabled && key == "delay_glitch"
                } else {
                    fx.isEnabled && fx.type.code in 1..13
                }
                if (!allowedInBase) return@lastOrNull false
                val hasNextContiguous = params.effectLayers.any { other ->
                    other.id != fx.id && abs(other.startMs - fx.endMs) <= 20L
                }
                com.example.data.model.isTimelineItemActiveAt(
                    startMs = fx.startMs,
                    endMs = fx.endMs,
                    playheadMs = timelineMs,
                    hasNextContiguous = hasNextContiguous,
                )
            }
        }

        // Exact 0.8s CapCut/LUNA Cut ghost window (+/- 400ms around cut seam, smooth bell fade in/out)
        var ghostEnv = 0f
        var ghostAmt = 35f
        var ghostSpd = 60f
        var ghostRotDeg = 15f
        var shouldWarmRing = activeFx?.type?.code == 13
        if (!params.bypass && params.capcutGhostWindows.isNotEmpty()) {
            for (gw in params.capcutGhostWindows) {
                val half = gw.halfWindowMs.coerceIn(200L, 600L)
                val dist = abs(timelineMs - gw.cutMs)
                if (dist <= half + 220L) {
                    shouldWarmRing = true
                }
                if (dist <= half) {
                    val u = (1f - (dist.toFloat() / half.toFloat())).coerceIn(0f, 1f)
                    val bell = u * u * (3f - 2f * u)
                    if (bell > ghostEnv) {
                        ghostEnv = bell
                        ghostAmt = gw.amount.coerceIn(0f, 100f)
                        ghostSpd = gw.speed.coerceIn(0f, 100f)
                        ghostRotDeg = gw.rotateDeg.coerceIn(-20f, 20f)
                    }
                }
            }
        }

        // Animation state evaluated at presentation timestamp
        var animCode = 0
        var animProg = 0f
        if (!params.bypass) {
            val anim = params.animation
            val inDurMs = (anim.inDurationSec * 1000f).toLong().coerceAtLeast(100L)
            val outDurMs = (anim.outDurationSec * 1000f).toLong().coerceAtLeast(100L)
            val comboDurMs = (anim.comboDurationSec * 1000f).toLong().coerceAtLeast(100L)
            when {
                anim.inType != ClipAnimationType.NONE && timeMs <= inDurMs -> {
                    animCode = anim.inType.code
                    animProg = (timeMs.toFloat() / inDurMs.toFloat()).coerceIn(0f, 1f)
                }
                anim.outType != ClipAnimationType.NONE &&
                    params.clipDurationMs > outDurMs &&
                    timeMs >= (params.clipDurationMs - outDurMs) -> {
                    animCode = anim.outType.code
                    animProg = 1f - ((timeMs - (params.clipDurationMs - outDurMs)).toFloat() / outDurMs.toFloat()).coerceIn(0f, 1f)
                }
                anim.comboType != ClipAnimationType.NONE && timeMs <= comboDurMs -> {
                    animCode = anim.comboType.code
                    animProg = (timeMs.toFloat() / comboDurMs.toFloat()).coerceIn(0f, 1f)
                }
            }
        }

        // Transition state across clip cut boundaries
        var transCode = 0
        var transProg = 0f
        if (!params.bypass) {
            for (tr in params.transitions) {
                val half = (tr.durationMs / 2L).coerceAtLeast(50L)
                if (tr.type != TransitionType.NONE &&
                    timelineMs >= tr.boundaryMs - half &&
                    timelineMs <= tr.boundaryMs + half
                ) {
                    transCode = tr.type.code
                    val dist = abs(timelineMs - tr.boundaryMs).toFloat() / half.toFloat()
                    val linear = (1f - dist).coerceIn(0f, 1f)
                    transProg = linear * linear * (3f - 2f * linear)
                    break
                }
            }
        }
        var cutFlashAmt = 0f
        if (!params.bypass && params.cutFlashPunchOnStart && timeMs in 0L..55L) {
            cutFlashAmt = (1f - (timeMs / 55f)).coerceIn(0f, 1f)
        }

        // Invalidate previous-frame ring on seek/discontinuity (>180ms jump or scrub restart)
        if (lastPtsUs == Long.MIN_VALUE || abs(presentationTimeUs - lastPtsUs) > 180_000L) {
            for (i in 0 until 3) prevValid[i] = false
        }
        lastPtsUs = presentationTimeUs

        val slotMinus1 = (ringWriteIdx + 2) % 3
        val slotMinus2 = (ringWriteIdx + 1) % 3
        val slotMinus3 = ringWriteIdx

        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            val tex1 = if (prevValid[slotMinus1] && prevTexIds[slotMinus1] != 0) prevTexIds[slotMinus1] else inputTexId
            val tex2 = if (prevValid[slotMinus2] && prevTexIds[slotMinus2] != 0) prevTexIds[slotMinus2] else tex1
            val tex3 = if (prevValid[slotMinus3] && prevTexIds[slotMinus3] != 0) prevTexIds[slotMinus3] else tex2

            program.setSamplerTexIdUniform("uPrevTex1", tex1, 1)
            program.setSamplerTexIdUniform("uPrevTex2", tex2, 2)
            program.setSamplerTexIdUniform("uPrevTex3", tex3, 3)
            program.setFloatUniform("uPrevValid1", if (prevValid[slotMinus1] && prevTexIds[slotMinus1] != 0) 1f else 0f)
            program.setFloatUniform("uPrevValid2", if (prevValid[slotMinus2] && prevTexIds[slotMinus2] != 0) 1f else 0f)
            program.setFloatUniform("uPrevValid3", if (prevValid[slotMinus3] && prevTexIds[slotMinus3] != 0) 1f else 0f)

            program.setFloatUniform("uTimeSec", tSec)
            program.setFloatsUniform("uTexelSize", floatArrayOf(1f / width, 1f / height))
            program.setFloatUniform("uBypass", if (params.bypass) 1f else 0f)

            val ccEval: EvaluatedCcFrame = if (!params.ccEnabled) {
                EvaluatedCcFrame()
            } else if (params.ccTracks.isNotEmpty() || params.fallbackCcPreset.hasAnyVisualEffect()) {
                CcLayerEvaluator.evaluateTracks(
                    ccTracks = params.ccTracks,
                    fallbackPreset = params.fallbackCcPreset.takeIf { it.hasAnyVisualEffect() },
                    fallbackIntensity = params.fallbackCcIntensity,
                    timelineMs = timelineMs,
                )
            } else {
                EvaluatedCcFrame(
                    exposure = params.presetExposure,
                    brightness = params.presetBrightness,
                    contrast = params.presetContrast,
                    saturation = params.presetSaturation,
                    hueDeg = params.presetHueDeg,
                    temperature = params.presetTemperature,
                    tint = params.presetTint,
                    vignette = params.presetVignette,
                    glow = params.presetGlow,
                    grain = params.presetGrain,
                    blur = params.presetBlur,
                )
            }

            val bright = ((evaluated.brightness / 50f) * 0.45f + ccEval.brightness * 0.42f).coerceIn(-0.95f, 0.95f)
            val expStops = ccEval.exposure.coerceIn(-2.0f, 2.0f)
            val contr = (1f + (evaluated.contrast / 50f) * 0.65f + ccEval.contrast * 0.65f).coerceIn(0.25f, 2.4f)
            val sat = (1f + (evaluated.saturation / 50f) * 0.9f + (ccEval.saturation / 100f)).coerceIn(0f, 2.8f)
            val hueRad = ((params.adjust.hue / 50f) * 0.9f + ccEval.hueDeg * 0.01745f)
            val temp = (params.adjust.temp / 50f * 0.35f + ccEval.temperature * 0.35f).coerceIn(-0.8f, 0.8f)
            val sharpenAmt = ((params.adjust.sharpen / 100f) * 1.4f + (params.adjust.clarity / 50f) * 0.65f + ccEval.sharpen * 1.25f).coerceIn(-0.5f, 2.5f)
            val vignetteAmt = ((params.adjust.vignette / 50f) + ccEval.vignette).coerceIn(-0.8f, 1.3f)
            val grainAmt = ((params.adjust.grain / 100f) * 0.22f + ccEval.grain * 0.16f).coerceIn(0f, 0.38f)

            program.setFloatUniform("uBrightness", bright)
            program.setFloatUniform("uExposure", expStops)
            program.setFloatUniform("uContrast", contr)
            program.setFloatUniform("uSaturation", sat)
            program.setFloatUniform("uHueRad", hueRad)
            program.setFloatUniform("uTemp", temp)
            program.setFloatUniform("uTint", ccEval.tint.coerceIn(-0.8f, 0.8f))
            program.setFloatUniform("uHighlights", ccEval.highlights.coerceIn(-1f, 1f))
            program.setFloatUniform("uShadows", ccEval.shadows.coerceIn(-1f, 1f))
            program.setFloatUniform("uWhites", ccEval.whites.coerceIn(-1f, 1f))
            program.setFloatUniform("uBlacks", ccEval.blacks.coerceIn(-1f, 1f))
            program.setFloatUniform("uGamma", ccEval.gamma.coerceIn(0.25f, 3.0f))
            program.setFloatUniform("uVibrance", ccEval.vibrance.coerceIn(-1f, 1f))
            program.setFloatUniform("uSharpen", sharpenAmt)
            program.setFloatUniform("uVignette", vignetteAmt)
            program.setFloatUniform("uGrain", grainAmt)
            program.setFloatUniform("uGlow", ccEval.glow.coerceIn(0f, 1.2f))
            program.setFloatUniform("uPresetBlur", ccEval.blur.coerceIn(0f, 25f))
            program.setFloatUniform("uChromatic", ccEval.chromaticAberration.coerceIn(0f, 1f))
            program.setFloatUniform("uGradientAmt", ccEval.gradientAmount.coerceIn(0f, 1f))
            program.setFloatsUniform("uGradientColor", floatArrayOf(ccEval.gradientColorR, ccEval.gradientColorG, ccEval.gradientColorB))
            program.setFloatUniform("uOpacity", (evaluated.opacity * params.opacityScale).coerceIn(0.05f, 1f))

            program.setIntUniform("uEffectCode", activeFx?.type?.code ?: 0)
            program.setFloatUniform("uEffectIntensity", activeFx?.intensity ?: 0f)
            program.setFloatUniform("uDelaySpeed", ((activeFx?.speed ?: 60f) / 100f).coerceIn(0f, 1f))
            program.setFloatUniform("uDelayRotateRad", Math.toRadians((activeFx?.rotateDeg ?: 15f).coerceIn(-20f, 20f).toDouble()).toFloat())

            program.setFloatUniform("uGhostEnv", ghostEnv)
            program.setFloatUniform("uGhostAmount", ghostAmt)
            program.setFloatUniform("uGhostSpeed", ghostSpd)
            program.setFloatUniform("uGhostRotateRad", Math.toRadians(ghostRotDeg.toDouble()).toFloat())

            program.setIntUniform("uMaskCode", if (params.bypass) 0 else params.maskShape.code)
            program.setFloatUniform("uMaskScale", params.maskScale.coerceIn(0.15f, 1.4f))
            program.setFloatUniform("uMaskFeather", params.maskFeather.coerceIn(0.01f, 0.45f))
            program.setFloatUniform("uMaskInvert", if (params.maskInvert) 1f else 0f)

            val mb = if (!params.bypass && params.motionBlur.enabled) params.motionBlur.blurAmount else 0f
            program.setFloatUniform("uMotionBlur", mb)
            program.setIntUniform("uAnimCode", animCode)
            program.setFloatUniform("uAnimProg", animProg)
            program.setIntUniform("uTransCode", transCode)
            program.setFloatUniform("uTransProg", transProg)
            program.setFloatUniform("uCutFlash", cutFlashAmt)

            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            // Store clean inputTexId frame (not the processed output!) into the 3-frame ring buffer
            if (!params.bypass && shouldWarmRing && copyFboId != 0 && prevTexIds[ringWriteIdx] != 0) {
                captureCleanInputFrameToRing(inputTexId, ringWriteIdx)
            } else if (!shouldWarmRing) {
                for (i in 0 until 3) prevValid[i] = false
            }

            if (frameCounter % 30 == 0) {
                if (!shouldWarmRing) {
                    for (i in 0 until 3) prevValid[i] = false
                }
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            }

            val glErr = GLES20.glGetError()
            if (glErr != GLES20.GL_NO_ERROR) {
                Log.w("LunaGlEffect", "Cleared GL error 0x${Integer.toHexString(glErr)} on frame $frameCounter")
            }
        } catch (e: Exception) {
            val failedLabel = activeFx?.name?.ifBlank { activeFx.type.label } ?: "Base Effect"
            Log.e("LunaGlEffect", "Effect '$failedLabel' failed on frame $frameCounter; skipping for frame", e)
            ExportEffectWarningTracker.recordSkippedEffect(failedLabel)
            drawPassthrough(inputTexId)
        }
    }

    private fun captureCleanInputFrameToRing(inputTexId: Int, targetSlot: Int) {
        val copyProg = passthroughProgram ?: return
        val savedFbo = IntArray(1)
        val savedViewport = IntArray(4)
        runCatching {
            GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, savedFbo, 0)
            GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, savedViewport, 0)

            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, copyFboId)
            GLES20.glFramebufferTexture2D(
                GLES20.GL_FRAMEBUFFER,
                GLES20.GL_COLOR_ATTACHMENT0,
                GLES20.GL_TEXTURE_2D,
                prevTexIds[targetSlot],
                0,
            )
            if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE) {
                GLES20.glViewport(0, 0, width, height)
                copyProg.use()
                copyProg.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
                copyProg.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                prevValid[targetSlot] = true
                ringWriteIdx = (targetSlot + 1) % 3
            }
        }
        runCatching {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, savedFbo[0])
            GLES20.glViewport(savedViewport[0], savedViewport[1], savedViewport[2], savedViewport[3])
        }
    }

    override fun release() {
        super.release()
        try {
            deleteRingResources()
            passthroughProgram?.delete()
            glProgram?.delete()
        } catch (_: Exception) {
        }
        passthroughProgram = null
        glProgram = null
    }

    private companion object {
        const val VERTEX_SHADER = """
attribute vec4 aFramePosition;
varying vec2 vTexSamplingCoord;
void main() {
    gl_Position = aFramePosition;
    vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
}
"""

        const val PASSTHROUGH_FRAGMENT_SHADER = """
precision mediump float;
uniform sampler2D uTexSampler;
varying vec2 vTexSamplingCoord;
void main() {
    gl_FragColor = texture2D(uTexSampler, vTexSamplingCoord);
}
"""

        const val FRAGMENT_SHADER = """
precision mediump float;
uniform sampler2D uTexSampler;
uniform sampler2D uPrevTex1;
uniform sampler2D uPrevTex2;
uniform sampler2D uPrevTex3;
uniform float uPrevValid1;
uniform float uPrevValid2;
uniform float uPrevValid3;
uniform float uTimeSec;
uniform vec2 uTexelSize;
uniform float uBypass;

uniform float uBrightness;
uniform float uExposure;
uniform float uContrast;
uniform float uSaturation;
uniform float uHueRad;
uniform float uTemp;
uniform float uTint;
uniform float uHighlights;
uniform float uShadows;
uniform float uWhites;
uniform float uBlacks;
uniform float uGamma;
uniform float uVibrance;
uniform float uSharpen;
uniform float uVignette;
uniform float uGrain;
uniform float uGlow;
uniform float uPresetBlur;
uniform float uChromatic;
uniform float uGradientAmt;
uniform vec3 uGradientColor;
uniform float uOpacity;

uniform int uEffectCode;
uniform float uEffectIntensity;
uniform float uDelaySpeed;
uniform float uDelayRotateRad;

uniform float uGhostEnv;
uniform float uGhostAmount;
uniform float uGhostSpeed;
uniform float uGhostRotateRad;

uniform int uMaskCode;
uniform float uMaskScale;
uniform float uMaskFeather;
uniform float uMaskInvert;

uniform float uMotionBlur;
uniform int uAnimCode;
uniform float uAnimProg;
uniform int uTransCode;
uniform float uTransProg;
uniform float uCutFlash;

varying vec2 vTexSamplingCoord;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

vec3 shiftHue(vec3 col, float angle) {
    const vec3 k = vec3(0.57735, 0.57735, 0.57735);
    float cosAngle = cos(angle);
    return col * cosAngle + cross(k, col) * sin(angle) + k * dot(k, col) * (1.0 - cosAngle);
}

vec2 rotateEchoUv(vec2 uv, float angleRad, vec2 shift) {
    vec2 c = uv - 0.5;
    float ca = cos(angleRad);
    float sa = sin(angleRad);
    vec2 rot = vec2(c.x * ca - c.y * sa, c.x * sa + c.y * ca) + 0.5;
    return clamp(rot + shift, 0.001, 0.999);
}

void main() {
    vec2 uv = vTexSamplingCoord;
    if (uBypass > 0.5) {
        gl_FragColor = texture2D(uTexSampler, uv);
        return;
    }

    vec2 sampleUv = uv;

    // 1. Animation spatial distortion
    float animAlpha = 1.0;
    if (uAnimCode == 2) { // Stretched In
        float p = clamp(uAnimProg, 0.05, 1.0);
        sampleUv.x = (sampleUv.x - 0.5) / p + 0.5;
    } else if (uAnimCode == 4) { // Fade Aside
        float p = 1.0 - uAnimProg;
        sampleUv.x -= p * 0.45;
        animAlpha = uAnimProg;
    } else if (uAnimCode == 7) { // Glitch
        float jitter = (1.0 - uAnimProg) * 0.06 * sin(uv.y * 48.0 + uTimeSec * 40.0);
        sampleUv.x += jitter;
    }

    // 2. Transition spatial distortion
    if (uTransCode == 2) { // Glitch Split
        float splitOff = uTransProg * 0.09 * (step(0.5, fract(uv.y * 5.0)) * 2.0 - 1.0);
        sampleUv.x += splitOff;
    } else if (uTransCode == 5) { // Light Twist
        vec2 c = sampleUv - 0.5;
        float r = length(c);
        float a = uTransProg * 1.4 * (1.0 - r);
        float ca = cos(a);
        float sa = sin(a);
        sampleUv = vec2(c.x * ca - c.y * sa, c.x * sa + c.y * ca) + 0.5;
    } else if (uTransCode == 6) { // Scanline Glitch
        sampleUv.x += uTransProg * 0.05 * sin(uv.y * 120.0 + uTimeSec * 30.0);
    } else if (uTransCode == 7) { // Pulse Fade
        sampleUv = (sampleUv - 0.5) * (1.0 - uTransProg * 0.22) + 0.5;
    } else if (uTransCode == 8) { // Stretch Left (smooth directional whip left)
        float stretch = uTransProg * 0.28;
        sampleUv.x = clamp((sampleUv.x + stretch * 0.45) / (1.0 + stretch * 0.25), 0.001, 0.999);
    }

    // 3. VFX Coordinate transforms (Matrix Panels=1, Photo Strip=6, Tracking Glitch=12)
    float fxI = clamp(uEffectIntensity, 0.0, 1.0);
    if (uEffectCode == 1) { // Matrix Panels (3x3 tile + subtle parallax)
        float tileMix = step(0.15, fxI);
        vec2 tiled = fract(sampleUv * (1.0 + floor(fxI * 2.0 + 1.0)));
        sampleUv = mix(sampleUv, tiled, tileMix);
    } else if (uEffectCode == 6) { // Photo Strip (3 vertical panels)
        sampleUv = vec2(sampleUv.x, fract(sampleUv.y * 3.0));
    } else if (uEffectCode == 12) { // Tracking Glitch
        float band = step(0.82 - fxI * 0.35, sin(uv.y * 22.0 + uTimeSec * 12.0));
        sampleUv.x += band * 0.06 * fxI * sin(uTimeSec * 55.0);
    }

    vec4 baseSample = texture2D(uTexSampler, clamp(sampleUv, 0.001, 0.999));
    vec3 color = baseSample.rgb;

    // 4. Blur Effect (code=3) or Motion Blur
    if (uEffectCode == 3 && fxI > 0.02) {
        vec2 d = uTexelSize * (1.5 + fxI * 7.5);
        vec3 acc = color;
        acc += texture2D(uTexSampler, clamp(sampleUv + vec2(d.x, 0.0), 0.001, 0.999)).rgb;
        acc += texture2D(uTexSampler, clamp(sampleUv - vec2(d.x, 0.0), 0.001, 0.999)).rgb;
        acc += texture2D(uTexSampler, clamp(sampleUv + vec2(0.0, d.y), 0.001, 0.999)).rgb;
        acc += texture2D(uTexSampler, clamp(sampleUv - vec2(0.0, d.y), 0.001, 0.999)).rgb;
        acc += texture2D(uTexSampler, clamp(sampleUv + vec2(d.x, d.y), 0.001, 0.999)).rgb;
        acc += texture2D(uTexSampler, clamp(sampleUv + vec2(-d.x, d.y), 0.001, 0.999)).rgb;
        color = acc / 7.0;
    } else if (uPresetBlur > 0.15) {
        vec2 d = uTexelSize * (0.6 + uPresetBlur * 0.42);
        vec3 acc = color;
        acc += texture2D(uTexSampler, clamp(sampleUv + vec2(d.x, 0.0), 0.001, 0.999)).rgb;
        acc += texture2D(uTexSampler, clamp(sampleUv - vec2(d.x, 0.0), 0.001, 0.999)).rgb;
        acc += texture2D(uTexSampler, clamp(sampleUv + vec2(0.0, d.y), 0.001, 0.999)).rgb;
        acc += texture2D(uTexSampler, clamp(sampleUv - vec2(0.0, d.y), 0.001, 0.999)).rgb;
        acc += texture2D(uTexSampler, clamp(sampleUv + vec2(d.x, d.y), 0.001, 0.999)).rgb;
        acc += texture2D(uTexSampler, clamp(sampleUv + vec2(-d.x, d.y), 0.001, 0.999)).rgb;
        color = acc / 7.0;
    } else if (uMotionBlur > 0.02) {
        vec2 mbStep = vec2(uMotionBlur * 0.015, uMotionBlur * 0.005);
        vec3 mbAcc = color;
        mbAcc += texture2D(uTexSampler, clamp(sampleUv + mbStep, 0.001, 0.999)).rgb;
        mbAcc += texture2D(uTexSampler, clamp(sampleUv - mbStep, 0.001, 0.999)).rgb;
        mbAcc += texture2D(uTexSampler, clamp(sampleUv + mbStep * 2.0, 0.001, 0.999)).rgb;
        mbAcc += texture2D(uTexSampler, clamp(sampleUv - mbStep * 2.0, 0.001, 0.999)).rgb;
        color = mbAcc / 5.0;
    }

    // 5. Sharpen & Clarity
    if (abs(uSharpen) > 0.02) {
        vec3 n = texture2D(uTexSampler, clamp(sampleUv + vec2(0.0, uTexelSize.y), 0.001, 0.999)).rgb;
        vec3 s = texture2D(uTexSampler, clamp(sampleUv - vec2(0.0, uTexelSize.y), 0.001, 0.999)).rgb;
        vec3 e = texture2D(uTexSampler, clamp(sampleUv + vec2(uTexelSize.x, 0.0), 0.001, 0.999)).rgb;
        vec3 w = texture2D(uTexSampler, clamp(sampleUv - vec2(uTexelSize.x, 0.0), 0.001, 0.999)).rgb;
        vec3 blur4 = 0.25 * (n + s + e + w);
        color = clamp(color + (color - blur4) * uSharpen, 0.0, 1.0);
    }

    // 6. CapCut VFX Pixel Effects
    if (uEffectCode == 1) { // Matrix Panels tint + grid border
        vec2 cell = fract(uv * 3.0);
        float border = step(0.95, max(cell.x, cell.y)) + step(min(cell.x, cell.y), 0.04);
        color = mix(color, vec3(color.r * 0.65, color.g * 1.18, color.b * 0.85), fxI * 0.65);
        color += vec3(0.05, 0.85, 0.55) * border * fxI * 0.55;
    } else if (uEffectCode == 2) { // Analog Snow
        float snow = hash12(uv * 380.0 + vec2(floor(uTimeSec * 24.0) * 19.0, 7.0));
        float flake = step(0.89 - fxI * 0.14, snow);
        float scan = sin(uv.y * 220.0 + uTimeSec * 14.0) * 0.05 * fxI;
        color = clamp(color + vec3(flake * fxI * 0.85) + scan, 0.0, 1.0);
    } else if (uEffectCode == 4) { // Flash Copies (strobe ghost exposure)
        float beat = 0.5 + 0.5 * sin(uTimeSec * 16.0);
        vec3 ghost = texture2D(uTexSampler, clamp(sampleUv + vec2(0.02 * fxI, 0.0), 0.001, 0.999)).rgb;
        color = mix(color, max(color, ghost) * (1.0 + beat * 0.65), fxI * beat);
    } else if (uEffectCode == 5) { // Dreamland
        vec2 d = uTexelSize * 5.0;
        vec3 bloom = 0.5 * (
            texture2D(uTexSampler, clamp(sampleUv + d, 0.001, 0.999)).rgb +
            texture2D(uTexSampler, clamp(sampleUv - d, 0.001, 0.999)).rgb
        );
        color = mix(color, clamp(color * 0.85 + bloom * 0.45 + vec3(0.14, 0.05, 0.18), 0.0, 1.0), fxI * 0.85);
    } else if (uEffectCode == 6) { // Photo Strip dark border bars
        float edge = step(0.91, fract(uv.y * 3.0)) + step(fract(uv.y * 3.0), 0.07);
        float side = step(0.92, uv.x) + step(uv.x, 0.08);
        color = mix(color, vec3(0.06, 0.06, 0.08), clamp(edge + side, 0.0, 1.0) * fxI);
    } else if (uEffectCode == 7) { // Laser Grid
        vec2 g = fract(vec2(uv.x * 8.0 + uTimeSec * 0.6, uv.y * 8.0 - uTimeSec * 0.8));
        float line = smoothstep(0.92, 0.98, max(g.x, g.y));
        color += vec3(0.10, 0.92, 0.95) * line * fxI * 0.9;
    } else if (uEffectCode == 8) { // Neon Ray
        float sweep = abs(fract(uv.x + uv.y * 0.5 - uTimeSec * 0.55) - 0.5);
        float ray = smoothstep(0.14, 0.0, sweep);
        color += vec3(0.65, 0.25, 1.0) * ray * fxI * 0.9;
    } else if (uEffectCode == 9) { // Retro Rays
        vec2 rVec = uv - 0.5;
        float angle = (length(rVec) > 0.0001) ? atan(rVec.y, rVec.x) : 0.0;
        float rays = pow(max(0.5 + 0.5 * sin(angle * 10.0 + uTimeSec * 2.5), 0.0001), 3.0);
        vec3 shiftR = texture2D(uTexSampler, clamp(sampleUv + vec2(0.008 * fxI, 0.0), 0.001, 0.999)).rgb;
        color.r = shiftR.r;
        color += vec3(1.0, 0.52, 0.22) * rays * fxI * 0.45;
    } else if (uEffectCode == 10) { // LED Matrix
        vec2 cells = floor(uv * vec2(44.0, 26.0)) / vec2(44.0, 26.0);
        vec3 ledColor = texture2D(uTexSampler, clamp(cells, 0.001, 0.999)).rgb;
        vec2 local = fract(uv * vec2(44.0, 26.0)) - 0.5;
        float dotMask = smoothstep(0.46, 0.24, length(local));
        color = mix(color, ledColor * dotMask * 1.2, fxI);
    } else if (uEffectCode == 11) { // Golden Ray
        vec2 gVec = uv - vec2(0.5, 0.15);
        float dist = length(gVec);
        float sun = smoothstep(0.85, 0.0, dist);
        float ang = (dist > 0.0001) ? atan(gVec.y, gVec.x) : 0.0;
        float beams = 0.5 + 0.5 * sin(ang * 14.0 - uTimeSec * 1.6);
        color += vec3(1.0, 0.80, 0.32) * (sun * 0.45 + beams * sun * 0.45) * fxI;
    } else if (uEffectCode == 12) { // Tracking Glitch RGB split
        float rC = texture2D(uTexSampler, clamp(sampleUv + vec2(0.015 * fxI, 0.0), 0.001, 0.999)).r;
        float bC = texture2D(uTexSampler, clamp(sampleUv - vec2(0.015 * fxI, 0.0), 0.001, 0.999)).b;
        color = vec3(rC, color.g, bC);
    } else if (uEffectCode == 13 && fxI > 0.01 && uGhostEnv <= 0.005) { // Legacy Delay Glitch (clean echo, no purple smear)
        float spdNorm = clamp(uDelaySpeed, 0.0, 1.0);
        float trailStep = (0.006 + spdNorm * 0.012) * fxI;
        vec2 uv1 = rotateEchoUv(sampleUv, uDelayRotateRad * 0.35 * fxI, vec2(-trailStep, 0.0));
        vec2 uv2 = rotateEchoUv(sampleUv, uDelayRotateRad * 0.70 * fxI, vec2(-trailStep * 2.0, 0.0));
        vec2 uv3 = rotateEchoUv(sampleUv, uDelayRotateRad * 1.05 * fxI, vec2(-trailStep * 3.0, 0.0));
        vec3 f1 = (uPrevValid1 > 0.5) ? texture2D(uPrevTex1, uv1).rgb : texture2D(uTexSampler, uv1).rgb;
        vec3 f2 = (uPrevValid2 > 0.5) ? texture2D(uPrevTex2, uv2).rgb : texture2D(uTexSampler, uv2).rgb;
        vec3 f3 = (uPrevValid3 > 0.5) ? texture2D(uPrevTex3, uv3).rgb : texture2D(uTexSampler, uv3).rgb;
        float w1 = 0.60 * fxI;
        float w2 = 0.30 * fxI;
        float w3 = 0.15 * fxI;
        color = (color + f1 * w1 + f2 * w2 + f3 * w3) / (1.0 + w1 + w2 + w3);
    }

    // 6b. LUNA Cut Ghost Echo (strictly inside 0.8s window: current + 3 previous frames @ 100%, 60%, 30%, 15% + subtle motion blur)
    if (uGhostEnv > 0.005) {
        float amtNorm = clamp(uGhostAmount / 100.0, 0.0, 1.0);
        float gScale = amtNorm * uGhostEnv;
        float spdNorm = clamp(uGhostSpeed / 100.0, 0.0, 1.0);
        float trailStep = (0.006 + spdNorm * 0.014) * uGhostEnv;
        float rotStep = uGhostRotateRad * uGhostEnv;

        vec2 uv1 = rotateEchoUv(sampleUv, rotStep * 0.35, vec2(-trailStep, 0.0));
        vec2 uv2 = rotateEchoUv(sampleUv, rotStep * 0.70, vec2(-trailStep * 2.0, 0.0));
        vec2 uv3 = rotateEchoUv(sampleUv, rotStep * 1.05, vec2(-trailStep * 3.0, 0.0));

        vec3 f1 = (uPrevValid1 > 0.5) ? texture2D(uPrevTex1, uv1).rgb : texture2D(uTexSampler, uv1).rgb;
        vec3 f2 = (uPrevValid2 > 0.5) ? texture2D(uPrevTex2, uv2).rgb : texture2D(uTexSampler, uv2).rgb;
        vec3 f3 = (uPrevValid3 > 0.5) ? texture2D(uPrevTex3, uv3).rgb : texture2D(uTexSampler, uv3).rgb;

        float w0 = 1.0;
        float w1 = 0.60 * gScale;
        float w2 = 0.30 * gScale;
        float w3 = 0.15 * gScale;
        vec3 echoComposite = (color * w0 + f1 * w1 + f2 * w2 + f3 * w3) / (w0 + w1 + w2 + w3);

        // Subtle directional motion blur along horizontal echo axis
        float blurTap = trailStep * 0.55 * gScale;
        vec3 dirBlur = (
            echoComposite +
            texture2D(uTexSampler, clamp(sampleUv + vec2(blurTap, 0.0), 0.001, 0.999)).rgb +
            texture2D(uTexSampler, clamp(sampleUv - vec2(blurTap, 0.0), 0.001, 0.999)).rgb
        ) / 3.0;
        color = mix(echoComposite, dirBlur, 0.32 * gScale);
    }

    // 7. Standard + Multi-Layer XML CC Color Grading
    if (uChromatic > 0.008) {
        float caShift = uChromatic * 0.012;
        float caR = texture2D(uTexSampler, clamp(sampleUv + vec2(caShift, 0.0), 0.001, 0.999)).r;
        float caB = texture2D(uTexSampler, clamp(sampleUv - vec2(caShift, 0.0), 0.001, 0.999)).b;
        color = mix(color, vec3(caR, color.g, caB), clamp(uChromatic * 0.9, 0.0, 1.0));
    }
    if (abs(uExposure) > 0.004) {
        color = clamp(color * pow(2.0, uExposure), 0.0, 1.5);
    }
    if (abs(uGamma - 1.0) > 0.01) {
        color = pow(max(color, vec3(0.0001)), vec3(1.0 / clamp(uGamma, 0.25, 3.0)));
    }
    color = color + vec3(uBrightness);
    if (abs(uShadows) > 0.005 || abs(uHighlights) > 0.005 || abs(uBlacks) > 0.005 || abs(uWhites) > 0.005) {
        float baseLuma = dot(clamp(color, 0.0, 1.0), vec3(0.299, 0.587, 0.114));
        float shMask = pow(clamp(1.0 - baseLuma, 0.0, 1.0), 1.6);
        float hiMask = pow(clamp(baseLuma, 0.0, 1.0), 1.6);
        float blMask = pow(clamp(1.0 - baseLuma, 0.0, 1.0), 2.2);
        float whMask = pow(clamp(baseLuma, 0.0, 1.0), 2.2);
        color += vec3(uShadows * 0.28 * shMask + uHighlights * 0.28 * hiMask + uBlacks * 0.18 * blMask + uWhites * 0.18 * whMask);
    }
    color = (color - 0.5) * uContrast + 0.5;
    float luma = dot(color, vec3(0.299, 0.587, 0.114));
    if (abs(uVibrance) > 0.005) {
        float mx = max(color.r, max(color.g, color.b));
        float mn = min(color.r, min(color.g, color.b));
        float curSat = clamp(mx - mn, 0.0, 1.0);
        float vibScale = 1.0 + uVibrance * (1.0 - curSat) * 0.85;
        color = mix(vec3(luma), color, clamp(vibScale, 0.0, 2.2));
    }
    color = mix(vec3(luma), color, uSaturation);
    if (abs(uHueRad) > 0.01) {
        color = shiftHue(color, uHueRad);
    }
    color.r += uTemp * 0.28 + uTint * 0.10;
    color.g -= uTint * 0.18;
    color.b -= uTemp * 0.28 - uTint * 0.10;
    if (uGradientAmt > 0.005) {
        float gradMix = uGradientAmt * (0.35 + 0.65 * (1.0 - uv.y));
        color = mix(color, uGradientColor, clamp(gradMix * 0.65, 0.0, 0.85));
    }
    if (uGlow > 0.01) {
        color += color * uGlow * 0.24;
    }

    // 8. Vignette & Grain
    if (abs(uVignette) > 0.01) {
        float dist = distance(uv, vec2(0.5));
        float vFactor = smoothstep(0.28, 0.86, dist);
        color *= clamp(1.0 - vFactor * uVignette * 0.78, 0.05, 1.8);
    }
    if (uGrain > 0.005) {
        float noise = hash12(uv * 420.0 + uTimeSec * 13.0) - 0.5;
        color += vec3(noise * uGrain);
    }

    // 9. Animations overlay (Trickling=1, LaserScan=3, Ghost=5, FluidBurn=6)
    if (uAnimCode == 1) { // Trickling
        float wave = smoothstep(uv.y - 0.08, uv.y + 0.08, uAnimProg);
        animAlpha = wave;
    } else if (uAnimCode == 3) { // Laser Scan
        float linePos = uAnimProg;
        float laser = smoothstep(0.035, 0.0, abs(uv.x - linePos));
        color = mix(vec3(0.0), color, step(uv.x, linePos));
        color += vec3(0.12, 0.95, 0.85) * laser;
    } else if (uAnimCode == 5) { // Ghost
        float off = (1.0 - uAnimProg) * 0.07;
        vec3 gCol = texture2D(uTexSampler, clamp(uv - vec2(off, 0.0), 0.001, 0.999)).rgb;
        color = mix(gCol, color, 0.6);
        animAlpha = clamp(uAnimProg * 1.15, 0.0, 1.0);
    } else if (uAnimCode == 6) { // Fluid Burn
        float burn = (1.0 - uAnimProg);
        color += vec3(1.0, 0.42, 0.12) * burn * 0.85;
        animAlpha = smoothstep(0.0, 0.35, uAnimProg);
    }

    // 10. Transition overlays (DreamyFlash=1, PumpkinDrop=3, SparklePops=4, PulseFade=7, StretchLeft=8)
    if (uTransCode == 1) { // Dreamy Flash
        color = mix(color, vec3(1.0, 0.96, 1.0), uTransProg * 0.92);
    } else if (uTransCode == 3) { // Pumpkin Drop
        color = mix(color, vec3(1.0, 0.52, 0.12), uTransProg * 0.55);
    } else if (uTransCode == 4) { // Sparkle Pops
        float sp = step(0.95, hash12(floor(uv * 28.0) + floor(uTimeSec * 12.0)));
        color += vec3(1.0, 0.95, 0.80) * sp * uTransProg * 1.4;
    } else if (uTransCode == 7) { // Pulse Fade
        color *= (1.0 - uTransProg * 0.85);
    } else if (uTransCode == 8) { // Stretch Left subtle directional motion blur (smooth opacity fade, no smear)
        float blurW = uTransProg * 0.028;
        vec3 sm = (
            color +
            texture2D(uTexSampler, clamp(sampleUv + vec2(blurW * 0.5, 0.0), 0.001, 0.999)).rgb +
            texture2D(uTexSampler, clamp(sampleUv + vec2(blurW, 0.0), 0.001, 0.999)).rgb
        ) / 3.0;
        color = mix(color, sm, uTransProg * 0.48);
    }

    // 10b. Crisp 0.05s white flash for back-to-back short reversed clips
    if (uCutFlash > 0.005) {
        color = mix(color, vec3(1.0, 1.0, 1.0), uCutFlash * 0.88);
    }

    // 11. Shape Masking (Split=1, Filmstrip=2, Circle=3, Rectangle=4, Heart=5, Star=6)
    float maskAlpha = 1.0;
    if (uMaskCode > 0) {
        vec2 p = (uv - 0.5) * vec2(1.777, 1.0); // aspect-corrected
        float sc = clamp(uMaskScale, 0.15, 1.4) * 0.5;
        float sdf = 0.0;
        if (uMaskCode == 1) { // Split
            sdf = abs(p.y) - sc * 0.8;
        } else if (uMaskCode == 2) { // Filmstrip
            sdf = abs(p.y) - sc * 0.55;
        } else if (uMaskCode == 3) { // Circle
            sdf = length(p) - sc;
        } else if (uMaskCode == 4) { // Rectangle
            vec2 dRect = abs(p) - vec2(sc * 1.35, sc * 0.82);
            sdf = length(max(dRect, 0.0)) + min(max(dRect.x, dRect.y), 0.0);
        } else if (uMaskCode == 5) { // Heart
            vec2 hp = p / max(sc * 1.15, 0.1);
            hp.y = -hp.y + 0.15;
            float a = hp.x * hp.x + (hp.y - sqrt(abs(hp.x)) * 0.65) * (hp.y - sqrt(abs(hp.x)) * 0.65);
            sdf = (a - 0.65) * 0.4;
        } else if (uMaskCode == 6) { // Star
            float rad = length(p);
            float ang = (rad > 0.0001) ? atan(p.y, p.x) : 0.0;
            float starR = sc * (0.68 + 0.32 * cos(ang * 5.0));
            sdf = rad - starR;
        }
        float inside = 1.0 - smoothstep(-uMaskFeather, uMaskFeather, sdf);
        maskAlpha = (uMaskInvert > 0.5) ? (1.0 - inside) : inside;
    }

    float finalAlpha = clamp(uOpacity * animAlpha * maskAlpha, 0.0, 1.0);
    gl_FragColor = vec4(clamp(color, 0.0, 1.0) * finalAlpha, finalAlpha);
}
"""
    }
}

/**
 * Applies Auto-Remove Background (luma/border backdrop matte) and/or Chroma Key color removal
 * cleanly on static or frame-sampled overlay Bitmaps for GPU OverlayEffect composition.
 */
object OverlayMatteProcessor {
    fun processBitmapMatte(
        src: Bitmap,
        autoRemoveBg: Boolean,
        chromaEnabled: Boolean,
        chromaColorArgb: Long,
        chromaIntensity: Float,
        chromaShadow: Float,
        opacity: Float,
    ): Bitmap {
        val w = src.width.coerceAtMost(720).coerceAtLeast(1)
        val h = src.height.coerceAtMost(720).coerceAtLeast(1)
        val scaled = if (src.width != w || src.height != h) {
            Bitmap.createScaledBitmap(src, w, h, true)
        } else {
            src.copy(Bitmap.Config.ARGB_8888, true)
        }
        if (!autoRemoveBg && !chromaEnabled && opacity >= 0.99f) {
            return scaled
        }

        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)

        val keyColor = if (autoRemoveBg && !chromaEnabled) {
            // Sample average corner backdrop color for automatic subject cutout
            pixels[0]
        } else {
            chromaColorArgb.toInt()
        }
        val kr = Color.red(keyColor) / 255f
        val kg = Color.green(keyColor) / 255f
        val kb = Color.blue(keyColor) / 255f
        val threshold = (if (autoRemoveBg) 0.28f else chromaIntensity.coerceIn(0.05f, 0.85f))
        val softness = (0.08f + chromaShadow * 0.25f).coerceIn(0.04f, 0.4f)

        for (i in pixels.indices) {
            val c = pixels[i]
            val a = Color.alpha(c) / 255f
            val r = Color.red(c) / 255f
            val g = Color.green(c) / 255f
            val b = Color.blue(c) / 255f

            var matte = 1f
            if (autoRemoveBg || chromaEnabled) {
                val dr = r - kr
                val dg = g - kg
                val db = b - kb
                val dist = kotlin.math.sqrt((dr * dr + dg * dg + db * db).toDouble()).toFloat()
                matte = ((dist - threshold * 0.7f) / softness).coerceIn(0f, 1f)
                // Edge feather protection toward image center for Auto Remove BG
                if (autoRemoveBg) {
                    val x = (i % w) / w.toFloat() - 0.5f
                    val y = (i / w) / h.toFloat() - 0.5f
                    val radial = kotlin.math.sqrt((x * x + y * y).toDouble()).toFloat()
                    if (radial < 0.22f) {
                        matte = maxOf(matte, 0.88f)
                    }
                }
            }
            val finalA = ((a * matte * opacity) * 255f).toInt().coerceIn(0, 255)
            pixels[i] = Color.argb(finalA, (r * 255f).toInt(), (g * 255f).toInt(), (b * 255f).toInt())
        }
        scaled.setPixels(pixels, 0, w, 0, 0, w, h)
        return scaled
    }
}
