package com.example.domain.cc

import com.example.data.model.HslColorBand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class XmlCcParserTest {

    @Test
    fun parsesMobileMotionXmlWithColorCurvesHslShakeAndUnknownTags() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <scene title="Dark Moody Viral CC" version="5">
              <unknownWidget foo="bar">
                <nestedUnknown val="123" />
              </unknownWidget>
              <shape id="clip1">
                <effect id="com.motion.effects.brightnesscontrast" locallyApplied="true">
                  <property name="brightness" type="float" value="0.18" />
                  <property name="contrast" type="float" value="0.28" />
                </effect>
                <effect id="com.motion.effects.coloradjust" locallyApplied="true">
                  <property name="saturation" type="float" value="32" />
                  <property name="temperature" type="float" value="0.22" />
                  <property name="tint" type="float" value="-0.14" />
                  <property name="exposure" type="float" value="0.15" />
                  <property name="highlights" type="float" value="-0.25" />
                  <property name="shadows" type="float" value="0.30" />
                </effect>
                <effect id="com.motion.effects.curves" locallyApplied="true">
                  <property name="rgb" type="vec2[]" value="0,0 0.25,0.18 0.75,0.84 1,1" />
                  <property name="red" type="vec2[]" value="0,0.04 1,0.98" />
                </effect>
                <effect id="com.motion.effects.hsl" locallyApplied="true">
                  <property name="cyan_hue" type="float" value="12" />
                  <property name="cyan_sat" type="float" value="40" />
                  <property name="orange_lum" type="float" value="18" />
                </effect>
                <effect id="com.motion.effects.glow" locallyApplied="true">
                  <property name="intensity" type="float" value="0.45" />
                </effect>
                <effect id="com.motion.effects.gaussianblur" locallyApplied="true">
                  <property name="strength" type="float" value="6.5" />
                </effect>
                <effect id="com.motion.effects.vignette" locallyApplied="true">
                  <property name="intensity" type="float" value="0.42" />
                </effect>
                <effect id="com.motion.effects.filmgrain" locallyApplied="true">
                  <property name="amount" type="float" value="0.25" />
                </effect>
                <transform>
                  <location>
                    <kf t="0.0" v="0,0" />
                    <kf t="0.5" v="24,-18" />
                    <kf t="1.0" v="0,0" />
                  </location>
                  <scale>
                    <kf t="0.0" v="1.0" />
                    <kf t="0.5" v="1.18" />
                    <kf t="1.0" v="1.0" />
                  </scale>
                  <rotation>
                    <kf t="0.0" v="0" />
                    <kf t="0.5" v="-6.5" />
                    <kf t="1.0" v="0" />
                  </rotation>
                </transform>
                <speed value="1.5" />
              </shape>
            </scene>
        """.trimIndent().toByteArray()

        val parsed = XmlCcParser.parseFromBytes("Dark_Moody_Viral.xml.cc", xml)
        assertEquals("Dark Moody Viral CC", parsed.name)
        assertEquals("XML_CC", parsed.presetFormat)
        assertEquals(0.18, parsed.brightness, 0.02)
        assertEquals(0.28, parsed.contrast, 0.02)
        assertEquals(32.0, parsed.saturation, 0.5)
        assertEquals(0.22, parsed.temperature, 0.02)
        assertEquals(-0.14, parsed.tint, 0.02)
        assertEquals(0.15, parsed.exposure, 0.02)
        assertEquals(-0.25, parsed.highlights, 0.02)
        assertEquals(0.30, parsed.shadows, 0.02)
        assertTrue(parsed.glowIntensity > 0.3)
        assertTrue(parsed.blurRadius > 3.0)
        assertTrue(parsed.vignetteIntensity > 0.3)
        assertTrue(parsed.grainAmount > 0.1)
        assertTrue(parsed.shakeIntensity > 0.05)
        assertEquals(1.5, parsed.speedMultiplier, 0.05)

        val curves = parsed.decodeCurves()
        assertNotNull(curves)
        assertEquals(4, curves!!.white.size)
        assertEquals(2, curves.red.size)

        val hsl = parsed.decodeHsl()
        assertEquals(12f, hsl[HslColorBand.CYAN]?.hue ?: 0f, 0.5f)
        assertEquals(40f, hsl[HslColorBand.CYAN]?.saturation ?: 0f, 0.5f)
        assertEquals(18f, hsl[HslColorBand.ORANGE]?.lightness ?: 0f, 0.5f)
    }

    @Test
    fun serializeToXmlCc_roundTripsLosslessly() {
        val originalXml = """
            <preset name="Crisp Teal" category="Color Grade" brightness="0.12" contrast="0.35" saturation="24" temperature="-0.18" tint="0.09" exposure="0.11" highlights="-0.2" shadows="0.22" glowIntensity="0.4" vignetteIntensity="0.3" grainAmount="0.15" blurRadius="2.5" shakeIntensity="0.33" speedMultiplier="1.25" />
        """.trimIndent().toByteArray()
        val parsed = XmlCcParser.parseFromBytes("crisp_teal.xml", originalXml)
        val serialized = XmlCcParser.serializeToXmlCc(parsed)
        val reparsed = XmlCcParser.parseFromBytes("crisp_teal.xml", serialized.toByteArray())

        assertEquals(parsed.name, reparsed.name)
        assertEquals(parsed.brightness, reparsed.brightness, 0.01)
        assertEquals(parsed.contrast, reparsed.contrast, 0.01)
        assertEquals(parsed.saturation, reparsed.saturation, 0.5)
        assertEquals(parsed.temperature, reparsed.temperature, 0.01)
        assertEquals(parsed.tint, reparsed.tint, 0.01)
        assertEquals(parsed.exposure, reparsed.exposure, 0.01)
        assertEquals(parsed.highlights, reparsed.highlights, 0.01)
        assertEquals(parsed.shadows, reparsed.shadows, 0.01)
        assertEquals(parsed.shakeIntensity, reparsed.shakeIntensity, 0.01)
    }

    @Test
    fun parsesMultiXmlZipBundleSafely() {
        val zipBytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("cc_one.xml"))
                zos.write("""<preset name="CC One" contrast="0.2" />""".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("cc_two.cc"))
                zos.write("""<preset name="CC Two" saturation="30" />""".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("../evil.xml"))
                zos.write("""<preset name="Blocked" />""".toByteArray())
                zos.closeEntry()
            }
        }.toByteArray()

        val parsed = XmlCcParser.parseMultipleFromBytes("my_pack.zip", zipBytes)
        assertEquals(2, parsed.size)
        assertEquals("CC One", parsed[0].name)
        assertEquals("CC Two", parsed[1].name)
        assertEquals("My CCs", parsed[0].folderName)
    }

    @Test
    fun parses17StackedNamedLayersWithoutDroppingDuplicateNamesOrEffects() {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="utf-8"?><scene title="hsn ae cc by toobers" version="8">""")
        for (i in 1..17) {
            val exp = 0.02f * i
            sb.append(
                """
                <shape id="layer_$i" label="toobers" startTime="0" endTime="2000">
                  <effect id="com.alightcreative.effects.exposure" locallyApplied="true">
                    <property name="exposure" type="float" value="$exp" />
                  </effect>
                  <effect id="com.alightcreative.effects.saturation" locallyApplied="true">
                    <property name="saturation" type="float" value="0.05" />
                  </effect>
                </shape>
                """.trimIndent()
            )
        }
        sb.append("</scene>")

        val parsed = XmlCcParser.parseFromBytes("hsn_ae_cc_by_toobers.xml", sb.toString().toByteArray())
        val layers = parsed.decodeLayers()
        assertEquals(17, layers.size)
        assertTrue(layers.all { it.name == "toobers" })
        assertTrue(layers.all { it.effects.size == 2 })

        // Verify evaluator accumulates across all 17 stacked layers
        val track = com.example.data.model.CcTrackItem(
            id = "cc_1",
            name = parsed.name,
            startMs = 0L,
            endMs = 4_000L,
            intensity = 1.0f,
            layers = layers,
            presetSnapshot = parsed,
        )
        val evaluated = CcLayerEvaluator.evaluateTracks(listOf(track), null, 1f, 2_000L)
        assertTrue(evaluated.hasAnyEffect)
        assertTrue(evaluated.exposure > 0.3f)
        assertTrue(evaluated.saturation > 10f)
    }

    @Test
    fun evaluatesKeyframedXmlCcWithLinearInterpolationAndProportionalDurationScaling() {
        val xml = """
            <scene title="Keyframed CC" version="5">
              <shape id="cc_kf" label="Glow Ramp" startTime="0" endTime="2000">
                <effect id="com.alightcreative.effects.exposure" locallyApplied="true">
                  <property name="exposure" type="float">
                    <kf t="0.0" v="0.0" />
                    <kf t="1.0" v="1.0" />
                  </property>
                </effect>
                <effect id="com.alightcreative.effects.vignette" locallyApplied="true">
                  <property name="intensity" type="float">
                    <kf t="0.0" v="0.1" />
                    <kf t="1.0" v="0.9" />
                  </property>
                </effect>
              </shape>
            </scene>
        """.trimIndent().toByteArray()

        val parsed = XmlCcParser.parseFromBytes("keyframed_cc.xml", xml)
        val layers = parsed.decodeLayers()
        assertEquals(1, layers.size)

        // Scaled onto an 8,000ms timeline CC track -> 4,000ms is 50% progress
        val track = com.example.data.model.CcTrackItem(
            id = "cc_track_kf",
            name = parsed.name,
            startMs = 0L,
            endMs = 8_000L,
            intensity = 1.0f,
            layers = layers,
            presetSnapshot = parsed,
        )
        val startEval = CcLayerEvaluator.evaluateTracks(listOf(track), null, 1f, 0L)
        val midEval = CcLayerEvaluator.evaluateTracks(listOf(track), null, 1f, 4_000L)
        val endEval = CcLayerEvaluator.evaluateTracks(listOf(track), null, 1f, 8_000L)

        assertEquals(0.0f, startEval.exposure, 0.02f)
        assertEquals(0.5f, midEval.exposure, 0.03f)
        assertEquals(1.0f, endEval.exposure, 0.02f)
        assertEquals(0.5f, midEval.vignette, 0.03f)
    }

    @Test
    fun recordsUnsupportedEffectsSafelyWithoutCrashingOrDroppingValidLayers() {
        val xml = """
            <scene title="Mixed Support CC" version="5">
              <shape id="layer_good" label="Color Grade">
                <effect id="com.alightcreative.effects.contrast" locallyApplied="true">
                  <property name="contrast" type="float" value="0.25" />
                </effect>
              </shape>
              <shape id="layer_unknown" label="3D Raymarch">
                <effect id="com.alightcreative.effects.raymarch_fractal_v9" locallyApplied="true">
                  <property name="depth" type="float" value="0.8" />
                </effect>
              </shape>
              <shape id="layer_bg" label="Copy BG">
                <effect id="com.alightcreative.effects.copybackground" locallyApplied="true" />
              </shape>
            </scene>
        """.trimIndent().toByteArray()

        val parsed = XmlCcParser.parseFromBytes("mixed_cc.xml", xml)
        val layers = parsed.decodeLayers()
        assertTrue(layers.any { it.name == "Color Grade" })
        assertTrue(parsed.contrast > 0.2)
        assertTrue(parsed.unsupportedEffects.any { it.contains("Unsupported effect:", ignoreCase = true) })
        // CopyBackground pass-through must NOT trigger unsupported warning
        assertTrue(parsed.unsupportedEffects.none { it.contains("copybackground", ignoreCase = true) })
    }

    @Test
    fun parsesAlightMotionProjectWithBezierHoldColorParamsTransformAnchorAndSpeed() {
        val amXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <project title="AM Football Shake CC" width="1080" height="1920" duration="2.5">
              <layers>
                <layer type="video" name="Ronaldo Clip" start="0.0" end="2.5">
                  <effects>
                    <effect type="Color Adjust">
                      <param name="Saturation">
                        <keyframe time="0.0" value="1.0" interpolation="1">
                          <bezier x1="0.42" y1="0.0" x2="0.58" y2="1.0" />
                        </keyframe>
                        <keyframe time="1.5" value="1.4" interpolation="bezier">
                          <bezier x1="0.25" y1="0.1" x2="0.25" y2="1.0" />
                        </keyframe>
                      </param>
                      <param name="Exposure / Brightness" value="0.24" />
                      <param name="Contrast" value="0.18" />
                      <param name="Vibrance" value="0.32" />
                      <param name="Temperature" value="-0.12" />
                      <param name="Hue Shift" value="15.0" />
                      <param name="Vignette" value="0.35" />
                    </effect>
                    <effect type="Glow / Bloom">
                      <param name="Intensity">
                        <keyframe time="0.0" value="0.2" interpolation="2" />
                        <keyframe time="1.0" value="0.8" interpolation="hold" />
                      </param>
                    </effect>
                    <effect type="UnknownCustomWarp99">
                      <param name="Strength" value="0.9" />
                    </effect>
                  </effects>
                  <transform>
                    <anchor x="108" y="-96" />
                    <position>
                      <keyframe time="0.0" value="0,0" interpolation="bezier" />
                      <keyframe time="0.05" value="54,-38" interpolation="linear" />
                      <keyframe time="0.10" value="-40,26" interpolation="linear" />
                      <keyframe time="0.20" value="0,0" interpolation="linear" />
                    </position>
                    <scale>
                      <keyframe time="0.0" value="1.0" interpolation="linear" />
                      <keyframe time="1.0" value="1.35" interpolation="bezier">
                        <bezier x1="0.4" y1="0.0" x2="0.2" y2="1.0" />
                      </keyframe>
                    </scale>
                    <rotation>
                      <keyframe time="0.0" value="0" interpolation="linear" />
                      <keyframe time="0.5" value="8.5" interpolation="linear" />
                    </rotation>
                  </transform>
                  <time-remapping>
                    <keyframe time="0.0" value="1.0" />
                    <keyframe time="1.25" value="2.2" />
                    <keyframe time="2.5" value="0.5" />
                  </time-remapping>
                </layer>
              </layers>
            </project>
        """.trimIndent()

        val result = XmlCcParser.parseAlightMotionDocument("am_football.am", amXml)
        assertNotNull(result)
        val parsed = result!!.preset

        assertTrue(result.hasAnyValidEdits)
        assertEquals(2_500L, result.durationMs)
        assertTrue(result.skippedEffects.any { it.contains("UnknownCustomWarp99") })
        assertTrue(parsed.unsupportedEffects.any { it.startsWith("Skipped:") && it.contains("UnknownCustomWarp99") })

        // Mapped color params
        assertTrue(parsed.exposure > 0.20)
        assertTrue(parsed.contrast > 0.14)
        assertEquals(-0.12, parsed.temperature, 0.02)
        assertEquals(15.0, parsed.hueShift, 0.5)
        assertEquals(0.35, parsed.vignetteIntensity, 0.03)

        // Exact transform keyframes preserved directly without synthetic sine shake
        assertEquals(0.0, parsed.shakeIntensity, 0.0001)
        val decodedTransform = com.example.data.model.PresetKeyframeStretchHelper.decode(parsed.keyframesJson)
        assertEquals(6, decodedTransform.size)
        assertEquals(50L, decodedTransform[1].timeMs)
        assertEquals(0L, decodedTransform[0].timeMs)
        assertEquals(500L, decodedTransform[4].timeMs)
        assertEquals(1_000L, decodedTransform[5].timeMs)

        // Bezier missing fallback does not crash, explicit bezier & hold preserved in CC layers
        val layers = parsed.decodeLayers()
        assertEquals(1, layers.size)
        val colorFx = layers[0].effects.firstOrNull { it.keyframes.containsKey("saturation") }
        assertNotNull(colorFx)
        assertEquals(0.32f, colorFx!!.scalarValues["vibrance"] ?: 0f, 0.02f)
        val satKfs = colorFx.keyframes["saturation"]
        assertNotNull(satKfs)
        assertEquals(2, satKfs!!.size)
        assertEquals(1_500L, satKfs[1].timeMs)
        assertEquals("bezier", satKfs[1].easing)
        assertNotNull(satKfs[1].bezier)

        // Hold keyframe evaluation on glow & vibrance mapping
        val track = com.example.data.model.CcTrackItem(
            id = "am_cc",
            name = parsed.name,
            startMs = 0L,
            endMs = 2_500L,
            intensity = 1.0f,
            layers = layers,
            presetSnapshot = parsed,
        )
        val beforeHold = CcLayerEvaluator.evaluateTracks(listOf(track), null, 1f, 900L)
        val atHold = CcLayerEvaluator.evaluateTracks(listOf(track), null, 1f, 1_000L)
        assertEquals(0.2f, beforeHold.glow, 0.02f)
        assertEquals(0.8f, atHold.glow, 0.02f)
        assertTrue(beforeHold.vibrance > 0.25f)

        // Speed keyframes & anchor parsed
        assertEquals(3, result.speedKeyframes.size)
        assertNotNull(result.anchor)
    }

    @Test
    fun rejectsEmptyAlightMotionDocumentGracefully() {
        val emptyAm = """
            <project title="Empty AM" duration="1.0">
              <layers>
                <layer type="video" />
              </layers>
            </project>
        """.trimIndent()

        val result = XmlCcParser.parseAlightMotionDocument("empty.am", emptyAm)
        assertNotNull(result)
        assertEquals(false, result!!.hasAnyValidEdits)
        assertEquals(0, result.effectCount)
        assertEquals(0, result.keyframeCount)
    }
}

