package com.example.domain.chateditor

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class ShakeIntensity(val label: String, val sliderValue: Float) {
    @SerialName("none")
    NONE("None", 0f),

    @SerialName("low")
    LOW("Low", 0.32f),

    @SerialName("medium")
    MEDIUM("Medium", 0.60f),

    @SerialName("hard")
    HARD("Hard", 0.92f);

    companion object {
        fun fromRaw(raw: String?): ShakeIntensity = when (raw?.trim()?.lowercase()) {
            "low", "soft", "subtle", "light" -> LOW
            "medium", "med", "moderate", "normal" -> MEDIUM
            "hard", "high", "strong", "heavy", "intense", "extreme" -> HARD
            else -> NONE
        }
    }
}

@Serializable
enum class SyncMode(val label: String) {
    @SerialName("beat_sync")
    BEAT_SYNC("Beat Sync"),

    @SerialName("smooth")
    SMOOTH("Smooth Flow"),

    @SerialName("none")
    NONE("Standard");

    companion object {
        fun fromRaw(raw: String?): SyncMode = when (raw?.trim()?.lowercase()) {
            "beat_sync", "beat", "music", "rhythmic" -> BEAT_SYNC
            "smooth", "flow", "calm", "cinematic" -> SMOOTH
            else -> NONE
        }
    }
}

@Serializable
enum class CaptionStyle(val label: String) {
    @SerialName("none")
    NONE("No Captions"),

    @SerialName("top_small")
    TOP_SMALL("Minimal Top Tag"),

    @SerialName("big_tiktok")
    BIG_TIKTOK("Bold Viral Caption");

    companion object {
        fun fromRaw(raw: String?): CaptionStyle = when (raw?.trim()?.lowercase()) {
            "top_small", "small", "top", "minimal" -> TOP_SMALL
            "big_tiktok", "tiktok", "big", "bold", "viral" -> BIG_TIKTOK
            else -> NONE
        }
    }
}

