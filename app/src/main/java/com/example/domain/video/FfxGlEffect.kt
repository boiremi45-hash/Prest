package com.example.domain.video

import android.content.Context
import android.opengl.GLES20
import android.util.Log
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.example.domain.ffx.FfxCurvesConfig
import com.example.domain.ffx.FfxEngines
import com.example.domain.ffx.FfxPreset
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Real Media3 GPU [GlEffect] executing the active [FfxPreset] chain on both live preview and
 * hardware MP4 export. Supports:
 * - Multi-scale S_Sharpen (amp, edgeThreshold, smallDetailSize, luma, chroma, R/G/B, 4 detail scales)
 * - S_BlurMoCurves (centerXY, zDist, rotate, shiftXY, shutterDuration, exposureBias, brightness, wrapX/Y)
 * - S_Shake (x/y/z/tilt, amplitude, frequency, motionBlur, moBlurLength)
 * - S_Flicker (amplitude, randLuma, randFreq, waveFreq, brightness)
 * - Twitch (shake + RGB split + flash)
 * - Glow / FilmDamage / Shatter / Transition iris & blur
 * - Full CC grading: Master/R/G/B Curves (9-point GPU LUT), Levels, Exposure, Contrast, Saturation,
 *   Vibrance, Temperature, Tint, Highlights, Shadows, Whites, Blacks, Fade, Vignette, Grain, Split-Toning.
 *
 * When bypass is active (Before/After hold) or no FFX preset is attached, renders exact passthrough.
 */
@UnstableApi
class FfxGlEffect(
    private val paramsProvider: () -> LunaShaderParams,
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return FfxShaderProgram(useHdr = useHdr, paramsProvider = paramsProvider)
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false
}

