package com.example.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

enum class PresetCategory(val label: String) {
    COLOR_GRADE("Color Grade"),
    MOTION_SHAKE("Motion & Shake"),
    GLOW_OPTICS("Glow & Optics"),
    FILM_RETRO("Film & Retro"),
    TRANSFORM("Transform"),
    CUSTOM_CC("Custom XML CC");

    companion object {
        fun fromLabel(label: String): PresetCategory =
            entries.firstOrNull { it.label.equals(label, ignoreCase = true) } ?: CUSTOM_CC
    }
}

enum class CcSortMode(val label: String) {
    RECENT("Recent"),
    NAME_AZ("A-Z"),
    FAVOURITES("Favourites"),
}

@Serializable
data class CubicBezierPoints(
    val x1: Float = 0.25f,
    val y1: Float = 0.1f,
    val x2: Float = 0.25f,
    val y2: Float = 1.0f,
) {
    fun evaluate(rawT: Float): Float {
        val t = rawT.coerceIn(0f, 1f)
        val p1x = x1.coerceIn(0f, 1f)
        val p2x = x2.coerceIn(0f, 1f)
        var u = t
        for (i in 0 until 6) {
            val inv = 1f - u
            val x = 3f * inv * inv * u * p1x + 3f * inv * u * u * p2x + u * u * u
            val dx = 3f * inv * inv * p1x + 6f * inv * u * (p2x - p1x) + 3f * u * u * (1f - p2x)
            if (kotlin.math.abs(dx) < 1e-4f) break
            u = (u - (x - t) / dx).coerceIn(0f, 1f)
        }
        val inv = 1f - u
        return 3f * inv * inv * u * y1 + 3f * inv * u * u * y2 + u * u * u
    }
}

@Serializable
data class CcEffectKeyframe(
    val time01: Float,
    val value: Float,
    val easing: String = "linear",
    val timeMs: Long? = null,
    val bezier: CubicBezierPoints? = null,
)

@Serializable
data class CcLayerEffectSpec(
    val effectId: String = "",
    val effectType: String = "color",
    val displayName: String = "Color Adjust",
    val enabled: Boolean = true,
    val scalarValues: Map<String, Float> = emptyMap(),
    val keyframes: Map<String, List<CcEffectKeyframe>> = emptyMap(),
    val curves: RgbCurvesSpec? = null,
    val hsl: Map<HslColorBand, HslBandValue> = emptyMap(),
)

@Serializable
data class CcLayerSpec(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Adjustment Layer",
    val isEnabled: Boolean = true,
    val blendMode: String = "normal",
    val opacity: Float = 1.0f,
    val start01: Float = 0f,
    val end01: Float = 1f,
    val effects: List<CcLayerEffectSpec> = emptyList(),
    val unsupportedEffects: List<String> = emptyList(),
)

