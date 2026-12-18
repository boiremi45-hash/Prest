package com.example.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.math.cos
import kotlin.math.sin

@Serializable
enum class EditorLayoutMode(
    val displayName: String,
    val subtitle: String,
) {
    LUNA_PRO("LUNA Pro", "Pro layout"),
    LUNA_CUT("LUNA Cut", "Simple layout"),
    LUNA_NODE("LUNA Node", "Node layout"),
    LUNA_FX("LUNA FX", "Desktop layout"),
}

@Serializable
enum class EffectSourceBadge(val label: String) {
    PRO("PRO"),
    CUT("CUT"),
    NODE("NODE"),
    FX("FX"),
    COLOR("COLOR"),
    BLUR("BLUR"),
}

@Serializable
enum class EffectsBrowserCategory(val label: String) {
    COLOR_LIGHT("Color & Light"),
    LOOKS("Looks"),
    BLUR("Blur"),
    TIME("Time"),
    DISTORTION("Distortion"),
    STYLIZE("Stylize"),
    CUTOUT("Cutout"),
    PROCEDURAL("Procedural"),
    REPEAT("Repeat"),
    TRANSFORM("Transform"),
    THREE_D("3D"),
    DRAWING("Drawing"),
    TEXT("Text"),
    AUDIO("Audio"),
    OPACITY("Opacity"),
    GENERATE("Generate"),
}

data class EffectParamSpec(
    val label: String,
    val minValue: Float,
    val maxValue: Float,
    val defaultValue: Float,
    val unitSuffix: String = "",
    val decimals: Int = 0,
) {
    fun toNormalized(actual: Float): Float {
        val span = (maxValue - minValue).coerceAtLeast(0.0001f)
        return ((actual - minValue) / span).coerceIn(0f, 1f)
    }

    fun fromNormalized(norm: Float): Float {
        val clamped = norm.coerceIn(0f, 1f)
        return minValue + (maxValue - minValue) * clamped
    }
}

data class CatalogEffectSpec(
    val shaderKey: String,
    val name: String,
    val category: EffectsBrowserCategory,
    val badge: EffectSourceBadge,
    val summary: String,
    val legacyType: CapCutEffectType = CapCutEffectType.NONE,
    val isHighlight: Boolean = false,
    val collectionTag: String = "",
    val accentHex: Long = 0xFF1FE0A5L,
    val secondaryHex: Long = 0xFF8B5CF6L,
    val defaultIntensity: Float = 0.75f,
    val param1Spec: EffectParamSpec = EffectParamSpec("Intensity", 0f, 100f, 75f, "%"),
    val param2Spec: EffectParamSpec? = null,
    val param3Spec: EffectParamSpec? = null,
    val param4Spec: EffectParamSpec? = null,
) {
    fun createLayer(
        startMs: Long,
        endMs: Long,
        applyToAllVideos: Boolean = true,
        targetClipId: String? = null,
    ): VideoEffectLayer {
        val p1 = param1Spec.toNormalized(param1Spec.defaultValue)
        val p2 = param2Spec?.let { it.toNormalized(it.defaultValue) } ?: 0.5f
        val p3 = param3Spec?.let { it.toNormalized(it.defaultValue) } ?: 0.5f
        val p4 = param4Spec?.let { it.toNormalized(it.defaultValue) } ?: 0.5f
        return VideoEffectLayer(
            type = legacyType,
            name = name,
            shaderKey = shaderKey,
            sourceBadge = badge,
            category = category,
            intensity = defaultIntensity,
            startMs = startMs,
            endMs = endMs.coerceAtLeast(startMs + 300L),
            applyToAllVideos = applyToAllVideos,
            targetClipId = targetClipId,
            isEnabled = true,
            param1 = p1,
            param2 = p2,
            param3 = p3,
            param4 = p4,
        )
    }
}

