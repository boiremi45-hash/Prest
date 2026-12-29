package com.example.domain.ffx

import android.graphics.Bitmap
import android.graphics.Color
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * SINGLE SOURCE OF TRUTH for all LUNA visual effects (Preview, Timeline Thumbnails, and Export).
 *
 * Fixed 6-stage chain order (top to bottom):
 *   1. Time (Twixtor)
 *   2. Transform (Zoom / Pan / Rotation)
 *   3. Motion Blur (S_BlurMoCurves — subtle directional, 50% reduced, Shutter 0 = zero blur)
 *   4. Shake / Twitch (offsetX = sin(time * Speed) * Amount * 0.01, offsetY, scale, rotation; Amount 0 = zero move)
 *   5. Flicker
 *   6. Colour / Sharpen / Exposure (Curves M/R/G/B, Levels, Exposure, Contrast, Saturation, Temperature, Sharpen)
 */
object FFXEngine {

    const val STAGE_TIME = 1
    const val STAGE_TRANSFORM = 2
    const val STAGE_MOTION_BLUR = 3
    const val STAGE_SHAKE = 4
    const val STAGE_FLICKER = 5
    const val STAGE_COLOUR = 6

    const val MOTION_BLUR_STRENGTH_SCALE = 0.50f
    const val SHAKE_AMOUNT_UV_SCALE = 0.14f

    fun stageRank(node: FfxEffectNode): Int = when (node.mappedLunaEngine) {
        FfxEngines.TWIXTOR -> STAGE_TIME
        FfxEngines.TRANSFORM -> STAGE_TRANSFORM
        FfxEngines.BLUR_MO_CURVES -> STAGE_MOTION_BLUR
        FfxEngines.SHAKE, FfxEngines.TWITCH, FfxEngines.SHATTER -> STAGE_SHAKE
        FfxEngines.FLICKER, FfxEngines.TRANSITION -> STAGE_FLICKER
        FfxEngines.COLOUR, FfxEngines.SHARPEN, FfxEngines.GLOW, FfxEngines.FILM_DAMAGE -> STAGE_COLOUR
        else -> STAGE_COLOUR
    }

    /** Returns the active effect chain sorted strictly in the fixed 6-stage order. */
    fun orderedChain(chain: List<FfxEffectNode>): List<FfxEffectNode> =
        chain.sortedBy { stageRank(it) }

    /**
     * Exact Twitch/Shake displacement helper (unit scale = Amount * 0.01).
     * At Amount 0 -> strictly 0f. At Amount 150 -> peaks at +/-1.50.
     */
    fun computeShakeOffset(timeSec: Float, speed: Float, amount: Float): Float {
        if (amount <= 0.001f || speed <= 0.001f) return 0f
        return sin(timeSec * speed) * amount * 0.01f
    }

    /**
     * Computes source playback timestamp for Stage 1 (Twixtor Time).
     * When Twixtor is active and reverse is enabled, returns `durationMs - currentMs`
     * (so timeline 0:00 maps to the last frame).
     */
    fun computeSourceTimeMs(
        currentMs: Long,
        durationMs: Long,
        chain: List<FfxEffectNode>,
        enableReverse: Boolean = true,
    ): Long {
        val safeDur = durationMs.coerceAtLeast(1L)
        val clampedCur = currentMs.coerceIn(0L, safeDur)
        val twixtor = chain.firstOrNull { it.enabled && it.mappedLunaEngine == FfxEngines.TWIXTOR }
        val shouldReverse = enableReverse && (twixtor != null || chain.any { it.enabled && it.mappedLunaEngine == FfxEngines.TWIXTOR })
        return if (shouldReverse && twixtor != null) {
            (safeDur - clampedCur).coerceIn(0L, safeDur)
        } else {
            clampedCur
        }
    }

