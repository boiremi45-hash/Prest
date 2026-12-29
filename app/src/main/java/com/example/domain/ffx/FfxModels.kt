package com.example.domain.ffx

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class FfxPresetType(val badge: String, val groupLabel: String) {
    REVERSE("REVERSE", "REVERSE"),
    CC("CC", "CC"),
    SHAKE("SHAKE", "SHAKE & TRANSITION"),
    TRANSITION("TRANSITION", "SHAKE & TRANSITION"),
}

@Serializable
enum class FfxPresetSource {
    MY_PACK,
    IMPORTED,
}

@Serializable
enum class FfxParamType {
    FLOAT,
    INT,
    BOOL,
    POINT_XY,
    ENUM,
    COLOR,
}

@Serializable
data class FfxKeyframe(
    val timeNorm: Float = 0f,
    val value: Float = 0f,
    val valueY: Float = 0f,
    val interpolation: String = "bezier",
)

@Serializable
data class FfxParameter(
    val key: String,
    val label: String,
    val type: FfxParamType = FfxParamType.FLOAT,
    val value: Float = 0f,
    val valueY: Float = 0f,
    val min: Float = 0f,
    val max: Float = 1f,
    val step: Float = 0.01f,
    val enumLabels: List<String> = emptyList(),
    val unit: String = "",
    val colorArgb: Long = 0xFFFFFFFFL,
    val keyframes: List<FfxKeyframe> = emptyList(),
) {
    fun evaluateAt(timeNorm: Float): Float {
        if (keyframes.isEmpty()) return value
        val t = timeNorm.coerceIn(0f, 1f)
        val sorted = keyframes.sortedBy { it.timeNorm }
        if (t <= sorted.first().timeNorm) return sorted.first().value
        if (t >= sorted.last().timeNorm) return sorted.last().value
        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (t in a.timeNorm..b.timeNorm) {
                val span = (b.timeNorm - a.timeNorm).coerceAtLeast(0.0001f)
                val u = ((t - a.timeNorm) / span).coerceIn(0f, 1f)
                val eased = if (a.interpolation == "hold") 0f
                else if (a.interpolation == "bezier") u * u * (3f - 2f * u)
                else u
                return a.value + (b.value - a.value) * eased
            }
        }
        return value
    }

    fun evaluateYAt(timeNorm: Float): Float {
        if (keyframes.isEmpty()) return valueY
        val t = timeNorm.coerceIn(0f, 1f)
        val sorted = keyframes.sortedBy { it.timeNorm }
        if (t <= sorted.first().timeNorm) return sorted.first().valueY
        if (t >= sorted.last().timeNorm) return sorted.last().valueY
        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (t in a.timeNorm..b.timeNorm) {
                val span = (b.timeNorm - a.timeNorm).coerceAtLeast(0.0001f)
                val u = ((t - a.timeNorm) / span).coerceIn(0f, 1f)
                val eased = if (a.interpolation == "hold") 0f else u * u * (3f - 2f * u)
                return a.valueY + (b.valueY - a.valueY) * eased
            }
        }
        return valueY
    }
}

@Serializable
data class FfxEffectNode(
    val id: String = UUID.randomUUID().toString(),
    val originalEffectName: String,
    val displayName: String,
    val mappedLunaEngine: String,
    val isApproximated: Boolean = false,
    val approximationNote: String = "",
    val enabled: Boolean = true,
    val parameters: List<FfxParameter> = emptyList(),
) {
    fun paramValue(key: String, default: Float = 0f): Float =
        parameters.firstOrNull { it.key == key }?.value ?: default

    fun paramEval(key: String, timeNorm: Float, default: Float = 0f): Float =
        parameters.firstOrNull { it.key == key }?.evaluateAt(timeNorm) ?: default

    fun param(key: String): FfxParameter? =
        parameters.firstOrNull { it.key == key }

    fun withParamUpdated(
        key: String,
        newValue: Float,
        newValueY: Float? = null,
    ): FfxEffectNode = copy(
        parameters = parameters.map { p ->
            if (p.key != key) {
                p
            } else {
                val nextValueY = newValueY ?: p.valueY
                val nextKfs = when {
                    p.keyframes.isEmpty() -> emptyList()
                    kotlin.math.abs(newValue) <= 0.0001f && (newValueY == null || kotlin.math.abs(newValueY) <= 0.0001f) -> emptyList()
                    else -> {
                        val delta = newValue - p.value
                        val deltaY = nextValueY - p.valueY
                        p.keyframes.map { kf ->
                            kf.copy(
                                value = (kf.value + delta).coerceIn(p.min, p.max),
                                valueY = (kf.valueY + deltaY).coerceIn(p.min, p.max),
                            )
                        }
                    }
                }
                p.copy(value = newValue, valueY = nextValueY, keyframes = nextKfs)
            }
        }
    )

    fun withKeyframeToggled(key: String, timeNorm: Float): FfxEffectNode {
        val t = timeNorm.coerceIn(0f, 1f)
        return copy(
            parameters = parameters.map { p ->
                if (p.key != key) p
                else {
                    val existing = p.keyframes.firstOrNull { kotlin.math.abs(it.timeNorm - t) < 0.04f }
                    val updated = if (existing != null) {
                        p.keyframes.filterNot { it === existing }
                    } else {
                        (p.keyframes + FfxKeyframe(t, p.value, p.valueY, "bezier"))
                            .sortedBy { it.timeNorm }
                    }
                    p.copy(keyframes = updated)
                }
            }
        )
    }
}

