package com.example.domain.chateditor

import com.example.data.model.AdjustSettings
import com.example.data.model.AnimationSettings
import com.example.data.model.AspectPreset
import com.example.data.model.AudioTrackItem
import com.example.data.model.CapCutEffectType
import com.example.data.model.CcLayerSpec
import com.example.data.model.CcPreset
import com.example.data.model.CcTrackItem
import com.example.data.model.ClipAnimationType
import com.example.data.model.CurveSpeedPreset
import com.example.data.model.EasingGraph
import com.example.data.model.EffectSourceBadge
import com.example.data.model.EffectsBrowserCategory
import com.example.data.model.KeyframeNode
import com.example.data.model.LunaEffectsCatalog
import com.example.data.model.MotionBlurDirection
import com.example.data.model.MotionBlurSettings
import com.example.data.model.SpeedCurvePoint
import com.example.data.model.SpeedMode
import com.example.data.model.SpeedSettings
import com.example.data.model.TextTrackItem
import com.example.data.model.TimelineSnapshot
import com.example.data.model.TransformSettings
import com.example.data.model.TransitionSpec
import com.example.data.model.TransitionType
import com.example.data.model.VelocityPreset
import com.example.data.model.VideoClipSegment
import com.example.data.model.VideoEffectLayer
import com.example.data.model.defaultTimelineTracks
import java.util.UUID
import kotlin.math.roundToLong

/**
 * Compiles ANY [EditRecipe] + user media clips (+ optional music) into a full executable
 * LUNA [TimelineSnapshot]. Supports:
 * - Single long video auto-sliced into rhythmic highlight cuts at [EditRecipe.cutDurationSec]
 * - Multi-clip assembly
 * - Arbitrary combinations of Shake (zero when NONE), Motion Blur, Speed Ramp, Zoom, Reverse,
 *   Glitch, Flash, Soft Fade, Transitions, dynamic CC grading, and Captions.
 */
object LunaRecipeCompiler {

    data class CompiledChatEdit(
        val snapshot: TimelineSnapshot,
        val reverseCandidateClipIds: Set<String>,
        val totalDurationMs: Long,
        val suggestedTitle: String,
    )