    /** Returns effective speed multiplier from Stage 1 (Twixtor Speed %) at normalized time. */
    fun computeSpeedMultiplier(
        chain: List<FfxEffectNode>,
        timeNorm: Float,
        fitToClip: Boolean = true,
    ): Float {
        val twixtor = chain.firstOrNull { it.enabled && it.mappedLunaEngine == FfxEngines.TWIXTOR }
            ?: return 1.0f
        if (fitToClip) return 1.0f
        val p = twixtor.param("speed_percent") ?: return 1.0f
        val rawPct = if (p.keyframes.isEmpty()) abs(p.value) else abs(p.evaluateAt(timeNorm))
        return (rawPct / 100f).coerceIn(0.25f, 3.0f)
    }

    data class EvaluatedFfxUniforms(
        val centerXY: FloatArray = floatArrayOf(0.5f, 0.5f),
        val zoom: Float = 1.0f,
        val rotateRad: Float = 0f,
        val shiftXY: FloatArray = floatArrayOf(0f, 0f),
        val motionBlur: Float = 0f,
        val motionBlurDirXY: FloatArray = floatArrayOf(0f, 0f),
        val wrapModeX: Float = 3f,
        val wrapModeY: Float = 3f,
        val bmcBrightness: Float = 1.0f,
        val bmcExposureBias: Float = 0.5f,
        val sharpAmp: Float = 0f,
        val sharpEdgeThresh: Float = 0.15f,
        val sharpDetailSize: Float = 2.4f,
        val sharpLuma: Float = 0.5f,
        val sharpChroma: Float = 1.0f,
        val sharpRGB: FloatArray = floatArrayOf(1f, 1f, 1f),
        val sharpScales: FloatArray = floatArrayOf(3f, 1.5f, 1f, 2f),
        val flickerGain: Float = 1.0f,
        val rgbSplit: Float = 0f,
        val glowAmt: Float = 0f,
        val shatterAmt: Float = 0f,
        val irisAmt: Float = 0f,
        val irisRadius: Float = 1.0f,
        val colorA: FloatArray = floatArrayOf(0f, 0f, 0f, 0f), // exp, contrast, sat, vibrance
        val colorB: FloatArray = floatArrayOf(0f, 0f, 0f, 0f), // temp, tint, highlights, shadows
        val colorC: FloatArray = floatArrayOf(0f, 0f, 0f, 0f), // whites, blacks, vignette, grain
        val fade: Float = 0f,
        val shadowTint: FloatArray = floatArrayOf(0f, 0f, 0f),
        val highlightTint: FloatArray = floatArrayOf(0f, 0f, 0f),
        val levelsA: FloatArray = floatArrayOf(0f, 1f, 1f, 0f), // inBlack, inWhite, gamma, outBlack
        val levelsOutW: Float = 1f,
        val curveM: FloatArray = FloatArray(9) { it / 8f },
        val curveR: FloatArray = FloatArray(9) { it / 8f },
        val curveG: FloatArray = FloatArray(9) { it / 8f },
        val curveB: FloatArray = FloatArray(9) { it / 8f },
        val rawShakeOffsetX: Float = 0f,
        val rawShakeOffsetY: Float = 0f,
        val isReversedPlayback: Boolean = false,
        val isNeutralPassthrough: Boolean = true,
    )

    /** Evaluates an entire [FfxPreset] through the single 6-stage fixed-order pipeline. */
    fun evaluateFrame(
        preset: FfxPreset?,
        timeNorm: Float,
        tSec: Float,
    ): EvaluatedFfxUniforms {
        if (preset == null || !preset.isEnabled) {
            return EvaluatedFfxUniforms(isNeutralPassthrough = true)
        }
        return evaluateFrame(
            chain = preset.effects,
            curves = preset.curves,
            levels = preset.levels,
            color = preset.color,
            timeNorm = timeNorm,
            tSec = tSec,
            enableReverse = preset.enableReverse,
        )
    }