@Serializable
data class FfxCurvePoint(
    val x: Float,
    val y: Float,
)

@Serializable
data class FfxCurvesConfig(
    val master: List<FfxCurvePoint> = defaultCurve(),
    val red: List<FfxCurvePoint> = defaultCurve(),
    val green: List<FfxCurvePoint> = defaultCurve(),
    val blue: List<FfxCurvePoint> = defaultCurve(),
) {
    fun isNeutral(): Boolean =
        isNeutralCurve(master) && isNeutralCurve(red) && isNeutralCurve(green) && isNeutralCurve(blue)

    companion object {
        fun defaultCurve(): List<FfxCurvePoint> = listOf(
            FfxCurvePoint(0f, 0f),
            FfxCurvePoint(0.25f, 0.25f),
            FfxCurvePoint(0.5f, 0.5f),
            FfxCurvePoint(0.75f, 0.75f),
            FfxCurvePoint(1f, 1f),
        )

        private fun isNeutralCurve(pts: List<FfxCurvePoint>): Boolean =
            pts.all { kotlin.math.abs(it.x - it.y) < 0.01f }

        fun evaluateCurve(pts: List<FfxCurvePoint>, xInput: Float): Float {
            if (pts.isEmpty()) return xInput.coerceIn(0f, 1f)
            val x = xInput.coerceIn(0f, 1f)
            val sorted = pts.sortedBy { it.x }
            if (x <= sorted.first().x) return sorted.first().y.coerceIn(0f, 1f)
            if (x >= sorted.last().x) return sorted.last().y.coerceIn(0f, 1f)
            for (i in 0 until sorted.lastIndex) {
                val a = sorted[i]
                val b = sorted[i + 1]
                if (x in a.x..b.x) {
                    val span = (b.x - a.x).coerceAtLeast(0.0001f)
                    val u = ((x - a.x) / span).coerceIn(0f, 1f)
                    val smooth = u * u * (3f - 2f * u)
                    return (a.y + (b.y - a.y) * smooth).coerceIn(0f, 1f)
                }
            }
            return x
        }
    }
}

@Serializable
data class FfxLevelsConfig(
    val inputBlack: Float = 0f,
    val inputWhite: Float = 1f,
    val gamma: Float = 1f,
    val outputBlack: Float = 0f,
    val outputWhite: Float = 1f,
) {
    fun isNeutral(): Boolean =
        kotlin.math.abs(inputBlack) < 0.005f &&
            kotlin.math.abs(inputWhite - 1f) < 0.005f &&
            kotlin.math.abs(gamma - 1f) < 0.01f &&
            kotlin.math.abs(outputBlack) < 0.005f &&
            kotlin.math.abs(outputWhite - 1f) < 0.005f
}

@Serializable
data class FfxColorConfig(
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val vibrance: Float = 0f,
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val whites: Float = 0f,
    val blacks: Float = 0f,
    val vignette: Float = 0f,
    val grain: Float = 0f,
    val fade: Float = 0f,
    val shadowTintR: Float = 0f,
    val shadowTintG: Float = 0f,
    val shadowTintB: Float = 0f,
    val highlightTintR: Float = 0f,
    val highlightTintG: Float = 0f,
    val highlightTintB: Float = 0f,
) {
    fun isNeutral(): Boolean =
        kotlin.math.abs(exposure) < 0.005f &&
            kotlin.math.abs(contrast) < 0.005f &&
            kotlin.math.abs(saturation) < 0.005f &&
            kotlin.math.abs(vibrance) < 0.005f &&
            kotlin.math.abs(temperature) < 0.005f &&
            kotlin.math.abs(tint) < 0.005f &&
            kotlin.math.abs(highlights) < 0.005f &&
            kotlin.math.abs(shadows) < 0.005f &&
            kotlin.math.abs(whites) < 0.005f &&
            kotlin.math.abs(blacks) < 0.005f &&
            kotlin.math.abs(vignette) < 0.005f &&
            kotlin.math.abs(grain) < 0.005f &&
            kotlin.math.abs(fade) < 0.005f &&
            kotlin.math.abs(shadowTintR) < 0.005f &&
            kotlin.math.abs(shadowTintG) < 0.005f &&
            kotlin.math.abs(shadowTintB) < 0.005f &&
            kotlin.math.abs(highlightTintR) < 0.005f &&
            kotlin.math.abs(highlightTintG) < 0.005f &&
            kotlin.math.abs(highlightTintB) < 0.005f
}

