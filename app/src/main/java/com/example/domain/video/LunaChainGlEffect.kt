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
import com.example.data.model.isTimelineItemActiveAt
import kotlin.math.abs

@UnstableApi
class LunaChainGlEffect(
    private val layerId: String,
    private val paramsProvider: () -> LunaShaderParams,
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return LunaChainShaderProgram(useHdr = useHdr, layerId = layerId, paramsProvider = paramsProvider)
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false
}

@UnstableApi
private class LunaChainShaderProgram(
    useHdr: Boolean,
    private val layerId: String,
    private val paramsProvider: () -> LunaShaderParams,
) : BaseGlShaderProgram(useHdr, 1) {

    private var glProgram: GlProgram? = null
    private var passthroughProgram: GlProgram? = null
    private var width = 1
    private var height = 1
    private var frameCounter = 0

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        width = inputWidth.coerceAtLeast(1)
        height = inputHeight.coerceAtLeast(1)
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
                Log.e("LunaChainGlEffect", "Passthrough compile error", e)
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
                Log.e("LunaChainGlEffect", "Chain shader compile error for $layerId; using passthrough", e)
                ExportEffectWarningTracker.recordSkippedEffect("Layer Effect")
                glProgram = null
            }
        }
        return Size(width, height)
    }

    private fun drawPassthrough(inputTexId: Int) {
        val copyProg = passthroughProgram ?: return
        runCatching {
            copyProg.use()
            copyProg.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            copyProg.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }.onFailure { err ->
            Log.e("LunaChainGlEffect", "Passthrough draw error for $layerId", err)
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
        val timelineMs = (timeMs + params.timelineOffsetMs).coerceAtLeast(0L)
        val tSec = (effectiveTimeUs / 1_000_000.0).toFloat()

        val layer = if (params.bypass) {
            null
        } else {
            params.effectLayers.firstOrNull { it.id == layerId }?.takeIf { fx ->
                fx.isEnabled && run {
                    val hasNextContiguous = params.effectLayers.any { other ->
                        other.id != fx.id && abs(other.startMs - fx.endMs) <= 20L
                    }
                    isTimelineItemActiveAt(
                        startMs = fx.startMs,
                        endMs = fx.endMs,
                        playheadMs = timelineMs,
                        hasNextContiguous = hasNextContiguous,
                    )
                }
            }
        }

        val code = if (layer != null) shaderCodeForKey(layer.resolvedShaderKey()) else 0

        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.setFloatsUniform("uTexelSize", floatArrayOf(1f / width, 1f / height))
            program.setFloatUniform("uTimeSec", tSec)
            program.setIntUniform("uCode", code)
            program.setFloatUniform("uIntensity", layer?.intensity?.coerceIn(0f, 1f) ?: 0f)
            program.setFloatUniform("uP1", layer?.param1?.coerceIn(0f, 1f) ?: 0.5f)
            program.setFloatUniform("uP2", layer?.param2?.coerceIn(0f, 1f) ?: 0.5f)
            program.setFloatUniform("uP3", layer?.param3?.coerceIn(0f, 1f) ?: 0.5f)
            program.setFloatUniform("uP4", layer?.param4?.coerceIn(0f, 1f) ?: 0.5f)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            if (frameCounter % 30 == 0) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            }
            val glErr = GLES20.glGetError()
            if (glErr != GLES20.GL_NO_ERROR) {
                Log.w("LunaChainGlEffect", "Cleared GL error 0x${Integer.toHexString(glErr)} on layer=$layerId")
            }
        } catch (e: Exception) {
            val fxName = layer?.name?.ifBlank { layer.resolvedShaderKey() } ?: layerId
            Log.e("LunaChainGlEffect", "Effect '$fxName' failed on frame $frameCounter; skipping for frame", e)
            ExportEffectWarningTracker.recordSkippedEffect(fxName)
            drawPassthrough(inputTexId)
        }
    }

    override fun release() {
        super.release()
        runCatching { glProgram?.delete() }
        runCatching { passthroughProgram?.delete() }
        glProgram = null
        passthroughProgram = null
    }

    private companion object {
        fun shaderCodeForKey(key: String): Int = when (key) {
            "matrix_panels" -> 1
            "analog_snow" -> 2
            "blur" -> 3
            "flash_copies" -> 4
            "dreamland" -> 5
            "photo_strip" -> 6
            "laser_grid" -> 7
            "neon_ray" -> 8
            "retro_rays" -> 9
            "led_matrix" -> 10
            "golden_ray" -> 11
            "tracking_glitch" -> 12
            "neon_outline" -> 14
            "rgb_glitch" -> 15
            "radial_blur" -> 16
            "ripple" -> 17
            "gradient_looks" -> 18
            "sharpen_pro" -> 19
            "chromatic_split" -> 20
            "mirror_tile" -> 21
            "box_repeat" -> 22
            "perspective_3d" -> 23
            "depth_fog" -> 24
            "luma_cutout" -> 25
            "kinetic_shake" -> 26
            "neon_brush" -> 27
            "text_glow_pulse" -> 28
            "audio_beat_flash" -> 29
            "luma_fade" -> 30
            "particle_spark" -> 31
            "time_slice" -> 32
            "wave_warp" -> 33
            "turbulent_displace" -> 34
            "pinch_bulge" -> 35
            "swirl" -> 36
            "directional_blur" -> 37
            "oscillate" -> 38
            "swing" -> 39
            "kaleidoscope" -> 40
            "pixelate" -> 41
            "posterize" -> 42
            "threshold" -> 43
            "invert_color" -> 44
            "scanlines_crt" -> 45
            "colorize" -> 46
            "lens_distortion" -> 47
            "flicker_strobe" -> 48
            else -> 0
        }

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
uniform vec2 uTexelSize;
uniform float uTimeSec;
uniform int uCode;
uniform float uIntensity;
uniform float uP1;
uniform float uP2;
uniform float uP3;
uniform float uP4;
varying vec2 vTexSamplingCoord;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float noise2d(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash12(i);
    float b = hash12(i + vec2(1.0, 0.0));
    float c = hash12(i + vec2(0.0, 1.0));
    float d = hash12(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

vec2 mirrorUv(vec2 p) {
    vec2 m = fract(p * 0.5) * 2.0;
    return 1.0 - abs(m - 1.0);
}

vec3 hueToRgb(float h) {
    vec3 rgb = clamp(abs(mod(h * 6.0 + vec3(0.0, 4.0, 2.0), 6.0) - 3.0) - 1.0, 0.0, 1.0);
    return rgb * rgb * (3.0 - 2.0 * rgb);
}

void main() {
    vec2 uv = vTexSamplingCoord;
    if (uCode == 0 || uIntensity <= 0.005) {
        gl_FragColor = texture2D(uTexSampler, uv);
        return;
    }

    float fxI = clamp(uIntensity, 0.0, 1.0);
    vec2 sUv = uv;

    // Spatial UV warps before sampling
    if (uCode == 1) { // Matrix Panels
        vec2 tiled = fract(sUv * (1.0 + floor(fxI * 2.0 + 1.0)));
        sUv = mix(sUv, tiled, step(0.15, fxI));
    } else if (uCode == 6) { // Photo Strip
        sUv = vec2(sUv.x, fract(sUv.y * 3.0));
    } else if (uCode == 12) { // Tracking Glitch
        float band = step(0.82 - fxI * 0.35, sin(uv.y * 22.0 + uTimeSec * 12.0));
        sUv.x += band * 0.06 * fxI * sin(uTimeSec * 55.0);
    } else if (uCode == 15) { // RGB Glitch
        float spd = 6.0 + uP2 * 30.0;
        float n = hash12(vec2(floor(uv.y * 18.0), floor(uTimeSec * spd)));
        float tear = (n - 0.5) * 0.09 * uP1 * fxI * step(0.68 - uP1 * 0.35, n);
        sUv.x += tear;
    } else if (uCode == 17) { // Ripple
        vec2 d = sUv - 0.5;
        float dist = length(d);
        float amp = uP1 * 0.045 * fxI;
        float freq = 10.0 + uP2 * 38.0;
        float spd = 2.0 + uP3 * 8.0;
        vec2 dir = dist > 0.001 ? d / dist : vec2(0.0);
        sUv += dir * sin(dist * freq - uTimeSec * spd) * amp;
    } else if (uCode == 21) { // Mirror Tile
        float rep = 1.0 + floor(uP1 * 4.0 + 0.5);
        vec2 m = fract((sUv + uP2 * 0.25) * rep);
        sUv = abs(m * 2.0 - 1.0);
    } else if (uCode == 22) { // Box Repeat
        vec2 c = abs(sUv - 0.5) * 2.0;
        float ring = max(c.x, c.y);
        float rings = 1.0 + floor(uP1 * 4.0 + 0.5);
        float scale = pow(0.68, max(floor(ring * rings), 0.0));
        sUv = (sUv - 0.5) / max(scale, 0.22) + 0.5;
    } else if (uCode == 23) { // 3D Perspective tilt
        float tiltX = (uP1 - 0.5) * 0.85 * fxI;
        float tiltY = (uP2 - 0.5) * 0.85 * fxI;
        vec2 c = sUv - 0.5;
        float persp = 1.0 + c.x * tiltX + c.y * tiltY;
        sUv = c / max(persp, 0.45) + 0.5;
    } else if (uCode == 26) { // Kinetic Shake
        float amp = uP1 * 0.035 * fxI;
        float spd = 4.0 + uP2 * 18.0;
        sUv = mirrorUv(sUv + vec2(sin(uTimeSec * spd), cos(uTimeSec * spd * 1.37)) * amp);
    } else if (uCode == 33) { // Wave Warp (uP1=Magnitude, uP2=Spacing, uP3=Angle, uP4=Speed)
        float ang = uP3 * 6.28318;
        vec2 axis = vec2(cos(ang), sin(ang));
        vec2 perp = vec2(-axis.y, axis.x);
        float freq = 4.0 + uP2 * 28.0;
        float spd = 1.5 + uP4 * 10.0;
        float amp = (0.006 + uP1 * 0.065) * fxI;
        float wave = sin(dot(sUv - 0.5, axis) * freq + uTimeSec * spd);
        sUv = mirrorUv(sUv + perp * wave * amp);
    } else if (uCode == 34) { // Turbulent Displace (uP1=Strength, uP2=Scale, uP3=Evolution)
        float scale = 3.0 + uP2 * 14.0;
        float evo = uTimeSec * (0.4 + uP3 * 3.0);
        float nx = noise2d(sUv * scale + vec2(evo, 1.7)) - 0.5;
        float ny = noise2d(sUv * scale + vec2(4.2, -evo)) - 0.5;
        float amp = (0.008 + uP1 * 0.08) * fxI;
        sUv = mirrorUv(sUv + vec2(nx, ny) * amp);
    } else if (uCode == 35) { // Pinch / Bulge (uP1<0.5 pinch, >0.5 bulge, uP2=Radius)
        vec2 d = sUv - 0.5;
        float dist = length(d);
        float rad = 0.20 + uP2 * 0.65;
        if (dist < rad && dist > 0.0001) {
            float pct = dist / rad;
            float strength = (uP1 - 0.5) * 1.8 * fxI;
            float factor = strength >= 0.0 ? mix(1.0, pow(pct, 1.0 + strength), 1.0 - pct) : mix(1.0, pow(pct, 1.0 / (1.0 - strength)), 1.0 - pct);
            sUv = 0.5 + d * factor;
        }
    } else if (uCode == 36) { // Swirl / Twirl (uP1=Strength, uP2=Radius)
        vec2 d = sUv - 0.5;
        float dist = length(d);
        float rad = 0.22 + uP2 * 0.68;
        if (dist < rad) {
            float pct = (rad - dist) / rad;
            float theta = pct * pct * (uP1 * 2.0 - 0.2) * 5.0 * fxI;
            float cs = cos(theta);
            float sn = sin(theta);
            sUv = 0.5 + vec2(d.x * cs - d.y * sn, d.x * sn + d.y * cs);
        }
    } else if (uCode == 38) { // Oscillate (uP1=Magnitude, uP2=Frequency, uP3=Angle)
        float ang = uP3 * 6.28318;
        float freq = 1.0 + uP2 * 10.0;
        float mag = (0.01 + uP1 * 0.14) * fxI;
        vec2 off = vec2(cos(ang), sin(ang)) * sin(uTimeSec * freq * 6.28318 * 0.25) * mag;
        sUv = mirrorUv(sUv + off);
    } else if (uCode == 39) { // Swing (uP1=Angle, uP2=Frequency)
        float freq = 0.6 + uP2 * 5.0;
        float maxAng = (0.05 + uP1 * 0.55) * fxI;
        float theta = sin(uTimeSec * freq * 6.28318 * 0.25) * maxAng;
        vec2 d = sUv - 0.5;
        float cs = cos(theta);
        float sn = sin(theta);
        sUv = mirrorUv(0.5 + vec2(d.x * cs - d.y * sn, d.x * sn + d.y * cs));
    } else if (uCode == 40) { // Kaleidoscope (uP1=Segments, uP2=Rotate)
        float segs = 3.0 + floor(uP1 * 9.0 + 0.5);
        vec2 d = sUv - 0.5;
        float r = length(d);
        float a = (r > 0.0001 ? atan(d.y, d.x) : 0.0) + uP2 * 6.28318 + uTimeSec * 0.25;
        float sector = 6.28318 / segs;
        a = mod(a, sector);
        a = abs(a - sector * 0.5);
        vec2 kUv = 0.5 + vec2(cos(a), sin(a)) * r;
        sUv = mix(sUv, mirrorUv(kUv), fxI);
    } else if (uCode == 41) { // Pixelate / Mosaic (uP1=BlockSize)
        float cells = mix(140.0, 14.0, clamp(uP1 * fxI, 0.0, 0.96));
        sUv = (floor(sUv * cells) + 0.5) / cells;
    } else if (uCode == 47) { // Lens Distortion (uP1<0.5 pincushion, >0.5 barrel)
        vec2 d = sUv - 0.5;
        float r2 = dot(d, d);
        float k = (uP1 - 0.5) * 2.2 * fxI;
        sUv = mirrorUv(0.5 + d * (1.0 + k * r2));
    }

    vec4 base = texture2D(uTexSampler, clamp(sUv, 0.001, 0.999));
    vec3 color = base.rgb;
    float alpha = base.a;

    if (uCode == 2) { // Analog Snow
        float snow = hash12(uv * 380.0 + vec2(floor(uTimeSec * 24.0) * 19.0, 7.0));
        float flake = step(0.89 - fxI * 0.14, snow);
        color = clamp(color + vec3(flake * fxI * 0.85), 0.0, 1.0);
    } else if (uCode == 3) { // Gaussian Blur
        vec2 d = uTexelSize * (1.5 + fxI * uP1 * 10.0);
        vec3 acc = color;
        acc += texture2D(uTexSampler, clamp(sUv + vec2(d.x, 0.0), 0.001, 0.999)).rgb;
        acc += texture2D(uTexSampler, clamp(sUv - vec2(d.x, 0.0), 0.001, 0.999)).rgb;
        acc += texture2D(uTexSampler, clamp(sUv + vec2(0.0, d.y), 0.001, 0.999)).rgb;
        acc += texture2D(uTexSampler, clamp(sUv - vec2(0.0, d.y), 0.001, 0.999)).rgb;
        acc += texture2D(uTexSampler, clamp(sUv + vec2(d.x, d.y), 0.001, 0.999)).rgb;
        acc += texture2D(uTexSampler, clamp(sUv + vec2(-d.x, d.y), 0.001, 0.999)).rgb;
        color = acc / 7.0;
    } else if (uCode == 4) { // Flash Copies
        float beat = 0.5 + 0.5 * sin(uTimeSec * 16.0);
        vec3 ghost = texture2D(uTexSampler, clamp(sUv + vec2(0.02 * fxI, 0.0), 0.001, 0.999)).rgb;
        color = mix(color, max(color, ghost) * (1.0 + beat * 0.65), fxI * beat);
    } else if (uCode == 5) { // Dreamland
        vec2 d = uTexelSize * 5.0;
        vec3 bloom = 0.5 * (
            texture2D(uTexSampler, clamp(sUv + d, 0.001, 0.999)).rgb +
            texture2D(uTexSampler, clamp(sUv - d, 0.001, 0.999)).rgb
        );
        color = mix(color, clamp(color * 0.85 + bloom * 0.45 + vec3(0.14, 0.05, 0.18), 0.0, 1.0), fxI * 0.85);
    } else if (uCode == 7) { // Laser Grid
        vec2 g = fract(vec2(uv.x * 8.0 + uTimeSec * 0.6, uv.y * 8.0 - uTimeSec * 0.8));
        float line = smoothstep(0.92, 0.98, max(g.x, g.y));
        color += vec3(0.10, 0.92, 0.95) * line * fxI * 0.9;
    } else if (uCode == 8) { // Neon Ray
        float sweep = abs(fract(uv.x + uv.y * 0.5 - uTimeSec * 0.55) - 0.5);
        float ray = smoothstep(0.14, 0.0, sweep);
        color += vec3(0.65, 0.25, 1.0) * ray * fxI * 0.9;
    } else if (uCode == 9) { // Retro Rays
        vec2 rVec = uv - 0.5;
        float angle = (length(rVec) > 0.0001) ? atan(rVec.y, rVec.x) : 0.0;
        float rays = pow(max(0.5 + 0.5 * sin(angle * 10.0 + uTimeSec * 2.5), 0.0001), 3.0);
        color += vec3(1.0, 0.52, 0.22) * rays * fxI * 0.45;
    } else if (uCode == 10) { // LED Matrix
        vec2 cells = floor(uv * vec2(44.0, 26.0)) / vec2(44.0, 26.0);
        vec3 ledColor = texture2D(uTexSampler, clamp(cells, 0.001, 0.999)).rgb;
        vec2 local = fract(uv * vec2(44.0, 26.0)) - 0.5;
        float dotMask = smoothstep(0.46, 0.24, length(local));
        color = mix(color, ledColor * dotMask * 1.2, fxI);
    } else if (uCode == 11) { // Golden Ray
        float dist = length(uv - vec2(0.5, 0.15));
        float sun = smoothstep(0.85, 0.0, dist);
        color += vec3(1.0, 0.80, 0.32) * sun * 0.55 * fxI;
    } else if (uCode == 14) { // Neon Outline (uP1 = Strength, uP2 = Background, uP3 = Edge Glow)
        vec2 d = uTexelSize * (1.2 + uP3 * 2.4);
        vec3 cN = texture2D(uTexSampler, clamp(sUv + vec2(0.0, d.y), 0.001, 0.999)).rgb;
        vec3 cS = texture2D(uTexSampler, clamp(sUv - vec2(0.0, d.y), 0.001, 0.999)).rgb;
        vec3 cE = texture2D(uTexSampler, clamp(sUv + vec2(d.x, 0.0), 0.001, 0.999)).rgb;
        vec3 cW = texture2D(uTexSampler, clamp(sUv - vec2(d.x, 0.0), 0.001, 0.999)).rgb;
        float edge = length(cN - cS) + length(cE - cW);
        float strength = 1.0 + uP1 * 5.0;
        float glowMask = clamp(edge * strength, 0.0, 1.0);
        vec3 neonHue = mix(vec3(0.12, 0.92, 0.85), vec3(0.95, 0.25, 0.78), 0.5 + 0.5 * sin(uv.x * 4.0 + uv.y * 3.0 + uTimeSec * 1.5));
        vec3 bgColor = color * clamp(uP2, 0.02, 1.0);
        color = mix(color, clamp(bgColor + neonHue * glowMask * (0.85 + uP3 * 0.75), 0.0, 1.0), fxI);
    } else if (uCode == 15) { // RGB Glitch separation
        float sep = (0.004 + uP3 * 0.028) * fxI;
        float rC = texture2D(uTexSampler, clamp(sUv + vec2(sep, 0.0), 0.001, 0.999)).r;
        float bC = texture2D(uTexSampler, clamp(sUv - vec2(sep, 0.0), 0.001, 0.999)).b;
        color = vec3(rC, color.g, bC);
    } else if (uCode == 16) { // Radial Blur
        vec2 dir = (sUv - 0.5) * (0.025 + uP1 * 0.085) * fxI;
        vec3 acc = color;
        for (int i = 1; i <= 6; i++) {
            float stepF = float(i) / 6.0;
            acc += texture2D(uTexSampler, clamp(sUv - dir * stepF, 0.001, 0.999)).rgb;
        }
        color = mix(color, acc / 7.0, 0.4 + uP2 * 0.6);
    } else if (uCode == 18) { // Gradient Looks
        vec2 origin = vec2(uP2, 1.0 - uP3);
        float t = clamp(dot(uv - origin, vec2(0.75, 0.65)) + 0.45, 0.0, 1.0);
        vec3 c1 = vec3(0.12, 0.88, 0.72);
        vec3 c2 = vec3(0.55, 0.28, 0.96);
        vec3 c3 = vec3(0.98, 0.58, 0.14);
        vec3 grad = (t < 0.5) ? mix(c1, c2, t * 2.0) : mix(c2, c3, (t - 0.5) * 2.0);
        if (uP1 > 0.6) {
            grad = mix(grad, vec3(0.95, 0.25, 0.52), smoothstep(0.65, 1.0, t));
        }
        color = mix(color, clamp(color * 0.72 + grad * 0.48, 0.0, 1.0), fxI * 0.75);
    } else if (uCode == 19) { // Sharpen Pro (uP1=Amp 0..2, uP2=Threshold 0..0.5, uP3=DetailSize 1..12)
        float amp = uP1 * 2.0 * fxI;
        float thresh = uP2 * 0.5;
        float detailPx = 1.0 + uP3 * 11.0;
        vec2 d = uTexelSize * detailPx * 0.35;
        vec3 n = texture2D(uTexSampler, clamp(sUv + vec2(0.0, d.y), 0.001, 0.999)).rgb;
        vec3 s = texture2D(uTexSampler, clamp(sUv - vec2(0.0, d.y), 0.001, 0.999)).rgb;
        vec3 e = texture2D(uTexSampler, clamp(sUv + vec2(d.x, 0.0), 0.001, 0.999)).rgb;
        vec3 w = texture2D(uTexSampler, clamp(sUv - vec2(d.x, 0.0), 0.001, 0.999)).rgb;
        vec3 diff = color - 0.25 * (n + s + e + w);
        float mag = length(diff);
        float gate = smoothstep(thresh * 0.5, max(thresh * 1.4, 0.02), mag);
        color = clamp(color + diff * amp * gate, 0.0, 1.0);
    } else if (uCode == 20) { // Chromatic Split
        float ang = uP2 * 6.28318;
        vec2 off = vec2(cos(ang), sin(ang)) * (0.008 + uP1 * 0.03) * fxI * length(uv - 0.5) * 1.8;
        float rC = texture2D(uTexSampler, clamp(sUv + off, 0.001, 0.999)).r;
        float bC = texture2D(uTexSampler, clamp(sUv - off, 0.001, 0.999)).b;
        color = vec3(rC, color.g, bC);
    } else if (uCode == 24) { // Depth Fog
        float fogDist = smoothstep(0.15, 0.95, length(uv - vec2(0.5, 0.35)));
        vec3 fogCol = vec3(0.55, 0.72, 0.88);
        color = mix(color, fogCol, fogDist * uP1 * 0.65 * fxI);
    } else if (uCode == 25) { // Luma Cutout
        float luma = dot(color, vec3(0.299, 0.587, 0.114));
        float keyMask = smoothstep(uP1 * 0.8, uP1 * 0.8 + max(uP2 * 0.3, 0.04), luma);
        alpha *= mix(1.0, keyMask, fxI);
    } else if (uCode == 27) { // Neon Brush frame glow
        vec2 edgeD = min(uv, 1.0 - uv);
        float border = 1.0 - smoothstep(0.01, 0.04 + uP1 * 0.08, min(edgeD.x, edgeD.y));
        color += vec3(0.95, 0.24, 0.68) * border * fxI * 0.9;
    } else if (uCode == 28) { // Kinetic Glow Pulse
        float pulse = 0.5 + 0.5 * sin(uTimeSec * 8.0);
        color += color * pulse * uP1 * 0.45 * fxI;
    } else if (uCode == 29) { // Audio Beat Flash
        float bpm = 60.0 + uP2 * 120.0;
        float beat = pow(max(0.5 + 0.5 * sin(uTimeSec * bpm * 0.10472), 0.0001), 4.0);
        color = clamp(color * (1.0 + beat * uP1 * 0.85 * fxI), 0.0, 1.0);
    } else if (uCode == 30) { // Luma Fade
        float luma = dot(color, vec3(0.299, 0.587, 0.114));
        alpha *= clamp(mix(1.0, smoothstep(0.0, 0.6, luma), uP1 * fxI), 0.05, 1.0);
    } else if (uCode == 31) { // Particle Spark
        vec2 grid = uv * vec2(18.0, 32.0) + vec2(0.0, -uTimeSec * (0.8 + uP2 * 2.5));
        vec2 cell = floor(grid);
        vec2 f = fract(grid) - 0.5;
        float rnd = hash12(cell);
        float spark = step(1.0 - uP1 * 0.35, rnd) * smoothstep(0.28, 0.02, length(f));
        color += vec3(1.0, 0.84, 0.38) * spark * fxI * 1.1;
    } else if (uCode == 32) { // Catalog Time Slice strip offset
        float slices = 1.0 + floor(uP1 * 9.0 + 0.5);
        float idx = floor(clamp(uv.x, 0.0, 0.999) * slices);
        float lag = ((idx / max(slices, 1.0)) - 0.5) * (0.02 + uP2 * 0.05) * fxI;
        color = mix(color, texture2D(uTexSampler, clamp(uv + vec2(lag, 0.0), 0.001, 0.999)).rgb, fxI);
    } else if (uCode == 37) { // Directional / Motion Blur (uP1=Strength, uP2=Angle)
        float ang = uP2 * 6.28318;
        vec2 dir = vec2(cos(ang), sin(ang)) * (0.004 + uP1 * 0.035) * fxI;
        vec3 acc = color;
        for (int i = -3; i <= 3; i++) {
            if (i != 0) {
                float w = float(i) / 3.0;
                acc += texture2D(uTexSampler, clamp(sUv + dir * w, 0.001, 0.999)).rgb;
            }
        }
        color = acc / 7.0;
    } else if (uCode == 42) { // Posterize (uP1=Levels)
        float levels = mix(14.0, 2.0, clamp(uP1, 0.0, 1.0));
        vec3 q = floor(color * levels + 0.5) / levels;
        color = mix(color, q, fxI);
    } else if (uCode == 43) { // Threshold (uP1=Cutoff)
        float luma = dot(color, vec3(0.299, 0.587, 0.114));
        float bw = step(clamp(uP1, 0.05, 0.95), luma);
        color = mix(color, vec3(bw), fxI);
    } else if (uCode == 44) { // Invert Color
        color = mix(color, 1.0 - color, fxI);
    } else if (uCode == 45) { // Scanlines / CRT (uP1=Density, uP2=Contrast)
        float lines = 80.0 + uP1 * 260.0;
        float scan = 0.5 + 0.5 * sin(uv.y * lines + uTimeSec * 4.0);
        float darken = mix(1.0, 0.55 + 0.45 * scan, (0.35 + uP2 * 0.65) * fxI);
        float sep = 0.0025 * fxI;
        float rC = texture2D(uTexSampler, clamp(sUv + vec2(sep, 0.0), 0.001, 0.999)).r;
        float bC = texture2D(uTexSampler, clamp(sUv - vec2(sep, 0.0), 0.001, 0.999)).b;
        color = vec3(rC, color.g, bC) * darken;
    } else if (uCode == 46) { // Colorize / Hot Color (uP1=Hue, uP2=Saturation)
        float luma = dot(color, vec3(0.299, 0.587, 0.114));
        vec3 tint = mix(vec3(1.0), hueToRgb(uP1), clamp(0.25 + uP2 * 0.75, 0.0, 1.0));
        color = mix(color, clamp(tint * luma * 1.35, 0.0, 1.0), fxI);
    } else if (uCode == 48) { // Flicker / Exposure Strobe (uP1=Amount, uP2=Speed)
        float spd = 8.0 + uP2 * 40.0;
        float fl = 0.5 + 0.5 * sin(uTimeSec * spd);
        float boost = mix(1.0 - 0.35 * uP1 * fxI, 1.0 + 0.85 * uP1 * fxI, fl);
        color = clamp(color * boost, 0.0, 1.0);
    }

    gl_FragColor = vec4(clamp(color, 0.0, 1.0) * alpha, alpha);
}
"""
    }
}