@Serializable
data class CcPreset(
    val id: String = "",
    val name: String = "",
    val fileName: String = "",
    val category: String = PresetCategory.COLOR_GRADE.label,
    val description: String = "",
    val sourceType: String = "studio", // "studio" (built-in) vs "imported_xml" / "imported_cube" / "user_cc" (My CCs)
    val presetFormat: String = "XML_CC", // "XML_CC" | "CUBE_LUT"
    val ccVersion: String = "LUNA XML CC v1",
    val effectModules: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val isFavorite: Boolean = false,
    val brightness: Double = 0.0,        // -1.0 .. 1.0
    val exposure: Double = 0.0,          // -1.0 .. 1.0
    val contrast: Double = 0.0,          // -1.0 .. 1.0
    val saturation: Double = 0.0,        // -100.0 .. 100.0
    val hueShift: Double = 0.0,          // -180.0 .. 180.0
    val temperature: Double = 0.0,       // -1.0 .. 1.0
    val tint: Double = 0.0,              // -1.0 .. 1.0
    val highlights: Double = 0.0,        // -1.0 .. 1.0
    val shadows: Double = 0.0,           // -1.0 .. 1.0
    val vignetteIntensity: Double = 0.0, // 0.0 .. 1.0
    val glowIntensity: Double = 0.0,     // 0.0 .. 1.0
    val grainAmount: Double = 0.0,       // 0.0 .. 1.0
    val blurRadius: Double = 0.0,        // 0.0 .. 25.0
    val zoomPulse: Double = 0.0,         // 0.0 .. 1.0
    val shakeIntensity: Double = 0.0,    // 0.0 .. 1.0
    val rotationDegrees: Double = 0.0,   // -180.0 .. 180.0
    val speedMultiplier: Double = 1.0,   // 0.25 .. 4.0
    val letterboxRatio: Double = 0.0,    // 0.0 .. 0.35
    val lutSize: Int = 0,
    val lutData: String = "",
    val colorTintHex: String = "#000000",
    val curvesJson: String = "",
    val hslJson: String = "",
    val rawHeaderSnippet: String = "",
    val keyframesJson: String = "",
    val layersJson: String = "",
    val unsupportedEffects: List<String> = emptyList(),
    val durationMs: Long = 0L,
    val folderName: String = "My CCs",
    val usageCount: Long = 0L,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
) {
    fun isUserCc(): Boolean = sourceType != "studio"

    fun hasAnyVisualEffect(): Boolean =
        id.isNotBlank() ||
            name.isNotBlank() ||
            kotlin.math.abs(brightness) > 0.005 ||
            kotlin.math.abs(exposure) > 0.005 ||
            kotlin.math.abs(contrast) > 0.005 ||
            kotlin.math.abs(saturation) > 0.2 ||
            kotlin.math.abs(hueShift) > 0.2 ||
            kotlin.math.abs(temperature) > 0.005 ||
            kotlin.math.abs(tint) > 0.005 ||
            kotlin.math.abs(highlights) > 0.005 ||
            kotlin.math.abs(shadows) > 0.005 ||
            vignetteIntensity > 0.005 ||
            glowIntensity > 0.005 ||
            grainAmount > 0.005 ||
            blurRadius > 0.05 ||
            zoomPulse > 0.005 ||
            shakeIntensity > 0.005 ||
            kotlin.math.abs(rotationDegrees) > 0.1 ||
            lutData.isNotBlank() ||
            curvesJson.isNotBlank() ||
            hslJson.isNotBlank() ||
            keyframesJson.isNotBlank() ||
            layersJson.isNotBlank()

    fun decodeCurves(): RgbCurvesSpec? = decodeCurves(curvesJson)

    fun decodeHsl(): Map<HslColorBand, HslBandValue> = decodeHsl(hslJson)

    fun decodeLayers(): List<CcLayerSpec> = decodeLayers(layersJson)

    fun resolvedLayers(): List<CcLayerSpec> {
        val decoded = decodeLayers()
        if (decoded.isNotEmpty()) return decoded
        if (!hasAnyVisualEffect()) return emptyList()
        return listOf(synthesizeSingleLayerFromPreset(this))
    }

    fun layerCount(): Int = decodeLayers().size.coerceAtLeast(if (hasAnyVisualEffect()) 1 else 0)

    fun clamped(): CcPreset = copy(
        name = name.trim().take(80).ifEmpty { "Untitled CC" },
        fileName = fileName.trim().take(120).ifEmpty { "untitled_cc.xml" },
        category = PresetCategory.fromLabel(category).label,
        description = description.trim().take(400),
        presetFormat = if (presetFormat == "CUBE_LUT") "CUBE_LUT" else "XML_CC",
        ccVersion = ccVersion.trim().take(40).ifEmpty { "LUNA XML CC v1" },
        effectModules = effectModules.take(16).map { it.take(80) },
        tags = tags.take(10).map { it.take(32) },
        brightness = brightness.coerceIn(-1.0, 1.0),
        exposure = exposure.coerceIn(-1.0, 1.0),
        contrast = contrast.coerceIn(-1.0, 1.0),
        saturation = saturation.coerceIn(-100.0, 100.0),
        hueShift = hueShift.coerceIn(-180.0, 180.0),
        temperature = temperature.coerceIn(-1.0, 1.0),
        tint = tint.coerceIn(-1.0, 1.0),
        highlights = highlights.coerceIn(-1.0, 1.0),
        shadows = shadows.coerceIn(-1.0, 1.0),
        vignetteIntensity = vignetteIntensity.coerceIn(0.0, 1.0),
        glowIntensity = glowIntensity.coerceIn(0.0, 1.0),
        grainAmount = grainAmount.coerceIn(0.0, 1.0),
        blurRadius = blurRadius.coerceIn(0.0, 25.0),
        zoomPulse = zoomPulse.coerceIn(0.0, 1.0),
        shakeIntensity = shakeIntensity.coerceIn(0.0, 1.0),
        rotationDegrees = rotationDegrees.coerceIn(-180.0, 180.0),
        speedMultiplier = speedMultiplier.coerceIn(0.25, 4.0),
        letterboxRatio = letterboxRatio.coerceIn(0.0, 0.35),
        lutSize = lutSize.coerceIn(0, 65),
        colorTintHex = colorTintHex.trim().takeIf { it.startsWith("#") && it.length in 7..9 } ?: "#000000",
        curvesJson = curvesJson.take(12_000),
        hslJson = hslJson.take(8_000),
        rawHeaderSnippet = rawHeaderSnippet.take(1000),
        keyframesJson = keyframesJson.take(12_000),
        layersJson = layersJson.take(140_000),
        unsupportedEffects = unsupportedEffects.distinct().take(32).map { it.take(96) },
        durationMs = durationMs.coerceAtLeast(0L),
        folderName = folderName.trim().take(48).ifEmpty { "My CCs" },
        usageCount = usageCount.coerceAtLeast(0L),
    )

    companion object {
        val ccJsonCodec = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            isLenient = true
        }

        fun decodeCurves(raw: String): RgbCurvesSpec? {
            if (raw.isBlank()) return null
            return runCatching { ccJsonCodec.decodeFromString<RgbCurvesSpec>(raw) }.getOrNull()
        }

        fun decodeHsl(raw: String): Map<HslColorBand, HslBandValue> {
            if (raw.isBlank()) return emptyMap()
            return runCatching { ccJsonCodec.decodeFromString<Map<HslColorBand, HslBandValue>>(raw) }.getOrDefault(emptyMap())
        }

        fun encodeCurves(spec: RgbCurvesSpec): String =
            if (spec.isIdentity()) "" else ccJsonCodec.encodeToString(spec)

        fun encodeHsl(hsl: Map<HslColorBand, HslBandValue>): String =
            if (hsl.isEmpty()) "" else ccJsonCodec.encodeToString(hsl)

        fun decodeLayers(raw: String): List<CcLayerSpec> {
            if (raw.isBlank()) return emptyList()
            return runCatching { ccJsonCodec.decodeFromString<List<CcLayerSpec>>(raw) }.getOrDefault(emptyList())
        }

        fun encodeLayers(layers: List<CcLayerSpec>): String =
            if (layers.isEmpty()) "" else ccJsonCodec.encodeToString(layers)

        fun synthesizeSingleLayerFromPreset(preset: CcPreset): CcLayerSpec {
            val effects = mutableListOf<CcLayerEffectSpec>()
            val scalars = linkedMapOf<String, Float>()
            if (kotlin.math.abs(preset.exposure) > 0.005) scalars["exposure"] = preset.exposure.toFloat()
            if (kotlin.math.abs(preset.brightness) > 0.005) scalars["brightness"] = preset.brightness.toFloat()
            if (kotlin.math.abs(preset.contrast) > 0.005) scalars["contrast"] = preset.contrast.toFloat()
            if (kotlin.math.abs(preset.saturation) > 0.2) scalars["saturation"] = preset.saturation.toFloat()
            if (kotlin.math.abs(preset.hueShift) > 0.2) scalars["hue_shift"] = preset.hueShift.toFloat()
            if (kotlin.math.abs(preset.temperature) > 0.005) scalars["temperature"] = preset.temperature.toFloat()
            if (kotlin.math.abs(preset.tint) > 0.005) scalars["tint"] = preset.tint.toFloat()
            if (kotlin.math.abs(preset.highlights) > 0.005) scalars["highlights"] = preset.highlights.toFloat()
            if (kotlin.math.abs(preset.shadows) > 0.005) scalars["shadows"] = preset.shadows.toFloat()
            if (scalars.isNotEmpty()) {
                effects += CcLayerEffectSpec(
                    effectId = "color_grade",
                    effectType = "color",
                    displayName = "Color Grade",
                    scalarValues = scalars,
                )
            }
            if (preset.glowIntensity > 0.005) {
                effects += CcLayerEffectSpec("glow", "glow", "Glow", scalarValues = mapOf("glow" to preset.glowIntensity.toFloat()))
            }
            if (preset.vignetteIntensity > 0.005) {
                effects += CcLayerEffectSpec("vignette", "vignette", "Vignette", scalarValues = mapOf("vignette" to preset.vignetteIntensity.toFloat()))
            }
            if (preset.grainAmount > 0.005) {
                effects += CcLayerEffectSpec("grain", "grain", "Film Grain", scalarValues = mapOf("grain" to preset.grainAmount.toFloat()))
            }
            if (preset.blurRadius > 0.05) {
                effects += CcLayerEffectSpec("blur", "blur", "Optical Blur", scalarValues = mapOf("blur" to preset.blurRadius.toFloat()))
            }
            val curves = preset.decodeCurves()
            if (curves != null && !curves.isIdentity()) {
                effects += CcLayerEffectSpec("curves", "curves", "Tone Curves", curves = curves)
            }
            val hsl = preset.decodeHsl()
            if (hsl.isNotEmpty()) {
                effects += CcLayerEffectSpec("hsl", "hsl", "HSL Mix", hsl = hsl)
            }
            return CcLayerSpec(
                id = "layer_${preset.id.ifBlank { "default" }}_0",
                name = preset.name.ifBlank { "CC Grade" },
                isEnabled = true,
                effects = effects,
                unsupportedEffects = preset.unsupportedEffects,
            )
        }
    }
}