    fun compile(
        recipe: EditRecipe,
        clips: List<AttachedClipInfo>,
        music: AttachedMusicInfo? = null,
        aspectPreset: AspectPreset = AspectPreset.RATIO_9_16,
    ): CompiledChatEdit {
        require(clips.isNotEmpty()) { "Add at least one video clip first" }

        val cleanRecipe = recipe.normalized()
        val hasShake = cleanRecipe.shakeIntensity != ShakeIntensity.NONE &&
            cleanRecipe.effects.contains(EditRecipe.EFFECT_SHAKE)
        val hasBlur = cleanRecipe.effects.contains(EditRecipe.EFFECT_MOTION_BLUR)
        val hasSpeedRamp = cleanRecipe.effects.contains(EditRecipe.EFFECT_SPEED_RAMP)
        val hasZoom = cleanRecipe.effects.contains(EditRecipe.EFFECT_ZOOM)
        val hasReverse = cleanRecipe.effects.contains(EditRecipe.EFFECT_REVERSE)
        val hasGlitch = cleanRecipe.effects.contains(EditRecipe.EFFECT_GLITCH)
        val hasFlash = cleanRecipe.effects.contains(EditRecipe.EFFECT_FLASH)
        val hasFade = cleanRecipe.effects.contains(EditRecipe.EFFECT_FADE)
        val hasTransitions = cleanRecipe.effects.contains(EditRecipe.EFFECT_TRANSITIONS)

        val cutSpanMs = (cleanRecipe.cutDurationSec * 1000f).roundToLong().coerceIn(300L, 1_500L)

        // 1. Slice 1 long video into dynamic highlight segments OR arrange multiple clips
        val rawSegments = buildClipSegments(
            recipe = cleanRecipe,
            clips = clips,
            cutSpanMs = cutSpanMs,
            hasSpeedRamp = hasSpeedRamp,
            hasBlur = hasBlur,
            hasZoom = hasZoom,
            hasReverse = hasReverse,
            hasFlash = hasFlash,
            hasFade = hasFade,
        )

        // Compute sequential start positions and beat markers
        val reverseIds = mutableSetOf<String>()
        var cursorMs = 0L
        val positionedClips = rawSegments.mapIndexed { idx, seg ->
            val dur = seg.timelineDurationMs().coerceAtLeast(250L)
            val placed = seg.copy(
                timelineStartMs = cursorMs,
                beatMarkersMs = if (cleanRecipe.sync == SyncMode.BEAT_SYNC) listOf(0L) else emptyList(),
            )
            if (placed.isReversed) {
                reverseIds += placed.id
            }
            cursorMs += dur
            placed
        }
        val totalTimelineMs = cursorMs.coerceAtLeast(500L)

        // 2. Build transitions between consecutive cuts
        val transitions = buildList {
            if ((hasTransitions || hasFade || hasGlitch || hasFlash) && positionedClips.size > 1) {
                val chosenType = when {
                    hasGlitch -> TransitionType.GLITCH_SPLIT
                    hasFade && !hasFlash && !hasZoom -> TransitionType.PULSE_FADE
                    hasFlash -> TransitionType.DREAMY_FLASH
                    hasZoom -> TransitionType.STRETCH_LEFT
                    cleanRecipe.sync == SyncMode.SMOOTH -> TransitionType.PULSE_FADE
                    else -> TransitionType.DREAMY_FLASH
                }
                val transDurSec = when {
                    cutSpanMs <= 450L -> 0.22f
                    hasFade -> 0.45f
                    else -> 0.30f
                }
                for (i in 0 until positionedClips.lastIndex) {
                    add(
                        TransitionSpec(
                            afterClipId = positionedClips[i].id,
                            type = chosenType,
                            durationSec = transDurSec,
                        )
                    )
                }
            }
        }

        // 3. Build color grade preset + AdjustSettings + Timeline CC Track
        val ccPreset = buildDynamicCcPreset(cleanRecipe.cc, cleanRecipe.styleName)
        val adjust = buildDynamicAdjust(cleanRecipe.cc)
        val ccTrack = CcTrackItem(
            presetId = ccPreset.id,
            name = "${ccPreset.name} Grade",
            startMs = 0L,
            endMs = totalTimelineMs,
            isEnabled = true,
            intensity = 1.0f,
            syncedToTimelineEnd = true,
            layers = listOf(
                CcLayerSpec(
                    name = "${ccPreset.name} Grade",
                    isEnabled = true,
                )
            ),
            presetSnapshot = ccPreset,
        )

        // 4. Build Effect Layers strictly matching recipe.effects
        val effectLayers = buildList {
            if (hasShake) {
                add(
                    effectLayerFromSpec(
                        shaderKey = "kinetic_shake",
                        name = "Kinetic Shake (${cleanRecipe.shakeIntensity.label})",
                        intensity = cleanRecipe.shakeIntensity.sliderValue,
                        startMs = 0L,
                        endMs = totalTimelineMs,
                        p1 = cleanRecipe.shakeIntensity.sliderValue * 100f,
                        p2 = if (cleanRecipe.sync == SyncMode.BEAT_SYNC) 78f else 52f,
                    )
                )
            }
            if (hasBlur) {
                add(
                    effectLayerFromSpec(
                        shaderKey = "radial_blur",
                        name = "Motion Radial Blur",
                        intensity = if (hasFade) 0.32f else 0.50f,
                        startMs = 0L,
                        endMs = totalTimelineMs,
                        p1 = if (hasFade) 35f else 55f,
                        p2 = 85f,
                    )
                )
            }
            if (hasGlitch) {
                // Apply glitch bursts on alternating cut peaks so it feels sharp, not muddy
                positionedClips.forEachIndexed { idx, clip ->
                    if (idx % 2 == 0) {
                        val cStart = clip.timelineStartMs
                        val cEnd = (cStart + clip.timelineDurationMs().coerceAtMost(420L)).coerceAtMost(totalTimelineMs)
                        add(
                            effectLayerFromSpec(
                                shaderKey = if (idx % 4 == 0) "tracking_glitch" else "chromatic_split",
                                name = "Aura Glitch",
                                intensity = 0.72f,
                                startMs = cStart,
                                endMs = cEnd,
                                targetClipId = clip.id,
                            )
                        )
                    }
                }
            }
            if (hasFlash) {
                add(
                    effectLayerFromSpec(
                        shaderKey = "audio_beat_flash",
                        name = "Beat Strobe Flash",
                        intensity = 0.65f,
                        startMs = 0L,
                        endMs = totalTimelineMs,
                        p1 = 72f,
                        p2 = if (cutSpanMs <= 500L) 140f else 112f,
                    )
                )
            }
            if (hasFade) {
                add(
                    effectLayerFromSpec(
                        shaderKey = "luma_fade",
                        name = "Atmosphere Fade",
                        intensity = 0.42f,
                        startMs = 0L,
                        endMs = totalTimelineMs,
                        p1 = 42f,
                    )
                )
            }
            // Optional subtle glow/sharpen polish matched to vibe
            when {
                cleanRecipe.cc.lowercase().containsAny("neon", "golden", "glow", "warm") -> {
                    add(
                        effectLayerFromSpec(
                            shaderKey = if (cleanRecipe.cc.lowercase().contains("neon")) "neon_ray" else "golden_ray",
                            name = "Light Bloom",
                            intensity = 0.45f,
                            startMs = 0L,
                            endMs = totalTimelineMs,
                        )
                    )
                }
                cleanRecipe.cc.lowercase().containsAny("clean", "vibrant", "cinematic") -> {
                    add(
                        effectLayerFromSpec(
                            shaderKey = "sharpen_pro",
                            name = "4K Clarity Sharpen",
                            intensity = 0.55f,
                            startMs = 0L,
                            endMs = totalTimelineMs,
                            p1 = 0.55f,
                            p2 = 0.08f,
                            p3 = 5.0f,
                        )
                    )
                }
            }
        }

        // 5. Optional captions
        val textTracks = buildList {
            if (cleanRecipe.captions != CaptionStyle.NONE) {
                val rawLabel = cleanRecipe.captionText.ifBlank { cleanRecipe.styleName }.take(40)
                val isBig = cleanRecipe.captions == CaptionStyle.BIG_TIKTOK
                add(
                    TextTrackItem(
                        text = rawLabel.uppercase(),
                        isCaption = true,
                        startMs = 0L,
                        endMs = totalTimelineMs,
                        posX = 0f,
                        posY = if (isBig) 0.54f else -0.78f,
                        scale = if (isBig) 1.18f else 0.92f,
                        colorArgb = 0xFFFFFFFFL,
                        bold = true,
                        fontSizeSp = if (isBig) 24f else 14f,
                    )
                )
            }
        }

        // 6. Optional music audio track on A1
        val audioTracks = buildList {
            if (music != null) {
                val trackDur = music.durationMs.coerceAtLeast(totalTimelineMs)
                add(
                    AudioTrackItem(
                        uriString = music.uriString,
                        title = music.title,
                        trackIndex = 0,
                        startMs = 0L,
                        endMs = totalTimelineMs.coerceAtMost(trackDur),
                        sourceStartMs = 0L,
                        volumePercent = 100,
                    )
                )
            }
        }

        val snapshot = TimelineSnapshot(
            clips = positionedClips,
            transitions = transitions,
            effectLayers = effectLayers,
            textTracks = textTracks,
            audioTracks = audioTracks,
            adjust = adjust,
            activePreset = ccPreset,
            filterIntensity = 1.0f,
            ccEnabled = true,
            ccTracks = listOf(ccTrack),
            trackConfigs = defaultTimelineTracks(3),
        )

        return CompiledChatEdit(
            snapshot = snapshot,
            reverseCandidateClipIds = reverseIds,
            totalDurationMs = totalTimelineMs,
            suggestedTitle = cleanRecipe.styleName.take(32).ifBlank { "LUNA AI Edit" },
        )
    }