@Serializable
data class EditRecipe(
    @SerialName("style_name")
    val styleName: String = "Clean Highlights",
    @SerialName("cut_duration")
    val cutDurationSec: Float = 0.8f,
    @SerialName("effects")
    val effects: List<String> = emptyList(),
    @SerialName("cc")
    val cc: String = "clean",
    @SerialName("shake_intensity")
    val shakeIntensity: ShakeIntensity = ShakeIntensity.NONE,
    @SerialName("sync")
    val sync: SyncMode = SyncMode.SMOOTH,
    @SerialName("captions")
    val captions: CaptionStyle = CaptionStyle.NONE,
    @SerialName("caption_text")
    val captionText: String = "",
    @SerialName("export")
    val exportQuality: String = "4K UHD",
    @SerialName("plan_notes")
    val planNotes: List<String> = emptyList(),
) {
    fun normalized(): EditRecipe {
        val cleanEffects = effects
            .mapNotNull { canonicalizeEffect(it) }
            .distinct()
            .let { list ->
                if (shakeIntensity == ShakeIntensity.NONE) {
                    list.filterNot { it == EFFECT_SHAKE }
                } else if (!list.contains(EFFECT_SHAKE)) {
                    list + EFFECT_SHAKE
                } else {
                    list
                }
            }

        val effectiveShake = if (cleanEffects.contains(EFFECT_SHAKE)) {
            if (shakeIntensity == ShakeIntensity.NONE) ShakeIntensity.LOW else shakeIntensity
        } else {
            ShakeIntensity.NONE
        }

        val cleanCut = cutDurationSec.coerceIn(0.3f, 1.5f)
        val cleanCc = cc.trim().ifBlank { "clean" }
        val cleanExport = exportQuality.trim().ifBlank { "4K UHD" }
        return copy(
            styleName = styleName.trim().ifBlank { "Custom Edit" },
            cutDurationSec = cleanCut,
            effects = cleanEffects,
            cc = cleanCc,
            shakeIntensity = effectiveShake,
            exportQuality = cleanExport,
        )
    }

    fun formattedPlanSummary(): String {
        val fxText = if (effects.isEmpty()) "Clean natural flow" else effects.joinToString(", ") { prettyEffectName(it) }
        val lines = buildList {
            add("Style: $styleName")
            add("Pacing: ${String.format(java.util.Locale.US, "%.2fs", cutDurationSec)} cuts • ${sync.label}")
            add("Effects: $fxText (Shake: ${shakeIntensity.label})")
            add("Color Grade: ${prettyCcName(cc)}")
            if (captions != CaptionStyle.NONE && captionText.isNotBlank()) {
                add("Captions: ${captions.label} (\"$captionText\")")
            }
            add("Output Target: $exportQuality")
            planNotes.take(3).forEach { note ->
                if (note.isNotBlank()) add("• $note")
            }
        }
        return lines.joinToString("\n")
    }

    companion object {
        const val EFFECT_SHAKE = "shake"
        const val EFFECT_MOTION_BLUR = "motion_blur"
        const val EFFECT_SPEED_RAMP = "speed_ramp"
        const val EFFECT_ZOOM = "zoom"
        const val EFFECT_REVERSE = "reverse"
        const val EFFECT_GLITCH = "glitch"
        const val EFFECT_FLASH = "flash"
        const val EFFECT_FADE = "fade"
        const val EFFECT_TRANSITIONS = "transitions"

        val ALL_SUPPORTED_EFFECTS = listOf(
            EFFECT_SHAKE,
            EFFECT_MOTION_BLUR,
            EFFECT_SPEED_RAMP,
            EFFECT_ZOOM,
            EFFECT_REVERSE,
            EFFECT_GLITCH,
            EFFECT_FLASH,
            EFFECT_FADE,
            EFFECT_TRANSITIONS,
        )

        fun canonicalizeEffect(raw: String?): String? {
            val k = raw?.trim()?.lowercase()?.replace('-', '_')?.replace(' ', '_') ?: return null
            return when {
                k.isEmpty() -> null
                k == EFFECT_SHAKE || k.contains("shake") || k.contains("tremor") -> EFFECT_SHAKE
                k == EFFECT_MOTION_BLUR || k.contains("motion_blur") || k == "blur" || k == "mblur" -> EFFECT_MOTION_BLUR
                k == EFFECT_SPEED_RAMP || k.contains("speed") || k.contains("velocity") || k.contains("ramp") -> EFFECT_SPEED_RAMP
                k == EFFECT_ZOOM || k.contains("zoom") || k.contains("punch") -> EFFECT_ZOOM
                k == EFFECT_REVERSE || k.contains("reverse") || k.contains("rewind") -> EFFECT_REVERSE
                k == EFFECT_GLITCH || k.contains("glitch") || k.contains("rgb") || k.contains("chromatic") -> EFFECT_GLITCH
                k == EFFECT_FLASH || k.contains("flash") || k.contains("strobe") || k.contains("exposure") -> EFFECT_FLASH
                k == EFFECT_FADE || k.contains("fade") || k.contains("dissolve") || k.contains("vignette") -> EFFECT_FADE
                k == EFFECT_TRANSITIONS || k.contains("transition") || k.contains("cut_fx") -> EFFECT_TRANSITIONS
                else -> null
            }
        }

        fun prettyEffectName(token: String): String = when (token) {
            EFFECT_SHAKE -> "Shake"
            EFFECT_MOTION_BLUR -> "Motion Blur"
            EFFECT_SPEED_RAMP -> "Speed Ramp"
            EFFECT_ZOOM -> "Zoom"
            EFFECT_REVERSE -> "Reverse"
            EFFECT_GLITCH -> "Glitch"
            EFFECT_FLASH -> "Flash"
            EFFECT_FADE -> "Soft Fade"
            EFFECT_TRANSITIONS -> "Transitions"
            else -> token.replace('_', ' ')
        }

        fun prettyCcName(cc: String): String =
            cc.trim().replace('_', ' ').split(' ')
                .filter { it.isNotBlank() }
                .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
                .ifBlank { "Clean" }
    }
}

data class AttachedClipInfo(
    val id: String = UUID.randomUUID().toString(),
    val uriString: String,
    val displayName: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
)

data class AttachedMusicInfo(
    val uriString: String,
    val title: String,
    val durationMs: Long,
)

data class RenderedChatVideoResult(
    val uriString: String,
    val outputFilePath: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val recipe: EditRecipe,
    val is4KExport: Boolean = false,
)

