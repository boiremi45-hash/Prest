package com.example.domain.cc

import com.example.data.model.CcEffectKeyframe
import com.example.data.model.CcLayerEffectSpec
import com.example.data.model.CcLayerSpec
import com.example.data.model.CcPreset
import com.example.data.model.CcTrackItem
import com.example.data.model.CubicBezierPoints
import com.example.data.model.HslBandValue
import com.example.data.model.HslColorBand
import com.example.data.model.RgbCurvesSpec
import java.util.Locale
import kotlin.math.abs

data class EvaluatedCcFrame(
    val exposure: Float = 0f,
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val hueDeg: Float = 0f,
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val whites: Float = 0f,
    val blacks: Float = 0f,
    val gamma: Float = 1f,
    val vibrance: Float = 0f,
    val sharpen: Float = 0f,
    val vignette: Float = 0f,
    val glow: Float = 0f,
    val blur: Float = 0f,
    val grain: Float = 0f,
    val chromaticAberration: Float = 0f,
    val gradientAmount: Float = 0f,
    val gradientColorR: Float = 0f,
    val gradientColorG: Float = 0f,
    val gradientColorB: Float = 0f,
    val shake: Float = 0f,
    val zoomPulse: Float = 0f,
    val rotationDeg: Float = 0f,
    val hasAnyEffect: Boolean = false,
)

object CcLayerEvaluator {

    fun evaluateTracks(
        ccTracks: List<CcTrackItem>,
        fallbackPreset: CcPreset?,
        fallbackIntensity: Float,
        timelineMs: Long,
    ): EvaluatedCcFrame {
        val activeTracks = ccTracks.filter { track ->
            track.isEnabled && track.intensity > 0.005f &&
                timelineMs >= track.startMs && timelineMs <= track.endMs &&
                track.endMs > track.startMs
        }
        if (activeTracks.isNotEmpty()) {
            var acc = Acc()
            for (track in activeTracks) {
                val trackDur = (track.endMs - track.startMs).coerceAtLeast(1L).toFloat()
                val localTimelineMs = (timelineMs - track.startMs).coerceAtLeast(0L)
                val progress01 = (localTimelineMs.toFloat() / trackDur).coerceIn(0f, 1f)
                val layers = track.layers.ifEmpty { track.presetSnapshot.resolvedLayers() }
                if (layers.isEmpty() && track.presetSnapshot.hasAnyVisualEffect()) {
                    accumulateScalarPreset(acc, track.presetSnapshot, track.intensity.coerceIn(0f, 1f))
                } else {
                    accumulateLayers(acc, layers, progress01, track.intensity.coerceIn(0f, 1f), localTimelineMs)
                }
            }
            return acc.toFrame()
        }

        val preset = fallbackPreset ?: return EvaluatedCcFrame()
        val intensity = fallbackIntensity.coerceIn(0f, 1f)
        if (intensity <= 0.005f || !preset.hasAnyVisualEffect()) return EvaluatedCcFrame()
        val layers = preset.decodeLayers()
        if (layers.isNotEmpty()) {
            val acc = Acc()
            accumulateLayers(acc, layers, progress01 = 0f, trackWeight = intensity, localTimelineMs = timelineMs)
            return acc.toFrame()
        }
        val acc = Acc()
        accumulateScalarPreset(acc, preset, intensity)
        return acc.toFrame()
    }