    private fun buildClipSegments(
        recipe: EditRecipe,
        clips: List<AttachedClipInfo>,
        cutSpanMs: Long,
        hasSpeedRamp: Boolean,
        hasBlur: Boolean,
        hasZoom: Boolean,
        hasReverse: Boolean,
        hasFlash: Boolean,
        hasFade: Boolean,
    ): List<VideoClipSegment> {
        val slices = mutableListOf<SliceSpec>()

        if (clips.size == 1) {
            val single = clips.first()
            val totalDur = single.durationMs.coerceAtLeast(600L)
            // Target ~10-14s max or total video length if shorter so rendering is fast & crisp
            val desiredCutCount = when {
                totalDur <= 2_500L -> ((totalDur / cutSpanMs.coerceAtLeast(350L)).toInt()).coerceIn(2, 5)
                cutSpanMs <= 450L -> 12
                cutSpanMs <= 800L -> 10
                else -> 7
            }
            val safeMarginStart = (totalDur * 0.06f).roundToLong().coerceAtMost((totalDur - 500L).coerceAtLeast(0L))
            val usableSpan = (totalDur - safeMarginStart).coerceAtLeast(cutSpanMs)
            val actualCount = desiredCutCount.coerceAtMost((usableSpan / 300L).toInt().coerceAtLeast(1))
            val step = if (actualCount > 1) {
                ((usableSpan - cutSpanMs).coerceAtLeast(0L)) / (actualCount - 1)
            } else {
                0L
            }

            for (i in 0 until actualCount) {
                val start = (safeMarginStart + i * step).coerceIn(0L, (totalDur - 250L).coerceAtLeast(0L))
                val end = (start + cutSpanMs).coerceAtMost(totalDur)
                if (end - start >= 220L) {
                    slices += SliceSpec(clip = single, trimStartMs = start, trimEndMs = end)
                }
            }
            if (slices.isEmpty()) {
                slices += SliceSpec(clip = single, trimStartMs = 0L, trimEndMs = totalDur)
            }
        } else {
            // Multi-clip project: create up to 14 rhythmic cuts across all selected clips
            val maxCuts = 14
            clips.take(maxCuts).forEach { c ->
                val dur = c.durationMs.coerceAtLeast(500L)
                val segLen = cutSpanMs.coerceAtMost(dur)
                val offset = ((dur - segLen) / 3L).coerceAtLeast(0L)
                slices += SliceSpec(
                    clip = c,
                    trimStartMs = offset,
                    trimEndMs = (offset + segLen).coerceAtMost(dur),
                )
            }
        }

        // Limit reverse bounces to at most 2 alternating segments so MediaCodec reversal stays snappy
        var reversedAssigned = 0

        return slices.mapIndexed { idx, slice ->
            val srcDur = slice.clip.durationMs.coerceAtLeast(slice.trimEndMs)
            val shouldReverse = hasReverse && (idx % 3 == 1) && reversedAssigned < 2
            if (shouldReverse) reversedAssigned++

            val speed = when {
                hasSpeedRamp && recipe.sync == SyncMode.SMOOTH -> SpeedSettings(
                    mode = SpeedMode.CURVE,
                    smoothSlowMo = true,
                    smoothSlowMoBetterQuality = true,
                    curvePreset = CurveSpeedPreset.CUSTOM,
                    curvePoints = listOf(1.35f, 0.65f, 0.70f, 1.30f),
                    curveControlPoints = listOf(
                        SpeedCurvePoint(0f, 1.35f),
                        SpeedCurvePoint(0.45f, 0.65f),
                        SpeedCurvePoint(1f, 1.30f),
                    ),
                    curveBezierSmooth = true,
                )
                hasSpeedRamp -> SpeedSettings(
                    mode = SpeedMode.VELOCITY,
                    smoothSlowMo = true,
                    velocityPreset = when (idx % 3) {
                        0 -> VelocityPreset.AUTO_VELOCITY
                        1 -> VelocityPreset.FLASH_RAMP
                        else -> VelocityPreset.PULSE_BEAT
                    },
                )
                cutSpanMs >= 1_050L && recipe.styleName.lowercase().containsAny("slow", "sad") -> SpeedSettings(
                    mode = SpeedMode.NORMAL,
                    normalSpeed = 0.85f,
                    smoothSlowMo = true,
                )
                else -> SpeedSettings(mode = SpeedMode.NORMAL, normalSpeed = 1.0f)
            }

            val rawSpan = (slice.trimEndMs - slice.trimStartMs).coerceAtLeast(250L)
            val approxDurMs = (rawSpan / speed.effectiveSpeedMultiplier().coerceIn(0.25f, 4f)).roundToLong().coerceAtLeast(220L)

            val keyframes = if (hasZoom) {
                val peakZoom = if (hasFade) 114f else 124f
                if (idx % 2 == 0) {
                    listOf(
                        KeyframeNode(timeMs = 0L, easingToNext = EasingGraph.CUBIC_OUT, zoomPercent = 100f),
                        KeyframeNode(timeMs = (approxDurMs * 0.65f).roundToLong(), easingToNext = EasingGraph.CUBIC_EASE, zoomPercent = peakZoom),
                        KeyframeNode(timeMs = approxDurMs, easingToNext = EasingGraph.LINEAR, zoomPercent = 104f),
                    )
                } else {
                    listOf(
                        KeyframeNode(timeMs = 0L, easingToNext = EasingGraph.CUBIC_OUT, zoomPercent = peakZoom),
                        KeyframeNode(timeMs = approxDurMs, easingToNext = EasingGraph.LINEAR, zoomPercent = 100f),
                    )
                }
            } else {
                emptyList()
            }

            val animation = if (hasFade) {
                AnimationSettings(
                    inType = if (idx == 0) ClipAnimationType.FADE_ASIDE else ClipAnimationType.NONE,
                    inDurationSec = 0.45f,
                    outType = if (idx == slices.lastIndex) ClipAnimationType.FADE_ASIDE else ClipAnimationType.NONE,
                    outDurationSec = 0.55f,
                )
            } else {
                AnimationSettings()
            }

            val motionBlur = if (hasBlur) {
                MotionBlurSettings(
                    enabled = true,
                    blurAmount = if (hasFade) 0.35f else 0.62f,
                    blendAmount = 0.55f,
                    direction = MotionBlurDirection.BOTH,
                    times = 2,
                )
            } else {
                MotionBlurSettings()
            }

            VideoClipSegment(
                id = UUID.randomUUID().toString(),
                sourceUriString = slice.clip.uriString,
                displayName = "${slice.clip.displayName.substringBeforeLast('.')} #${idx + 1}",
                trimStartMs = slice.trimStartMs,
                trimEndMs = slice.trimEndMs,
                sourceDurationMs = srcDur,
                width = slice.clip.width.takeIf { it > 0 } ?: 1080,
                height = slice.clip.height.takeIf { it > 0 } ?: 1920,
                isMuted = idx > 0 && recipe.sync == SyncMode.BEAT_SYNC,
                isReversed = shouldReverse,
                speed = speed,
                transform = TransformSettings(zoomPercent = 100f),
                motionBlur = motionBlur,
                animation = animation,
                keyframes = keyframes,
                cutFlashPunchOnStart = hasFlash && idx > 0,
            )
        }
    }

