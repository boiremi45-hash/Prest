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
import com.example.data.model.AdjustSettings
import com.example.data.model.AnimationSettings
import com.example.data.model.CcPreset
import com.example.data.model.CcTrackItem
import com.example.data.model.KeyframeNode
import com.example.data.model.MaskShape
import com.example.data.model.MotionBlurSettings
import com.example.data.model.TransformSettings
import com.example.data.model.TransitionType
import com.example.data.model.VideoEffectLayer
import com.example.domain.ffx.FFXEngine
import com.example.domain.ffx.FfxEffectNode
import com.example.domain.ffx.FfxPreset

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
    val clipDurationMs: Long = 8_000L,
    val previewSpeedFactor: Float = 1f,
    val ffxPreset: FfxPreset? = null,
    val ffxChain: List<FfxEffectNode> = emptyList(),
    // Retained strictly for non-pixel framing/audio callers while old shader engines are removed:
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
    val animation: AnimationSettings = AnimationSettings(),
    val transitions: List<TimedTransitionWindow> = emptyList(),
    val capcutGhostWindows: List<CapCutGhostWindow> = emptyList(),
    val opacityScale: Float = 1f,
    val timelineOffsetMs: Long = 0L,
    val cutFlashPunchOnStart: Boolean = false,
    val useChainPasses: Boolean = false,
    val removeBackground: Boolean = false,
    val depthAmount: Float = 0f,
    val bones: List<com.example.data.model.RigBone> = emptyList(),
    val ccEnabled: Boolean = false,
    val ccTracks: List<CcTrackItem> = emptyList(),
    val fallbackCcPreset: CcPreset = CcPreset(),
    val fallbackCcIntensity: Float = 0f,
)