    /**
     * Core single-engine evaluator invoked by GPU preview, GPU export, and CPU thumbnail renderer.
     * Always enforces: 1. Time -> 2. Transform -> 3. Motion Blur -> 4. Shake/Twitch -> 5. Flicker -> 6. Colour.
     */
    fun evaluateFrame(
        chain: List<FfxEffectNode>,
        curves: FfxCurvesConfig = FfxCurvesConfig(),
        levels: FfxLevelsConfig = FfxLevelsConfig(),
        color: FfxColorConfig = FfxColorConfig(),
        timeNorm: Float,
        tSec: Float,
        enableReverse: Boolean = false,
    ): EvaluatedFfxUniforms {
        val activeNodes = orderedChain(chain.filter { it.enabled })
        val hasGrading = !curves.isNeutral() || !levels.isNeutral() || !color.isNeutral()
        if (activeNodes.isEmpty() && !hasGrading) {
            return EvaluatedFfxUniforms(isNeutralPassthrough = true)
        }

        val t = timeNorm.coerceIn(0f, 1f)
        var isReversed = false

        var cx = 0.5f
        var cy = 0.5f
        var zoom = 1.0f
        var rotDeg = 0f
        var shiftX = 0f
        var shiftY = 0f

        var motionBlur = 0f
        var blurDirX = 0f
        var blurDirY = 0f
        var wrapX = 3f
        var wrapY = 3f
        var bmcBright = 1.0f
        var bmcBias = 0.5f

        var rawShakeX = 0f
        var rawShakeY = 0f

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

        for (node in activeNodes) {
            when (node.mappedLunaEngine) {
                // Stage 1: Time (Twixtor)
                FfxEngines.TWIXTOR -> {
                    if (enableReverse) isReversed = true
                }

                // Stage 2: Transform (Zoom / Pan / Rotation from keyframes)
                FfxEngines.TRANSFORM -> {
                    val sc = (node.paramEval("scale", t, 100f) / 100f).coerceIn(0.4f, 3f)
                    zoom *= sc
                    val pxy = node.param("pos_xy")
                    if (pxy != null) {
                        shiftX += pxy.evaluateAt(t)
                        shiftY += pxy.evaluateYAt(t)
                    }
                    rotDeg += node.paramEval("rotation", t, 0f)
                }

                // Stage 3: Motion Blur (S_BlurMoCurves — directional motion-based, 50% reduced, Shutter 0 = NO blur)
                FfxEngines.BLUR_MO_CURVES -> {
                    val pCenter = node.param("center_xy")
                    cx = pCenter?.evaluateAt(t)?.coerceIn(0f, 1f) ?: 0.5f
                    cy = pCenter?.evaluateYAt(t)?.coerceIn(0f, 1f) ?: 0.5f
                    val zDist = node.paramEval("z_dist", t, 1.0f).coerceIn(0.3f, 2.5f)
                    zoom *= (1f / zDist)
                    rotDeg += node.paramEval("rotate", t, 0f)
                    val sx = node.paramEval("shift_x", t, 0f)
                    val sy = node.paramEval("shift_y", t, 0f)
                    shiftX += sx
                    shiftY += sy
                    val shDur = node.paramValue("shutter_duration", 1f).coerceIn(0f, 2f)
                    if (shDur > 0.001f) {
                        // Directional velocity estimate from transform delta across short window
                        val zPrev = node.paramEval("z_dist", (t - 0.02f).coerceIn(0f, 1f), zDist)
                        val zoomVel = abs(zDist - zPrev) * 14f + abs(zDist - 1.0f) * 0.45f
                        val panMag = kotlin.math.hypot(sx, sy)
                        val rawBlur = (zoomVel * 0.28f + panMag * 0.35f) * shDur * MOTION_BLUR_STRENGTH_SCALE
                        val clamped = rawBlur.coerceIn(0f, 0.125f)
                        if (clamped > motionBlur) {
                            motionBlur = clamped
                            blurDirX = if (panMag > 0.001f) sx / panMag else 0f
                            blurDirY = if (panMag > 0.001f) sy / panMag else 0f
                        }
                    }
                    bmcBias = node.paramValue("exposure_bias", 0.5f).coerceIn(0f, 1f)
                    bmcBright *= node.paramValue("brightness", 1f).coerceIn(0.2f, 2f)
                    wrapX = node.paramValue("wrap_x", 3f)
                    wrapY = node.paramValue("wrap_y", 3f)
                }

                // Stage 4: Shake / Twitch (Amount 0 = strictly zero move and zero blur)
                FfxEngines.SHAKE -> {
                    val amp = node.paramEval("amplitude", t, 0.35f).coerceIn(0f, 4f)
                    if (amp > 0.001f) {
                        val freq = node.paramValue("frequency", 6f).coerceIn(0.5f, 25f)
                        val xs = node.paramValue("x_shake", 55f) / 100f
                        val ys = node.paramValue("y_shake", 35f) / 100f
                        val zs = node.paramValue("z_shake", 0f)
                        val tilt = node.paramValue("tilt_shake", 0f)
                        val ox = computeShakeOffset(tSec, freq * 2f * PI.toFloat(), amp * 100f * xs)
                        val oy = cos(tSec * (freq * 1.37f) * 2f * PI.toFloat() + 0.7f) * (amp * 100f * ys) * 0.01f
                        val w3 = sin(tSec * (freq * 0.83f) * 2f * PI.toFloat() + 1.9f)
                        rawShakeX += ox
                        rawShakeY += oy
                        shiftX += ox * 0.042f
                        shiftY += oy * 0.036f
                        zoom *= (1f + w3 * amp * zs * 0.14f + kotlin.math.min(amp * 0.025f, 0.09f)).coerceIn(0.85f, 1.5f)
                        rotDeg += w3 * amp * tilt * 0.8f
                        if (node.paramValue("motion_blur", 1f) >= 0.5f) {
                            val len = node.paramValue("mo_blur_length", 1f).coerceIn(0f, 2f)
                            val mb = (amp * len * 0.04f * MOTION_BLUR_STRENGTH_SCALE).coerceIn(0f, 0.09f)
                            if (mb > motionBlur) {
                                motionBlur = mb
                                blurDirX = ox
                                blurDirY = oy
                            }
                        }
                    }
                }

                FfxEngines.TWITCH -> {
                    val amt = node.paramEval("amount", t, 50f).coerceIn(0f, 250f)
                    if (amt > 0.001f) {
                        val spd = node.paramValue("speed", 25f).coerceIn(0f, 60f)
                        val slide = (node.paramValue("slide_amount", 50f) / 100f).coerceIn(0f, 1.5f)
                        val light = (node.paramValue("light_amount", 35f) / 100f).coerceIn(0f, 1.5f)
                        val col = (node.paramValue("color_amount", 25f) / 100f).coerceIn(0f, 1.5f)
                        val rawOx = computeShakeOffset(tSec, spd, amt) * slide
                        val rawOy = cos(tSec * spd * 0.87f) * amt * 0.01f * slide
                        rawShakeX += rawOx
                        rawShakeY += rawOy
                        shiftX += rawOx * SHAKE_AMOUNT_UV_SCALE
                        shiftY += rawOy * (SHAKE_AMOUNT_UV_SCALE * 0.72f)
                        val normAmt = amt / 100f
                        val gate = ((sin(tSec * spd * 1.6f) * sin(tSec * spd * 0.73f)).pow(2f)).coerceIn(0f, 1f)
                        zoom *= (1f + gate * normAmt * 0.06f).coerceIn(1f, 1.25f)
                        rotDeg += sin(tSec * spd * 1.1f) * normAmt * 1.4f
                        rgbSplit = maxOf(rgbSplit, gate * normAmt * col * 0.016f)
                        flickerGain *= (1f + gate * normAmt * light * 0.30f)
                    }
                }

                FfxEngines.SHATTER -> {
                    val s = (node.paramValue("strength", 5f) / 10f).coerceIn(0f, 1.2f)
                    val op = node.paramValue("opacity", 1f).coerceIn(0f, 1f)
                    shatterAmt = maxOf(shatterAmt, s * op * (0.35f + 0.65f * sin(t * PI.toFloat()).coerceAtLeast(0f)))
                    rgbSplit = maxOf(rgbSplit, s * op * 0.010f)
                }

                // Stage 5: Flicker & Transition
                FfxEngines.FLICKER -> {
                    val amp = node.paramValue("amplitude", 0.2f).coerceIn(0f, 1.5f)
                    if (amp > 0.001f) {
                        val luma = node.paramValue("rand_luma_amp", 0.5f).coerceIn(0f, 1.5f)
                        val freq = node.paramValue("rand_freq", 30f).coerceIn(1f, 60f)
                        val waveFreq = node.paramValue("wave_freq", 5f).coerceIn(0f, 30f)
                        val br = node.paramValue("brightness", 1f).coerceIn(0.5f, 1.6f)
                        val pulse = sin(tSec * waveFreq * 2f * PI.toFloat()) * 0.5f +
                            sin(tSec * freq * 1.71f * PI.toFloat()) * 0.5f
                        flickerGain *= (br + pulse * amp * luma * 0.22f).coerceIn(0.5f, 1.65f)
                    }
                }

                FfxEngines.TRANSITION -> {
                    val op = (node.paramEval("opacity", t, 100f) / 100f).coerceIn(0f, 1f)
                    val rad = (node.paramEval("radius", t, 250f) / 500f).coerceIn(0.05f, 1.5f)
                    val blur = node.paramValue("blur", 0.35f).coerceIn(0f, 1f)
                    irisAmt = maxOf(irisAmt, op * 0.65f)
                    irisRadius = rad
                    motionBlur = maxOf(motionBlur, blur * op * 0.16f * MOTION_BLUR_STRENGTH_SCALE)
                    nodeExpBoost += op * 0.45f
                }

                // Stage 6: Colour / Sharpen / Exposure / Glow / FilmDamage
                FfxEngines.SHARPEN -> {
                    val a = node.paramEval("sharpen_amp", t, 1f).coerceIn(0f, 4f)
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

                FfxEngines.GLOW -> {
                    val inten = node.paramValue("exposure", 0.5f).coerceIn(0f, 2f)
                    val op = (node.paramValue("opacity", 60f) / 100f).coerceIn(0f, 1f)
                    glowAmt = (glowAmt + inten * op * 0.65f).coerceIn(0f, 1.4f)
                }

                FfxEngines.FILM_DAMAGE -> {
                    nodeGrainBoost = maxOf(nodeGrainBoost, (node.paramValue("grain_amp", 0.25f) * 0.35f).coerceIn(0f, 0.6f))
                    nodeVigBoost = maxOf(nodeVigBoost, (node.paramValue("vignette", 0.1f) * 0.7f).coerceIn(0f, 0.65f))
                }

                FfxEngines.COLOUR -> {
                    val str = (node.paramValue("strength", 100f) / 100f).coerceIn(0f, 1f)
                    nodeExpBoost += node.paramEval("exposure", t, 0f) * str * 0.22f
                    nodeContrastBoost += (node.paramValue("contrast", 0f) / 100f) * str * 0.32f
                    nodeSatBoost += (node.paramValue("saturation", 0f) / 100f) * str * 0.35f
                }

                else -> { /* FFX metadata nodes stay non-destructive */ }
            }
        }

        fun sampleCurve(pts: List<FfxCurvePoint>): FloatArray =
            FloatArray(9) { i -> FfxCurvesConfig.evaluateCurve(pts, i / 8f) }

        return EvaluatedFfxUniforms(
            centerXY = floatArrayOf(cx, cy),
            zoom = zoom.coerceIn(0.35f, 3.0f),
            rotateRad = (rotDeg * PI.toFloat()) / 180f,
            shiftXY = floatArrayOf(shiftX.coerceIn(-0.45f, 0.45f), shiftY.coerceIn(-0.45f, 0.45f)),
            motionBlur = motionBlur.coerceIn(0f, 0.14f),
            motionBlurDirXY = floatArrayOf(blurDirX, blurDirY),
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
                (color.exposure + nodeExpBoost).coerceIn(-1.5f, 1.8f),
                (color.contrast + nodeContrastBoost * 0.45f).coerceIn(-0.7f, 0.9f),
                (color.saturation + nodeSatBoost * 0.4f).coerceIn(-0.9f, 1.0f),
                color.vibrance.coerceIn(-0.8f, 0.9f),
            ),
            colorB = floatArrayOf(
                color.temperature.coerceIn(-0.8f, 0.8f),
                color.tint.coerceIn(-0.8f, 0.8f),
                color.highlights.coerceIn(-0.8f, 0.8f),
                color.shadows.coerceIn(-0.8f, 0.8f),
            ),
            colorC = floatArrayOf(
                color.whites.coerceIn(-0.8f, 0.8f),
                color.blacks.coerceIn(-0.8f, 0.8f),
                maxOf(color.vignette, nodeVigBoost).coerceIn(0f, 0.9f),
                maxOf(color.grain, nodeGrainBoost).coerceIn(0f, 0.7f),
            ),
            fade = color.fade.coerceIn(0f, 0.6f),
            shadowTint = floatArrayOf(color.shadowTintR, color.shadowTintG, color.shadowTintB),
            highlightTint = floatArrayOf(color.highlightTintR, color.highlightTintG, color.highlightTintB),
            levelsA = floatArrayOf(
                levels.inputBlack.coerceIn(0f, 0.45f),
                levels.inputWhite.coerceIn(0.55f, 1f),
                levels.gamma.coerceIn(0.35f, 2.5f),
                levels.outputBlack.coerceIn(0f, 0.45f),
            ),
            levelsOutW = levels.outputWhite.coerceIn(0.55f, 1f),
            curveM = sampleCurve(curves.master),
            curveR = sampleCurve(curves.red),
            curveG = sampleCurve(curves.green),
            curveB = sampleCurve(curves.blue),
            rawShakeOffsetX = rawShakeX,
            rawShakeOffsetY = rawShakeY,
            isReversedPlayback = isReversed,
            isNeutralPassthrough = false,
        )
    }

