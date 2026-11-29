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
}
