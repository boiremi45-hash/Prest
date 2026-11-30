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
}