    fun buildDynamicCcPreset(ccKey: String, styleTitle: String): CcPreset {
        val k = ccKey.trim().lowercase()
        val display = EditRecipe.prettyCcName(ccKey)
        return when {
            k.containsAny("dark", "moody", "shadow", "sad") -> CcPreset(
                id = "ai_cc_dark_moody",
                name = display,
                category = "AI Mood",
                brightness = -0.05,
                exposure = -0.10,
                contrast = 0.28,
                saturation = -14.0,
                temperature = -0.16,
                highlights = -0.12,
                shadows = -0.18,
                vignetteIntensity = 0.42,
                grainAmount = 0.12,
                letterboxRatio = 0.08,
            )
            k.containsAny("golden", "sunset", "amber", "gold") -> CcPreset(
                id = "ai_cc_golden",
                name = display,
                category = "AI Warm",
                brightness = 0.04,
                exposure = 0.08,
                contrast = 0.24,
                saturation = 18.0,
                temperature = 0.30,
                tint = -0.04,
                highlights = 0.14,
                glowIntensity = 0.28,
                vignetteIntensity = 0.22,
            )
            k.containsAny("cold", "ice", "blue", "teal") -> CcPreset(
                id = "ai_cc_cold",
                name = display,
                category = "AI Cold",
                exposure = 0.02,
                contrast = 0.26,
                saturation = -4.0,
                temperature = -0.28,
                tint = -0.12,
                highlights = 0.08,
                vignetteIntensity = 0.25,
            )
            k.containsAny("neon", "cyber", "night", "aura") -> CcPreset(
                id = "ai_cc_neon_night",
                name = display,
                category = "AI Neon",
                exposure = 0.04,
                contrast = 0.36,
                saturation = 24.0,
                temperature = -0.20,
                tint = 0.26,
                glowIntensity = 0.42,
                vignetteIntensity = 0.30,
            )
            k.containsAny("vintage", "retro", "film", "16mm") -> CcPreset(
                id = "ai_cc_film_vintage",
                name = display,
                category = "AI Film",
                exposure = -0.02,
                contrast = 0.22,
                saturation = -12.0,
                temperature = 0.16,
                tint = 0.08,
                grainAmount = 0.48,
                vignetteIntensity = 0.36,
            )
            k.containsAny("vibrant", "pop", "vivid", "punch") -> CcPreset(
                id = "ai_cc_vibrant",
                name = display,
                category = "AI Vibrant",
                brightness = 0.04,
                exposure = 0.08,
                contrast = 0.30,
                saturation = 26.0,
                temperature = 0.08,
                glowIntensity = 0.16,
            )
            k.containsAny("cinematic", "warm", "cinema") -> CcPreset(
                id = "ai_cc_cinematic_warm",
                name = display,
                category = "AI Cinema",
                brightness = 0.03,
                exposure = 0.05,
                contrast = 0.30,
                saturation = 12.0,
                temperature = 0.18,
                tint = -0.10,
                highlights = 0.10,
                shadows = -0.10,
                vignetteIntensity = 0.32,
                glowIntensity = 0.18,
            )
            else -> CcPreset(
                id = "ai_cc_clean",
                name = display.ifBlank { styleTitle },
                category = "AI Clean",
                brightness = 0.02,
                exposure = 0.04,
                contrast = 0.14,
                saturation = 8.0,
                highlights = 0.05,
                vignetteIntensity = 0.10,
            )
        }
    }