    /**
     * Software pixel renderer executing the SAME [evaluateFrame] uniforms for Timeline Thumbnails
     * so Preview, Timeline Thumbnails, and Export always pass through ONE engine.
     */
    fun renderFrame(
        source: Bitmap,
        preset: FfxPreset?,
        timeNorm: Float,
        tSec: Float = timeNorm * 2f,
    ): Bitmap {
        if (preset == null || !preset.hasAnyActiveVisualWork()) {
            return source
        }
        val u = evaluateFrame(preset, timeNorm, tSec)
        if (u.isNeutralPassthrough) return source

        val w = source.width
        val h = source.height
        val srcPixels = IntArray(w * h)
        source.getPixels(srcPixels, 0, w, 0, 0, w, h)
        val outPixels = IntArray(w * h)

        val cosR = cos(u.rotateRad)
        val sinR = sin(u.rotateRad)
        val cx = u.centerXY[0]
        val cy = u.centerXY[1]
        val sx = u.shiftXY[0]
        val sy = u.shiftXY[1]
        val zoom = u.zoom.coerceAtLeast(0.25f)
        val expMul = 2f.pow(u.colorA[0]) * u.bmcBrightness * (0.85f + u.bmcExposureBias * 0.30f) * u.flickerGain
        val contrast = 1f + u.colorA[1]
        val sat = u.colorA[2]
        val temp = u.colorB[0]
        val tint = u.colorB[1]
        val inBlack = u.levelsA[0]
        val inSpan = (u.levelsA[1] - inBlack).coerceAtLeast(0.05f)
        val invGamma = 1f / u.levelsA[2].coerceAtLeast(0.25f)
        val outBlack = u.levelsA[3]
        val outWhite = u.levelsOutW

        fun reflectCoord(v: Float): Float {
            val t = abs(v) % 2f
            return if (t > 1f) 2f - t else t
        }

        fun evalCurve9(arr: FloatArray, x: Float): Float {
            val scaled = x.coerceIn(0f, 1f) * 8f
            val idx = scaled.toInt().coerceIn(0, 7)
            val f = scaled - idx
            return arr[idx] + (arr[idx + 1] - arr[idx]) * f
        }

        for (y in 0 until h) {
            val v = if (h <= 1) 0.5f else y.toFloat() / (h - 1).toFloat()
            for (x in 0 until w) {
                val uCoord = if (w <= 1) 0.5f else x.toFloat() / (w - 1).toFloat()
                var px = uCoord - cx - sx
                var py = v - cy - sy
                val rx = (px * cosR - py * sinR) / zoom + cx
                val ry = (px * sinR + py * cosR) / zoom + cy
                val su = (reflectCoord(rx) * (w - 1)).roundToInt().coerceIn(0, w - 1)
                val sv = (reflectCoord(ry) * (h - 1)).roundToInt().coerceIn(0, h - 1)

                val p = srcPixels[sv * w + su]
                var r = ((p ushr 16) and 0xFF) / 255f
                var g = ((p ushr 8) and 0xFF) / 255f
                var b = (p and 0xFF) / 255f

                // Levels
                r = outBlack + (outWhite - outBlack) * ((r - inBlack) / inSpan).coerceIn(0f, 1f).pow(invGamma)
                g = outBlack + (outWhite - outBlack) * ((g - inBlack) / inSpan).coerceIn(0f, 1f).pow(invGamma)
                b = outBlack + (outWhite - outBlack) * ((b - inBlack) / inSpan).coerceIn(0f, 1f).pow(invGamma)

                // Curves (Master then R/G/B)
                r = evalCurve9(u.curveR, evalCurve9(u.curveM, r))
                g = evalCurve9(u.curveG, evalCurve9(u.curveM, g))
                b = evalCurve9(u.curveB, evalCurve9(u.curveM, b))

                // Exposure / Flicker / Contrast
                r = ((r * expMul) - 0.5f) * contrast + 0.5f
                g = ((g * expMul) - 0.5f) * contrast + 0.5f
                b = ((b * expMul) - 0.5f) * contrast + 0.5f

                // Temperature & Tint
                r += temp * 0.14f + tint * 0.04f
                g -= tint * 0.09f
                b -= temp * 0.14f - tint * 0.04f

                // Saturation
                val lum = 0.299f * r + 0.587f * g + 0.114f * b
                val satMul = (1f + sat).coerceAtLeast(0f)
                r = (lum + (r - lum) * satMul).coerceIn(0f, 1f)
                g = (lum + (g - lum) * satMul).coerceIn(0f, 1f)
                b = (lum + (b - lum) * satMul).coerceIn(0f, 1f)

                val ri = (r * 255f).roundToInt().coerceIn(0, 255)
                val gi = (g * 255f).roundToInt().coerceIn(0, 255)
                val bi = (b * 255f).roundToInt().coerceIn(0, 255)
                outPixels[y * w + x] = Color.argb(255, ri, gi, bi)
            }
        }
        return Bitmap.createBitmap(outPixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Deterministic signature for proxy cache invalidation. */
    fun chainSignature(preset: FfxPreset?, chain: List<FfxEffectNode> = emptyList()): String {
        val active = orderedChain(chain.ifEmpty { preset?.effects.orEmpty() })
        if (active.isEmpty() && (preset == null || !preset.hasAnyActiveVisualWork())) return "orig"
        val sb = StringBuilder()
        sb.append(preset?.id.orEmpty()).append(':').append(preset?.isEnabled ?: true)
            .append(':').append(preset?.enableReverse ?: false).append('|')
        active.forEach { fx ->
            sb.append(stageRank(fx)).append('-').append(fx.originalEffectName)
                .append('=').append(fx.enabled).append('[')
            fx.parameters.forEach { p ->
                sb.append(p.key).append(':').append(String.format(Locale.US, "%.3f", p.value))
                if (p.keyframes.isNotEmpty()) sb.append('{').append(p.keyframes.size).append('}')
                sb.append(';')
            }
            sb.append("]|")
        }
        preset?.let {
            sb.append("C:").append(it.curves.hashCode())
                .append("L:").append(it.levels.hashCode())
                .append("K:").append(it.color.hashCode())
        }
        return sb.toString().hashCode().toUInt().toString(16)
    }
}