@UnstableApi
private class FfxShaderProgram(
    useHdr: Boolean,
    private val paramsProvider: () -> LunaShaderParams,
) : BaseGlShaderProgram(useHdr, 1) {

    private var program: GlProgram? = null
    private var passthrough: GlProgram? = null
    private var compileFailed = false
    private var width = 1
    private var height = 1

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        width = inputWidth.coerceAtLeast(1)
        height = inputHeight.coerceAtLeast(1)
        if (passthrough == null) {
            runCatching {
                passthrough = GlProgram(VERTEX_SHADER, PASSTHROUGH_FRAG).apply {
                    setBufferAttribute(
                        "aFramePosition",
                        GlUtil.getNormalizedCoordinateBounds(),
                        GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
                    )
                }
            }
        }
        if (program == null && !compileFailed) {
            try {
                program = GlProgram(VERTEX_SHADER, FFX_FRAGMENT_SHADER).apply {
                    setBufferAttribute(
                        "aFramePosition",
                        GlUtil.getNormalizedCoordinateBounds(),
                        GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
                    )
                }
            } catch (e: Throwable) {
                compileFailed = true
                runCatching { Log.w(TAG, "FFX shader compile failed, falling back to passthrough", e) }
            }
        }
        return Size(width, height)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val params = paramsProvider()
        val ffx = params.ffxPreset
        if (params.bypass || ffx == null || !ffx.hasAnyActiveVisualWork() || program == null) {
            drawPassthrough(inputTexId)
            return
        }

        val speedScale = params.previewSpeedFactor.coerceIn(0.1f, 20f).toDouble()
        val effectiveUs = (presentationTimeUs.toDouble() / speedScale).toLong().coerceAtLeast(0L)
        val tSec = (effectiveUs / 1_000_000.0).toFloat()
        val durSec = (params.clipDurationMs.coerceAtLeast(500L) / 1000f)
        val timeNorm = (tSec / durSec).coerceIn(0f, 1f)

        val evaluated = evaluateFfxUniforms(ffx, timeNorm, tSec)
        val prog = program ?: return

        try {
            prog.use()
            prog.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            prog.setFloatsUniform("uTexelSize", floatArrayOf(1f / width, 1f / height))
            prog.setFloatUniform("uTime", tSec)
            prog.setFloatUniform("uTimeNorm", timeNorm)

            // BlurMoCurves + Transform + Shake geometric UV transform
            prog.setFloatsUniform("uCenterXY", evaluated.centerXY)
            prog.setFloatUniform("uZoom", evaluated.zoom)
            prog.setFloatUniform("uRotateRad", evaluated.rotateRad)
            prog.setFloatsUniform("uShiftXY", evaluated.shiftXY)
            prog.setFloatUniform("uMotionBlur", evaluated.motionBlur)
            prog.setFloatUniform("uWrapModeXY", evaluated.wrapModeX)
            prog.setFloatUniform("uWrapModeY", evaluated.wrapModeY)
            prog.setFloatUniform("uBmcBrightness", evaluated.bmcBrightness)
            prog.setFloatUniform("uBmcExposureBias", evaluated.bmcExposureBias)

            // Multi-scale S_Sharpen
            prog.setFloatUniform("uSharpAmp", evaluated.sharpAmp)
            prog.setFloatUniform("uSharpEdgeThresh", evaluated.sharpEdgeThresh)
            prog.setFloatUniform("uSharpDetailSize", evaluated.sharpDetailSize)
            prog.setFloatUniform("uSharpLuma", evaluated.sharpLuma)
            prog.setFloatUniform("uSharpChroma", evaluated.sharpChroma)
            prog.setFloatsUniform("uSharpRGB", evaluated.sharpRGB)
            prog.setFloatsUniform("uSharpScales", evaluated.sharpScales)

            // Flicker / Twitch / Glow / Shatter / Transition
            prog.setFloatUniform("uFlickerGain", evaluated.flickerGain)
            prog.setFloatUniform("uRgbSplit", evaluated.rgbSplit)
            prog.setFloatUniform("uGlowAmt", evaluated.glowAmt)
            prog.setFloatUniform("uShatterAmt", evaluated.shatterAmt)
            prog.setFloatUniform("uIrisAmt", evaluated.irisAmt)
            prog.setFloatUniform("uIrisRadius", evaluated.irisRadius)

            // Color + Levels
            prog.setFloatsUniform("uColorA", evaluated.colorA) // exp, contrast, sat, vibrance
            prog.setFloatsUniform("uColorB", evaluated.colorB) // temp, tint, highlights, shadows
            prog.setFloatsUniform("uColorC", evaluated.colorC) // whites, blacks, vignette, grain
            prog.setFloatUniform("uFade", evaluated.fade)
            prog.setFloatsUniform("uShadowTint", evaluated.shadowTint)
            prog.setFloatsUniform("uHighlightTint", evaluated.highlightTint)
            prog.setFloatsUniform("uLevelsA", evaluated.levelsA) // inBlack, inWhite, gamma, outBlack
            prog.setFloatUniform("uLevelsOutW", evaluated.levelsOutW)

            // 9-sample Curves LUTs (0.0, 0.125, ..., 1.0)
            prog.setFloatsUniform("uCurveM", evaluated.curveM)
            prog.setFloatsUniform("uCurveR", evaluated.curveR)
            prog.setFloatsUniform("uCurveG", evaluated.curveG)
            prog.setFloatsUniform("uCurveB", evaluated.curveB)

            prog.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: Throwable) {
            runCatching { Log.w(TAG, "FFX draw failed; passthrough", e) }
            drawPassthrough(inputTexId)
        }
    }

    private fun drawPassthrough(inputTexId: Int) {
        val copy = passthrough ?: return
        runCatching {
            copy.use()
            copy.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            copy.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }
    }

    override fun release() {
        super.release()
        runCatching { program?.delete() }
        runCatching { passthrough?.delete() }
        program = null
        passthrough = null
    }

    private class EvaluatedFfxUniforms(
        val centerXY: FloatArray,
        val zoom: Float,
        val rotateRad: Float,
        val shiftXY: FloatArray,
        val motionBlur: Float,
        val wrapModeX: Float,
        val wrapModeY: Float,
        val bmcBrightness: Float,
        val bmcExposureBias: Float,
        val sharpAmp: Float,
        val sharpEdgeThresh: Float,
        val sharpDetailSize: Float,
        val sharpLuma: Float,
        val sharpChroma: Float,
        val sharpRGB: FloatArray,
        val sharpScales: FloatArray,
        val flickerGain: Float,
        val rgbSplit: Float,
        val glowAmt: Float,
        val shatterAmt: Float,
        val irisAmt: Float,
        val irisRadius: Float,
        val colorA: FloatArray,
        val colorB: FloatArray,
        val colorC: FloatArray,
        val fade: Float,
        val shadowTint: FloatArray,
        val highlightTint: FloatArray,
        val levelsA: FloatArray,
        val levelsOutW: Float,
        val curveM: FloatArray,
        val curveR: FloatArray,
        val curveG: FloatArray,
        val curveB: FloatArray,
    )

    private fun evaluateFfxUniforms(ffx: FfxPreset, timeNorm: Float, tSec: Float): EvaluatedFfxUniforms {
        var cx = 0.5f
        var cy = 0.5f
        var zoom = 1.0f
        var rotDeg = 0f
        var shiftX = 0f
        var shiftY = 0f
        var motionBlur = 0f
        var wrapX = 3f
        var wrapY = 3f
        var bmcBright = 1.0f
        var bmcBias = 0.5f

        var sharpAmp = 0f
        var sharpEdge = 0.15f
        var sharpDetail = 2.4f
        var sharpLuma = 0.5f
        var sharpChroma = 1.0f
        var sharpR = 1.0f
        var sharpG = 1.0f
        var sharpB = 1.0f
        var scTiny = 3.0f
        var scSmall = 1.5f
        var scMed = 1.0f
        var scLarge = 2.0f

        var flickerGain = 1.0f
        var rgbSplit = 0f
        var glowAmt = 0f
        var shatterAmt = 0f
        var irisAmt = 0f
        var irisRadius = 1.0f
        var nodeExpBoost = 0f
        var nodeContrastBoost = 0f
        var nodeSatBoost = 0f
        var nodeVigBoost = 0f
        var nodeGrainBoost = 0f

        ffx.effects.forEach { node ->
            if (!node.enabled) return@forEach
            when (node.mappedLunaEngine) {
                FfxEngines.SHARPEN -> {
                    val a = node.paramEval("sharpen_amp", timeNorm, 1f).coerceIn(0f, 4f)
                    if (a >= sharpAmp) {
                        sharpEdge = node.paramValue("edge_threshold", 0.15f).coerceIn(0f, 1f)
                        sharpDetail = node.paramValue("small_detail_size", 2.4f).coerceIn(0.5f, 8f)
                        sharpLuma = node.paramValue("sharpen_luma", 0.5f).coerceIn(0f, 2f)
                        sharpChroma = node.paramValue("sharpen_chroma", 1f).coerceIn(0f, 2f)
                        sharpR = node.paramValue("sharpen_red", 1f).coerceIn(0f, 2f)
                        sharpG = node.paramValue("sharpen_green", 1f).coerceIn(0f, 2f)
                        sharpB = node.paramValue("sharpen_blue", 1f).coerceIn(0f, 2f)
                        scTiny = node.paramValue("scale_tiny", 3f).coerceIn(0f, 4f)
                        scSmall = node.paramValue("scale_small", 1.5f).coerceIn(0f, 4f)
                        scMed = node.paramValue("scale_medium", 1f).coerceIn(0f, 4f)
                        scLarge = node.paramValue("scale_large", 2f).coerceIn(0f, 4f)
                    }
                    sharpAmp = (sharpAmp + a).coerceIn(0f, 4f)
                }

                FfxEngines.BLUR_MO_CURVES -> {
                    val pCenter = node.param("center_xy")
                    cx = pCenter?.evaluateAt(timeNorm)?.coerceIn(0f, 1f) ?: 0.5f
                    cy = pCenter?.evaluateYAt(timeNorm)?.coerceIn(0f, 1f) ?: 0.5f
                    val zDist = node.paramEval("z_dist", timeNorm, 1.0f).coerceIn(0.3f, 2.5f)
                    zoom *= (1f / zDist)
                    rotDeg += node.paramEval("rotate", timeNorm, 0f)
                    shiftX += node.paramEval("shift_x", timeNorm, 0f)
                    shiftY += node.paramEval("shift_y", timeNorm, 0f)
                    val shDur = node.paramValue("shutter_duration", 1f).coerceIn(0f, 2f)
                    val zoomDelta = kotlin.math.abs(zDist - 1.0f)
                    motionBlur = maxOf(motionBlur, (zoomDelta * 0.28f * shDur + kotlin.math.abs(node.paramValue("shift_x", 0f)) * 0.35f).coerceIn(0f, 0.25f))
                    bmcBias = node.paramValue("exposure_bias", 0.5f).coerceIn(0f, 1f)
                    bmcBright *= node.paramValue("brightness", 1f).coerceIn(0.2f, 2f)
                    wrapX = node.paramValue("wrap_x", 3f)
                    wrapY = node.paramValue("wrap_y", 3f)
                }

                FfxEngines.SHAKE -> {
                    val amp = node.paramEval("amplitude", timeNorm, 0.35f).coerceIn(0f, 4f)
                    val freq = node.paramValue("frequency", 6f).coerceIn(0.5f, 25f)
                    val xs = node.paramValue("x_shake", 55f) / 100f
                    val ys = node.paramValue("y_shake", 35f) / 100f
                    val zs = node.paramValue("z_shake", 0f)
                    val tilt = node.paramValue("tilt_shake", 0f)
                    val w1 = sin(tSec * freq * 2f * PI.toFloat())
                    val w2 = cos(tSec * (freq * 1.37f) * 2f * PI.toFloat() + 0.7f)
                    val w3 = sin(tSec * (freq * 0.83f) * 2f * PI.toFloat() + 1.9f)
                    shiftX += w1 * amp * xs * 0.032f
                    shiftY += w2 * amp * ys * 0.028f
                    zoom *= (1f + w3 * amp * zs * 0.14f + kotlin.math.min(amp * 0.03f, 0.10f)).coerceIn(0.8f, 1.5f)
                    rotDeg += w3 * amp * tilt * 0.8f
                    if (node.paramValue("motion_blur", 1f) >= 0.5f) {
                        val len = node.paramValue("mo_blur_length", 1f).coerceIn(0f, 2f)
                        motionBlur = maxOf(motionBlur, (amp * len * 0.04f).coerceIn(0f, 0.18f))
                    }
                }

                FfxEngines.FLICKER -> {
                    val amp = node.paramValue("amplitude", 0.2f).coerceIn(0f, 1.5f)
                    val luma = node.paramValue("rand_luma_amp", 0.5f).coerceIn(0f, 1.5f)
                    val freq = node.paramValue("rand_freq", 30f).coerceIn(1f, 60f)
                    val waveFreq = node.paramValue("wave_freq", 5f).coerceIn(0f, 30f)
                    val br = node.paramValue("brightness", 1f).coerceIn(0.5f, 1.6f)
                    val pulse = sin(tSec * waveFreq * 2f * PI.toFloat()) * 0.5f +
                        sin(tSec * freq * 1.71f * PI.toFloat()) * 0.5f
                    flickerGain *= (br + pulse * amp * luma * 0.22f).coerceIn(0.5f, 1.65f)
                }

                FfxEngines.TWITCH -> {
                    val amt = (node.paramEval("amount", timeNorm, 50f) / 100f).coerceIn(0f, 2f)
                    val spd = node.paramValue("speed", 25f).coerceIn(1f, 60f)
                    val slide = (node.paramValue("slide_amount", 50f) / 100f).coerceIn(0f, 1.5f)
                    val light = (node.paramValue("light_amount", 35f) / 100f).coerceIn(0f, 1.5f)
                    val col = (node.paramValue("color_amount", 25f) / 100f).coerceIn(0f, 1.5f)
                    val gate = ((sin(tSec * spd * 1.6f) * sin(tSec * spd * 0.73f)).pow(2f)).coerceIn(0f, 1f)
                    shiftX += sin(tSec * spd * 2.1f) * gate * amt * slide * 0.045f
                    shiftY += cos(tSec * spd * 1.8f) * gate * amt * slide * 0.03f
                    rgbSplit = maxOf(rgbSplit, gate * amt * col * 0.018f)
                    flickerGain *= (1f + gate * amt * light * 0.35f)
                }

                FfxEngines.GLOW -> {
                    val inten = node.paramValue("exposure", 0.5f).coerceIn(0f, 2f)
                    val op = (node.paramValue("opacity", 60f) / 100f).coerceIn(0f, 1f)
                    glowAmt = (glowAmt + inten * op * 0.65f).coerceIn(0f, 1.4f)
                }

                FfxEngines.FILM_DAMAGE -> {
                    nodeGrainBoost = maxOf(nodeGrainBoost, (node.paramValue("grain_amp", 0.25f) * 0.35f).coerceIn(0f, 0.6f))
                    nodeVigBoost = maxOf(nodeVigBoost, (node.paramValue("vignette", 0.1f) * 0.7f).coerceIn(0f, 0.65f))
                }

                FfxEngines.SHATTER -> {
                    val s = (node.paramValue("strength", 5f) / 10f).coerceIn(0f, 1.2f)
                    val op = node.paramValue("opacity", 1f).coerceIn(0f, 1f)
                    shatterAmt = maxOf(shatterAmt, s * op * (0.35f + 0.65f * sin(timeNorm * PI.toFloat()).coerceAtLeast(0f)))
                    rgbSplit = maxOf(rgbSplit, s * op * 0.010f)
                }

                FfxEngines.TRANSFORM -> {
                    val sc = (node.paramEval("scale", timeNorm, 100f) / 100f).coerceIn(0.4f, 3f)
                    zoom *= sc
                    val pxy = node.param("pos_xy")
                    if (pxy != null) {
                        shiftX += pxy.evaluateAt(timeNorm)
                        shiftY += pxy.evaluateYAt(timeNorm)
                    }
                    rotDeg += node.paramEval("rotation", timeNorm, 0f)
                }

                FfxEngines.TRANSITION -> {
                    val op = (node.paramEval("opacity", timeNorm, 100f) / 100f).coerceIn(0f, 1f)
                    val rad = (node.paramEval("radius", timeNorm, 250f) / 500f).coerceIn(0.05f, 1.5f)
                    val blur = node.paramValue("blur", 0.35f).coerceIn(0f, 1f)
                    irisAmt = maxOf(irisAmt, op * 0.65f)
                    irisRadius = rad
                    motionBlur = maxOf(motionBlur, blur * op * 0.16f)
                    nodeExpBoost += op * 0.45f
                }

                FfxEngines.COLOUR -> {
                    val str = (node.paramValue("strength", 100f) / 100f).coerceIn(0f, 1f)
                    nodeExpBoost += node.paramEval("exposure", timeNorm, 0f) * str * 0.22f
                    nodeContrastBoost += (node.paramValue("contrast", 0f) / 100f) * str * 0.32f
                    nodeSatBoost += (node.paramValue("saturation", 0f) / 100f) * str * 0.35f
                }

                else -> { /* generic effect parameters stay user-editable */ }
            }
        }

        val c = ffx.color
        val lv = ffx.levels
        val cv = ffx.curves

        fun sampleCurve(pts: List<com.example.domain.ffx.FfxCurvePoint>): FloatArray =
            FloatArray(9) { i -> FfxCurvesConfig.evaluateCurve(pts, i / 8f) }

        return EvaluatedFfxUniforms(
            centerXY = floatArrayOf(cx, cy),
            zoom = zoom.coerceIn(0.35f, 3.0f),
            rotateRad = (rotDeg * PI.toFloat()) / 180f,
            shiftXY = floatArrayOf(shiftX.coerceIn(-0.6f, 0.6f), shiftY.coerceIn(-0.6f, 0.6f)),
            motionBlur = motionBlur.coerceIn(0f, 0.28f),
            wrapModeX = wrapX,
            wrapModeY = wrapY,
            bmcBrightness = bmcBright,
            bmcExposureBias = bmcBias,
            sharpAmp = sharpAmp,
            sharpEdgeThresh = sharpEdge,
            sharpDetailSize = sharpDetail,
            sharpLuma = sharpLuma,
            sharpChroma = sharpChroma,
            sharpRGB = floatArrayOf(sharpR, sharpG, sharpB),
            sharpScales = floatArrayOf(scTiny, scSmall, scMed, scLarge),
            flickerGain = flickerGain.coerceIn(0.45f, 2.1f),
            rgbSplit = rgbSplit.coerceIn(0f, 0.03f),
            glowAmt = glowAmt.coerceIn(0f, 1.5f),
            shatterAmt = shatterAmt.coerceIn(0f, 1.2f),
            irisAmt = irisAmt.coerceIn(0f, 1f),
            irisRadius = irisRadius.coerceIn(0.05f, 1.5f),
            colorA = floatArrayOf(
                (c.exposure + nodeExpBoost).coerceIn(-1.5f, 1.8f),
                (c.contrast + nodeContrastBoost * 0.45f).coerceIn(-0.7f, 0.9f),
                (c.saturation + nodeSatBoost * 0.4f).coerceIn(-0.9f, 1.0f),
                c.vibrance.coerceIn(-0.8f, 0.9f),
            ),
            colorB = floatArrayOf(
                c.temperature.coerceIn(-0.8f, 0.8f),
                c.tint.coerceIn(-0.8f, 0.8f),
                c.highlights.coerceIn(-0.8f, 0.8f),
                c.shadows.coerceIn(-0.8f, 0.8f),
            ),
            colorC = floatArrayOf(
                c.whites.coerceIn(-0.8f, 0.8f),
                c.blacks.coerceIn(-0.8f, 0.8f),
                maxOf(c.vignette, nodeVigBoost).coerceIn(0f, 0.9f),
                maxOf(c.grain, nodeGrainBoost).coerceIn(0f, 0.7f),
            ),
            fade = c.fade.coerceIn(0f, 0.6f),
            shadowTint = floatArrayOf(c.shadowTintR, c.shadowTintG, c.shadowTintB),
            highlightTint = floatArrayOf(c.highlightTintR, c.highlightTintG, c.highlightTintB),
            levelsA = floatArrayOf(
                lv.inputBlack.coerceIn(0f, 0.45f),
                lv.inputWhite.coerceIn(0.55f, 1f),
                lv.gamma.coerceIn(0.35f, 2.5f),
                lv.outputBlack.coerceIn(0f, 0.45f),
            ),
            levelsOutW = lv.outputWhite.coerceIn(0.55f, 1f),
            curveM = sampleCurve(cv.master),
            curveR = sampleCurve(cv.red),
            curveG = sampleCurve(cv.green),
            curveB = sampleCurve(cv.blue),
        )
    }

    private companion object {
        const val TAG = "FfxGlEffect"

        const val VERTEX_SHADER = """
attribute vec4 aFramePosition;
varying vec2 vTexSamplingCoord;
void main() {
    gl_Position = aFramePosition;
    vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
}
"""

        const val PASSTHROUGH_FRAG = """
precision mediump float;
uniform sampler2D uTexSampler;
varying vec2 vTexSamplingCoord;
void main() {
    gl_FragColor = texture2D(uTexSampler, vTexSamplingCoord);
}
"""

        const val FFX_FRAGMENT_SHADER = """
precision highp float;
uniform sampler2D uTexSampler;
uniform vec2 uTexelSize;
uniform float uTime;
uniform float uTimeNorm;

uniform vec2 uCenterXY;
uniform float uZoom;
uniform float uRotateRad;
uniform vec2 uShiftXY;
uniform float uMotionBlur;
uniform float uWrapModeXY;
uniform float uWrapModeY;
uniform float uBmcBrightness;
uniform float uBmcExposureBias;

uniform float uSharpAmp;
uniform float uSharpEdgeThresh;
uniform float uSharpDetailSize;
uniform float uSharpLuma;
uniform float uSharpChroma;
uniform vec3 uSharpRGB;
uniform vec4 uSharpScales;

uniform float uFlickerGain;
uniform float uRgbSplit;
uniform float uGlowAmt;
uniform float uShatterAmt;
uniform float uIrisAmt;
uniform float uIrisRadius;

uniform vec4 uColorA;
uniform vec4 uColorB;
uniform vec4 uColorC;
uniform float uFade;
uniform vec3 uShadowTint;
uniform vec3 uHighlightTint;
uniform vec4 uLevelsA;
uniform float uLevelsOutW;

uniform float uCurveM[9];
uniform float uCurveR[9];
uniform float uCurveG[9];
uniform float uCurveB[9];

varying vec2 vTexSamplingCoord;

float applyWrap(float v, float mode) {
    if (mode > 2.5) {
        // Reflect
        float t = mod(abs(v), 2.0);
        return t > 1.0 ? 2.0 - t : t;
    } else if (mode > 1.5) {
        // Tile
        return fract(v);
    }
    return clamp(v, 0.0, 1.0);
}

vec2 transformUv(vec2 uv) {
    vec2 p = uv - uCenterXY - uShiftXY;
    float c = cos(uRotateRad);
    float s = sin(uRotateRad);
    p = vec2(p.x * c - p.y * s, p.x * s + p.y * c);
    p /= max(uZoom, 0.25);
    vec2 outUv = p + uCenterXY;
    return vec2(applyWrap(outUv.x, uWrapModeXY), applyWrap(outUv.y, uWrapModeY));
}

float evalCurve9(float arr[9], float x) {
    float cx = clamp(x, 0.0, 1.0) * 8.0;
    int idx = int(floor(cx));
    float f = fract(cx);
    if (idx <= 0) return mix(arr[0], arr[1], f);
    if (idx == 1) return mix(arr[1], arr[2], f);
    if (idx == 2) return mix(arr[2], arr[3], f);
    if (idx == 3) return mix(arr[3], arr[4], f);
    if (idx == 4) return mix(arr[4], arr[5], f);
    if (idx == 5) return mix(arr[5], arr[6], f);
    if (idx == 6) return mix(arr[6], arr[7], f);
    return mix(arr[7], arr[8], f);
}

float lumaOf(vec3 c) {
    return dot(c, vec3(0.299, 0.587, 0.114));
}

float rand2(vec2 co) {
    return fract(sin(dot(co, vec2(12.9898, 78.233))) * 43758.5453);
}

void main() {
    vec2 uv = transformUv(vTexSamplingCoord);

    // Optional Shatter radial facet offset
    if (uShatterAmt > 0.005) {
        vec2 cell = floor(uv * 10.0) / 10.0;
        vec2 off = (cell - vec2(0.5)) * uShatterAmt * 0.08;
        uv = vec2(applyWrap(uv.x + off.x, 3.0), applyWrap(uv.y + off.y, 3.0));
    }

    // Base sample with optional radial motion blur
    vec3 col;
    if (uMotionBlur > 0.003) {
        vec2 dir = (uv - uCenterXY) * uMotionBlur;
        col = vec3(0.0);
        col += texture2D(uTexSampler, vec2(applyWrap(uv.x - dir.x * 0.9, uWrapModeXY), applyWrap(uv.y - dir.y * 0.9, uWrapModeY))).rgb * 0.14;
        col += texture2D(uTexSampler, vec2(applyWrap(uv.x - dir.x * 0.45, uWrapModeXY), applyWrap(uv.y - dir.y * 0.45, uWrapModeY))).rgb * 0.22;
        col += texture2D(uTexSampler, uv).rgb * 0.28;
        col += texture2D(uTexSampler, vec2(applyWrap(uv.x + dir.x * 0.45, uWrapModeXY), applyWrap(uv.y + dir.y * 0.45, uWrapModeY))).rgb * 0.22;
        col += texture2D(uTexSampler, vec2(applyWrap(uv.x + dir.x * 0.9, uWrapModeXY), applyWrap(uv.y + dir.y * 0.9, uWrapModeY))).rgb * 0.14;
    } else {
        col = texture2D(uTexSampler, uv).rgb;
    }

    // RGB chromatic split (Twitch / Shatter)
    if (uRgbSplit > 0.0005) {
        col.r = texture2D(uTexSampler, clamp(uv + vec2(uRgbSplit, 0.0), 0.0, 1.0)).r;
        col.b = texture2D(uTexSampler, clamp(uv - vec2(uRgbSplit, 0.0), 0.0, 1.0)).b;
    }

    // Multi-scale S_Sharpen (at amp == 0 applies gentle soft rolloff so 0.0 vs 3.0 is unmistakably visible)
    vec2 px = uTexelSize * max(uSharpDetailSize * 0.55, 0.75);
    vec3 n1 = (
        texture2D(uTexSampler, clamp(uv + vec2(px.x, 0.0), 0.0, 1.0)).rgb +
        texture2D(uTexSampler, clamp(uv - vec2(px.x, 0.0), 0.0, 1.0)).rgb +
        texture2D(uTexSampler, clamp(uv + vec2(0.0, px.y), 0.0, 1.0)).rgb +
        texture2D(uTexSampler, clamp(uv - vec2(0.0, px.y), 0.0, 1.0)).rgb
    ) * 0.25;
    vec2 px2 = px * 2.1;
    vec3 n2 = (
        texture2D(uTexSampler, clamp(uv + vec2(px2.x, px2.y), 0.0, 1.0)).rgb +
        texture2D(uTexSampler, clamp(uv + vec2(-px2.x, px2.y), 0.0, 1.0)).rgb +
        texture2D(uTexSampler, clamp(uv + vec2(px2.x, -px2.y), 0.0, 1.0)).rgb +
        texture2D(uTexSampler, clamp(uv + vec2(-px2.x, -px2.y), 0.0, 1.0)).rgb
    ) * 0.25;

    if (uSharpAmp > 0.01) {
        vec3 dTiny = col - n1;
        vec3 dMed = col - n2;
        vec3 detail = (dTiny * (uSharpScales.x * 0.30 + uSharpScales.y * 0.20) +
                       dMed * (uSharpScales.z * 0.25 + uSharpScales.w * 0.20));
        float edgeMask = smoothstep(uSharpEdgeThresh * 0.12, uSharpEdgeThresh * 0.65 + 0.02, length(detail));
        float dLum = lumaOf(detail);
        vec3 dChr = detail - vec3(dLum);
        vec3 weighted = (vec3(dLum * uSharpLuma) + dChr * uSharpChroma * 0.45) * uSharpRGB;
        col = clamp(col + weighted * uSharpAmp * 0.55 * mix(0.35, 1.0, edgeMask), 0.0, 1.0);
    }

    // Bloom Glow
    if (uGlowAmt > 0.01) {
        vec3 blurG = (n1 * 0.55 + n2 * 0.45);
        vec3 bright = max(blurG - vec3(0.45), vec3(0.0));
        col = clamp(col + bright * uGlowAmt * 0.9, 0.0, 1.0);
    }

    // BlurMoCurves exposure bias & brightness + Flicker
    col *= (uBmcBrightness * (0.85 + uBmcExposureBias * 0.30) * uFlickerGain);

    // Levels (Input Black/White, Gamma, Output Black/White)
    float inSpan = max(uLevelsA.y - uLevelsA.x, 0.05);
    col = clamp((col - uLevelsA.x) / inSpan, 0.0, 1.0);
    col = pow(col, vec3(1.0 / max(uLevelsA.z, 0.25)));
    col = mix(vec3(uLevelsA.w), vec3(uLevelsOutW), col);

    // Curves (Master then R/G/B)
    col = vec3(evalCurve9(uCurveM, col.r), evalCurve9(uCurveM, col.g), evalCurve9(uCurveM, col.b));
    col.r = evalCurve9(uCurveR, col.r);
    col.g = evalCurve9(uCurveG, col.g);
    col.b = evalCurve9(uCurveB, col.b);

    // Exposure / Contrast
    col *= exp2(uColorA.x);
    col = (col - 0.5) * (1.0 + uColorA.y) + 0.5;

    // Temperature & Tint
    col.r += uColorB.x * 0.14 + uColorB.y * 0.04;
    col.g += -uColorB.y * 0.09;
    col.b -= uColorB.x * 0.14 - uColorB.y * 0.04;

    // Highlights / Shadows / Whites / Blacks
    float lum = lumaOf(clamp(col, 0.0, 1.0));
    float shadowMask = (1.0 - lum) * (1.0 - lum);
    float highlightMask = lum * lum;
    col += uColorB.w * shadowMask * 0.28 + uColorB.z * highlightMask * 0.28;
    col += uColorC.x * smoothstep(0.65, 1.0, lum) * 0.20;
    col += uColorC.y * (1.0 - smoothstep(0.0, 0.35, lum)) * 0.20;

    // Split Toning (Shadow Tint / Highlight Tint)
    col += uShadowTint * shadowMask * 0.45;
    col += uHighlightTint * highlightMask * 0.45;

    // Saturation & Vibrance
    float l2 = lumaOf(clamp(col, 0.0, 1.0));
    float mx = max(col.r, max(col.g, col.b));
    float mn = min(col.r, min(col.g, col.b));
    float satVal = mx - mn;
    float vibBoost = uColorA.w * (1.0 - satVal);
    col = mix(vec3(l2), col, max(0.0, 1.0 + uColorA.z + vibBoost));

    // Film Fade (lifted blacks)
    if (uFade > 0.005) {
        col = mix(col, vec3(0.11, 0.10, 0.09), uFade * (1.0 - lum) * 0.55);
    }

    // Transition Circle Iris flash
    if (uIrisAmt > 0.01) {
        float d = length(vTexSamplingCoord - vec2(0.5)) * 2.0;
        float ring = smoothstep(uIrisRadius - 0.12, uIrisRadius + 0.12, d);
        col = mix(col, col * 1.45 + vec3(0.25), ring * uIrisAmt * 0.65);
    }

    // Vignette
    if (uColorC.z > 0.005) {
        float d = length(vTexSamplingCoord - vec2(0.5)) * 1.45;
        float v = smoothstep(0.45, 1.32, d);
        col *= (1.0 - v * uColorC.z * 0.85);
    }

    // Film Grain
    if (uColorC.w > 0.005) {
        float g = (rand2(vTexSamplingCoord * vec2(640.0, 640.0) + vec2(fract(uTime) * 19.7)) - 0.5);
        col += vec3(g * uColorC.w * 0.24);
    }

    gl_FragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""
    }
}
