package com.example.domain.cc

import com.example.data.model.CcPreset
import com.example.data.model.CcTrackItem
import com.example.data.model.CurveSpeedPreset
import com.example.data.model.KeyframeNode
import com.example.data.model.PresetKeyframeStretchHelper
import com.example.data.model.SpeedCurvePoint
import com.example.data.model.SpeedMode
import com.example.data.model.SpeedSettings
import com.example.data.model.TimelineSnapshot
import com.example.data.model.VideoEffectLayer
import com.example.data.model.computeTotalVideoDurationMs
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

data class AmXmlApplyResult(
    val success: Boolean,
    val fileName: String,
    val effectCount: Int,
    val keyframeCount: Int,
    val durationMs: Long,
    val skippedEffects: List<String> = emptyList(),
    val message: String,
    val updatedSnapshot: TimelineSnapshot? = null,
    val appliedTrackId: String? = null,
)

/**
 * Applies parsed Alight Motion (.xml / .am) documents cleanly onto LUNA's [TimelineSnapshot]:
 * - Preserves ALL parsed CC effect layers and keyframes (timeMs + CubicBezierPoints / Hold / Linear).
 * - Preserves ALL transform keyframes (Position, Scale, Rotation, Opacity) directly as [KeyframeNode]s
 *   without synthesizing artificial shake.
 * - Preserves speed / time-remapping settings.
 * - Rejects empty/invalid AM XML documents without mutating timeline state.
 */
object XmlCcApplier {

    const val FAILED_NO_VALID_EFFECTS_MESSAGE = "AM XML failed to apply - no valid effects found"

    fun apply(
        snapshot: TimelineSnapshot,
        targetClipId: String,
        amResult: XmlCcParser.AmXmlParseResult,
        fileName: String = amResult.preset.fileName,
        fitToClip: Boolean = false,
    ): AmXmlApplyResult {
        return applyPreset(
            snapshot = snapshot,
            targetClipId = targetClipId,
            preset = amResult.preset,
            fileName = fileName,
            durationMsOverride = amResult.durationMs,
            speedKeyframes = amResult.speedKeyframes,
            anchor = amResult.anchor,
            fitToClip = fitToClip,
        )
    }