object LunaEffectsCatalog {
    val allEffects: List<CatalogEffectSpec> = listOf(
        CatalogEffectSpec(
            shaderKey = "neon_outline",
            name = "Neon Outline",
            category = EffectsBrowserCategory.STYLIZE,
            badge = EffectSourceBadge.PRO,
            summary = "Glowing luminous edges with dark background mix",
            isHighlight = true,
            collectionTag = "Viral Edit Pack",
            accentHex = 0xFF22D3EEL,
            secondaryHex = 0xFFEC4899L,
            defaultIntensity = 0.85f,
            param1Spec = EffectParamSpec("Strength", 0f, 100f, 50f),
            param2Spec = EffectParamSpec("Background", 0f, 100f, 0f, "%"),
            param3Spec = EffectParamSpec("Edge Glow", 0f, 100f, 65f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "rgb_glitch",
            name = "RGB Glitch",
            category = EffectsBrowserCategory.DISTORTION,
            badge = EffectSourceBadge.CUT,
            summary = "Chromatic channel tear with horizontal glitch bands",
            isHighlight = true,
            collectionTag = "Glitch & Motion",
            accentHex = 0xFFEF4444L,
            secondaryHex = 0xFF22D3EEL,
            defaultIntensity = 0.80f,
            param1Spec = EffectParamSpec("Intensity", 0f, 100f, 75f, "%"),
            param2Spec = EffectParamSpec("Speed", 0f, 100f, 60f, "%"),
            param3Spec = EffectParamSpec("Separation", 0f, 100f, 55f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "radial_blur",
            name = "Radial Blur",
            category = EffectsBrowserCategory.BLUR,
            badge = EffectSourceBadge.BLUR,
            summary = "Spinning zoom blur radiating from frame center",
            isHighlight = true,
            collectionTag = "Optical Depth",
            accentHex = 0xFF38BDF8L,
            secondaryHex = 0xFF818CF8L,
            defaultIntensity = 0.72f,
            param1Spec = EffectParamSpec("Strength", 0f, 100f, 65f, "%"),
            param2Spec = EffectParamSpec("Quality", 10f, 100f, 80f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "ripple",
            name = "Ripple",
            category = EffectsBrowserCategory.DISTORTION,
            badge = EffectSourceBadge.FX,
            summary = "Liquid concentric wave distortion across the frame",
            isHighlight = true,
            collectionTag = "Glitch & Motion",
            accentHex = 0xFF06B6D4L,
            secondaryHex = 0xFF1FE0A5L,
            defaultIntensity = 0.70f,
            param1Spec = EffectParamSpec("Amplitude", 0f, 100f, 45f, "%"),
            param2Spec = EffectParamSpec("Frequency", 5f, 100f, 55f),
            param3Spec = EffectParamSpec("Speed", 0f, 100f, 60f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "gradient_looks",
            name = "Gradient Looks",
            category = EffectsBrowserCategory.LOOKS,
            badge = EffectSourceBadge.COLOR,
            summary = "Multi-stop cinema color wash with directional angle",
            isHighlight = true,
            collectionTag = "Cinema Color",
            accentHex = 0xFFF59E0BL,
            secondaryHex = 0xFF8B5CF6L,
            defaultIntensity = 0.70f,
            param1Spec = EffectParamSpec("Stops", 2f, 5f, 3f),
            param2Spec = EffectParamSpec("X1", 0f, 100f, 20f, "%"),
            param3Spec = EffectParamSpec("Y1", 0f, 100f, 80f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "sharpen_pro",
            name = "Sharpen",
            category = EffectsBrowserCategory.COLOR_LIGHT,
            badge = EffectSourceBadge.COLOR,
            summary = "Crisp micro-contrast sharpening with edge threshold",
            isHighlight = true,
            collectionTag = "Viral Edit Pack",
            accentHex = 0xFF1FE0A5L,
            secondaryHex = 0xFF22D3EEL,
            defaultIntensity = 0.75f,
            param1Spec = EffectParamSpec("Sharpen Amp", 0f, 2.0f, 0.70f, decimals = 2),
            param2Spec = EffectParamSpec("Edge Threshold", 0f, 0.50f, 0.09f, decimals = 2),
            param3Spec = EffectParamSpec("Small Detail Size", 1.0f, 12.0f, 6.00f, decimals = 2),
        ),
        CatalogEffectSpec(
            shaderKey = "time_slice",
            name = "Timeslice",
            category = EffectsBrowserCategory.TIME,
            badge = EffectSourceBadge.NODE,
            summary = "Multi-slice frozen time trail across the frame",
            isHighlight = true,
            collectionTag = "Viral Edit Pack",
            accentHex = 0xFF1FE0A5L,
            secondaryHex = 0xFF0EA5E9L,
            defaultIntensity = 0.85f,
            param1Spec = EffectParamSpec("Slices", 1f, 10f, 5f),
            param2Spec = EffectParamSpec("Interval", 0f, 10f, 2f),
        ),
        CatalogEffectSpec(
            shaderKey = "delay_glitch",
            name = "Delay Glitch",
            category = EffectsBrowserCategory.TIME,
            badge = EffectSourceBadge.CUT,
            summary = "Ghost trailing echo across motion frames",
            legacyType = CapCutEffectType.DELAY_GLITCH,
            collectionTag = "Glitch & Motion",
            accentHex = 0xFFA78BFAL,
            secondaryHex = 0xFF22D3EEL,
            param1Spec = EffectParamSpec("Amount", 0f, 100f, 100f),
            param2Spec = EffectParamSpec("Speed", 0f, 100f, 100f),
            param3Spec = EffectParamSpec("Rotate", 0f, 360f, 15f, "°"),
        ),
        CatalogEffectSpec(
            shaderKey = "blur",
            name = "Gaussian Blur",
            category = EffectsBrowserCategory.BLUR,
            badge = EffectSourceBadge.BLUR,
            summary = "Smooth optical lens defocus blur",
            legacyType = CapCutEffectType.BLUR,
            collectionTag = "Optical Depth",
            accentHex = 0xFF60A5FAL,
            secondaryHex = 0xFF34D399L,
            param1Spec = EffectParamSpec("Blur", 0f, 100f, 65f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "dreamland",
            name = "Dreamland",
            category = EffectsBrowserCategory.LOOKS,
            badge = EffectSourceBadge.COLOR,
            summary = "Soft halation mist & pastel highlight bloom",
            legacyType = CapCutEffectType.DREAMLAND,
            collectionTag = "Cinema Color",
            accentHex = 0xFFF472B6L,
            secondaryHex = 0xFFFBBF24L,
            param1Spec = EffectParamSpec("Glow", 0f, 100f, 75f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "golden_ray",
            name = "Golden Ray",
            category = EffectsBrowserCategory.COLOR_LIGHT,
            badge = EffectSourceBadge.COLOR,
            summary = "Warm sunbeam light leaks and golden bloom",
            legacyType = CapCutEffectType.GOLDEN_RAY,
            collectionTag = "Cinema Color",
            accentHex = 0xFFF59E0BL,
            secondaryHex = 0xFFFEF08AL,
            param1Spec = EffectParamSpec("Glow", 0f, 100f, 70f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "neon_ray",
            name = "Neon Ray",
            category = EffectsBrowserCategory.COLOR_LIGHT,
            badge = EffectSourceBadge.PRO,
            summary = "Volumetric neon edge rays with cyan-violet glow",
            legacyType = CapCutEffectType.NEON_RAY,
            collectionTag = "Viral Edit Pack",
            accentHex = 0xFF22D3EEL,
            secondaryHex = 0xFF8B5CF6L,
            param1Spec = EffectParamSpec("Intensity", 0f, 100f, 75f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "retro_rays",
            name = "Retro Rays",
            category = EffectsBrowserCategory.LOOKS,
            badge = EffectSourceBadge.FX,
            summary = "Vintage VHS chromatic halation & warm roll-off",
            legacyType = CapCutEffectType.RETRO_RAYS,
            collectionTag = "Cinema Color",
            accentHex = 0xFFFB7185L,
            secondaryHex = 0xFFF97316L,
            param1Spec = EffectParamSpec("Strength", 0f, 100f, 70f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "tracking_glitch",
            name = "Tracking Glitch",
            category = EffectsBrowserCategory.DISTORTION,
            badge = EffectSourceBadge.CUT,
            summary = "Tape tracking wave & scanline tear",
            legacyType = CapCutEffectType.TRACKING_GLITCH,
            collectionTag = "Glitch & Motion",
            accentHex = 0xFFEF4444L,
            secondaryHex = 0xFF38BDF8L,
            param1Spec = EffectParamSpec("Tear", 0f, 100f, 75f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "chromatic_split",
            name = "Chromatic Split",
            category = EffectsBrowserCategory.DISTORTION,
            badge = EffectSourceBadge.PRO,
            summary = "Edge-weighted lens RGB aberration offset",
            accentHex = 0xFFEC4899L,
            secondaryHex = 0xFF22D3EEL,
            param1Spec = EffectParamSpec("Dispersion", 0f, 100f, 65f, "%"),
            param2Spec = EffectParamSpec("Angle", 0f, 360f, 15f, "°"),
        ),
        CatalogEffectSpec(
            shaderKey = "analog_snow",
            name = "Analog Snow",
            category = EffectsBrowserCategory.STYLIZE,
            badge = EffectSourceBadge.CUT,
            summary = "Organic static grain & nocturnal snow texture",
            legacyType = CapCutEffectType.ANALOG_SNOW,
            accentHex = 0xFFCBD5E1L,
            secondaryHex = 0xFF475569L,
            param1Spec = EffectParamSpec("Grain", 0f, 100f, 70f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "matrix_panels",
            name = "Matrix Panels",
            category = EffectsBrowserCategory.REPEAT,
            badge = EffectSourceBadge.CUT,
            summary = "Multi-panel mosaic grid split",
            legacyType = CapCutEffectType.MATRIX_PANELS,
            accentHex = 0xFF1FE0A5L,
            secondaryHex = 0xFF3B82F6L,
            param1Spec = EffectParamSpec("Grid", 0f, 100f, 70f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "flash_copies",
            name = "Flash Copies",
            category = EffectsBrowserCategory.REPEAT,
            badge = EffectSourceBadge.PRO,
            summary = "Rhythmic ghost clone copies with strobe punch",
            legacyType = CapCutEffectType.FLASH_COPIES,
            accentHex = 0xFFA78BFAL,
            secondaryHex = 0xFFF43F5EL,
            param1Spec = EffectParamSpec("Echo", 0f, 100f, 75f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "photo_strip",
            name = "Photo Strip",
            category = EffectsBrowserCategory.REPEAT,
            badge = EffectSourceBadge.CUT,
            summary = "Split cinema strip frames across canvas",
            legacyType = CapCutEffectType.PHOTO_STRIP,
            accentHex = 0xFF38BDF8L,
            secondaryHex = 0xFFF59E0BL,
            param1Spec = EffectParamSpec("Frames", 0f, 100f, 65f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "mirror_tile",
            name = "Mirror Tile",
            category = EffectsBrowserCategory.REPEAT,
            badge = EffectSourceBadge.PRO,
            summary = "Mirrored kaleidoscopic tile reflection edges",
            collectionTag = "Glitch & Motion",
            accentHex = 0xFF8B5CF6L,
            secondaryHex = 0xFF1FE0A5L,
            param1Spec = EffectParamSpec("Count", 1f, 6f, 2f),
            param2Spec = EffectParamSpec("Offset", 0f, 100f, 50f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "box_repeat",
            name = "Box Repeat",
            category = EffectsBrowserCategory.REPEAT,
            badge = EffectSourceBadge.FX,
            summary = "Nested recursive picture-in-picture zoom boxes",
            accentHex = 0xFF22D3EEL,
            secondaryHex = 0xFF6366F1L,
            param1Spec = EffectParamSpec("Rings", 1f, 6f, 3f),
        ),
        CatalogEffectSpec(
            shaderKey = "laser_grid",
            name = "Laser Grid",
            category = EffectsBrowserCategory.PROCEDURAL,
            badge = EffectSourceBadge.FX,
            summary = "Procedural neon wireframe laser overlay",
            legacyType = CapCutEffectType.LASER_GRID,
            accentHex = 0xFF22D3EEL,
            secondaryHex = 0xFF1FE0A5L,
            param1Spec = EffectParamSpec("Glow", 0f, 100f, 70f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "led_matrix",
            name = "LED Matrix",
            category = EffectsBrowserCategory.PROCEDURAL,
            badge = EffectSourceBadge.FX,
            summary = "Digital stadium LED dot-matrix pixel shader",
            legacyType = CapCutEffectType.LED_MATRIX,
            accentHex = 0xFF1FE0A5L,
            secondaryHex = 0xFF10B981L,
            param1Spec = EffectParamSpec("Pitch", 0f, 100f, 70f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "luma_cutout",
            name = "Luma Cutout",
            category = EffectsBrowserCategory.CUTOUT,
            badge = EffectSourceBadge.PRO,
            summary = "Clean luminance key matte isolation",
            accentHex = 0xFF34D399L,
            secondaryHex = 0xFF0EA5E9L,
            param1Spec = EffectParamSpec("Threshold", 0f, 100f, 32f, "%"),
            param2Spec = EffectParamSpec("Feather", 0f, 100f, 25f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "kinetic_shake",
            name = "Kinetic Shake",
            category = EffectsBrowserCategory.TRANSFORM,
            badge = EffectSourceBadge.PRO,
            summary = "Smooth procedural camera bounce & micro-tilt",
            collectionTag = "Glitch & Motion",
            accentHex = 0xFFF97316L,
            secondaryHex = 0xFFEF4444L,
            param1Spec = EffectParamSpec("Amplitude", 0f, 100f, 45f, "%"),
            param2Spec = EffectParamSpec("Speed", 0f, 100f, 65f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "perspective_3d",
            name = "3D Perspective",
            category = EffectsBrowserCategory.THREE_D,
            badge = EffectSourceBadge.NODE,
            summary = "3D card tilt and depth perspective warp",
            collectionTag = "Optical Depth",
            accentHex = 0xFF6366F1L,
            secondaryHex = 0xFF22D3EEL,
            param1Spec = EffectParamSpec("Tilt X", -100f, 100f, 28f),
            param2Spec = EffectParamSpec("Tilt Y", -100f, 100f, -15f),
        ),
        CatalogEffectSpec(
            shaderKey = "depth_fog",
            name = "Depth Fog",
            category = EffectsBrowserCategory.THREE_D,
            badge = EffectSourceBadge.NODE,
            summary = "Atmospheric z-depth gradient haze",
            collectionTag = "Optical Depth",
            accentHex = 0xFF94A3B8L,
            secondaryHex = 0xFF38BDF8L,
            param1Spec = EffectParamSpec("Density", 0f, 100f, 55f, "%"),
            param2Spec = EffectParamSpec("Distance", 0f, 100f, 60f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "neon_brush",
            name = "Neon Brush",
            category = EffectsBrowserCategory.DRAWING,
            badge = EffectSourceBadge.FX,
            summary = "Animated glowing stroke accents along frame frame-edges",
            accentHex = 0xFFEC4899L,
            secondaryHex = 0xFF22D3EEL,
            param1Spec = EffectParamSpec("Stroke", 0f, 100f, 60f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "text_glow_pulse",
            name = "Kinetic Glow Pulse",
            category = EffectsBrowserCategory.TEXT,
            badge = EffectSourceBadge.CUT,
            summary = "High-contrast highlight lift tailored for title beats",
            accentHex = 0xFF38BDF8L,
            secondaryHex = 0xFF1FE0A5L,
            param1Spec = EffectParamSpec("Pulse", 0f, 100f, 65f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "audio_beat_flash",
            name = "Audio Beat Flash",
            category = EffectsBrowserCategory.AUDIO,
            badge = EffectSourceBadge.NODE,
            summary = "Rhythmic exposure & contrast strobe synced to BPM",
            accentHex = 0xFFF59E0BL,
            secondaryHex = 0xFFEF4444L,
            param1Spec = EffectParamSpec("Sensitivity", 0f, 100f, 70f, "%"),
            param2Spec = EffectParamSpec("BPM", 60f, 180f, 128f),
        ),
        CatalogEffectSpec(
            shaderKey = "luma_fade",
            name = "Luma Fade",
            category = EffectsBrowserCategory.OPACITY,
            badge = EffectSourceBadge.PRO,
            summary = "Smooth brightness-driven transparency falloff",
            accentHex = 0xFFA78BFAL,
            secondaryHex = 0xFF64748BL,
            param1Spec = EffectParamSpec("Fade", 0f, 100f, 50f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "particle_spark",
            name = "Particle Spark",
            category = EffectsBrowserCategory.GENERATE,
            badge = EffectSourceBadge.FX,
            summary = "Drifting luminous bokeh sparks generated in GPU",
            isHighlight = true,
            collectionTag = "Viral Edit Pack",
            accentHex = 0xFFFBBF24L,
            secondaryHex = 0xFFEC4899L,
            param1Spec = EffectParamSpec("Density", 0f, 100f, 65f, "%"),
            param2Spec = EffectParamSpec("Speed", 0f, 100f, 55f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "wave_warp",
            name = "Wave Warp",
            category = EffectsBrowserCategory.DISTORTION,
            badge = EffectSourceBadge.FX,
            summary = "Smooth sinusoidal wave warp with mirrored edges",
            collectionTag = "AM Essentials",
            accentHex = 0xFF06B6D4L,
            secondaryHex = 0xFF8B5CF6L,
            param1Spec = EffectParamSpec("Magnitude", 0f, 100f, 40f, "%"),
            param2Spec = EffectParamSpec("Spacing", 0f, 100f, 45f, "%"),
            param3Spec = EffectParamSpec("Angle", 0f, 360f, 0f, "°"),
            param4Spec = EffectParamSpec("Speed", 0f, 100f, 35f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "turbulent_displace",
            name = "Turbulent Displace",
            category = EffectsBrowserCategory.DISTORTION,
            badge = EffectSourceBadge.PRO,
            summary = "Organic evolving noise displacement for kinetic & edit warps",
            collectionTag = "AM Essentials",
            accentHex = 0xFF22D3EEL,
            secondaryHex = 0xFF1FE0A5L,
            param1Spec = EffectParamSpec("Strength", 0f, 100f, 45f, "%"),
            param2Spec = EffectParamSpec("Scale", 0f, 100f, 40f, "%"),
            param3Spec = EffectParamSpec("Evolution", 0f, 100f, 45f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "pinch_bulge",
            name = "Pinch / Bulge",
            category = EffectsBrowserCategory.DISTORTION,
            badge = EffectSourceBadge.FX,
            summary = "Radial pinch or bulge punch around frame center",
            collectionTag = "AM Essentials",
            accentHex = 0xFFEC4899L,
            secondaryHex = 0xFF8B5CF6L,
            param1Spec = EffectParamSpec("Strength", -100f, 100f, 45f, "%"),
            param2Spec = EffectParamSpec("Radius", 10f, 100f, 60f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "swirl",
            name = "Swirl",
            category = EffectsBrowserCategory.DISTORTION,
            badge = EffectSourceBadge.FX,
            summary = "Vortex twist distortion for whip transitions & AM presets",
            collectionTag = "AM Essentials",
            accentHex = 0xFFA78BFAL,
            secondaryHex = 0xFF38BDF8L,
            param1Spec = EffectParamSpec("Strength", 0f, 100f, 55f, "%"),
            param2Spec = EffectParamSpec("Radius", 10f, 100f, 65f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "directional_blur",
            name = "Directional Blur",
            category = EffectsBrowserCategory.BLUR,
            badge = EffectSourceBadge.BLUR,
            summary = "Linear motion blur streaked along a chosen angle",
            collectionTag = "AM Essentials",
            accentHex = 0xFF38BDF8L,
            secondaryHex = 0xFF6366F1L,
            param1Spec = EffectParamSpec("Strength", 0f, 100f, 55f, "%"),
            param2Spec = EffectParamSpec("Angle", 0f, 360f, 0f, "°"),
        ),
        CatalogEffectSpec(
            shaderKey = "oscillate",
            name = "Oscillate",
            category = EffectsBrowserCategory.TRANSFORM,
            badge = EffectSourceBadge.PRO,
            summary = "Continuous smooth bounce motion with seamless mirrored tiles",
            collectionTag = "AM Essentials",
            accentHex = 0xFF1FE0A5L,
            secondaryHex = 0xFFF59E0BL,
            param1Spec = EffectParamSpec("Magnitude", 0f, 100f, 35f, "%"),
            param2Spec = EffectParamSpec("Frequency", 0f, 100f, 40f, "%"),
            param3Spec = EffectParamSpec("Angle", 0f, 360f, 45f, "°"),
        ),
        CatalogEffectSpec(
            shaderKey = "swing",
            name = "Swing",
            category = EffectsBrowserCategory.TRANSFORM,
            badge = EffectSourceBadge.PRO,
            summary = "Pendulum sway rotation with automatic mirrored edge padding",
            collectionTag = "AM Essentials",
            accentHex = 0xFF34D399L,
            secondaryHex = 0xFF22D3EEL,
            param1Spec = EffectParamSpec("Angle", 0f, 100f, 30f, "%"),
            param2Spec = EffectParamSpec("Frequency", 0f, 100f, 35f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "kaleidoscope",
            name = "Kaleidoscope",
            category = EffectsBrowserCategory.REPEAT,
            badge = EffectSourceBadge.FX,
            summary = "Rotating radial mirror kaleidoscope segments",
            collectionTag = "AM Essentials",
            accentHex = 0xFFF472B6L,
            secondaryHex = 0xFF38BDF8L,
            param1Spec = EffectParamSpec("Segments", 3f, 12f, 6f),
            param2Spec = EffectParamSpec("Rotate", 0f, 360f, 0f, "°"),
        ),
        CatalogEffectSpec(
            shaderKey = "pixelate",
            name = "Pixelate / Mosaic",
            category = EffectsBrowserCategory.STYLIZE,
            badge = EffectSourceBadge.FX,
            summary = "Crisp retro mosaic pixel block quantization",
            collectionTag = "Glitch & Motion",
            accentHex = 0xFFF59E0BL,
            secondaryHex = 0xFFEC4899L,
            param1Spec = EffectParamSpec("Block Size", 0f, 100f, 45f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "posterize",
            name = "Posterize",
            category = EffectsBrowserCategory.COLOR_LIGHT,
            badge = EffectSourceBadge.COLOR,
            summary = "Stylized stepped tone quantization for graphic edits",
            collectionTag = "Cinema Color",
            accentHex = 0xFFFB7185L,
            secondaryHex = 0xFFFBBF24L,
            param1Spec = EffectParamSpec("Strength", 0f, 100f, 55f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "threshold",
            name = "Threshold",
            category = EffectsBrowserCategory.COLOR_LIGHT,
            badge = EffectSourceBadge.COLOR,
            summary = "Bold high-contrast black and white luma cutout",
            collectionTag = "Cinema Color",
            accentHex = 0xFFE2E8F0L,
            secondaryHex = 0xFF475569L,
            param1Spec = EffectParamSpec("Cutoff", 0f, 100f, 50f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "invert_color",
            name = "Invert Color",
            category = EffectsBrowserCategory.COLOR_LIGHT,
            badge = EffectSourceBadge.COLOR,
            summary = "Negative RGB inversion for beat flashes & impact cuts",
            collectionTag = "Glitch & Motion",
            accentHex = 0xFF818CF8L,
            secondaryHex = 0xFF22D3EEL,
        ),
        CatalogEffectSpec(
            shaderKey = "scanlines_crt",
            name = "Scanlines CRT",
            category = EffectsBrowserCategory.STYLIZE,
            badge = EffectSourceBadge.FX,
            summary = "Retro CRT monitor scanlines with subtle RGB fringe",
            collectionTag = "Glitch & Motion",
            accentHex = 0xFF22D3EEL,
            secondaryHex = 0xFFEF4444L,
            param1Spec = EffectParamSpec("Density", 0f, 100f, 55f, "%"),
            param2Spec = EffectParamSpec("Contrast", 0f, 100f, 60f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "colorize",
            name = "Colorize",
            category = EffectsBrowserCategory.COLOR_LIGHT,
            badge = EffectSourceBadge.COLOR,
            summary = "Luminous monochrome hue wash & hot-color tint",
            collectionTag = "Cinema Color",
            accentHex = 0xFFF97316L,
            secondaryHex = 0xFFEC4899L,
            param1Spec = EffectParamSpec("Hue", 0f, 360f, 200f, "°"),
            param2Spec = EffectParamSpec("Saturation", 0f, 100f, 80f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "lens_distortion",
            name = "Lens Distortion",
            category = EffectsBrowserCategory.DISTORTION,
            badge = EffectSourceBadge.PRO,
            summary = "Fisheye barrel or pincushion optical warp",
            collectionTag = "AM Essentials",
            accentHex = 0xFF60A5FAL,
            secondaryHex = 0xFFA78BFAL,
            param1Spec = EffectParamSpec("Curvature", -100f, 100f, 35f, "%"),
        ),
        CatalogEffectSpec(
            shaderKey = "flicker_strobe",
            name = "Flicker / Strobe",
            category = EffectsBrowserCategory.COLOR_LIGHT,
            badge = EffectSourceBadge.CUT,
            summary = "High-energy exposure flash strobe for impact drops",
            collectionTag = "Viral Edit Pack",
            accentHex = 0xFFFDE047L,
            secondaryHex = 0xFFF97316L,
            param1Spec = EffectParamSpec("Amount", 0f, 100f, 55f, "%"),
            param2Spec = EffectParamSpec("Speed", 0f, 100f, 60f, "%"),
        ),
    )

    fun byShaderKey(key: String): CatalogEffectSpec? =
        allEffects.firstOrNull { it.shaderKey.equals(key, ignoreCase = true) }

    fun byLegacyType(type: CapCutEffectType): CatalogEffectSpec? =
        if (type == CapCutEffectType.NONE) null else allEffects.firstOrNull { it.legacyType == type }

    fun resolveSpec(layer: VideoEffectLayer): CatalogEffectSpec? =
        byShaderKey(layer.shaderKey) ?: byLegacyType(layer.type)
}

@Serializable
data class RigBone(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Bone 1",
    val parentId: String? = null,
    val jointX: Float = 0.5f,        // 0f..1f on preview stage
    val jointY: Float = 0.5f,        // 0f..1f on preview stage
    val lengthNorm: Float = 0.22f,   // 0.05f..0.6f
    val spinDeg: Float = 0f,         // -180f..180f
    val attachedItemId: String? = null, // clipId / overlayId / textId
) {
    fun tipPosition(): Pair<Float, Float> {
        val rad = Math.toRadians(spinDeg.toDouble())
        val dx = sin(rad).toFloat() * lengthNorm
        val dy = -cos(rad).toFloat() * lengthNorm
        return (jointX + dx).coerceIn(0.02f, 0.98f) to (jointY + dy).coerceIn(0.02f, 0.98f)
    }
}

@Serializable
data class PresetNormalizedKeyframe(
    val position01: Float, // 0f..1f relative position along preset length
    val easing: EasingGraph = EasingGraph.EASE,
    val posX: Float = 0f,
    val posY: Float = 0f,
    val zoomPercent: Float = 100f,
    val rotateDeg: Float = 0f,
    val opacity: Float = 1f,
    val timeMs: Long? = null,
    val bezierX1: Float? = null,
    val bezierY1: Float? = null,
    val bezierX2: Float? = null,
    val bezierY2: Float? = null,
)

object PresetKeyframeStretchHelper {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(list: List<PresetNormalizedKeyframe>): String =
        if (list.isEmpty()) "" else json.encodeToString(list)

    fun decode(raw: String): List<PresetNormalizedKeyframe> {
        if (raw.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<PresetNormalizedKeyframe>>(raw) }.getOrDefault(emptyList())
    }

    /**
     * Stretches normalized keyframes proportionally across targetClipDurationMs when fitToClip == true,
     * or places them using exact millisecond timestamps (when present) or a 2000ms reference span when fitToClip == false.
     */
    fun buildClipKeyframes(
        preset: CcPreset,
        targetClipDurationMs: Long,
        fitToClip: Boolean,
        referenceDurationMs: Long = 2_000L,
    ): List<KeyframeNode> {
        val safeClipDur = targetClipDurationMs.coerceAtLeast(200L)
        val normalized = decode(preset.keyframesJson).ifEmpty {
            if (preset.zoomPulse > 0.02 || kotlin.math.abs(preset.rotationDegrees) > 0.5) {
                listOf(
                    PresetNormalizedKeyframe(position01 = 0f, zoomPercent = 100f, rotateDeg = 0f),
                    PresetNormalizedKeyframe(
                        position01 = 1f,
                        zoomPercent = (100f + (preset.zoomPulse * 45.0).toFloat()).coerceIn(100f, 240f),
                        rotateDeg = preset.rotationDegrees.toFloat().coerceIn(-180f, 180f),
                    ),
                )
            } else {
                emptyList()
            }
        }
        if (normalized.isEmpty()) return emptyList()
        val spanMs = if (fitToClip) safeClipDur else minOf(safeClipDur, referenceDurationMs)
        return normalized.sortedBy { it.timeMs?.toFloat() ?: it.position01 }.map { k ->
            val resolvedTimeMs = if (!fitToClip && k.timeMs != null) {
                k.timeMs.coerceIn(0L, safeClipDur)
            } else {
                (k.position01.coerceIn(0f, 1f) * spanMs).toLong().coerceIn(0L, safeClipDur)
            }
            KeyframeNode(
                timeMs = resolvedTimeMs,
                easingToNext = k.easing,
                bezierX1 = k.bezierX1,
                bezierY1 = k.bezierY1,
                bezierX2 = k.bezierX2,
                bezierY2 = k.bezierY2,
                posX = k.posX,
                posY = k.posY,
                zoomPercent = k.zoomPercent,
                rotateDeg = k.rotateDeg,
                opacity = k.opacity.coerceIn(0f, 1f),
            )
        }
    }
}