@Serializable
data class FfxPreset(
    val id: String,
    val name: String,
    val fileName: String,
    val type: FfxPresetType,
    val source: FfxPresetSource = FfxPresetSource.MY_PACK,
    val reasoning: String = "",
    val summary: String = "",
    val effects: List<FfxEffectNode> = emptyList(),
    val fitToClip: Boolean = true,
    val enableReverse: Boolean = false,
    val enableFrameBlend: Boolean = false,
    val isEnabled: Boolean = true,
    val curves: FfxCurvesConfig = FfxCurvesConfig(),
    val levels: FfxLevelsConfig = FfxLevelsConfig(),
    val color: FfxColorConfig = FfxColorConfig(),
    val beforeTintArgb: Long = 0xFF2B3445L,
    val afterTintArgb: Long = 0xFF33E8C8L,
    val afterAccentArgb: Long = 0xFF4F8FFFL,
    val originalSizeBytes: Int = 0,
    val parsedKeyframeCount: Int = 0,
) {
    fun hasTwixtorEnabled(): Boolean =
        effects.any { it.enabled && it.mappedLunaEngine == FfxEngines.TWIXTOR }

    fun shouldReversePlayback(): Boolean =
        isEnabled && enableReverse && (effects.none { it.mappedLunaEngine == FfxEngines.TWIXTOR } || hasTwixtorEnabled())

    fun activeEffectCount(): Int = effects.count { it.enabled }

    fun hasAnyActiveVisualWork(): Boolean {
        if (!isEnabled) return false
        return effects.any { it.enabled } || !curves.isNeutral() || !levels.isNeutral() || !color.isNeutral()
    }

    fun contentHash(): String {
        val sb = StringBuilder()
        sb.append(id).append(':').append(isEnabled).append(':')
            .append(enableReverse).append(':').append(fitToClip).append(':')
            .append(enableFrameBlend).append('|')
        effects.forEach { fx ->
            sb.append(fx.originalEffectName).append('=').append(fx.enabled).append('[')
            fx.parameters.forEach { p ->
                sb.append(p.key).append(':').append("%.3f".format(java.util.Locale.US, p.value))
                if (p.type == FfxParamType.POINT_XY) {
                    sb.append(',').append("%.3f".format(java.util.Locale.US, p.valueY))
                }
                if (p.keyframes.isNotEmpty()) {
                    sb.append('{').append(p.keyframes.size).append('}')
                }
                sb.append(';')
            }
            sb.append("]|")
        }
        sb.append("C:").append(curves.hashCode())
            .append("L:").append(levels.hashCode())
            .append("K:").append(color.hashCode())
        return sb.toString().hashCode().toUInt().toString(16)
    }

    fun withEffectToggled(effectId: String): FfxPreset = copy(
        effects = effects.map { if (it.id == effectId) it.copy(enabled = !it.enabled) else it }
    )

    fun withEffectMoved(effectId: String, delta: Int): FfxPreset {
        val idx = effects.indexOfFirst { it.id == effectId }
        if (idx < 0) return this
        val target = (idx + delta).coerceIn(0, effects.lastIndex)
        if (target == idx) return this
        val mutable = effects.toMutableList()
        val item = mutable.removeAt(idx)
        mutable.add(target, item)
        return copy(effects = mutable)
    }

    fun withEffectDeleted(effectId: String): FfxPreset = copy(
        effects = effects.filterNot { it.id == effectId }
    )

    fun withEffectUpdated(effectId: String, transform: (FfxEffectNode) -> FfxEffectNode): FfxPreset = copy(
        effects = effects.map { if (it.id == effectId) transform(it) else it }
    )
}

object FfxEngines {
    const val SHARPEN = "S_Sharpen"
    const val BLUR_MO_CURVES = "S_BlurMoCurves"
    const val SHAKE = "S_Shake"
    const val FLICKER = "S_Flicker"
    const val TWIXTOR = "Twixtor"
    const val COLOUR = "Colour"
    const val GLOW = "Glow"
    const val FILM_DAMAGE = "FilmDamage"
    const val TRANSFORM = "Transform"
    const val TRANSITION = "Transition"
    const val SHATTER = "Shatter"
    const val TWITCH = "Twitch"
    const val GENERIC = "Generic"
}

sealed interface FfxParseResult {
    data class Success(
        val preset: FfxPreset,
        val warnings: List<String> = emptyList(),
    ) : FfxParseResult

    data class BatchSuccess(
        val presets: List<FfxPreset>,
        val failedFiles: List<Pair<String, String>> = emptyList(),
    ) : FfxParseResult

    data class Error(
        val message: String,
    ) : FfxParseResult
}