    fun applyPreset(
        snapshot: TimelineSnapshot,
        targetClipId: String,
        preset: CcPreset,
        fileName: String = preset.fileName,
        durationMsOverride: Long? = null,
        speedKeyframes: List<XmlCcParser.AmSpeedKeyframe> = emptyList(),
        anchor: XmlCcParser.AmTransformAnchor? = null,
        fitToClip: Boolean = false,
    ): AmXmlApplyResult {
        val displayFileName = fileName.substringAfterLast('/').substringAfterLast('\\')
            .ifBlank { preset.fileName.ifBlank { "am_preset.xml" } }

        val layers = preset.resolvedLayers()
        val layerEffectsCount = layers.sumOf { layer ->
            layer.effects.count { fx ->
                fx.enabled && (
                    fx.scalarValues.isNotEmpty() ||
                        fx.keyframes.isNotEmpty() ||
                        (fx.curves != null && !fx.curves.isIdentity()) ||
                        fx.hsl.isNotEmpty()
                    )
            }
        }
        val decodedTransformKfs = PresetKeyframeStretchHelper.decode(preset.keyframesJson)
        val curves = preset.decodeCurves()
        val hsl = preset.decodeHsl()
        val hasScalarVisual = hasNonZeroScalarValues(preset)
        val hasLut = preset.lutData.isNotBlank() && preset.lutSize >= 2
        val hasSpeedEdit = abs(preset.speedMultiplier - 1.0) > 0.02 || speedKeyframes.isNotEmpty()

        val hasAnyValidEffect = layerEffectsCount > 0 ||
            decodedTransformKfs.isNotEmpty() ||
            (curves != null && !curves.isIdentity()) ||
            hsl.isNotEmpty() ||
            hasLut ||
            hasScalarVisual ||
            hasSpeedEdit

        if (!hasAnyValidEffect) {
            return AmXmlApplyResult(
                success = false,
                fileName = displayFileName,
                effectCount = 0,
                keyframeCount = 0,
                durationMs = 0L,
                skippedEffects = preset.unsupportedEffects,
                message = FAILED_NO_VALID_EFFECTS_MESSAGE,
                updatedSnapshot = null,
            )
        }

        val targetClip = snapshot.clips.firstOrNull { it.id == targetClipId }
            ?: snapshot.clips.firstOrNull()
        val isLocked = targetClip != null && snapshot.isVideoTrackLocked(targetClip.trackIndex)
        val clipDurMs = targetClip?.timelineDurationMs() ?: 2_000L

        val generatedTransformKfs: List<KeyframeNode> = if (decodedTransformKfs.isNotEmpty() ||
            preset.zoomPulse > 0.02 ||
            abs(preset.rotationDegrees) > 0.5
        ) {
            PresetKeyframeStretchHelper.buildClipKeyframes(
                preset = preset,
                targetClipDurationMs = maxOf(clipDurMs, durationMsOverride ?: preset.durationMs, 200L),
                fitToClip = fitToClip,
                referenceDurationMs = (durationMsOverride ?: preset.durationMs).coerceAtLeast(2_000L),
            )
        } else {
            emptyList()
        }

        val resolvedSpeed: SpeedSettings? = when {
            speedKeyframes.size >= 2 -> {
                val sorted = speedKeyframes.sortedBy { it.timeMs }
                val spanMs = maxOf(
                    sorted.last().timeMs,
                    durationMsOverride ?: preset.durationMs,
                    clipDurMs,
                    1L,
                ).toFloat()
                val ctrlPts = sorted.map { sk ->
                    SpeedCurvePoint(
                        position01 = (sk.timeMs.toFloat() / spanMs).coerceIn(0f, 1f),
                        speed = sk.speed.coerceIn(0.1f, 10f),
                    )
                }
                SpeedSettings(
                    mode = SpeedMode.CURVE,
                    curvePreset = CurveSpeedPreset.CUSTOM,
                    curvePoints = ctrlPts.map { it.speed },
                    curveControlPoints = ctrlPts,
                    curveBezierSmooth = true,
                )
            }
            abs(preset.speedMultiplier - 1.0) > 0.02 -> SpeedSettings(
                mode = SpeedMode.NORMAL,
                normalSpeed = preset.speedMultiplier.toFloat().coerceIn(0.1f, 10f),
            )
            else -> null
        }

        val updatedClips = if (targetClip != null && !isLocked) {
            snapshot.clips.map { clip ->
                if (clip.id != targetClip.id) clip
                else {
                    val nextTransform = if (anchor != null) {
                        clip.transform.copy(
                            pivotX = anchor.pivotX.coerceIn(-0.5f, 0.5f),
                            pivotY = anchor.pivotY.coerceIn(-0.5f, 0.5f),
                        )
                    } else clip.transform
                    clip.copy(
                        ccPreset = preset,
                        ccIntensity = 1.0f,
                        transform = nextTransform,
                        keyframes = if (generatedTransformKfs.isNotEmpty()) generatedTransformKfs else clip.keyframes,
                        speed = resolvedSpeed ?: clip.speed,
                    )
                }
            }
        } else {
            snapshot.clips
        }

        val maxEffectKfMs = layers.flatMap { it.effects }
            .flatMap { it.keyframes.values.flatten() }
            .maxOfOrNull { it.timeMs ?: 0L } ?: 0L
        val maxTransformKfMs = generatedTransformKfs.maxOfOrNull { it.timeMs } ?: 0L
        val maxSpeedKfMs = speedKeyframes.maxOfOrNull { it.timeMs } ?: 0L
        val resolvedDurationMs = maxOf(
            durationMsOverride ?: preset.durationMs,
            maxEffectKfMs,
            maxTransformKfMs,
            maxSpeedKfMs,
        )

        val totalTimelineMs = maxOf(computeTotalVideoDurationMs(updatedClips), resolvedDurationMs, 1_000L)
        val newTrack = CcTrackItem(
            id = UUID.randomUUID().toString(),
            presetId = preset.id,
            name = preset.name.ifBlank { "AM XML CC" },
            startMs = 0L,
            endMs = totalTimelineMs,
            isEnabled = true,
            intensity = 1.0f,
            syncedToTimelineEnd = true,
            layers = layers,
            presetSnapshot = preset,
            unsupportedEffects = preset.unsupportedEffects,
        )

        val existingSyncedIdx = snapshot.ccTracks.indexOfFirst { it.syncedToTimelineEnd }
        val updatedCcTracks = if (existingSyncedIdx >= 0) {
            snapshot.ccTracks.mapIndexed { idx, item -> if (idx == existingSyncedIdx) newTrack else item }
        } else {
            snapshot.ccTracks + newTrack
        }

        val recents = if (preset.id.isNotBlank()) {
            (listOf(preset.id) + snapshot.presetRecentIds).distinct().take(16)
        } else snapshot.presetRecentIds

        val extEffectEndMs = clipDurMs.coerceAtLeast(1_000L)
        val existingExtKeys = snapshot.effectLayers
            .filter { it.shaderKey.startsWith("ext:") && it.startMs == 0L && it.endMs >= extEffectEndMs }
            .map { it.shaderKey.lowercase(Locale.US) }
            .toMutableSet()
        val addedExtLayers = layers.flatMap { it.effects }
            .filter { it.enabled && it.effectType == "dynamic_extension" && it.effectId.startsWith("ext:") }
            .mapNotNull { fx ->
                val normKey = fx.effectId.lowercase(Locale.US)
                if (!existingExtKeys.add(normKey)) return@mapNotNull null
                VideoEffectLayer(
                    id = UUID.randomUUID().toString(),
                    intensity = (fx.scalarValues["intensity"] ?: 0.75f).coerceIn(0.05f, 1.0f),
                    startMs = 0L,
                    endMs = extEffectEndMs,
                    applyToAllVideos = true,
                    name = fx.displayName.ifBlank { fx.effectId.removePrefix("ext:").replace('_', ' ') },
                    shaderKey = fx.effectId,
                    isEnabled = true,
                    param1 = (fx.scalarValues["p1"] ?: 0.5f).coerceIn(0f, 1f),
                    param2 = (fx.scalarValues["p2"] ?: 0.5f).coerceIn(0f, 1f),
                    param3 = (fx.scalarValues["p3"] ?: 0.5f).coerceIn(0f, 1f),
                    param4 = (fx.scalarValues["p4"] ?: 0.5f).coerceIn(0f, 1f),
                    targetClipId = targetClip?.id,
                )
            }

        val updatedSnapshot = snapshot.copy(
            clips = updatedClips,
            ccTracks = updatedCcTracks,
            effectLayers = if (addedExtLayers.isNotEmpty()) snapshot.effectLayers + addedExtLayers else snapshot.effectLayers,
            activePreset = preset,
            filterIntensity = 1.0f,
            ccEnabled = true,
            presetRecentIds = recents,
        )

        val effectKfCount = layers.sumOf { l -> l.effects.sumOf { fx -> fx.keyframes.values.sumOf { it.size } } }
        val finalKeyframeCount = effectKfCount + generatedTransformKfs.size + speedKeyframes.size
        val finalEffectCount = (layerEffectsCount +
            (if (generatedTransformKfs.isNotEmpty()) 1 else 0) +
            (if (hasSpeedEdit) 1 else 0))
            .coerceAtLeast(if (hasLut || (curves != null && !curves.isIdentity()) || hsl.isNotEmpty() || hasScalarVisual) 1 else 0)

        val effectiveSummaryDurationMs = if (resolvedDurationMs > 0L) resolvedDurationMs else clipDurMs
        val reportMessage = "AM XML Applied: $displayFileName - $finalEffectCount effects, $finalKeyframeCount keyframes, Duration: ${formatDurationSeconds(effectiveSummaryDurationMs)}"

        return AmXmlApplyResult(
            success = true,
            fileName = displayFileName,
            effectCount = finalEffectCount,
            keyframeCount = finalKeyframeCount,
            durationMs = effectiveSummaryDurationMs,
            skippedEffects = preset.unsupportedEffects,
            message = reportMessage,
            updatedSnapshot = updatedSnapshot,
            appliedTrackId = newTrack.id,
        )
    }

    private fun hasNonZeroScalarValues(preset: CcPreset): Boolean =
        abs(preset.brightness) > 0.005 ||
            abs(preset.exposure) > 0.005 ||
            abs(preset.contrast) > 0.005 ||
            abs(preset.saturation) > 0.2 ||
            abs(preset.hueShift) > 0.2 ||
            abs(preset.temperature) > 0.005 ||
            abs(preset.tint) > 0.005 ||
            abs(preset.highlights) > 0.005 ||
            abs(preset.shadows) > 0.005 ||
            preset.vignetteIntensity > 0.005 ||
            preset.glowIntensity > 0.005 ||
            preset.grainAmount > 0.005 ||
            preset.blurRadius > 0.05 ||
            preset.zoomPulse > 0.005 ||
            preset.shakeIntensity > 0.005 ||
            abs(preset.rotationDegrees) > 0.1 ||
            preset.letterboxRatio > 0.005

    internal fun formatDurationSeconds(ms: Long): String {
        if (ms <= 0L) return "0s"
        if (ms % 1000L == 0L) return "${ms / 1000L}s"
        val formatted = String.format(Locale.US, "%.2f", ms / 1000.0)
            .trimEnd('0')
            .trimEnd('.')
        return "${formatted}s"
    }
}
