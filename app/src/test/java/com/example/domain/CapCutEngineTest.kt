package com.example.domain

import com.example.data.model.AdjustSettings
import com.example.data.model.CurvePoint
import com.example.data.model.EasingGraph
import com.example.data.model.KeyframeEvaluator
import com.example.data.model.KeyframeNode
import com.example.data.model.RgbCurvesSpec
import com.example.data.model.SpeedMode
import com.example.data.model.SpeedSettings
import com.example.data.model.TextKeyframeEvaluator
import com.example.data.model.TextKeyframeNode
import com.example.data.model.TextTrackItem
import com.example.data.model.TransformSettings
import com.example.data.model.VideoClipSegment
import com.example.data.model.VolumeKeyframeEvaluator
import com.example.data.model.VolumeKeyframeNode
import com.example.data.model.fillCanvasZoomPercent
import com.example.domain.video.RgbCurveLutBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CapCutEngineTest {

    @Test
    fun easingGraphs_endpointsAndSmoothBehavior() {
        EasingGraph.entries.forEach { graph ->
            val start = graph.evaluate(0f)
            val end = graph.evaluate(1f)
            assertEquals("End of ${graph.label}", 1f, end, 0.05f)
            if (graph != EasingGraph.NONE) {
                assertEquals("Start of ${graph.label}", 0f, start, 0.05f)
            }
            val mid = graph.evaluate(0.5f)
            assertTrue("Finite midpoint for ${graph.label}: $mid", mid.isFinite())
        }
        // Step hold check
        assertEquals(0f, EasingGraph.NONE.evaluate(0.75f), 0.001f)
        // Bounce intermediate height stays bounded & oscillates
        assertTrue(EasingGraph.BOUNCE.evaluate(0.8f) > 0.7f)
    }

    @Test
    fun keyframeEvaluator_interpolatesZoomPositionOpacityWithEasing() {
        val k1 = KeyframeNode(
            id = "k1",
            timeMs = 1_000L,
            easingToNext = EasingGraph.QUAD_IN,
            posX = 0f,
            zoomPercent = 100f,
            rotateDeg = 0f,
            opacity = 1f,
        )
        val k2 = KeyframeNode(
            id = "k2",
            timeMs = 3_000L,
            easingToNext = EasingGraph.LINEAR,
            posX = 0.8f,
            zoomPercent = 200f,
            rotateDeg = 180f,
            opacity = 0.2f,
        )
        val evalMid = KeyframeEvaluator.evaluate(
            keyframes = listOf(k1, k2),
            localTimeMs = 2_000L, // t = 0.5 -> QUAD_IN(0.5) = 0.25
            baseTransform = TransformSettings(),
            baseOpacity = 1f,
            baseAdjust = AdjustSettings(),
            baseFilterIntensity = 1f,
        )
        assertEquals(0.2f, evalMid.posX, 0.01f)
        assertEquals(125f, evalMid.zoomPercent, 0.5f)
        assertEquals(45f, evalMid.rotateDeg, 0.5f)
        assertEquals(0.8f, evalMid.opacity, 0.02f)

        val seg = KeyframeEvaluator.surroundingSegment(listOf(k1, k2), 2_000L)
        assertNotNull(seg)
        assertEquals("k1", seg?.first?.id)
        assertEquals("k2", seg?.second?.id)
    }

    @Test
    fun speedSettings_supports01xTo100xAndCurveSampling() {
        val fastClip = VideoClipSegment(
            trimStartMs = 0L,
            trimEndMs = 10_000L,
            speed = SpeedSettings(mode = SpeedMode.NORMAL, normalSpeed = 10f),
        )
        assertEquals(1_000L, fastClip.timelineDurationMs())

        val slowClip = VideoClipSegment(
            trimStartMs = 0L,
            trimEndMs = 2_000L,
            speed = SpeedSettings(mode = SpeedMode.NORMAL, normalSpeed = 0.1f),
        )
        assertEquals(20_000L, slowClip.timelineDurationMs())

        val curve = SpeedSettings(
            mode = SpeedMode.CURVE,
            curvePoints = listOf(1.0f, 2.0f, 4.0f, 2.0f, 1.0f),
        )
        assertEquals(4.0f, curve.speedAtProgress(0.5f), 0.01f)
    }

    @Test
    fun rgbCurveLutBuilder_generatesValid17CubeFromCurves() {
        val liftedWhite = RgbCurvesSpec(
            white = listOf(
                CurvePoint(0f, 0.1f),
                CurvePoint(0.5f, 0.65f),
                CurvePoint(1f, 1f),
            ),
            red = RgbCurvesSpec.defaultCurvePoints(),
            green = RgbCurvesSpec.defaultCurvePoints(),
            blue = RgbCurvesSpec.defaultCurvePoints(),
        )
        val adjust = AdjustSettings(rgbCurves = liftedWhite, fade = 20f)
        val cube = RgbCurveLutBuilder.buildCombinedLut(adjust)
        assertEquals(17, cube.size)
        assertEquals(17, cube[0].size)
        assertEquals(17, cube[0][0].size)
        // Black floor [0][0][0] should be visibly lifted > 20 due to lifted White curve + Fade
        val r0 = (cube[0][0][0] shr 16) and 0xFF
        assertTrue("Expected black floor lift, got $r0", r0 > 20)
    }

    @Test
    fun trackTrimming_startAndBehindClampSafelyAcrossClipsEffectsOverlaysAndTexts() {
        val clip = VideoClipSegment(
            trimStartMs = 0L,
            trimEndMs = 8_000L,
            sourceDurationMs = 8_000L,
            speed = SpeedSettings(normalSpeed = 2f),
        )
        // Trimming 1000ms timeline from start at 2x speed removes 2000ms source
        val afterStartTrim = clip.copy(
            trimStartMs = (clip.trimStartMs + (1_000L * clip.speed.effectiveSpeedMultiplier()).toLong())
                .coerceIn(0L, clip.trimEndMs - 300L),
        )
        assertEquals(2_000L, afterStartTrim.trimStartMs)
        // Trimming 500ms timeline from behind at 2x speed trims end back 1000ms source
        val afterEndTrim = afterStartTrim.copy(
            trimEndMs = (afterStartTrim.trimEndMs - (500L * clip.speed.effectiveSpeedMultiplier()).toLong())
                .coerceIn(afterStartTrim.trimStartMs + 300L, afterStartTrim.sourceDurationMs),
        )
        assertEquals(7_000L, afterEndTrim.trimEndMs)
        assertEquals(2_500L, afterEndTrim.timelineDurationMs())

        val fx = com.example.data.model.VideoEffectLayer(
            type = com.example.data.model.CapCutEffectType.FLASH_COPIES,
            startMs = 0L,
            endMs = 5_000L,
        )
        val fxStartTrim = fx.copy(startMs = (fx.startMs + 1_200L).coerceIn(0L, fx.endMs - 300L))
        val fxEndTrim = fxStartTrim.copy(endMs = (fxStartTrim.endMs - 1_500L).coerceIn(fxStartTrim.startMs + 300L, 8_000L))
        assertEquals(1_200L, fxEndTrim.startMs)
        assertEquals(3_500L, fxEndTrim.endMs)

        val tx = com.example.data.model.TextTrackItem(text = "hi", startMs = 500L, endMs = 4_000L)
        val txClampedStart = tx.copy(startMs = (tx.startMs + 9_000L).coerceIn(0L, tx.endMs - 300L))
        assertEquals(3_700L, txClampedStart.startMs)
    }

    @Test
    fun splitAndMoveAcrossAllTrackTypes_keepBothPartsContiguousAndSideBySide() {
        val textPart1 = com.example.data.model.TextTrackItem(
            id = "t1",
            text = "Part 1",
            startMs = 0L,
            endMs = 3_000L,
            posX = -0.55f,
            posY = 0.62f,
            scale = 1.45f,
            rotationDeg = 22f,
        )
        val textPart2 = textPart1.copy(id = "t2", text = "Part 2", startMs = 3_000L, endMs = 6_000L)

        // Lane packing puts contiguous split parts onto the exact same lane (side-by-side)
        val lanes = com.example.ui.studio.assignTrackLanes(
            items = listOf(textPart2, textPart1),
            startOf = { it.startMs },
            endOf = { it.endMs },
        )
        assertEquals(1, lanes.size)
        assertEquals(listOf("t1", "t2"), lanes[0].map { it.id })

        // Contiguous tie-breaking: Part 1 active before 3000ms, Part 2 active at and after 3000ms
        assertTrue(com.example.data.model.isTimelineItemActiveAt(0L, 3_000L, 1_500L, hasNextContiguous = true))
        assertTrue(!com.example.data.model.isTimelineItemActiveAt(0L, 3_000L, 3_000L, hasNextContiguous = true))
        assertTrue(com.example.data.model.isTimelineItemActiveAt(3_000L, 6_000L, 3_000L, hasNextContiguous = false))
        assertTrue(com.example.data.model.isTimelineItemActiveAt(3_000L, 6_000L, 4_500L, hasNextContiguous = false))

        // VideoClipSegment move left/right & left-edge trim keep timelineStartMs anchored properly
        val c1 = VideoClipSegment(id = "c1", timelineStartMs = 0L, trimStartMs = 0L, trimEndMs = 3_000L, sourceDurationMs = 8_000L)
        val c2 = VideoClipSegment(id = "c2", timelineStartMs = 5_000L, trimStartMs = 3_000L, trimEndMs = 8_000L, sourceDurationMs = 8_000L)
        val spans = com.example.domain.video.VideoEffectsEngine.computeClipSpans(listOf(c2, c1))
        assertEquals("c1", spans[0].clip.id)
        assertEquals(0L, spans[0].startMs)
        assertEquals(3_000L, spans[0].endMs)
        assertEquals("c2", spans[1].clip.id)
        assertEquals(5_000L, spans[1].startMs)
        assertEquals(10_000L, spans[1].endMs)

        // Playhead in gap [3000..5000] returns -1, inside clips returns matching index
        assertEquals(0, com.example.data.model.findActiveSpanIndex(spans, 2_000L))
        assertEquals(-1, com.example.data.model.findActiveSpanIndex(spans, 4_000L))
        assertEquals(1, com.example.data.model.findActiveSpanIndex(spans, 6_500L))
    }

    @Test
    fun fillCanvasZoomPercent_fillsPortraitSquareAndRotatedFramesWithoutBlackBars() {
        // 16:9 landscape fitted into 9:16 portrait requires (16/9)/(9/16) = 316.05% zoom
        val landscapeInPortrait = fillCanvasZoomPercent(1920, 1080, 9f / 16f, rotationDeg = 0f)
        assertEquals(316.05f, landscapeInPortrait, 1.0f)

        // 1:1 square inside 9:16 portrait requires 16/9 = 177.78%
        val squareInPortrait = fillCanvasZoomPercent(1080, 1080, 9f / 16f, rotationDeg = 0f)
        assertEquals(177.78f, squareInPortrait, 0.8f)

        // Same-aspect portrait 9:16 inside 9:16 requires 100%
        val exactMatch = fillCanvasZoomPercent(1080, 1920, 9f / 16f, rotationDeg = 0f)
        assertEquals(100f, exactMatch, 0.2f)

        // Rotating 9:16 clip by 90 degrees inside 9:16 requires ~177.78% zoom to cover top/bottom
        val rotatedPortrait = fillCanvasZoomPercent(1080, 1920, 9f / 16f, rotationDeg = 90f)
        assertEquals(177.78f, rotatedPortrait, 0.8f)
    }

    @Test
    fun textKeyframeEvaluator_interpolatesTextPositionScaleRotationAndOpacity() {
        val base = TextTrackItem(text = "Title", startMs = 1_000L, endMs = 5_000L)
        val k1 = TextKeyframeNode(
            id = "tk1",
            timeMs = 0L,
            easingToNext = EasingGraph.LINEAR,
            posX = -0.5f,
            posY = -0.5f,
            scale = 1.0f,
            rotationDeg = 0f,
            opacity = 1.0f,
        )
        val k2 = TextKeyframeNode(
            id = "tk2",
            timeMs = 2_000L,
            easingToNext = EasingGraph.LINEAR,
            posX = 0.5f,
            posY = 0.5f,
            scale = 2.0f,
            rotationDeg = 90f,
            opacity = 0.4f,
        )
        val mid = TextKeyframeEvaluator.evaluate(listOf(k1, k2), 1_000L, base)
        assertEquals(0f, mid.posX, 0.01f)
        assertEquals(0f, mid.posY, 0.01f)
        assertEquals(1.5f, mid.scale, 0.01f)
        assertEquals(45f, mid.rotationDeg, 0.5f)
        assertEquals(0.7f, mid.opacity, 0.01f)

        val seg = TextKeyframeEvaluator.surroundingSegment(listOf(k1, k2), 1_000L)
        assertNotNull(seg)
        assertEquals("tk1", seg?.first?.id)
        assertEquals("tk2", seg?.second?.id)
    }

    @Test
    fun volumeKeyframeEvaluator_interpolatesIndependentlyFromTransformKeyframes() {
        val clip = VideoClipSegment(
            trimStartMs = 0L,
            trimEndMs = 4_000L,
            volumePercent = 100,
            keyframes = listOf(
                KeyframeNode(id = "tk1", timeMs = 0L, zoomPercent = 100f),
                KeyframeNode(id = "tk2", timeMs = 4_000L, zoomPercent = 250f),
            ),
            volumeKeyframes = listOf(
                VolumeKeyframeNode(id = "vk1", timeMs = 0L, volumePercent = 100),
                VolumeKeyframeNode(id = "vk2", timeMs = 2_000L, volumePercent = 0),
                VolumeKeyframeNode(id = "vk3", timeMs = 4_000L, volumePercent = 100),
            ),
        )
        assertEquals(100, VolumeKeyframeEvaluator.evaluate(clip.volumeKeyframes, 0L, clip.volumePercent))
        assertEquals(50, VolumeKeyframeEvaluator.evaluate(clip.volumeKeyframes, 1_000L, clip.volumePercent))
        assertEquals(0, VolumeKeyframeEvaluator.evaluate(clip.volumeKeyframes, 2_000L, clip.volumePercent))
        assertEquals(50, VolumeKeyframeEvaluator.evaluate(clip.volumeKeyframes, 3_000L, clip.volumePercent))
        assertEquals(100, VolumeKeyframeEvaluator.evaluate(clip.volumeKeyframes, 4_000L, clip.volumePercent))

        // Without volume keyframes, slider/base volume applies to whole clip even with transform keyframes present
        val withoutVolKfs = clip.copy(volumeKeyframes = emptyList(), volumePercent = 75)
        assertEquals(75, VolumeKeyframeEvaluator.evaluate(withoutVolKfs.volumeKeyframes, 2_000L, withoutVolKfs.volumePercent))
    }

    @Test
    fun totalDuration_equalsVideoClipsOnlyAndSpanMaps19sContiguously() {
        val clip1 = VideoClipSegment(id = "c1", timelineStartMs = 0L, trimStartMs = 0L, trimEndMs = 10_000L, sourceDurationMs = 10_000L)
        val clip2 = VideoClipSegment(id = "c2", timelineStartMs = 10_000L, trimStartMs = 0L, trimEndMs = 9_000L, sourceDurationMs = 9_000L)
        val clips = listOf(clip1, clip2)
        // Total duration strictly equals sum of video clips (19,000ms), never inflated by Text/Audio/Ending
        assertEquals(19_000L, com.example.data.model.computeTotalVideoDurationMs(clips))

        val spans = com.example.domain.video.VideoEffectsEngine.computeClipSpans(clips)
        assertEquals(0L, spans[0].startMs)
        assertEquals(10_000L, spans[0].endMs)
        assertEquals(10_000L, spans[1].startMs)
        assertEquals(19_000L, spans[1].endMs)
        assertEquals(0, com.example.data.model.findPreviewSpanIndex(spans, 2_000L))
        assertEquals(1, com.example.data.model.findPreviewSpanIndex(spans, 15_000L))
        assertEquals(1, com.example.data.model.findPreviewSpanIndex(spans, 19_000L))
    }

    @Test
    fun textVisibility_strictWindowAndPerClipAdjustIsolation() {
        // 3s text starting at 5s is hidden before 5s and hidden cleanly at/after 8s
        assertTrue(!com.example.data.model.isTimelineItemActiveAt(5_000L, 8_000L, 4_999L))
        assertTrue(com.example.data.model.isTimelineItemActiveAt(5_000L, 8_000L, 5_000L))
        assertTrue(com.example.data.model.isTimelineItemActiveAt(5_000L, 8_000L, 7_999L))
        assertTrue(!com.example.data.model.isTimelineItemActiveAt(5_000L, 8_000L, 8_000L))

        // Per-clip Adjust & Transform values stay strictly isolated between clips
        val c1 = VideoClipSegment(id = "c1", adjust = AdjustSettings(brightness = 35f, contrast = 15f))
        val c2 = VideoClipSegment(id = "c2", adjust = AdjustSettings())
        assertEquals(35f, c1.adjust.brightness, 0.01f)
        assertEquals(0f, c2.adjust.brightness, 0.01f)
    }

    @Test
    fun persistedProjectState_andShortReverseCutRule() {
        val state = com.example.data.model.PersistedProjectState(
            projectId = "proj-1",
            title = "My Edit",
            playheadMs = 4_250L,
            snapshot = com.example.data.model.TimelineSnapshot(
                clips = listOf(
                    VideoClipSegment(
                        id = "v1",
                        trimStartMs = 0L,
                        trimEndMs = 800L,
                        sourceDurationMs = 800L,
                        isReversed = true,
                        reverseAudio = true,
                        adjust = AdjustSettings(saturation = 18f),
                    ),
                ),
                textTracks = listOf(TextTrackItem(id = "tx1", text = "Hello", startMs = 1_000L, endMs = 3_000L)),
            ),
        )
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val encoded = json.encodeToString(com.example.data.model.PersistedProjectState.serializer(), state)
        val decoded = json.decodeFromString(com.example.data.model.PersistedProjectState.serializer(), encoded)
        assertEquals("proj-1", decoded.projectId)
        assertEquals(4_250L, decoded.playheadMs)
        assertEquals(18f, decoded.snapshot.clips.first().adjust.saturation, 0.01f)
        assertEquals("Hello", decoded.snapshot.textTracks.first().text)

        val shortClip = VideoClipSegment(id = "s", trimStartMs = 0L, trimEndMs = 750L, sourceDurationMs = 750L)
        val longClip = VideoClipSegment(id = "l", trimStartMs = 0L, trimEndMs = 2_500L, sourceDurationMs = 2_500L)
        // True Reverse never injects hidden flash/punch cut effects on single or batch clips
        assertTrue(!com.example.ui.studio.StudioViewModel.shouldApplyShortReverseCutEffect(shortClip, isBatchReverseAll = false))
        assertTrue(!com.example.ui.studio.StudioViewModel.shouldApplyShortReverseCutEffect(shortClip, isBatchReverseAll = true))
        assertTrue(!com.example.ui.studio.StudioViewModel.shouldApplyShortReverseCutEffect(longClip, isBatchReverseAll = true))
    }

    @Test
    fun keyframeZoomAndPositionOnly_keepsRotationLockedAtZero() {
        val k1 = KeyframeNode(
            id = "k1",
            timeMs = 0L,
            easingToNext = EasingGraph.LINEAR,
            posX = 0f,
            posY = 0f,
            zoomPercent = 100f,
            rotateDeg = 0f,
        )
        val k2 = KeyframeNode(
            id = "k2",
            timeMs = 4_000L,
            easingToNext = EasingGraph.LINEAR,
            posX = 0.45f,
            posY = -0.30f,
            zoomPercent = 240f,
            rotateDeg = 0f,
        )
        listOf(0L, 1_000L, 2_000L, 3_000L, 4_000L).forEach { t ->
            val eval = KeyframeEvaluator.evaluate(
                keyframes = listOf(k1, k2),
                localTimeMs = t,
                baseTransform = TransformSettings(),
                baseOpacity = 1f,
                baseAdjust = AdjustSettings(),
                baseFilterIntensity = 1f,
            )
            assertEquals("Rotation must stay locked at 0 deg at $t ms", 0f, eval.rotateDeg, 0.0001f)
        }
        val mid = KeyframeEvaluator.evaluate(
            keyframes = listOf(k1, k2),
            localTimeMs = 2_000L,
            baseTransform = TransformSettings(),
            baseOpacity = 1f,
            baseAdjust = AdjustSettings(),
            baseFilterIntensity = 1f,
        )
        assertEquals(170f, mid.zoomPercent, 0.01f)
        assertEquals(0.225f, mid.posX, 0.001f)
        assertEquals(-0.15f, mid.posY, 0.001f)

        val txBase = TextTrackItem(text = "ZoomOnly", startMs = 0L, endMs = 4_000L)
        val tk1 = TextKeyframeNode(id = "tk1", timeMs = 0L, scale = 1.0f, rotationDeg = 0f)
        val tk2 = TextKeyframeNode(id = "tk2", timeMs = 4_000L, scale = 2.2f, rotationDeg = 0f)
        val txMid = TextKeyframeEvaluator.evaluate(listOf(tk1, tk2), 2_000L, txBase)
        assertEquals(1.6f, txMid.scale, 0.01f)
        assertEquals(0f, txMid.rotationDeg, 0.0001f)
    }

    @Test
    fun timelineWidth_scalesProportionallyWithDurationAt60PxPerSecond() {
        val pxPerSec = 60f
        val oneSecWidth = com.example.data.model.computeTimelineWidthPx(1_000L, pxPerSec)
        val twentySecWidth = com.example.data.model.computeTimelineWidthPx(20_000L, pxPerSec)
        assertEquals(60f, oneSecWidth, 0.01f)
        assertEquals(1200f, twentySecWidth, 0.01f)
        assertEquals(20f, twentySecWidth / oneSecWidth, 0.01f)
    }

    @Test
    fun smoothReverseSpeedCurve_bezierRampMirrorsWithZeroDiscontinuityAtJoin() {
        val clip1Speed = SpeedSettings(
            mode = SpeedMode.CURVE,
            smoothSlowMo = true,
            smoothSlowMoBetterQuality = true,
            curvePoints = listOf(10.0f, 0.1f),
            curveControlPoints = listOf(
                com.example.data.model.SpeedCurvePoint(0f, 10.0f),
                com.example.data.model.SpeedCurvePoint(1f, 0.1f),
            ),
            curveBezierSmooth = true,
        )
        val clip2Speed = clip1Speed.mirrored()

        assertEquals(10.0f, clip1Speed.speedAtProgress(0f), 0.001f)
        assertEquals(0.1f, clip1Speed.speedAtProgress(1f), 0.001f)
        // Smooth bezier midpoint falls cleanly halfway (5.05x) while staying strictly monotone
        assertEquals(5.05f, clip1Speed.speedAtProgress(0.5f), 0.05f)
        assertTrue(clip1Speed.speedAtProgress(0.25f) > clip1Speed.speedAtProgress(0.5f))
        assertTrue(clip1Speed.speedAtProgress(0.5f) > clip1Speed.speedAtProgress(0.75f))

        // Mirrored curve matches exact 0.1X at join point with zero jump and rises to 10.0X
        assertEquals(0.1f, clip2Speed.speedAtProgress(0f), 0.001f)
        assertEquals(10.0f, clip2Speed.speedAtProgress(1f), 0.001f)
        assertEquals(clip1Speed.speedAtProgress(1f), clip2Speed.speedAtProgress(0f), 0.0001f)

        // Timeline <-> source progress round-trip consistency across curved speed
        listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { sp ->
            val tp = clip1Speed.timelineProgressAtSourceProgress(sp)
            val back = clip1Speed.sourceProgressAtTimelineProgress(tp)
            assertEquals("Round-trip mismatch at sp=$sp", sp, back, 0.03f)
        }
    }

    @Test
    fun reverseAndBoomerang_preserveFullClipDurationWithoutAutoTrim() {
        val longClip = VideoClipSegment(
            id = "long",
            timelineStartMs = 0L,
            trimStartMs = 250L,
            trimEndMs = 10_000L,
            sourceDurationMs = 10_000L,
        )
        val fullWindow = com.example.ui.studio.StudioViewModel.selectBestSmoothReverseWindow(longClip)
        assertEquals(250L, fullWindow.first)
        assertEquals(10_000L, fullWindow.second)
        assertTrue(!com.example.ui.studio.StudioViewModel.shouldApplyShortReverseCutEffect(longClip, isBatchReverseAll = false))

        val beatAnchoredClip = longClip.copy(beatMarkersMs = listOf(4_500L))
        val beatWindow = com.example.ui.studio.StudioViewModel.selectBestSmoothReverseWindow(beatAnchoredClip)
        assertEquals(250L, beatWindow.first)
        assertEquals(10_000L, beatWindow.second)

        val shortClip = VideoClipSegment(
            id = "short",
            timelineStartMs = 0L,
            trimStartMs = 120L,
            trimEndMs = 470L,
            sourceDurationMs = 1_000L,
        )
        val shortWindow = com.example.ui.studio.StudioViewModel.selectBestSmoothReverseWindow(shortClip)
        assertEquals(120L, shortWindow.first)
        assertEquals(470L, shortWindow.second)
    }

    @Test
    fun boomerangSequence_buildsFullDurationForwardReverseForwardWithoutHiddenSpeedCurves() {
        val sourceClip = VideoClipSegment(
            id = "c1",
            sourceUriString = "file:///tmp/sample.mp4",
            displayName = "Clip 1",
            timelineStartMs = 2_000L,
            trimStartMs = 0L,
            trimEndMs = 8_000L,
            sourceDurationMs = 8_000L,
        )
        val loop1 = com.example.ui.studio.StudioViewModel.buildBoomerangSequence(
            sourceClip = sourceClip,
            reversedUriString = "file:///tmp/sample_rev.mp4",
            groupId = "grp-1",
            loopCount = 1,
        )

        // 1 loop => Forward -> Reverse -> Forward (3 full-duration segments, 24s total)
        assertEquals(3, loop1.size)
        assertEquals(com.example.data.model.SmoothReverseRole.ORIGINAL, loop1[0].smoothReverseRole)
        assertEquals(com.example.data.model.SmoothReverseRole.REVERSED, loop1[1].smoothReverseRole)
        assertEquals(com.example.data.model.SmoothReverseRole.ORIGINAL, loop1[2].smoothReverseRole)
        assertTrue(!loop1[0].isReversed)
        assertTrue(loop1[1].isReversed)
        assertTrue(!loop1[2].isReversed)

        // Preserves full duration and 1.0x speed (zero auto-trim, zero hidden 10x/0.1x speed curve or forced zoom)
        loop1.forEachIndexed { idx, seg ->
            assertEquals("grp-1", seg.smoothReverseGroupId)
            assertEquals(0L, seg.trimStartMs)
            assertEquals(8_000L, seg.trimEndMs)
            assertEquals(8_000L, seg.timelineDurationMs())
            assertEquals(1.0f, seg.speed.speedAtProgress(0f), 0.001f)
            assertEquals(1.0f, seg.speed.speedAtProgress(1f), 0.001f)
            assertTrue(seg.keyframes.isEmpty())
            assertTrue(!seg.cutFlashPunchOnStart)
            assertEquals(2_000L + idx * 8_000L, seg.timelineStartMs)
        }

        val loop2 = com.example.ui.studio.StudioViewModel.buildBoomerangSequence(
            sourceClip = sourceClip,
            reversedUriString = "file:///tmp/sample_rev.mp4",
            groupId = "grp-2",
            loopCount = 2,
        )
        assertEquals(5, loop2.size) // F -> R -> F -> R -> F
    }

    @Test
    fun timesliceRealFreezeSlide_andGhostTrailRenameAndLegacyMigration() {
        assertEquals("Ghost Trail", com.example.data.model.TimesliceMode.CAPCUT.label)
        assertEquals("GHOST TRAIL", com.example.data.model.TimesliceMode.CAPCUT.badgeLabel)
        assertEquals("Timeslice", com.example.data.model.TimesliceMode.NODE.label)

        val realTs = com.example.data.model.TimesliceSettings.viralNodePreset(
            freezeAtLocalMs = 1_000L,
            sliceCount = 5,
            sliceDurationSec = 0.60f,
            intervalMs = 100,
            sliceOffset = 0.50f,
            direction = com.example.data.model.TimesliceDirection.LEFT_TO_RIGHT,
        )
        assertTrue(realTs.isNodeModeActive())
        assertTrue(!realTs.isCapCutModeActive())
        assertEquals(5, realTs.clampedSliceCount())
        assertEquals(0f, realTs.clampedFeather(), 0.0001f) // Crisp slices, no ghost blur
        assertEquals(0.60f, realTs.clampedSliceDurationSec(), 0.001f)
        assertEquals(100, realTs.clampedIntervalMs())
        assertEquals(0.50f, realTs.clampedSliceOffset(), 0.001f)

        // All slices freeze cleanly onto freezeAtLocalMs within [clipStartMs, clipEndMs]
        val freezeSample0 = realTs.sampleNodeTimeMs(2_500L, 0, 500L, 4_500L, 30f)
        val freezeSample4 = realTs.sampleNodeTimeMs(2_500L, 4, 500L, 4_500L, 30f)
        assertEquals(1_500L, freezeSample0)
        assertEquals(1_500L, freezeSample4)

        // Left -> Right stagger: slice 0 advances earlier than slice 4 at t = freeze + 150ms
        val p0Ltr = realTs.evaluateSliceSlideProgress(1_150L, 0)
        val p4Ltr = realTs.evaluateSliceSlideProgress(1_150L, 4)
        assertTrue(p0Ltr > 0f && p4Ltr == 0f)
        assertTrue(realTs.evaluateSliceDisplacementFraction(1_150L, 0) < 0.50f)
        assertEquals(0.50f, realTs.evaluateSliceDisplacementFraction(1_150L, 4), 0.001f)

        // Right -> Left stagger flips the order: slice 4 advances earlier than slice 0
        val rtlTs = realTs.copy(direction = com.example.data.model.TimesliceDirection.RIGHT_TO_LEFT)
        val p0Rtl = rtlTs.evaluateSliceSlideProgress(1_150L, 0)
        val p4Rtl = rtlTs.evaluateSliceSlideProgress(1_150L, 4)
        assertTrue(p4Rtl > 0f && p0Rtl == 0f)

        // After full sliceDuration + interval, all slices land cleanly at 0 displacement
        assertEquals(1f, realTs.evaluateSliceSlideProgress(2_500L, 4), 0.001f)
        assertEquals(0f, realTs.evaluateSliceDisplacementFraction(2_500L, 4), 0.001f)

        // Legacy saved project JSON migrates cleanly into TimesliceSettings defaults
        val legacyJson = """
            {
              "projectId": "legacy-ts",
              "title": "Old Project",
              "snapshot": {
                "clips": [
                  {
                    "id": "clip-1",
                    "timeslice": {
                      "enabled": true,
                      "slices": 10,
                      "direction": "LEFT_TO_RIGHT",
                      "timeSpreadSec": 0.3,
                      "feather": 25.0,
                      "intensity": 1.0,
                      "previewEnabled": true
                    }
                  }
                ]
              }
            }
        """.trimIndent()
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val migrated = json.decodeFromString(com.example.data.model.PersistedProjectState.serializer(), legacyJson)
        val migratedTs = migrated.snapshot.clips.first().timeslice
        assertTrue(migratedTs.isNodeModeActive())
        assertEquals(5, migratedTs.clampedSliceCount())
        assertEquals(0f, migratedTs.clampedAngleDeg(), 0.01f)
        assertEquals(0f, migratedTs.clampedFeather(), 0.001f)
    }

    @Test
    fun timesliceCapCutMode_defaultsClampGhostWindowAndPersistCleanly() {
        val defaults = com.example.data.model.TimesliceSettings(
            enabled = true,
            mode = com.example.data.model.TimesliceMode.CAPCUT,
            capcutTransitionAfterClipId = "c1",
            capcutAutoSplitPartnerId = "c2",
        )
        assertEquals(35f, defaults.clampedCapCutAmount(), 0.001f)
        assertEquals(60f, defaults.clampedCapCutSpeed(), 0.001f)
        assertEquals(15f, defaults.clampedCapCutRotateDeg(), 0.001f)
        assertEquals(0.40f, defaults.clampedCapCutStretchSec(), 0.001f)

        val extreme = defaults.copy(capcutRotateDeg = 180f, capcutAmount = 150f, capcutStretchDurationSec = 1.2f)
        assertEquals(20f, extreme.clampedCapCutRotateDeg(), 0.001f)
        assertEquals(100f, extreme.clampedCapCutAmount(), 0.001f)
        assertEquals(0.50f, extreme.clampedCapCutStretchSec(), 0.001f)
        assertEquals(-20f, defaults.copy(capcutRotateDeg = -90f).clampedCapCutRotateDeg(), 0.001f)

        val clip1 = VideoClipSegment(
            id = "c1",
            timelineStartMs = 0L,
            trimStartMs = 0L,
            trimEndMs = 3_000L,
            sourceDurationMs = 6_000L,
            timeslice = defaults,
        )
        val clip2 = VideoClipSegment(
            id = "c2",
            timelineStartMs = 3_000L,
            trimStartMs = 3_000L,
            trimEndMs = 6_000L,
            sourceDurationMs = 6_000L,
        )
        val stretchTrans = com.example.data.model.TransitionSpec(
            afterClipId = "c1",
            type = com.example.data.model.TransitionType.STRETCH_LEFT,
            durationSec = 0.40f,
        )
        val state = com.example.data.model.PersistedProjectState(
            projectId = "ts-capcut",
            title = "LUNA Cut Ghost Edit",
            snapshot = com.example.data.model.TimelineSnapshot(
                clips = listOf(clip1, clip2),
                effectLayers = emptyList(), // Zero FX1 track
                transitions = listOf(stretchTrans),
            ),
        )
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val encoded = json.encodeToString(com.example.data.model.PersistedProjectState.serializer(), state)
        val decoded = json.decodeFromString(com.example.data.model.PersistedProjectState.serializer(), encoded)

        val dClip = decoded.snapshot.clips.first()
        assertTrue(dClip.timeslice.isCapCutModeActive())
        assertTrue(!dClip.timeslice.isNodeModeActive())
        assertEquals(null, dClip.timeslice.capcutEffectLayerId)
        assertEquals("c2", dClip.timeslice.capcutAutoSplitPartnerId)
        assertTrue(decoded.snapshot.effectLayers.isEmpty())
        assertEquals(com.example.data.model.TransitionType.STRETCH_LEFT, decoded.snapshot.transitions.first().type)
        assertEquals(0.40f, decoded.snapshot.transitions.first().durationSec, 0.001f)

        val ghostWindows = com.example.domain.video.VideoEffectsEngine.buildCapCutGhostWindows(
            allClips = decoded.snapshot.clips,
            trackIndex = 0,
            forPreview = true,
        )
        assertEquals(1, ghostWindows.size)
        assertEquals(3_000L, ghostWindows[0].cutMs)
        assertEquals(400L, ghostWindows[0].halfWindowMs) // 0.8s total window: [cut-400, cut+400]
        assertEquals(35f, ghostWindows[0].amount, 0.001f)
        assertEquals(60f, ghostWindows[0].speed, 0.001f)
        assertEquals(15f, ghostWindows[0].rotateDeg, 0.001f)
    }

    @Test
    fun multiTrackTimeline_isolatesPerTrackSpansAndSupportsDynamicVideoTracks() {
        val v1a = VideoClipSegment(id = "v1a", trackIndex = 0, timelineStartMs = 0L, trimStartMs = 0L, trimEndMs = 5_000L, sourceDurationMs = 5_000L)
        val v1b = VideoClipSegment(id = "v1b", trackIndex = 0, timelineStartMs = 5_000L, trimStartMs = 0L, trimEndMs = 4_000L, sourceDurationMs = 4_000L)
        val v2Pip = VideoClipSegment(id = "v2", trackIndex = 1, timelineStartMs = 1_500L, trimStartMs = 0L, trimEndMs = 6_000L, sourceDurationMs = 6_000L)
        val v4Extra = VideoClipSegment(id = "v4", trackIndex = 3, timelineStartMs = 2_000L, trimStartMs = 0L, trimEndMs = 9_000L, sourceDurationMs = 9_000L)
        val allClips = listOf(v4Extra, v2Pip, v1b, v1a)

        val v1Spans = com.example.data.model.computeTrackSpans(allClips, 0)
        val v2Spans = com.example.data.model.computeTrackSpans(allClips, 1)
        val v3Spans = com.example.data.model.computeTrackSpans(allClips, 2)
        val v4Spans = com.example.data.model.computeTrackSpans(allClips, 3)

        assertEquals(listOf("v1a", "v1b"), v1Spans.map { it.clip.id })
        assertEquals(listOf("v2"), v2Spans.map { it.clip.id })
        assertEquals(1_500L, v2Spans[0].startMs)
        assertEquals(7_500L, v2Spans[0].endMs)
        assertTrue(v3Spans.isEmpty())
        assertEquals(listOf("v4"), v4Spans.map { it.clip.id })

        // Dynamic video track count automatically expands to cover V4 (4 video tracks + TEXT + A1 + A2)
        val snap = com.example.data.model.TimelineSnapshot(clips = allClips)
        assertEquals(4, snap.effectiveVideoTrackCount())
        val normalized = snap.normalizedTrackConfigs()
        assertTrue(normalized.any { it.kind == com.example.data.model.TimelineTrackKind.VIDEO && it.label == "V4" })
        assertTrue(normalized.any { it.kind == com.example.data.model.TimelineTrackKind.TEXT && it.label == "TEXT" })
        assertTrue(normalized.any { it.kind == com.example.data.model.TimelineTrackKind.AUDIO && it.label == "A1" })
        assertTrue(normalized.any { it.kind == com.example.data.model.TimelineTrackKind.AUDIO && it.label == "A2" })

        // Total duration covers V4 reaching 11,000ms without altering V1's span timings
        assertEquals(11_000L, com.example.data.model.computeTotalVideoDurationMs(allClips))
    }

    @Test
    fun multiTrackConfigs_preserveHideLockMuteHeightAndAudioSlotsThroughSerialization() {
        val customTracks = com.example.data.model.defaultTimelineTracks(3).map { cfg ->
            when (cfg.id) {
                "track_video_1" -> cfg.copy(isHidden = true, isLocked = true, isMuted = true, heightDp = 82f)
                "track_text_0" -> cfg.copy(isLocked = true)
                "track_audio_1" -> cfg.copy(isMuted = true)
                else -> cfg
            }
        }
        val snapshot = com.example.data.model.TimelineSnapshot(
            clips = listOf(
                VideoClipSegment(id = "c1", trackIndex = 0, timelineStartMs = 0L, trimEndMs = 4_000L),
                VideoClipSegment(id = "c2", trackIndex = 1, timelineStartMs = 1_000L, trimEndMs = 3_000L),
            ),
            audioTracks = listOf(
                com.example.data.model.AudioTrackItem(id = "a1", title = "BG Music", trackIndex = 0, startMs = 0L, endMs = 4_000L),
                com.example.data.model.AudioTrackItem(id = "a2", title = "Voiceover", trackIndex = 1, startMs = 500L, endMs = 3_500L),
            ),
            trackConfigs = customTracks,
        )
        val state = com.example.data.model.PersistedProjectState(
            projectId = "mt-proj",
            title = "Multi-Track Edit",
            snapshot = snapshot,
        )
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val encoded = json.encodeToString(com.example.data.model.PersistedProjectState.serializer(), state)
        val decoded = json.decodeFromString(com.example.data.model.PersistedProjectState.serializer(), encoded)

        val dSnap = decoded.snapshot
        assertTrue(!dSnap.isVideoTrackHidden(0))
        assertTrue(dSnap.isVideoTrackHidden(1))
        assertTrue(dSnap.isVideoTrackLocked(1))
        assertTrue(dSnap.isVideoTrackMuted(1))
        assertEquals(82f, dSnap.trackConfigFor(com.example.data.model.TimelineTrackKind.VIDEO, 1)?.heightDp ?: 0f, 0.01f)
        assertTrue(dSnap.isTextTrackLocked())
        assertTrue(!dSnap.isAudioTrackMuted(0))
        assertTrue(dSnap.isAudioTrackMuted(1))
        assertEquals(0, dSnap.audioTracks[0].trackIndex)
        assertEquals(1, dSnap.audioTracks[1].trackIndex)
    }

    @Test
    fun reversePcmAlignment_trimsAndPadsSilenceToMatchExactVideoDuration() {
        // 48kHz stereo 16-bit PCM = 48_000 * 4 bytes per second = 192_000 bytes/sec; 500ms = 96_000 bytes
        val shortPcm = ByteArray(48_000) { 0x2A } // 250ms
        val padded = com.example.domain.video.VideoReverseProcessor.alignPcmToExactDuration(
            pcmBytes = shortPcm,
            sampleRate = 48_000,
            channelCount = 2,
            targetDurationMs = 500L,
        )
        assertEquals(96_000, padded.size)
        assertEquals(0x2A.toByte(), padded[0])
        assertEquals(0x2A.toByte(), padded[47_999])
        assertEquals(0.toByte(), padded[48_000])
        assertEquals(0.toByte(), padded[95_999])

        val longPcm = ByteArray(144_000) { 0x15 } // 750ms
        val trimmed = com.example.domain.video.VideoReverseProcessor.alignPcmToExactDuration(
            pcmBytes = longPcm,
            sampleRate = 48_000,
            channelCount = 2,
            targetDurationMs = 500L,
        )
        assertEquals(96_000, trimmed.size)
        assertEquals(0x15.toByte(), trimmed[95_999])
    }

    @Test
    fun exportAudioWindowClamping_enforcesVideoDurationBounds() {
        val clamped = com.example.domain.video.VideoExportManager.clampAudioWindowToVideoDuration(
            startMs = 400L,
            endMs = 2_500L,
            totalVideoDurationMs = 1_000L,
        )
        assertEquals(400L to 1_000L, clamped)

        val dropped = com.example.domain.video.VideoExportManager.clampAudioWindowToVideoDuration(
            startMs = 1_000L,
            endMs = 2_000L,
            totalVideoDurationMs = 1_000L,
        )
        assertEquals(null, dropped)

        val tooShort = com.example.domain.video.VideoExportManager.clampAudioWindowToVideoDuration(
            startMs = 990L,
            endMs = 1_500L,
            totalVideoDurationMs = 1_000L,
        )
        assertEquals(null, tooShort)
    }

    @Test
    fun playheadStrictSplitAndKeyframeGuards_enforcePlayheadOnTarget() {
        // Clip spans 2000ms..6000ms
        assertTrue(!com.example.ui.studio.StudioViewModel.isPlayheadInsideRange(1_999L, 2_000L, 6_000L))
        assertTrue(com.example.ui.studio.StudioViewModel.isPlayheadInsideRange(2_000L, 2_000L, 6_000L))
        assertTrue(com.example.ui.studio.StudioViewModel.isPlayheadInsideRange(6_000L, 2_000L, 6_000L))
        assertTrue(!com.example.ui.studio.StudioViewModel.isPlayheadInsideRange(6_001L, 2_000L, 6_000L))

        // Split requires at least 200ms on both left and right halves
        assertTrue(!com.example.ui.studio.StudioViewModel.canSplitAtPlayhead(1_500L, 2_000L, 6_000L))
        assertTrue(!com.example.ui.studio.StudioViewModel.canSplitAtPlayhead(2_100L, 2_000L, 6_000L))
        assertTrue(com.example.ui.studio.StudioViewModel.canSplitAtPlayhead(2_200L, 2_000L, 6_000L))
        assertTrue(com.example.ui.studio.StudioViewModel.canSplitAtPlayhead(5_800L, 2_000L, 6_000L))
        assertTrue(!com.example.ui.studio.StudioViewModel.canSplitAtPlayhead(5_900L, 2_000L, 6_000L))
        assertTrue(!com.example.ui.studio.StudioViewModel.canSplitAtPlayhead(7_000L, 2_000L, 6_000L))

        assertEquals("00:00", com.example.ui.studio.StudioViewModel.formatSplitTimeMs(0L))
        assertEquals("00:05", com.example.ui.studio.StudioViewModel.formatSplitTimeMs(5_400L))
        assertEquals("01:05", com.example.ui.studio.StudioViewModel.formatSplitTimeMs(65_000L))
    }

    @Test
    fun lunaV3StealthBranding_excludesAllForbiddenNamesInCatalogAndLayouts() {
        val forbiddenTerms = listOf(
            "novacut", "novablur", "node video", "after effects",
            "alight motion", "blurrr", "ultra motion", "gold motion",
            "boris fx", "red giant",
        )
        val wholeWordNova = Regex("\\bnova\\b", RegexOption.IGNORE_CASE)

        val layoutTexts = com.example.data.model.EditorLayoutMode.entries.flatMap {
            listOf(it.displayName, it.subtitle)
        }
        val catalogTexts = com.example.data.model.LunaEffectsCatalog.allEffects.flatMap {
            listOf(it.name, it.summary, it.badge.label, it.category.label, it.collectionTag)
        }
        (layoutTexts + catalogTexts).forEach { text ->
            val lower = text.lowercase()
            forbiddenTerms.forEach { term ->
                assertTrue("Forbidden term '$term' found in '$text'", !lower.contains(term))
            }
            assertTrue("Forbidden word 'nova' found in '$text'", !wholeWordNova.containsMatchIn(text))
        }
        assertEquals(16, com.example.data.model.EffectsBrowserCategory.entries.size)
        assertTrue(com.example.data.model.LunaEffectsCatalog.allEffects.size >= 32)
    }

    @Test
    fun lunaV3EffectCatalog_verifiesExactDefaultParameterValues() {
        val neon = com.example.data.model.LunaEffectsCatalog.byShaderKey("neon_outline")!!
        assertEquals(50f, neon.param1Spec.defaultValue, 0.001f)
        assertEquals(0f, neon.param2Spec!!.defaultValue, 0.001f)
        assertEquals(65f, neon.param3Spec!!.defaultValue, 0.001f)

        val glitch = com.example.data.model.LunaEffectsCatalog.byShaderKey("rgb_glitch")!!
        assertEquals(75f, glitch.param1Spec.defaultValue, 0.001f)
        assertEquals(60f, glitch.param2Spec!!.defaultValue, 0.001f)
        assertEquals(55f, glitch.param3Spec!!.defaultValue, 0.001f)

        val radial = com.example.data.model.LunaEffectsCatalog.byShaderKey("radial_blur")!!
        assertEquals(65f, radial.param1Spec.defaultValue, 0.001f)
        assertEquals(80f, radial.param2Spec!!.defaultValue, 0.001f)

        val ripple = com.example.data.model.LunaEffectsCatalog.byShaderKey("ripple")!!
        assertEquals(45f, ripple.param1Spec.defaultValue, 0.001f)
        assertEquals(55f, ripple.param2Spec!!.defaultValue, 0.001f)
        assertEquals(60f, ripple.param3Spec!!.defaultValue, 0.001f)

        val grad = com.example.data.model.LunaEffectsCatalog.byShaderKey("gradient_looks")!!
        assertEquals(3f, grad.param1Spec.defaultValue, 0.001f)
        assertEquals(20f, grad.param2Spec!!.defaultValue, 0.001f)
        assertEquals(80f, grad.param3Spec!!.defaultValue, 0.001f)

        val sharpen = com.example.data.model.LunaEffectsCatalog.byShaderKey("sharpen_pro")!!
        assertEquals(0.70f, sharpen.param1Spec.defaultValue, 0.001f)
        assertEquals(0.09f, sharpen.param2Spec!!.defaultValue, 0.001f)
        assertEquals(6.00f, sharpen.param3Spec!!.defaultValue, 0.001f)
    }

    @Test
    fun lunaV3PresetFitToClip_stretchesOrClampsKeyframesAccurately() {
        val kfsJson = com.example.data.model.PresetKeyframeStretchHelper.encode(
            listOf(
                com.example.data.model.PresetNormalizedKeyframe(position01 = 0f, zoomPercent = 100f, rotateDeg = 0f),
                com.example.data.model.PresetNormalizedKeyframe(position01 = 0.5f, zoomPercent = 125f, rotateDeg = 4f),
                com.example.data.model.PresetNormalizedKeyframe(position01 = 1f, zoomPercent = 150f, rotateDeg = 0f),
            )
        )
        val preset = com.example.data.model.CcPreset(
            name = "Fit Test",
            fileName = "fit_test.xml",
            category = "Motion & Shake",
            description = "Keyframed CC",
            keyframesJson = kfsJson,
        )

        val stretched = com.example.data.model.PresetKeyframeStretchHelper.buildClipKeyframes(
            preset = preset,
            targetClipDurationMs = 6_000L,
            fitToClip = true,
        )
        assertEquals(3, stretched.size)
        assertEquals(0L, stretched[0].timeMs)
        assertEquals(3_000L, stretched[1].timeMs)
        assertEquals(6_000L, stretched[2].timeMs)

        val unstretched = com.example.data.model.PresetKeyframeStretchHelper.buildClipKeyframes(
            preset = preset,
            targetClipDurationMs = 6_000L,
            fitToClip = false,
            referenceDurationMs = 2_000L,
        )
        assertEquals(0L, unstretched[0].timeMs)
        assertEquals(1_000L, unstretched[1].timeMs)
        assertEquals(2_000L, unstretched[2].timeMs)
    }

    @Test
    fun lunaV3MultiPresetParser_parsesJsonXmlAndGuardsZipSlip() {
        val multiJson = """
            [
              {"name": "Neon Bounce", "category": "Motion & Shake", "exposure": 0.25, "zoomPulse": 0.6},
              {"name": "Warm Glow", "category": "Color Grade", "glowIntensity": 0.7, "temperature": 0.4}
            ]
        """.trimIndent().toByteArray()
        val jsonParsed = com.example.domain.cc.XmlCcParser.parseMultipleFromBytes("pack.json", multiJson)
        assertEquals(2, jsonParsed.size)
        assertEquals("Neon Bounce", jsonParsed[0].name)
        assertEquals("Warm Glow", jsonParsed[1].name)

        val xmlBytes = """
            <preset name="Crisp Cinema" category="Color Grade" exposure="0.3" contrast="1.2" saturation="1.15" />
        """.trimIndent().toByteArray()
        val xmlParsed = com.example.domain.cc.XmlCcParser.parseMultipleFromBytes("crisp.xml", xmlBytes)
        assertEquals(1, xmlParsed.size)
        assertEquals("Crisp Cinema", xmlParsed.first().name)

        val zipOut = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(zipOut).use { zos ->
            zos.putNextEntry(java.util.zip.ZipEntry("safe_preset.json"))
            zos.write("""{"name": "Safe Zip Preset", "contrast": 1.1}""".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(java.util.zip.ZipEntry("../../evil_traversal.json"))
            zos.write("""{"name": "Blocked Traversal"}""".toByteArray())
            zos.closeEntry()
        }
        val zipParsed = com.example.domain.cc.XmlCcParser.parseMultipleFromBytes("bundle.zip", zipOut.toByteArray())
        assertEquals(1, zipParsed.size)
        assertEquals("Safe Zip Preset", zipParsed.first().name)
        assertEquals("My CCs", zipParsed.first().folderName)
    }

    @Test
    fun lunaV3RigBonesAndSnapshotDefaults_computeHierarchyAndPersistState() {
        val root = com.example.data.model.RigBone(
            id = "b-root",
            name = "Root",
            parentId = null,
            jointX = 0.7f,
            jointY = 0.3f,
            spinDeg = 20f,
            attachedItemId = null,
        )
        val child = com.example.data.model.RigBone(
            id = "b-child",
            name = "Arm",
            parentId = "b-root",
            jointX = 0.6f,
            jointY = 0.4f,
            spinDeg = 15f,
            attachedItemId = "clip-1",
        )
        val delta = com.example.domain.video.VideoEffectsEngine.computeBoneTransformForItem("clip-1", listOf(root, child))
        assertEquals(28f, delta.rotationDeg, 0.01f) // 15 + 20 * 0.65
        assertTrue(delta.offsetX > 0f)
        assertTrue(delta.offsetY > 0f)

        val defaultState = com.example.data.model.PersistedProjectState(
            projectId = "v3-defaults",
            title = "LUNA V3 Defaults",
            snapshot = com.example.data.model.TimelineSnapshot(),
        )
        assertEquals(60, defaultState.fps)
        assertTrue(defaultState.snapshot.magneticSnapping)
        assertTrue(defaultState.snapshot.fitPresetToClip)
        assertEquals(com.example.data.model.EditorLayoutMode.LUNA_CUT, defaultState.snapshot.editorLayoutMode)

        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val encoded = json.encodeToString(com.example.data.model.PersistedProjectState.serializer(), defaultState)
        val decoded = json.decodeFromString(com.example.data.model.PersistedProjectState.serializer(), encoded)
        assertEquals(60, decoded.fps)
        assertTrue(decoded.snapshot.magneticSnapping)
        assertTrue(decoded.snapshot.fitPresetToClip)
        assertEquals(com.example.data.model.EditorLayoutMode.LUNA_CUT, decoded.snapshot.editorLayoutMode)
        assertEquals(com.example.data.model.PreviewQuality.AUTO, decoded.previewQuality)
    }

    @Test
    fun previewQuality_proxySpecsAndAutoFrameDropFallback() {
        assertEquals(540 to 30, com.example.data.model.PreviewQuality.AUTO.effectiveProxySpec(autoDroppedToLow = false))
        assertEquals(360 to 24, com.example.data.model.PreviewQuality.AUTO.effectiveProxySpec(autoDroppedToLow = true))
        assertEquals(360 to 24, com.example.data.model.PreviewQuality.LOW.effectiveProxySpec(autoDroppedToLow = false))
        assertEquals(720 to 30, com.example.data.model.PreviewQuality.HIGH.effectiveProxySpec(autoDroppedToLow = true))
    }

    @Test
    fun exportDimensions_enforceStrictEvenWidthAndHeightAcrossAllResolutionsAndAspects() {
        val heights = listOf(480, 720, 1080, 2160)
        val ratios = listOf(1f, 16f / 9f, 9f / 16f, 4f / 5f)
        for (h in heights) {
            for (r in ratios) {
                val (evenW, evenH) = com.example.domain.video.VideoEffectsEngine.computeEvenExportDimensions(
                    targetShortOrHeight = h,
                    aspectRatio = r,
                )
                assertTrue("Expected even width for h=$h r=$r, got $evenW", evenW % 2 == 0 && evenW >= 240)
                assertTrue("Expected even height for h=$h r=$r, got $evenH", evenH % 2 == 0 && evenH >= 240)
            }
        }
    }

    @Test
    fun exportEffectWarningTracker_recordsDeduplicatesAndDrainsWarningsCleanly() {
        val tracker = com.example.domain.video.ExportEffectWarningTracker
        tracker.reset()
        assertEquals(null, tracker.drainWarnings())

        tracker.recordSkippedEffect("Delay Glitch")
        tracker.recordSkippedEffect("Delay Glitch")
        tracker.recordSkippedEffect("Time Slice")
        val summary = tracker.drainWarnings()
        assertTrue(summary != null && summary.contains("Delay Glitch") && summary.contains("Time Slice"))
        // Subsequent drain must be empty
        assertEquals(null, tracker.drainWarnings())
    }

    @Test
    fun layoutGlitchCharset_strictlyMatchesCleanAsciiSymbols() {
        val allowed = Regex("^[A-Z#@%_]+$")
        assertTrue(
            "Glitch charset contains unexpected glyphs: ${com.example.ui.studio.LUNA_GLITCH_CHARSET}",
            allowed.matches(com.example.ui.studio.LUNA_GLITCH_CHARSET),
        )
        assertTrue(com.example.ui.studio.LUNA_GLITCH_CHARSET.contains('#'))
        assertTrue(com.example.ui.studio.LUNA_GLITCH_CHARSET.contains('%'))
        assertTrue(!com.example.ui.studio.LUNA_GLITCH_CHARSET.contains('?'))
    }

    @Test
    fun ccTrackItem_serializesLayersAndPreservesBackwardCompatibility() {
        val ccTrack = com.example.data.model.CcTrackItem(
            id = "cc_item_1",
            name = "toobers",
            startMs = 0L,
            endMs = 4_500L,
            isEnabled = true,
            intensity = 0.85f,
            layers = listOf(
                com.example.data.model.CcLayerSpec(
                    id = "l1",
                    name = "toobers",
                    effects = listOf(
                        com.example.data.model.CcLayerEffectSpec(
                            effectId = "exp_1",
                            effectType = "exposure",
                            displayName = "Exposure",
                            scalarValues = mapOf("exposure" to 0.35f),
                        )
                    ),
                )
            ),
            syncedToTimelineEnd = true,
        )
        val snap = com.example.data.model.TimelineSnapshot(
            clips = listOf(VideoClipSegment(id = "c1", trimEndMs = 4_500L)),
            ccTracks = listOf(ccTrack),
            ccEnabled = true,
        )
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val encoded = json.encodeToString(com.example.data.model.TimelineSnapshot.serializer(), snap)
        val decoded = json.decodeFromString(com.example.data.model.TimelineSnapshot.serializer(), encoded)
        assertEquals(1, decoded.ccTracks.size)
        assertEquals("toobers", decoded.ccTracks[0].name)
        assertEquals(0.85f, decoded.ccTracks[0].intensity, 0.001f)
        assertEquals(1, decoded.ccTracks[0].layers.size)
        assertTrue(decoded.ccTracks[0].syncedToTimelineEnd)

        // Legacy snapshot JSON without ccTracks field deserializes safely
        val legacyJson = """{"clips":[{"id":"legacy_1","trimEndMs":2000}],"ccEnabled":true}"""
        val legacyDecoded = json.decodeFromString(com.example.data.model.TimelineSnapshot.serializer(), legacyJson)
        assertTrue(legacyDecoded.ccTracks.isEmpty())
    }

    @Test
    fun playbackSyncUtils_throttlesDecoderSeeksAndRecoversOnStaleTimeout() {
        val sync = com.example.ui.studio.PlaybackSyncUtils
        // Actively seeking decoder within 160ms must skip new scrub seek
        assertTrue(
            !sync.shouldDispatchScrubSeek(
                isDecoderSeeking = true,
                nowElapsedMs = 1_050L,
                lastSeekIssuedMs = 1_000L,
                lastSeekDispatchedMs = 950L,
            )
        )
        // Decoder idle, but within 33ms (~30fps) interval -> skip
        assertTrue(
            !sync.shouldDispatchScrubSeek(
                isDecoderSeeking = false,
                nowElapsedMs = 1_020L,
                lastSeekIssuedMs = 1_000L,
                lastSeekDispatchedMs = 1_000L,
            )
        )
        // Decoder idle and >= 33ms elapsed -> dispatch
        assertTrue(
            sync.shouldDispatchScrubSeek(
                isDecoderSeeking = false,
                nowElapsedMs = 1_035L,
                lastSeekIssuedMs = 1_000L,
                lastSeekDispatchedMs = 1_000L,
            )
        )
        // Stuck isSeeking flag recovers cleanly after stale timeout (160ms)
        assertTrue(
            sync.shouldDispatchScrubSeek(
                isDecoderSeeking = true,
                nowElapsedMs = 1_200L,
                lastSeekIssuedMs = 1_000L,
                lastSeekDispatchedMs = 1_000L,
            )
        )
    }

    @Test
    fun playbackSyncUtils_clampsScrubTargetAndScrollRoundtrip() {
        val sync = com.example.ui.studio.PlaybackSyncUtils
        assertEquals(2_500L, sync.computeScrubTargetMs(startMs = 2_000L, dragDeltaPx = 60f, pxPerSec = 120f, maxDurationMs = 10_000L))
        assertEquals(0L, sync.computeScrubTargetMs(startMs = 500L, dragDeltaPx = -200f, pxPerSec = 120f, maxDurationMs = 10_000L))
        assertEquals(10_000L, sync.computeScrubTargetMs(startMs = 9_500L, dragDeltaPx = 300f, pxPerSec = 120f, maxDurationMs = 10_000L))

        val px = sync.computePlayheadScrollPx(playheadMs = 4_000L, pxPerSec = 100f, maxScrollPx = 1_000, maxDurationMs = 10_000L)
        assertEquals(400, px)
        assertEquals(4_000L, sync.computeScrollTimelineMs(scrollPx = px, maxScrollPx = 1_000, pxPerSec = 100f, maxDurationMs = 10_000L))
        assertEquals(180L, sync.computeAudioDriftMs(playerPositionMs = 1_000L, expectedMediaMs = 1_180L))
    }

    @Test
    fun reverseProcessor_sortsChronologicallyReversesInMemoryAndPreservesSmooth60fpsTimestamps() {
        // Out-of-order B-frame decode timestamps get sorted ascending BEFORE reversal
        val rawDecoded = listOf(100_000L, 66_667L, 33_333L, 83_333L, 50_000L, 16_667L, 0L)
        val reversed = com.example.domain.video.VideoReverseProcessor.sortAndReverseChronologically(rawDecoded) { it }
        assertEquals(listOf(100_000L, 83_333L, 66_667L, 50_000L, 33_333L, 16_667L, 0L), reversed)

        // 60fps gap threshold accepts 16,666us & 16,667us deltas without dropping frames
        val gap60 = com.example.domain.video.VideoReverseProcessor.computeDecodeGapThresholdUs(16_667L)
        assertTrue(gap60 < 16_666L)

        // 0.3s @ 60fps = 18 frames: strictly increasing monotonic PTS across [0..~283ms]
        val schedule = com.example.domain.video.VideoReverseProcessor.computeSequentialEncodePtsNs(
            frameCount = 18,
            totalDurationMs = 300L,
        )
        assertEquals(18, schedule.size)
        assertEquals(0L, schedule.first())
        for (i in 1 until schedule.size) {
            assertTrue("Non-monotonic PTS at $i", schedule[i] > schedule[i - 1])
        }
        assertTrue(schedule.last() in 270_000_000L..295_000_000L)
    }

    @Test
    fun unboomerangRestoreClip_separatesReverseAndRestoresSingleOriginalClipCleanly() {
        val originalClip = VideoClipSegment(
            id = "clip-orig",
            sourceUriString = "file:///tmp/ronaldo.mp4",
            displayName = "Ronaldo.mp4",
            timelineStartMs = 1_000L,
            trimStartMs = 400L,
            trimEndMs = 2_400L,
            sourceDurationMs = 5_000L,
        )
        val boomSeq = com.example.ui.studio.StudioViewModel.buildBoomerangSequence(
            sourceClip = originalClip,
            reversedUriString = "file:///tmp/boom_ronaldo.mp4",
            groupId = "boom-grp",
            loopCount = 1,
        )
        assertEquals(3, boomSeq.size)
        assertEquals(com.example.data.model.SmoothReverseRole.ORIGINAL, boomSeq[0].smoothReverseRole)
        assertEquals(com.example.data.model.SmoothReverseRole.REVERSED, boomSeq[1].smoothReverseRole)

        val restored = com.example.ui.studio.StudioViewModel.unboomerangRestoreClip(
            firstOrig = boomSeq[0],
            timelineStartMs = 1_000L,
        )
        assertEquals("Ronaldo.mp4", restored.displayName)
        assertEquals(com.example.data.model.SmoothReverseRole.NONE, restored.smoothReverseRole)
        assertEquals(null, restored.smoothReverseGroupId)
        assertEquals(null, restored.smoothReverseConfig)
        assertEquals(null, restored.reversedUriString)
        assertTrue(!restored.isReversed)
        assertEquals(400L, restored.trimStartMs)
        assertEquals(2_400L, restored.trimEndMs)
        assertEquals(2_000L, restored.timelineDurationMs())
    }

    @Test
    fun short03sSplitClip_supportsStartEndTransformKeyframesAndCubicInGraph() {
        // 0.3s = 300ms split clip: threshold must remain small enough so Start (0ms) and End (300ms) never collide
        val snap300 = com.example.data.model.KeyframeEvaluator.snapThresholdMs(300L)
        assertTrue(snap300 in 30L..60L)

        val kfStart = com.example.data.model.KeyframeNode(
            id = "kf-start",
            timeMs = 0L,
            easingToNext = com.example.data.model.EasingGraph.CUBIC_IN,
            posX = 0f,
            posY = 0f,
            zoomPercent = 100f,
        )
        val kfEnd = com.example.data.model.KeyframeNode(
            id = "kf-end",
            timeMs = 300L,
            easingToNext = com.example.data.model.EasingGraph.LINEAR,
            posX = 0f,
            posY = 0.80f, // Position Y: 0 -> 80
            zoomPercent = 180f, // Zoom: 100% -> 180%
        )
        val kfs = listOf(kfStart, kfEnd)

        // activeOrNearestSegment stays available even at start/end endpoints
        assertEquals("kf-start", com.example.data.model.KeyframeEvaluator.activeOrNearestSegment(kfs, 0L)?.first?.id)
        assertEquals("kf-start", com.example.data.model.KeyframeEvaluator.activeOrNearestSegment(kfs, 300L)?.first?.id)

        // At midpoint 150ms (t=0.5), CUBIC_IN = 0.5^3 = 0.125 => posY = 0.10f, zoom = 110%
        val midEval = com.example.data.model.KeyframeEvaluator.evaluate(
            keyframes = kfs,
            localTimeMs = 150L,
            baseTransform = com.example.data.model.TransformSettings(),
            baseOpacity = 1f,
            baseAdjust = com.example.data.model.AdjustSettings(),
            baseFilterIntensity = 1f,
        )
        assertEquals(0.10f, midEval.posY, 0.002f)
        assertEquals(110f, midEval.zoomPercent, 0.05f)
    }
}