    fun mergeCurvesAndHsl(
        ccTracks: List<CcTrackItem>,
        fallbackPreset: CcPreset?,
    ): Pair<RgbCurvesSpec?, Map<HslColorBand, HslBandValue>> {
        val enabledTracks = ccTracks.filter { it.isEnabled && it.intensity > 0.005f }
        if (enabledTracks.isEmpty()) {
            val c = fallbackPreset?.decodeCurves()
            val h = fallbackPreset?.decodeHsl().orEmpty()
            return c to h
        }
        var curves: RgbCurvesSpec? = null
        val hsl = mutableMapOf<HslColorBand, HslBandValue>()
        for (track in enabledTracks) {
            val w = track.intensity.coerceIn(0f, 1f)
            val layers = track.layers.ifEmpty { track.presetSnapshot.resolvedLayers() }
            for (layer in layers) {
                if (!layer.isEnabled) continue
                for (fx in layer.effects) {
                    if (!fx.enabled) continue
                    val fc = fx.curves
                    if (fc != null && !fc.isIdentity()) {
                        curves = fc
                    }
                    fx.hsl.forEach { (band, v) ->
                        val cur = hsl[band] ?: HslBandValue()
                        hsl[band] = HslBandValue(
                            hue = (cur.hue + v.hue * w).coerceIn(-50f, 50f),
                            saturation = (cur.saturation + v.saturation * w).coerceIn(-50f, 50f),
                            lightness = (cur.lightness + v.lightness * w).coerceIn(-50f, 50f),
                        )
                    }
                }
            }
            if (curves == null) {
                val pc = track.presetSnapshot.decodeCurves()
                if (pc != null && !pc.isIdentity()) curves = pc
            }
            if (hsl.isEmpty()) {
                hsl.putAll(track.presetSnapshot.decodeHsl())
            }
        }
        return curves to hsl
    }

    private class Acc {
        var exposure = 0f
        var brightness = 0f
        var contrast = 0f
        var saturation = 0f
        var hueDeg = 0f
        var temperature = 0f
        var tint = 0f
        var highlights = 0f
        var shadows = 0f
        var whites = 0f
        var blacks = 0f
        var gammaDelta = 0f
        var vibrance = 0f
        var sharpen = 0f
        var vignette = 0f
        var glow = 0f
        var blur = 0f
        var grain = 0f
        var chromatic = 0f
        var gradientAmt = 0f
        var gradR = 0f
        var gradG = 0f
        var gradB = 0f
        var shake = 0f
        var zoomPulse = 0f
        var rotationDeg = 0f
        var touched = false

        fun toFrame(): EvaluatedCcFrame = EvaluatedCcFrame(
            exposure = exposure.coerceIn(-2.0f, 2.0f),
            brightness = brightness.coerceIn(-1.0f, 1.0f),
            contrast = contrast.coerceIn(-1.0f, 1.5f),
            saturation = saturation.coerceIn(-100f, 150f),
            hueDeg = hueDeg.coerceIn(-180f, 180f),
            temperature = temperature.coerceIn(-1.0f, 1.0f),
            tint = tint.coerceIn(-1.0f, 1.0f),
            highlights = highlights.coerceIn(-1.0f, 1.0f),
            shadows = shadows.coerceIn(-1.0f, 1.0f),
            whites = whites.coerceIn(-1.0f, 1.0f),
            blacks = blacks.coerceIn(-1.0f, 1.0f),
            gamma = (1.0f + gammaDelta).coerceIn(0.25f, 3.0f),
            vibrance = vibrance.coerceIn(-1.0f, 1.0f),
            sharpen = sharpen.coerceIn(-0.5f, 2.5f),
            vignette = vignette.coerceIn(0f, 1.2f),
            glow = glow.coerceIn(0f, 1.2f),
            blur = blur.coerceIn(0f, 25f),
            grain = grain.coerceIn(0f, 1.0f),
            chromaticAberration = chromatic.coerceIn(0f, 1.0f),
            gradientAmount = gradientAmt.coerceIn(0f, 1.0f),
            gradientColorR = gradR.coerceIn(0f, 1f),
            gradientColorG = gradG.coerceIn(0f, 1f),
            gradientColorB = gradB.coerceIn(0f, 1f),
            shake = shake.coerceIn(0f, 1.0f),
            zoomPulse = zoomPulse.coerceIn(0f, 1.0f),
            rotationDeg = rotationDeg.coerceIn(-180f, 180f),
            hasAnyEffect = touched,
        )
    }

    private fun accumulateScalarPreset(acc: Acc, preset: CcPreset, w: Float) {
        acc.touched = true
        acc.exposure += (preset.exposure * w).toFloat()
        acc.brightness += (preset.brightness * w).toFloat()
        acc.contrast += (preset.contrast * w).toFloat()
        acc.saturation += (preset.saturation * w).toFloat()
        acc.hueDeg += (preset.hueShift * w).toFloat()
        acc.temperature += (preset.temperature * w).toFloat()
        acc.tint += (preset.tint * w).toFloat()
        acc.highlights += (preset.highlights * w).toFloat()
        acc.shadows += (preset.shadows * w).toFloat()
        acc.vignette += (preset.vignetteIntensity * w).toFloat()
        acc.glow += (preset.glowIntensity * w).toFloat()
        acc.grain += (preset.grainAmount * w).toFloat()
        acc.blur = maxOf(acc.blur, (preset.blurRadius * w).toFloat())
        acc.shake = maxOf(acc.shake, (preset.shakeIntensity * w).toFloat())
        acc.zoomPulse = maxOf(acc.zoomPulse, (preset.zoomPulse * w).toFloat())
        acc.rotationDeg += (preset.rotationDegrees * w).toFloat()
    }

