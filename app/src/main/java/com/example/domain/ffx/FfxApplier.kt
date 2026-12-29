package com.example.domain.ffx

import com.example.data.model.MotionBlurSettings
import com.example.data.model.SpeedMode
import com.example.data.model.SpeedSettings
import com.example.data.model.VideoClipSegment

/**
 * Applies an [FfxPreset] to a clip (or updates playback flags when an individual effect node
 * like Twixtor is toggled ON/OFF). Turning OFF Twixtor stops Reverse playback while keeping
 * S_Shake, S_BlurMoCurves, and other effects running.
 */
object FfxApplier {

    fun applyToClip(clip: VideoClipSegment, preset: FfxPreset): VideoClipSegment {
        val wantsReverse = preset.shouldReversePlayback()
        val hasTwixtorActive = preset.isEnabled && preset.hasTwixtorEnabled()

        val updatedSpeed: SpeedSettings = if (preset.type == FfxPresetType.REVERSE && hasTwixtorActive) {
            val twixtor = preset.effects.firstOrNull { it.enabled && it.mappedLunaEngine == FfxEngines.TWIXTOR }
            val avgSpeed = twixtor?.param("speed_percent")?.let { p ->
                if (p.keyframes.isEmpty()) kotlin.math.abs(p.value) / 100f
                else {
                    val posAvg = p.keyframes.map { kotlin.math.abs(it.value).coerceIn(20f, 300f) }.average().toFloat()
                    (posAvg / 100f)
                }
            } ?: 1.0f
            val clamped = if (preset.fitToClip) 1.0f else avgSpeed.coerceIn(0.35f, 2.5f)
            clip.speed.copy(
                mode = if (twixtor?.param("speed_percent")?.keyframes?.isNotEmpty() == true) SpeedMode.CURVE else SpeedMode.NORMAL,
                normalSpeed = clamped,
            )
        } else {
            clip.speed
        }

        val updatedBlur: MotionBlurSettings = if (preset.type == FfxPresetType.REVERSE && preset.enableFrameBlend && preset.isEnabled) {
            clip.motionBlur.copy(enabled = true, blurAmount = maxOf(clip.motionBlur.blurAmount, 0.35f))
        } else {
            clip.motionBlur
        }

        return clip.copy(
            ffxPreset = preset,
            isReversed = if (preset.type == FfxPresetType.REVERSE) wantsReverse else clip.isReversed,
            speed = updatedSpeed,
            motionBlur = updatedBlur,
        )
    }

    fun removeFromClip(clip: VideoClipSegment): VideoClipSegment = clip.copy(ffxPreset = null)
}