/**
 * SINGLE GPU [GlEffect] used by BOTH live preview and hardware MP4 export.
 * All math is delegated strictly to [FFXEngine.evaluateFrame] so preview,
 * timeline thumbnails, and export share one exact engine and one fixed 6-stage order:
 *   1. Time (Twixtor) -> 2. Transform -> 3. Motion Blur -> 4. Shake/Twitch -> 5. Flicker -> 6. Colour.
 *
 * When bypass is active or `ffxChain` is empty / disabled, renders exact passthrough.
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
        val chain = params.ffxChain.ifEmpty { ffx?.effects.orEmpty() }
        if (params.bypass || program == null || (chain.none { it.enabled } && (ffx == null || !ffx.hasAnyActiveVisualWork()))) {
            drawPassthrough(inputTexId)
            return
        }

        val speedScale = params.previewSpeedFactor.coerceIn(0.1f, 20f).toDouble()
        val effectiveUs = (presentationTimeUs.toDouble() / speedScale).toLong().coerceAtLeast(0L)
        val tSec = (effectiveUs / 1_000_000.0).toFloat()
        val durSec = (params.clipDurationMs.coerceAtLeast(500L) / 1000f)
        val timeNorm = (tSec / durSec).coerceIn(0f, 1f)

        val evaluated = FFXEngine.evaluateFrame(
            chain = chain,
            curves = ffx?.curves ?: com.example.domain.ffx.FfxCurvesConfig(),
            levels = ffx?.levels ?: com.example.domain.ffx.FfxLevelsConfig(),
            color = ffx?.color ?: com.example.domain.ffx.FfxColorConfig(),
            timeNorm = timeNorm,
            tSec = tSec,
            enableReverse = ffx?.enableReverse ?: false,
        )
        if (evaluated.isNeutralPassthrough) {
            drawPassthrough(inputTexId)
            return
        }

        val prog = program ?: return
        try {
            prog.use()
            prog.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            prog.setFloatsUniform("uTexelSize", floatArrayOf(1f / width, 1f / height))
            prog.setFloatUniform("uTime", tSec)

            prog.setFloatsUniform("uCenterXY", evaluated.centerXY)
            prog.setFloatUniform("uZoom", evaluated.zoom)
            prog.setFloatUniform("uRotateRad", evaluated.rotateRad)
            prog.setFloatsUniform("uShiftXY", evaluated.shiftXY)
            prog.setFloatUniform("uMotionBlur", evaluated.motionBlur)
            prog.setFloatsUniform("uMotionBlurDir", evaluated.motionBlurDirXY)
            prog.setFloatUniform("uWrapModeXY", evaluated.wrapModeX)
            prog.setFloatUniform("uWrapModeY", evaluated.wrapModeY)
            prog.setFloatUniform("uBmcBrightness", evaluated.bmcBrightness)
            prog.setFloatUniform("uBmcExposureBias", evaluated.bmcExposureBias)

            prog.setFloatUniform("uSharpAmp", evaluated.sharpAmp)
            prog.setFloatUniform("uSharpEdgeThresh", evaluated.sharpEdgeThresh)
            prog.setFloatUniform("uSharpDetailSize", evaluated.sharpDetailSize)
            prog.setFloatUniform("uSharpLuma", evaluated.sharpLuma)
            prog.setFloatUniform("uSharpChroma", evaluated.sharpChroma)
            prog.setFloatsUniform("uSharpRGB", evaluated.sharpRGB)
            prog.setFloatsUniform("uSharpScales", evaluated.sharpScales)

            prog.setFloatUniform("uFlickerGain", evaluated.flickerGain)
            prog.setFloatUniform("uRgbSplit", evaluated.rgbSplit)
            prog.setFloatUniform("uGlowAmt", evaluated.glowAmt)
            prog.setFloatUniform("uShatterAmt", evaluated.shatterAmt)
            prog.setFloatUniform("uIrisAmt", evaluated.irisAmt)
            prog.setFloatUniform("uIrisRadius", evaluated.irisRadius)

            prog.setFloatsUniform("uColorA", evaluated.colorA)
            prog.setFloatsUniform("uColorB", evaluated.colorB)
            prog.setFloatsUniform("uColorC", evaluated.colorC)
            prog.setFloatUniform("uFade", evaluated.fade)
            prog.setFloatsUniform("uShadowTint", evaluated.shadowTint)
            prog.setFloatsUniform("uHighlightTint", evaluated.highlightTint)
            prog.setFloatsUniform("uLevelsA", evaluated.levelsA)
            prog.setFloatUniform("uLevelsOutW", evaluated.levelsOutW)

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

uniform vec2 uCenterXY;
uniform float uZoom;
uniform float uRotateRad;
uniform vec2 uShiftXY;
uniform float uMotionBlur;
uniform vec2 uMotionBlurDir;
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
        float t = mod(abs(v), 2.0);
        return t > 1.0 ? 2.0 - t : t;
    } else if (mode > 1.5) {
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
    // Stage 2 + 4: Transform (Zoom/Pan/Rot) & Shake/Twitch displacement
    vec2 uv = transformUv(vTexSamplingCoord);

    if (uShatterAmt > 0.005) {
        vec2 cell = floor(uv * 10.0) / 10.0;
        vec2 off = (cell - vec2(0.5)) * uShatterAmt * 0.08;
        uv = vec2(applyWrap(uv.x + off.x, 3.0), applyWrap(uv.y + off.y, 3.0));
    }

    // Stage 3: Subtle directional Motion Blur (50% reduced; zero blur when Shutter Duration == 0)
    vec3 col;
    if (uMotionBlur > 0.002) {
        vec2 radial = uv - uCenterXY;
        vec2 dir = (length(uMotionBlurDir) > 0.01 ? normalize(uMotionBlurDir) : radial) * uMotionBlur * 0.5;
        col = vec3(0.0);
        col += texture2D(uTexSampler, vec2(applyWrap(uv.x - dir.x * 0.8, uWrapModeXY), applyWrap(uv.y - dir.y * 0.8, uWrapModeY))).rgb * 0.14;
        col += texture2D(uTexSampler, vec2(applyWrap(uv.x - dir.x * 0.4, uWrapModeXY), applyWrap(uv.y - dir.y * 0.4, uWrapModeY))).rgb * 0.22;
        col += texture2D(uTexSampler, uv).rgb * 0.28;
        col += texture2D(uTexSampler, vec2(applyWrap(uv.x + dir.x * 0.4, uWrapModeXY), applyWrap(uv.y + dir.y * 0.4, uWrapModeY))).rgb * 0.22;
        col += texture2D(uTexSampler, vec2(applyWrap(uv.x + dir.x * 0.8, uWrapModeXY), applyWrap(uv.y + dir.y * 0.8, uWrapModeY))).rgb * 0.14;
    } else {
        col = texture2D(uTexSampler, uv).rgb;
    }

    // Stage 4: RGB split (Twitch / Shatter)
    if (uRgbSplit > 0.0005) {
        col.r = texture2D(uTexSampler, clamp(uv + vec2(uRgbSplit, 0.0), 0.0, 1.0)).r;
        col.b = texture2D(uTexSampler, clamp(uv - vec2(uRgbSplit, 0.0), 0.0, 1.0)).b;
    }

    // Stage 5: Flicker + BlurMoCurves brightness
    col *= (uBmcBrightness * (0.85 + uBmcExposureBias * 0.30) * uFlickerGain);

    // Stage 6: Colour / Sharpen / Exposure / Curves / Levels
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

    if (uGlowAmt > 0.01) {
        vec3 blurG = (n1 * 0.55 + n2 * 0.45);
        vec3 bright = max(blurG - vec3(0.45), vec3(0.0));
        col = clamp(col + bright * uGlowAmt * 0.9, 0.0, 1.0);
    }

    float inSpan = max(uLevelsA.y - uLevelsA.x, 0.05);
    col = clamp((col - uLevelsA.x) / inSpan, 0.0, 1.0);
    col = pow(col, vec3(1.0 / max(uLevelsA.z, 0.25)));
    col = mix(vec3(uLevelsA.w), vec3(uLevelsOutW), col);

    col = vec3(evalCurve9(uCurveM, col.r), evalCurve9(uCurveM, col.g), evalCurve9(uCurveM, col.b));
    col.r = evalCurve9(uCurveR, col.r);
    col.g = evalCurve9(uCurveG, col.g);
    col.b = evalCurve9(uCurveB, col.b);

    col *= exp2(uColorA.x);
    col = (col - 0.5) * (1.0 + uColorA.y) + 0.5;

    col.r += uColorB.x * 0.14 + uColorB.y * 0.04;
    col.g += -uColorB.y * 0.09;
    col.b -= uColorB.x * 0.14 - uColorB.y * 0.04;

    float lum = lumaOf(clamp(col, 0.0, 1.0));
    float shadowMask = (1.0 - lum) * (1.0 - lum);
    float highlightMask = lum * lum;
    col += uColorB.w * shadowMask * 0.28 + uColorB.z * highlightMask * 0.28;
    col += uColorC.x * smoothstep(0.65, 1.0, lum) * 0.20;
    col += uColorC.y * (1.0 - smoothstep(0.0, 0.35, lum)) * 0.20;

    col += uShadowTint * shadowMask * 0.45;
    col += uHighlightTint * highlightMask * 0.45;

    float l2 = lumaOf(clamp(col, 0.0, 1.0));
    float mx = max(col.r, max(col.g, col.b));
    float mn = min(col.r, min(col.g, col.b));
    float satVal = mx - mn;
    float vibBoost = uColorA.w * (1.0 - satVal);
    col = mix(vec3(l2), col, max(0.0, 1.0 + uColorA.z + vibBoost));

    if (uFade > 0.005) {
        col = mix(col, vec3(0.11, 0.10, 0.09), uFade * (1.0 - lum) * 0.55);
    }

    if (uIrisAmt > 0.01) {
        float d = length(vTexSamplingCoord - vec2(0.5)) * 2.0;
        float ring = smoothstep(uIrisRadius - 0.12, uIrisRadius + 0.12, d);
        col = mix(col, col * 1.45 + vec3(0.25), ring * uIrisAmt * 0.65);
    }

    if (uColorC.z > 0.005) {
        float d = length(vTexSamplingCoord - vec2(0.5)) * 1.45;
        float v = smoothstep(0.45, 1.32, d);
        col *= (1.0 - v * uColorC.z * 0.85);
    }

    if (uColorC.w > 0.005) {
        float g = (rand2(vTexSamplingCoord * vec2(640.0, 640.0) + vec2(fract(uTime) * 19.7)) - 0.5);
        col += vec3(g * uColorC.w * 0.24);
    }

    gl_FragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""
    }
}