    private fun accumulateLayers(
        acc: Acc,
        layers: List<CcLayerSpec>,
        progress01: Float,
        trackWeight: Float,
        localTimelineMs: Long? = null,
    ) {
        for (layer in layers) {
            if (!layer.isEnabled) continue
            if (progress01 < layer.start01 - 0.001f || progress01 > layer.end01 + 0.001f) continue
            val layerSpan = (layer.end01 - layer.start01).coerceAtLeast(0.0001f)
            val localP01 = ((progress01 - layer.start01) / layerSpan).coerceIn(0f, 1f)
            val w = (trackWeight * layer.opacity.coerceIn(0f, 1f)).coerceIn(0f, 1f)
            if (w <= 0.001f) continue

            for (fx in layer.effects) {
                if (!fx.enabled) continue
                acc.touched = true
                evalParam(fx, "exposure", localP01, localTimelineMs)?.let { acc.exposure += it * w }
                evalParam(fx, "brightness", localP01, localTimelineMs)?.let { acc.brightness += it * w }
                evalParam(fx, "contrast", localP01, localTimelineMs)?.let { acc.contrast += it * w }
                evalParam(fx, "saturation", localP01, localTimelineMs)?.let { acc.saturation += it * w }
                evalParam(fx, "hue_shift", localP01, localTimelineMs)?.let { acc.hueDeg += it * w }
                evalParam(fx, "temperature", localP01, localTimelineMs)?.let { acc.temperature += it * w }
                evalParam(fx, "tint", localP01, localTimelineMs)?.let { acc.tint += it * w }
                evalParam(fx, "highlights", localP01, localTimelineMs)?.let { acc.highlights += it * w }
                evalParam(fx, "shadows", localP01, localTimelineMs)?.let { acc.shadows += it * w }
                evalParam(fx, "whites", localP01, localTimelineMs)?.let { acc.whites += it * w }
                evalParam(fx, "blacks", localP01, localTimelineMs)?.let { acc.blacks += it * w }
                evalParam(fx, "gamma", localP01, localTimelineMs)?.let { acc.gammaDelta += (it - 1.0f) * w }
                evalParam(fx, "vibrance", localP01, localTimelineMs)?.let { acc.vibrance += it * w }
                evalParam(fx, "sharpen", localP01, localTimelineMs)?.let { acc.sharpen += it * w }
                evalParam(fx, "vignette", localP01, localTimelineMs)?.let { acc.vignette += it * w }
                evalParam(fx, "glow", localP01, localTimelineMs)?.let { acc.glow += it * w }
                evalParam(fx, "blur", localP01, localTimelineMs)?.let { acc.blur = maxOf(acc.blur, it * w) }
                evalParam(fx, "grain", localP01, localTimelineMs)?.let { acc.grain += it * w }
                evalParam(fx, "chromatic_aberration", localP01, localTimelineMs)?.let { acc.chromatic += it * w }
                evalParam(fx, "shake", localP01, localTimelineMs)?.let { acc.shake = maxOf(acc.shake, it * w) }
                evalParam(fx, "rotation", localP01, localTimelineMs)?.let { acc.rotationDeg += it * w }

                val gradAmt = evalParam(fx, "gradient", localP01, localTimelineMs)
                if (gradAmt != null && gradAmt > 0.005f) {
                    val r = evalParam(fx, "grad_r", localP01, localTimelineMs) ?: 0.9f
                    val g = evalParam(fx, "grad_g", localP01, localTimelineMs) ?: 0.55f
                    val b = evalParam(fx, "grad_b", localP01, localTimelineMs) ?: 0.85f
                    acc.gradientAmt = maxOf(acc.gradientAmt, gradAmt * w)
                    acc.gradR = r
                    acc.gradG = g
                    acc.gradB = b
                }
            }
        }
    }