enum class ChatRole {
    USER,
    ASSISTANT,
}

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: ChatRole,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val recipe: EditRecipe? = null,
    val isPlanReady: Boolean = false,
    val videoResult: RenderedChatVideoResult? = null,
    val isFallbackNotice: Boolean = false,
    val showConnectGeminiAction: Boolean = false,
)

data class QuickEditChip(
    val id: String,
    val label: String,
    val prompt: String,
)

data class BasicFallbackPreset(
    val id: String,
    val name: String,
    val subtitle: String,
    val recipe: EditRecipe,
)

object ChatEditorPresets {
    val quickPromptChips = listOf(
        QuickEditChip(
            id = "shake_blur",
            label = "Shake + Blur",
            prompt = "Shake and motion blur synced to music, 4K",
        ),
        QuickEditChip(
            id = "velocity",
            label = "Velocity",
            prompt = "Smooth velocity speed ramp with zoom punch and beat sync",
        ),
        QuickEditChip(
            id = "cc_cinematic",
            label = "CC Cinematic",
            prompt = "Cinematic warm color grade, smooth transitions and film glow",
        ),
        QuickEditChip(
            id = "beat_sync",
            label = "Beat Sync",
            prompt = "Beat sync dynamic cuts, subtle flash and motion blur",
        ),
        QuickEditChip(
            id = "clean",
            label = "Clean",
            prompt = "Clean highlight edit, crisp color grade, smooth pacing, no shake",
        ),
    )

    /**
     * Used when no Gemini API key is connected so users always get 3 crisp, ready-to-generate presets
     * while clearly inviting them to connect a free Gemini key.
     */
    val threeBasicPresets = listOf(
        BasicFallbackPreset(
            id = "basic_clean_highlights",
            name = "Clean Highlights",
            subtitle = "Crisp color, smooth cuts, no shake",
            recipe = EditRecipe(
                styleName = "Clean Highlights",
                cutDurationSec = 1.05f,
                effects = listOf(EditRecipe.EFFECT_TRANSITIONS),
                cc = "clean",
                shakeIntensity = ShakeIntensity.NONE,
                sync = SyncMode.SMOOTH,
                captions = CaptionStyle.NONE,
                exportQuality = "4K UHD",
                planNotes = listOf(
                    "Natural balanced exposure & crisp detail",
                    "Zero camera shake for clean playback",
                ),
            ),
        ),
        BasicFallbackPreset(
            id = "basic_smooth_velocity",
            name = "Smooth Velocity",
            subtitle = "Speed ramp, blur, zoom, medium shake",
            recipe = EditRecipe(
                styleName = "Smooth Velocity",
                cutDurationSec = 0.55f,
                effects = listOf(
                    EditRecipe.EFFECT_SPEED_RAMP,
                    EditRecipe.EFFECT_MOTION_BLUR,
                    EditRecipe.EFFECT_ZOOM,
                    EditRecipe.EFFECT_SHAKE,
                    EditRecipe.EFFECT_TRANSITIONS,
                ),
                cc = "cinematic_warm",
                shakeIntensity = ShakeIntensity.MEDIUM,
                sync = SyncMode.BEAT_SYNC,
                captions = CaptionStyle.NONE,
                exportQuality = "4K UHD",
                planNotes = listOf(
                    "Rhythmic velocity curves aligned to cuts",
                    "Warm cinema grade with motion blur",
                ),
            ),
        ),
        BasicFallbackPreset(
            id = "basic_cinematic_dark",
            name = "Cinematic Dark",
            subtitle = "Slow moody dark CC, soft fade, no shake",
            recipe = EditRecipe(
                styleName = "Cinematic Dark",
                cutDurationSec = 1.2f,
                effects = listOf(
                    EditRecipe.EFFECT_FADE,
                    EditRecipe.EFFECT_MOTION_BLUR,
                    EditRecipe.EFFECT_TRANSITIONS,
                ),
                cc = "dark_moody",
                shakeIntensity = ShakeIntensity.NONE,
                sync = SyncMode.SMOOTH,
                captions = CaptionStyle.NONE,
                exportQuality = "4K UHD",
                planNotes = listOf(
                    "Deep shadow contrast & moody cool tone",
                    "Gentle fade pacing with zero shake",
                ),
            ),
        ),
    )
}
