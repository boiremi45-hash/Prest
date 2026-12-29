package com.example.domain.ffx

import com.example.data.model.AdjustSettings
import com.example.data.model.AnimationSettings
import com.example.data.model.CropSettings
import com.example.data.model.MaskSettings
import com.example.data.model.MotionBlurSettings
import com.example.data.model.SpeedMode
import com.example.data.model.SpeedSettings
import com.example.data.model.StabilizeMode
import com.example.data.model.TransformSettings
import com.example.data.model.VideoClipSegment

/**
 * Applies or removes an [FfxPreset] on a clip using the single [FFXEngine] chain field (`clip.ffxChain`).
 * Removing a preset resets `clip.ffxChain = emptyList()` and clears every legacy field so the
 * clip returns 100% to the original untouched video.
 */
object FfxApplier {

    fun applyToClip(clip: VideoClipSegment, preset: FfxPreset): VideoClipSegment {
        val ordered = FFXEngine.orderedChain(preset.effects)
        val normalizedPreset = preset.copy(effects = ordered)
        val wantsReverse = normalizedPreset.shouldReversePlayback()
        val hasTwixtorActive = normalizedPreset.isEnabled && normalizedPreset.hasTwixtorEnabled()

        val updatedSpeed: SpeedSettings = if (normalizedPreset.type == FfxPresetType.REVERSE && hasTwixtorActive) {
            val twixtor = ordered.firstOrNull { it.enabled && it.mappedLunaEngine == FfxEngines.TWIXTOR }
            val avgSpeed = twixtor?.param("speed_percent")?.let { p ->
                if (p.keyframes.isEmpty()) kotlin.math.abs(p.value) / 100f
                else {
                    val posAvg = p.keyframes.map { kotlin.math.abs(it.value).coerceIn(20f, 300f) }.average().toFloat()
                    (posAvg / 100f)
                }
            } ?: 1.0f
            val clamped = if (normalizedPreset.fitToClip) 1.0f else avgSpeed.coerceIn(0.35f, 2.5f)
            SpeedSettings(
                mode = if (twixtor?.param("speed_percent")?.keyframes?.isNotEmpty() == true) SpeedMode.CURVE else SpeedMode.NORMAL,
                normalSpeed = clamped,
            )
        } else {
            SpeedSettings()
        }

        // Clear all legacy non-FFX fields so ONLY FFXEngine drives pixels.
        return clip.copy(
            ffxChain = if (normalizedPreset.isEnabled) ordered else emptyList(),
            ffxPreset = normalizedPreset,
            isReversed = if (normalizedPreset.type == FfxPresetType.REVERSE) wantsReverse else false,
            speed = updatedSpeed,
            adjust = AdjustSettings(),
            ccPreset = null,
            ccIntensity = 0f,
            motionBlur = MotionBlurSettings(),
            stabilize = StabilizeMode.OFF,
            mask = MaskSettings(),
            animation = AnimationSettings(),
        )
    }

    fun removeFromClip(clip: VideoClipSegment): VideoClipSegment = clip.copy(
        ffxChain = emptyList(),
        ffxPreset = null,
        isReversed = false,
        speed = SpeedSettings(),
        adjust = AdjustSettings(),
        ccPreset = null,
        ccIntensity = 0f,
        motionBlur = MotionBlurSettings(),
        transform = TransformSettings(),
        crop = CropSettings(),
        stabilize = StabilizeMode.OFF,
        mask = MaskSettings(),
        animation = AnimationSettings(),
        keyframes = emptyList(),
    )
}
