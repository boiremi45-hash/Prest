package com.example.domain.cc

import com.example.data.model.EasingGraph
import com.example.data.model.KeyframeEvaluator
import com.example.data.model.PresetKeyframeStretchHelper
import com.example.data.model.SpeedMode
import com.example.data.model.TimelineSnapshot
import com.example.data.model.VideoClipSegment
import com.example.domain.video.VideoExportManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XmlCcApplierTest {

    private fun sampleSnapshot(): TimelineSnapshot {
        val clip = VideoClipSegment(
            id = "clip_1",
            sourceUriString = "content://media/video/1",
            displayName = "MatchClip.mp4",
            trackIndex = 0,
            width = 1080,
            height = 1920,
            timelineStartMs = 0L,
            trimStartMs = 0L,
            trimEndMs = 4_000L,
            sourceDurationMs = 4_000L,
        )
        return TimelineSnapshot(clips = listOf(clip))
    }

    @Test
    fun apply_validAmXml_updatesSnapshotPreservesExactTimingAndFormatsReport() {
        val amXml = """
            <project title="Hero Grade" width="1080" height="1920" duration="3.0">
              <layers>
                <layer type="video" name="Main" start="0.0" end="3.0">
                  <effects>
                    <effect type="Color Adjust">
                      <param name="Saturation">
                        <keyframe time="0.0" value="1.0" interpolation="linear" />
                        <keyframe time="1.5" value="1.3" interpolation="bezier">
                          <bezier x1="0.42" y1="0.0" x2="0.58" y2="1.0" />
                        </keyframe>
                      </param>
                      <param name="Contrast" value="0.2" />
                    </effect>
                  </effects>
                  <transform>
                    <anchor x="54" y="-96" />
                    <position>
                      <keyframe time="0.0" value="0,0" interpolation="linear" />
                      <keyframe time="0.25" value="54,-96" interpolation="bezier">
                        <bezier x1="0.42" y1="0.0" x2="0.58" y2="1.0" />
                      </keyframe>
                    </position>
                    <scale>
                      <keyframe time="0.0" value="1.0" interpolation="linear" />
                      <keyframe time="1.0" value="1.5" interpolation="linear" />
                    </scale>
                  </transform>
                  <speed>
                    <keyframe time="0.0" value="1.0" />
                    <keyframe time="1.5" value="2.0" />
                  </speed>
                </layer>
              </layers>
            </project>
        """.trimIndent()

        val parsed = XmlCcParser.parseAlightMotionDocument("hero_edit.am", amXml)
        assertNotNull(parsed)

        val applyResult = XmlCcApplier.apply(
            snapshot = sampleSnapshot(),
            targetClipId = "clip_1",
            amResult = parsed!!,
            fileName = "hero_edit.am",
        )

        assertTrue(applyResult.success)
        assertTrue(applyResult.message.startsWith("AM XML Applied: hero_edit.am - "))
        assertTrue(applyResult.message.contains("effects"))
        assertTrue(applyResult.message.contains("keyframes"))
        assertTrue(applyResult.message.contains("Duration: 3s"))

        val updated = applyResult.updatedSnapshot
        assertNotNull(updated)
        assertEquals(1, updated!!.ccTracks.size)
        val clip = updated.clips.first()
        assertEquals(SpeedMode.CURVE, clip.speed.mode)
        assertTrue(clip.keyframes.any { it.timeMs == 250L && it.bezierX1 != null })
        assertTrue(clip.keyframes.any { it.timeMs == 1_000L })

        val midPosEval = KeyframeEvaluator.evaluate(
            keyframes = clip.keyframes,
            localTimeMs = 250L,
            baseTransform = clip.transform,
            baseOpacity = 1f,
            baseAdjust = clip.adjust,
            baseFilterIntensity = 1f,
        )
        assertEquals(0.10f, midPosEval.posX, 0.01f)
        assertEquals(-0.10f, midPosEval.posY, 0.01f)
    }

    @Test
    fun apply_emptyAmXml_failsWithoutMutatingTimeline() {
        val emptyAm = """
            <project title="Broken AM" duration="2.0">
              <layers>
                <layer type="video" />
              </layers>
            </project>
        """.trimIndent()
        val parsed = XmlCcParser.parseAlightMotionDocument("broken.xml", emptyAm)!!
        val original = sampleSnapshot()

        val result = XmlCcApplier.apply(
            snapshot = original,
            targetClipId = "clip_1",
            amResult = parsed,
            fileName = "broken.xml",
        )

        assertFalse(result.success)
        assertEquals(XmlCcApplier.FAILED_NO_VALID_EFFECTS_MESSAGE, result.message)
        assertNull(result.updatedSnapshot)
    }

    @Test
    fun easingGraphAndPresetKeyframeStretchPreserveExactMilliseconds() {
        val smoothMid = EasingGraph.evalCubicBezier(0.5f, 0.42f, 0.0f, 0.58f, 1.0f)
        assertEquals(0.5f, smoothMid, 0.03f)
        val fastStart = EasingGraph.evalCubicBezier(0.3f, 0.1f, 0.9f, 0.2f, 1.0f)
        assertTrue(fastStart > 0.5f)

        val preset = XmlCcParser.parseAlightMotionDocument(
            "exact_ms.am",
            """
            <project duration="5.0">
              <layers>
                <layer type="video" start="0" end="5.0">
                  <transform>
                    <position>
                      <keyframe time="0.5" value="108,0" interpolation="linear" />
                      <keyframe time="2.0" value="0,0" interpolation="linear" />
                    </position>
                  </transform>
                </layer>
              </layers>
            </project>
            """.trimIndent()
        )!!.preset

        val exactNodes = PresetKeyframeStretchHelper.buildClipKeyframes(
            preset = preset,
            targetClipDurationMs = 10_000L,
            fitToClip = false,
            referenceDurationMs = 5_000L,
        )
        assertEquals(500L, exactNodes[0].timeMs)
        assertEquals(2_000L, exactNodes[1].timeMs)
    }

    @Test
    fun validateExportDuration_acceptsMatchAndRejectsZeroOrMismatch() {
        val valid = VideoExportManager.validateExportDuration(
            expectedDurationMs = 4_000L,
            actualDurationMs = 3_950L,
            isPreviewTest = false,
        )
        assertTrue(valid.isSuccess)

        val zeroErr = VideoExportManager.validateExportDuration(
            expectedDurationMs = 4_000L,
            actualDurationMs = 0L,
            isPreviewTest = false,
        )
        assertTrue(zeroErr.isFailure)

        val mismatchErr = VideoExportManager.validateExportDuration(
            expectedDurationMs = 4_000L,
            actualDurationMs = 1_200L,
            isPreviewTest = false,
        )
        assertTrue(mismatchErr.isFailure)
    }
}