    private fun buildDynamicAdjust(ccKey: String): AdjustSettings {
        val k = ccKey.trim().lowercase()
        return when {
            k.containsAny("dark", "moody", "sad") -> AdjustSettings(
                brightness = -6f,
                contrast = 16f,
                saturation = -10f,
                highlights = -8f,
                shadows = -12f,
                fade = 14f,
                vignette = 22f,
            )
            k.containsAny("clean") -> AdjustSettings(
                brightness = 3f,
                contrast = 10f,
                saturation = 6f,
                sharpen = 22f,
                clarity = 10f,
            )
            else -> AdjustSettings(
                contrast = 14f,
                saturation = 10f,
                sharpen = 18f,
                clarity = 12f,
            )
        }
    }

    private fun effectLayerFromSpec(
        shaderKey: String,
        name: String,
        intensity: Float,
        startMs: Long,
        endMs: Long,
        p1: Float? = null,
        p2: Float? = null,
        p3: Float? = null,
        targetClipId: String? = null,
    ): VideoEffectLayer {
        val spec = LunaEffectsCatalog.byShaderKey(shaderKey)
        return VideoEffectLayer(
            type = spec?.legacyType ?: CapCutEffectType.NONE,
            intensity = intensity.coerceIn(0f, 1f),
            startMs = startMs,
            endMs = endMs.coerceAtLeast(startMs + 200L),
            name = name,
            shaderKey = shaderKey,
            sourceBadge = spec?.badge ?: EffectSourceBadge.FX,
            category = spec?.category ?: EffectsBrowserCategory.STYLIZE,
            isEnabled = true,
            param1 = p1 ?: spec?.param1Spec?.defaultValue ?: 0.5f,
            param2 = p2 ?: spec?.param2Spec?.defaultValue ?: 0.5f,
            param3 = p3 ?: spec?.param3Spec?.defaultValue ?: 0.5f,
            param4 = spec?.param4Spec?.defaultValue ?: 0.5f,
            targetClipId = targetClipId,
        )
    }

    private data class SliceSpec(
        val clip: AttachedClipInfo,
        val trimStartMs: Long,
        val trimEndMs: Long,
    )

    private fun String.containsAny(vararg tokens: String): Boolean =
        tokens.any { this.contains(it) }
}
