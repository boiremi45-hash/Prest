package com.example.domain.ffx

import com.example.data.model.TimelineSnapshot
import com.example.data.model.VideoClipSegment
import com.example.domain.video.ProxyEffectPreviewCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class FfxSystemTest {

    @Test
    fun myPack_containsAll28BuiltInPresets_groupedCorrectly() {
        assertEquals(28, LunaFfxMyPack.presets.size)
        assertEquals(13, LunaFfxMyPack.reversePresets.size)
        assertEquals(13, LunaFfxMyPack.ccPresets.size)
        assertEquals(2, LunaFfxMyPack.shakeAndTransitionPresets.size)
        assertEquals(28, LunaFfxMyPack.presets.map { it.id }.distinct().size)
    }

    @Test
    fun sonheiNewCc2_hasExactSharpenPanelValues() {
        val preset = LunaFfxMyPack.presets.first { it.id == "pack_sonhei_new_cc_2" }
        assertEquals(FfxPresetType.CC, preset.type)
        assertTrue(preset.effects.any { it.displayName.contains("Magic Bullet Looks") })
        val sharpen = preset.effects.first { it.mappedLunaEngine == FfxEngines.SHARPEN }
        assertEquals(1.90f, sharpen.paramValue("sharpen_amp"), 0.001f)
        assertEquals(0.15f, sharpen.paramValue("edge_threshold"), 0.001f)
        assertEquals(3.40f, sharpen.paramValue("small_detail_size"), 0.001f)
        assertEquals(0.50f, sharpen.paramValue("sharpen_luma"), 0.001f)
        assertEquals(1.00f, sharpen.paramValue("sharpen_chroma"), 0.001f)
        assertEquals(1.00f, sharpen.paramValue("sharpen_red"), 0.001f)
        assertEquals(1.00f, sharpen.paramValue("sharpen_green"), 0.001f)
        assertEquals(1.00f, sharpen.paramValue("sharpen_blue"), 0.001f)
        assertEquals(2.89f, sharpen.paramValue("scale_tiny"), 0.001f)
        assertEquals(1.55f, sharpen.paramValue("scale_small"), 0.001f)
        assertEquals(1.07f, sharpen.paramValue("scale_medium"), 0.001f)
        assertEquals(2.04f, sharpen.paramValue("scale_large"), 0.001f)
    }

    @Test
    fun sonheiReverse_hasChainAndTwixtorOffStopsReverseWhileShakeRuns() {
        val preset = LunaFfxMyPack.presets.first { it.id == "pack_sonhei_reverse" }
        assertEquals(FfxPresetType.REVERSE, preset.type)
        assertTrue(preset.fitToClip)
        assertTrue(preset.enableReverse)
        val engines = preset.effects.map { it.mappedLunaEngine }
        assertTrue(engines.contains(FfxEngines.TWIXTOR))
        assertTrue(engines.contains(FfxEngines.BLUR_MO_CURVES))
        assertTrue(engines.contains(FfxEngines.SHAKE))
        assertTrue(engines.contains(FfxEngines.FLICKER))

        val bmc = preset.effects.first { it.mappedLunaEngine == FfxEngines.BLUR_MO_CURVES }
        assertEquals(1.10f, bmc.paramValue("z_dist"), 0.01f)
        assertEquals(0.489f, bmc.param("center_xy")!!.value, 0.01f)
        assertEquals(0.325f, bmc.param("center_xy")!!.valueY, 0.01f)

        val clip = VideoClipSegment(id = "c1", sourceUriString = "content://video/1")
        val applied = FfxApplier.applyToClip(clip, preset)
        assertTrue(applied.isReversed)

        // Toggle Twixtor OFF -> Reverse stops, Shake stays enabled!
        val twixtorId = preset.effects.first { it.mappedLunaEngine == FfxEngines.TWIXTOR }.id
        val withoutTwixtor = preset.withEffectToggled(twixtorId)
        assertFalse(withoutTwixtor.shouldReversePlayback())
        assertTrue(withoutTwixtor.effects.first { it.mappedLunaEngine == FfxEngines.SHAKE }.enabled)
        val updatedClip = FfxApplier.applyToClip(applied, withoutTwixtor)
        assertFalse(updatedClip.isReversed)
    }

    @Test
    fun ccPresets_haveDistinctVisualProfiles() {
        val omar = LunaFfxMyPack.presets.first { it.id == "pack_omarfx_cc_2" }
        val sonhei = LunaFfxMyPack.presets.first { it.id == "pack_sonhei_new_cc_2" }
        val vintage = LunaFfxMyPack.presets.first { it.id == "pack_vintage_ftbl_cc" }
        val fourK = LunaFfxMyPack.presets.first { it.id == "pack_sonheii_4k_cc" }

        assertNotEquals(omar.contentHash(), sonhei.contentHash())
        assertNotEquals(vintage.contentHash(), fourK.contentHash())
        assertTrue(vintage.color.temperature > 0.2f)
        assertTrue(vintage.color.grain > 0.2f)
        assertTrue(vintage.color.saturation < 0f)
        assertTrue(fourK.color.contrast > 0.25f)
        assertTrue(fourK.color.grain < 0.05f)
        assertTrue(omar.color.shadowTintB > 0.05f)
    }

    @Test
    fun proxySignature_changesWhenFfxSharpenAmpChanges() {
        val presetA = LunaFfxMyPack.presets.first { it.id == "pack_sonhei_new_cc_2" }
        val sharpenId = presetA.effects.first { it.mappedLunaEngine == FfxEngines.SHARPEN }.id
        val presetB = presetA.withEffectUpdated(sharpenId) { it.withParamUpdated("sharpen_amp", 0.0f) }

        val clipA = VideoClipSegment(id = "c1", sourceUriString = "content://v/1", ffxPreset = presetA)
        val clipB = clipA.copy(ffxPreset = presetB)
        val snap = TimelineSnapshot(clips = listOf(clipA))

        val sigA = ProxyEffectPreviewCache.buildClipEffectSignature(clipA, 0L, listOf(clipA), snap, false, 540, 30)
        val sigB = ProxyEffectPreviewCache.buildClipEffectSignature(clipB, 0L, listOf(clipB), snap, false, 540, 30)

        assertTrue(sigA != null && sigB != null)
        assertNotEquals(sigA, sigB)
    }

    @Test
    fun binaryParser_rejectsCorruptFileWithHonestMessage() {
        val res = FfxBinaryParser.parseBytes("not a valid ffx file".toByteArray(), "bad.ffx")
        assertTrue(res is FfxParseResult.Error)
        assertEquals(FfxBinaryParser.UNREADABLE_MESSAGE, (res as FfxParseResult.Error).message)
    }

    @Test
    fun binaryParser_parsesSyntheticRifxSharpenAndClassifiesCc() {
        val bytes = buildSyntheticRifx(
            effectNames = listOf("Magic Bullet Looks", "S_Sharpen"),
            fnam = "S_Sharpen",
            paramName = "Sharpen Amp",
            paramValue = 2.5,
        )
        val res = FfxBinaryParser.parseBytes(bytes, "custom_grade.ffx")
        assertTrue(res is FfxParseResult.Success)
        val ok = res as FfxParseResult.Success
        assertEquals(FfxPresetType.CC, ok.preset.type)
        assertTrue(ok.preset.reasoning.contains("S_Sharpen"))
        assertEquals(2, ok.preset.effects.size)
        val sh = ok.preset.effects.first { it.mappedLunaEngine == FfxEngines.SHARPEN }
        assertEquals(2.5f, sh.paramValue("sharpen_amp"), 0.01f)
    }

    @Test
    fun binaryParser_zipSlipEntryIsSanitizedAndRead() {
        val ffxBytes = buildSyntheticRifx(
            effectNames = listOf("S_Shake"),
            fnam = "S_Shake",
            paramName = "Amplitude",
            paramValue = 1.2,
        )
        val zipOut = ByteArrayOutputStream()
        ZipOutputStream(zipOut).use { zos ->
            zos.putNextEntry(ZipEntry("../../evil/my_shake.ffx"))
            zos.write(ffxBytes)
            zos.closeEntry()
        }
        val res = FfxBinaryParser.parseZipBytes(zipOut.toByteArray())
        assertTrue(res is FfxParseResult.BatchSuccess)
        val batch = res as FfxParseResult.BatchSuccess
        assertEquals(1, batch.presets.size)
        assertEquals("my_shake.ffx", batch.presets.first().fileName)
        assertEquals(FfxPresetType.SHAKE, batch.presets.first().type)
    }

    @Test
    fun binaryParser_unknownEffectGetsGenericDynamicPanel() {
        val bytes = buildSyntheticRifx(
            effectNames = listOf("CustomMagicFX"),
            fnam = "CustomMagicFX",
            paramName = "SuperAmount",
            paramValue = 42.0,
        )
        val res = FfxBinaryParser.parseBytes(bytes, "weird.ffx")
        assertTrue(res is FfxParseResult.Success)
        val node = (res as FfxParseResult.Success).preset.effects.first()
        assertEquals(FfxEngines.GENERIC, node.mappedLunaEngine)
        assertTrue(node.isApproximated)
        assertTrue(node.parameters.any { it.label == "SuperAmount" && it.value == 42.0f })
    }

    @Test
    fun ffxEngine_enforcesFixedSixStageOrder() {
        val sonheiReverse = LunaFfxMyPack.presets.first { it.id == "pack_sonhei_reverse" }
        val scrambled = sonheiReverse.effects.reversed()
        val ordered = FFXEngine.orderedChain(scrambled)
        val ranks = ordered.map { FFXEngine.stageRank(it) }
        assertEquals(ranks.sorted(), ranks)
        assertEquals(FfxEngines.TWIXTOR, ordered.first().mappedLunaEngine)
        assertEquals(FFXEngine.STAGE_TIME, FFXEngine.stageRank(ordered.first()))
    }

    @Test
    fun ffxEngine_shakeOffsetFormulaAndZeroAmountAreExact() {
        assertEquals(0f, FFXEngine.computeShakeOffset(timeSec = 0.5f, speed = 25f, amount = 0f), 0.0f)
        val nonZero = FFXEngine.computeShakeOffset(timeSec = 0.25f, speed = 20f, amount = 150f)
        assertEquals(kotlin.math.sin(0.25f * 20f) * 1.50f, nonZero, 0.0001f)

        val sonheiShake = LunaFfxMyPack.presets.first { it.id == "pack_sonhei_main_shake" }
        assertEquals(5, sonheiShake.effects.size)

        // Zeroing Twitch amount & Shake amplitude must produce zero move and zero motion blur
        val zeroedNodes = sonheiShake.effects.map { node ->
            when (node.mappedLunaEngine) {
                FfxEngines.TWITCH -> node.withParamUpdated("amount", 0f)
                FfxEngines.SHAKE -> node.withParamUpdated("amplitude", 0f)
                else -> node
            }
        }
        val zeroUniforms = FFXEngine.evaluateFrame(chain = zeroedNodes, timeNorm = 0.4f, tSec = 1.2f)
        assertEquals(0f, zeroUniforms.rawShakeOffsetX, 0.0001f)
        assertEquals(0f, zeroUniforms.rawShakeOffsetY, 0.0001f)
        assertEquals(0f, zeroUniforms.shiftXY[0], 0.0001f)
        assertEquals(0f, zeroUniforms.shiftXY[1], 0.0001f)
        assertEquals(0f, zeroUniforms.motionBlur, 0.0001f)
    }

    @Test
    fun ffxEngine_blurMoCurvesShutterZeroProducesZeroBlurAndUsesHalfScale() {
        assertEquals(0.50f, FFXEngine.MOTION_BLUR_STRENGTH_SCALE, 0.0001f)
        val rev = LunaFfxMyPack.presets.first { it.id == "pack_sonhei_reverse" }
        val bmcNode = rev.effects.first { it.mappedLunaEngine == FfxEngines.BLUR_MO_CURVES }
        val shutterZero = listOf(bmcNode.withParamUpdated("shutter_duration", 0f))
        val uniformsZero = FFXEngine.evaluateFrame(chain = shutterZero, timeNorm = 0.5f, tSec = 1.0f)
        assertEquals(0f, uniformsZero.motionBlur, 0.0001f)

        val uniformsOn = FFXEngine.evaluateFrame(
            chain = listOf(bmcNode.withParamUpdated("shutter_duration", 1.0f)),
            timeNorm = 0.5f,
            tSec = 1.0f,
        )
        assertTrue("Expected subtle directional motion blur > 0 when shutter > 0", uniformsOn.motionBlur > 0f)
        assertTrue("Expected capped subtle blur <= 0.125", uniformsOn.motionBlur <= 0.125f)
    }

    @Test
    fun ffxEngine_twixtorReverseMapsZeroToLastFrame() {
        val rev = LunaFfxMyPack.presets.first { it.id == "pack_sonhei_reverse" }
        assertEquals(4_000L, FFXEngine.computeSourceTimeMs(0L, 4_000L, rev.effects, enableReverse = true))
        assertEquals(0L, FFXEngine.computeSourceTimeMs(4_000L, 4_000L, rev.effects, enableReverse = true))
        assertEquals(1_000L, FFXEngine.computeSourceTimeMs(1_000L, 4_000L, rev.effects, enableReverse = false))
    }

    @Test
    fun enzoSmoothCc_containsAllFiveRealExtractedEffects() {
        val enzo = LunaFfxMyPack.presets.first { it.id == "pack_enzo_smooth_cc" }
        assertEquals(5, enzo.effects.size)
        val names = enzo.effects.map { it.displayName }
        assertTrue(names.any { it.contains("MB LookSuite3") })
        assertTrue(names.any { it.contains("S_Sharpen") })
        assertTrue(names.any { it.contains("Color Gradient") })
        assertTrue(names.any { it.contains("MathOps") })
        assertTrue(names.any { it.contains("Hue Saturation") })
    }

    @Test
    fun ffxApplier_removeClearsFfxChainAndReturnsNeutralPassthrough() {
        val rev = LunaFfxMyPack.presets.first { it.id == "pack_sonhei_reverse" }
        val clip = VideoClipSegment(id = "c1", sourceUriString = "content://video/1")
        val applied = FfxApplier.applyToClip(clip, rev)
        assertTrue(applied.ffxChain.isNotEmpty())
        assertTrue(applied.isReversed)

        val removed = FfxApplier.removeFromClip(applied)
        assertTrue(removed.ffxChain.isEmpty())
        assertEquals(null, removed.ffxPreset)
        assertFalse(removed.isReversed)

        val neutral = FFXEngine.evaluateFrame(removed.ffxPreset, timeNorm = 0.5f, tSec = 1.0f)
        assertTrue(neutral.isNeutralPassthrough)
        assertEquals(1.0f, neutral.zoom, 0.0001f)
        assertEquals(0f, neutral.motionBlur, 0.0001f)
    }

    private fun buildSyntheticRifx(
        effectNames: List<String>,
        fnam: String,
        paramName: String,
        paramValue: Double,
    ): ByteArray {
        val bescBody = ByteArrayOutputStream()
        effectNames.forEach { nm ->
            val u = nm.toByteArray(Charsets.UTF_8)
            val utf8Chunk = chunk("Utf8", u)
            bescBody.write(chunk("tdsn", utf8Chunk))
        }
        effectNames.forEach { nm ->
            val sspcBody = ByteArrayOutputStream()
            val curFnam = if (nm == fnam) fnam else nm
            sspcBody.write(chunk("fnam", chunk("Utf8", curFnam.toByteArray(Charsets.UTF_8))))

            val pard = ByteArray(48)
            val pnBytes = paramName.toByteArray(Charsets.ISO_8859_1)
            System.arraycopy(pnBytes, 0, pard, 16, minOf(pnBytes.size, 31))
            sspcBody.write(listChunk("parT", chunk("pard", pard)))

            val cdat = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putDouble(paramValue).array()
            val tdbs = listChunk("tdbs", chunk("cdat", cdat))
            val tdgp = ByteArrayOutputStream()
            tdgp.write(chunk("tdmn", "$curFnam-0001\u0000".toByteArray(Charsets.ISO_8859_1)))
            tdgp.write(tdbs)
            sspcBody.write(listChunk("tdgp", tdgp.toByteArray()))

            bescBody.write(listChunk("sspc", sspcBody.toByteArray()))
        }
        val rootBody = ByteArrayOutputStream()
        rootBody.write("FaFX".toByteArray(Charsets.ISO_8859_1))
        rootBody.write(listChunk("besc", bescBody.toByteArray()))
        return chunk("RIFX", rootBody.toByteArray())
    }

    private fun chunk(tag: String, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag.toByteArray(Charsets.ISO_8859_1))
        val size = payload.size
        out.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(size).array())
        out.write(payload)
        if (payload.size % 2 == 1 && tag != "RIFX") out.write(0)
        return out.toByteArray()
    }

    private fun listChunk(listType: String, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(listType.toByteArray(Charsets.ISO_8859_1))
        out.write(body)
        return chunk("LIST", out.toByteArray())
    }
}