    fun evalParam(
        fx: CcLayerEffectSpec,
        key: String,
        progress01: Float,
        localTimelineMs: Long? = null,
    ): Float? {
        val kfs = fx.keyframes[key]
        if (!kfs.isNullOrEmpty()) {
            return interpolateKeyframes(kfs, progress01, localTimelineMs)
        }
        return fx.scalarValues[key]
    }

    fun interpolateKeyframes(
        keyframes: List<CcEffectKeyframe>,
        progress01: Float,
        localTimelineMs: Long? = null,
    ): Float {
        if (keyframes.isEmpty()) return 0f
        if (keyframes.size == 1) return keyframes.first().value
        if (localTimelineMs != null && keyframes.all { it.timeMs != null }) {
            val sorted = keyframes.sortedBy { it.timeMs!! }
            val tMs = localTimelineMs.coerceAtLeast(0L)
            if (tMs <= sorted.first().timeMs!!) return sorted.first().value
            if (tMs >= sorted.last().timeMs!!) return sorted.last().value
            for (i in 0 until sorted.lastIndex) {
                val a = sorted[i]
                val b = sorted[i + 1]
                val aMs = a.timeMs!!
                val bMs = b.timeMs!!
                if (tMs in aMs..bMs) {
                    val span = bMs - aMs
                    if (span <= 0L) return b.value
                    val rawU = ((tMs - aMs).toFloat() / span.toFloat()).coerceIn(0f, 1f)
                    val u = applyEasing(rawU, a.easing, a.bezier)
                    return a.value + (b.value - a.value) * u
                }
            }
            return sorted.last().value
        }

        val sorted = keyframes.sortedBy { it.time01 }
        val t = progress01.coerceIn(0f, 1f)
        if (t <= sorted.first().time01) return sorted.first().value
        if (t >= sorted.last().time01) return sorted.last().value
        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (t >= a.time01 && t <= b.time01) {
                val span = (b.time01 - a.time01)
                if (span <= 0.00001f) return b.value
                val rawU = ((t - a.time01) / span).coerceIn(0f, 1f)
                val u = applyEasing(rawU, a.easing, a.bezier)
                return a.value + (b.value - a.value) * u
            }
        }
        return sorted.last().value
    }

    private fun applyEasing(u: Float, easing: String, bezier: CubicBezierPoints? = null): Float {
        return when (easing.lowercase(Locale.US).trim()) {
            "step", "hold", "none", "2" -> 0f
            "bezier", "1" -> bezier?.evaluate(u) ?: u // Fallback safely to linear when control points omitted
            "ease_in", "in", "quad_in" -> u * u
            "ease_out", "out", "quad_out" -> 1f - (1f - u) * (1f - u)
            "ease_in_out", "inout", "cubic" -> u * u * (3f - 2f * u)
            else -> u
        }
    }

    fun hasAnimatedKeyframes(layers: List<CcLayerSpec>): Boolean =
        layers.any { layer -> layer.effects.any { fx -> fx.keyframes.values.any { it.size >= 2 } } }

    fun describeParamValue(key: String, value: Float): String {
        val label = when (key) {
            "exposure" -> "Exposure"
            "brightness" -> "Brightness"
            "contrast" -> "Contrast"
            "saturation" -> "Saturation"
            "hue_shift" -> "Hue"
            "temperature" -> "Temp"
            "tint" -> "Tint"
            "highlights" -> "Highlights"
            "shadows" -> "Shadows"
            "whites" -> "Whites"
            "blacks" -> "Blacks"
            "gamma" -> "Gamma"
            "vibrance" -> "Vibrance"
            "sharpen" -> "Sharpen"
            "vignette" -> "Vignette"
            "glow" -> "Glow"
            "blur" -> "Blur"
            "grain" -> "Grain"
            "chromatic_aberration" -> "Chromatic"
            "gradient" -> "Gradient"
            "shake" -> "Shake"
            else -> key.replace('_', ' ').replaceFirstChar { it.uppercaseChar() }
        }
        val formatted = if (abs(value) >= 10f) {
            String.format(Locale.US, "%.0f", value)
        } else {
            String.format(Locale.US, "%+.2f", value)
        }
        return "$label: $formatted"
    }
}
