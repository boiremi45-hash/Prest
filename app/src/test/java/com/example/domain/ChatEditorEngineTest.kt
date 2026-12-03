package com.example.domain

import com.example.domain.chateditor.AttachedClipInfo
import com.example.domain.chateditor.AttachedMusicInfo
import com.example.domain.chateditor.CaptionStyle
import com.example.domain.chateditor.ChatEditorPresets
import com.example.domain.chateditor.EditRecipe
import com.example.domain.chateditor.LunaChatAiBrain
import com.example.domain.chateditor.LunaRecipeCompiler
import com.example.domain.chateditor.ShakeIntensity
import com.example.domain.chateditor.SyncMode
import com.example.domain.enhancer.SecureTokenStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatEditorEngineTest {

    private val sampleLongClip = AttachedClipInfo(
        id = "clip_long",
        uriString = "file:///tmp/match_15s.mp4",
        displayName = "Messi_Match.mp4",
        durationMs = 15_000L,
        width = 1080,
        height = 1920,
    )

    private val sampleMultiClips = listOf(
        AttachedClipInfo(id = "c1", uriString = "file:///tmp/c1.mp4", displayName = "Goal1.mp4", durationMs = 3_000L, width = 1080, height = 1920),
        AttachedClipInfo(id = "c2", uriString = "file:///tmp/c2.mp4", displayName = "Skill2.mp4", durationMs = 2_400L, width = 1080, height = 1920),
        AttachedClipInfo(id = "c3", uriString = "file:///tmp/c3.mp4", displayName = "Celeb3.mp4", durationMs = 2_800L, width = 1080, height = 1920),
    )

    @Test
    fun `parses arbitrary Gemini JSON cleanly and enforces no shake constraint`() {
        val rawJson = """
            ```json
            {
              "style_name": "Sad Messi Dark Fade",
              "cut_duration": 0.4,
              "effects": ["shake", "fade", "transitions"],
              "cc": "dark_moody",
              "shake_intensity": "medium",
              "sync": "smooth",
              "captions": "top_small",
              "caption_text": "MESSI",
              "export": "4K UHD"
            }
            ```
        """.trimIndent()

        val parsed = LunaChatAiBrain.parseAndNormalizeRecipeJson(
            rawJsonText = rawJson,
            userPrompt = "Sad Messi edit, slow, soft fade, dark CC, no shake",
        )

        assertEquals(ShakeIntensity.NONE, parsed.shakeIntensity)
        assertFalse(parsed.effects.contains(EditRecipe.EFFECT_SHAKE))
        assertTrue(parsed.effects.contains(EditRecipe.EFFECT_FADE))
        assertTrue(parsed.cutDurationSec >= 0.9f)
        assertEquals("dark_moody", parsed.cc)
        assertEquals(CaptionStyle.TOP_SMALL, parsed.captions)
    }

    @Test
    fun `fallback local engine distinguishes diverse styles without hardcoding one style`() {
        val neymar = LunaChatAiBrain.interpretWithoutKeyOrFallback(
            userPrompt = "Make Neymar velocity edit, hard shake, cinematic CC, 4K",
            previousRecipe = null,
            clips = listOf(sampleLongClip),
        )
        assertEquals(ShakeIntensity.HARD, neymar.shakeIntensity)
        assertTrue(neymar.effects.contains(EditRecipe.EFFECT_SPEED_RAMP))
        assertEquals("cinematic_warm", neymar.cc)

        val messiSad = LunaChatAiBrain.interpretWithoutKeyOrFallback(
            userPrompt = "Sad Messi edit, slow, soft fade, dark CC, no shake",
            previousRecipe = null,
            clips = listOf(sampleLongClip),
        )
        assertEquals(ShakeIntensity.NONE, messiSad.shakeIntensity)
        assertFalse(messiSad.effects.contains(EditRecipe.EFFECT_SHAKE))
        assertTrue(messiSad.cutDurationSec >= 1.0f)
        assertEquals("dark_moody", messiSad.cc)

        val ronaldoAura = LunaChatAiBrain.interpretWithoutKeyOrFallback(
            userPrompt = "Ronaldo aura edit, glitch, hard zoom",
            previousRecipe = null,
            clips = listOf(sampleLongClip),
        )
        assertTrue(ronaldoAura.effects.contains(EditRecipe.EFFECT_GLITCH))
        assertTrue(ronaldoAura.effects.contains(EditRecipe.EFFECT_ZOOM))
    }

    @Test
    fun `follow up chat updates only requested parameters and keeps others intact`() {
        val initial = EditRecipe(
            styleName = "Ronaldo Aura Edit",
            cutDurationSec = 0.50f,
            effects = listOf(EditRecipe.EFFECT_GLITCH, EditRecipe.EFFECT_ZOOM, EditRecipe.EFFECT_SHAKE),
            cc = "neon_night",
            shakeIntensity = ShakeIntensity.LOW,
            sync = SyncMode.BEAT_SYNC,
            captions = CaptionStyle.TOP_SMALL,
            captionText = "CR7",
            exportQuality = "4K UHD",
        )

        val stronger = LunaChatAiBrain.applyFollowUpTweaks(initial, "Make shake stronger")
        assertEquals(ShakeIntensity.MEDIUM, stronger.shakeIntensity)
        assertTrue(stronger.effects.contains(EditRecipe.EFFECT_GLITCH))
        assertEquals("neon_night", stronger.cc)
        assertEquals("CR7", stronger.captionText)

        val noGlitch = LunaChatAiBrain.applyFollowUpTweaks(stronger, "Remove glitch")
        assertFalse(noGlitch.effects.contains(EditRecipe.EFFECT_GLITCH))
        assertTrue(noGlitch.effects.contains(EditRecipe.EFFECT_ZOOM))
        assertEquals(ShakeIntensity.MEDIUM, noGlitch.shakeIntensity)

        val darkerCc = LunaChatAiBrain.applyFollowUpTweaks(noGlitch, "Make CC darker")
        assertEquals("dark_moody", darkerCc.cc)
        assertEquals(ShakeIntensity.MEDIUM, darkerCc.shakeIntensity)
    }

    @Test
    fun `compiler slices single long clip cleanly and enforces zero shake when NONE`() {
        val sadRecipe = EditRecipe(
            styleName = "Sad Messi Dark Fade",
            cutDurationSec = 1.2f,
            effects = listOf(EditRecipe.EFFECT_FADE, EditRecipe.EFFECT_TRANSITIONS),
            cc = "dark_moody",
            shakeIntensity = ShakeIntensity.NONE,
            sync = SyncMode.SMOOTH,
            captions = CaptionStyle.NONE,
            exportQuality = "4K UHD",
        )

        val compiled = LunaRecipeCompiler.compile(
            recipe = sadRecipe,
            clips = listOf(sampleLongClip),
        )

        assertTrue(compiled.snapshot.clips.size >= 4)
        assertTrue(compiled.snapshot.effectLayers.none { it.shaderKey == "kinetic_shake" })
        assertTrue(compiled.snapshot.effectLayers.any { it.shaderKey == "luma_fade" })
        assertTrue(compiled.snapshot.textTracks.isEmpty())
        assertTrue(compiled.reverseCandidateClipIds.isEmpty())
        assertTrue(compiled.snapshot.ccEnabled)
    }

    @Test
    fun `compiler builds multi clip velocity edit with reverse glitch captions and music`() {
        val hypeRecipe = EditRecipe(
            styleName = "Neymar Velocity Master",
            cutDurationSec = 0.5f,
            effects = listOf(
                EditRecipe.EFFECT_SHAKE,
                EditRecipe.EFFECT_MOTION_BLUR,
                EditRecipe.EFFECT_SPEED_RAMP,
                EditRecipe.EFFECT_ZOOM,
                EditRecipe.EFFECT_REVERSE,
                EditRecipe.EFFECT_GLITCH,
                EditRecipe.EFFECT_FLASH,
                EditRecipe.EFFECT_TRANSITIONS,
            ),
            cc = "cinematic_warm",
            shakeIntensity = ShakeIntensity.HARD,
            sync = SyncMode.BEAT_SYNC,
            captions = CaptionStyle.BIG_TIKTOK,
            captionText = "NEYMAR JR",
            exportQuality = "4K UHD",
        )
        val music = AttachedMusicInfo(
            uriString = "file:///tmp/phonk.mp3",
            title = "Phonk Beat",
            durationMs = 20_000L,
        )

        val compiled = LunaRecipeCompiler.compile(
            recipe = hypeRecipe,
            clips = sampleMultiClips,
            music = music,
        )

        assertEquals(3, compiled.snapshot.clips.size)
        assertEquals(2, compiled.snapshot.transitions.size)
        assertTrue(compiled.reverseCandidateClipIds.isNotEmpty())
        assertTrue(compiled.snapshot.effectLayers.any { it.shaderKey == "kinetic_shake" })
        assertTrue(compiled.snapshot.effectLayers.any { it.shaderKey == "radial_blur" })
        assertTrue(compiled.snapshot.effectLayers.any { it.shaderKey == "tracking_glitch" || it.shaderKey == "chromatic_split" })
        assertTrue(compiled.snapshot.effectLayers.any { it.shaderKey == "audio_beat_flash" })
        assertEquals(1, compiled.snapshot.textTracks.size)
        assertEquals("NEYMAR JR", compiled.snapshot.textTracks.first().text)
        assertEquals(1, compiled.snapshot.audioTracks.size)
    }

    @Test
    fun `three basic presets and api key masking work safely`() {
        assertEquals(3, ChatEditorPresets.threeBasicPresets.size)
        assertEquals("AIza****1234", SecureTokenStore.maskApiKey("AIzaSyABCDEFG1234"))
        assertEquals("", SecureTokenStore.maskApiKey("   "))
    }

    @Test
    fun `gemini primary model and fallback chain try 3_5 then 3 then 2_0`() {
        assertEquals("gemini-3.5-flash-lite", LunaChatAiBrain.MODEL_ID)
        assertEquals(
            listOf("gemini-3.5-flash-lite", "gemini-3-flash", "gemini-2.0-flash"),
            LunaChatAiBrain.MODEL_FALLBACK_ORDER,
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent",
            LunaChatAiBrain.endpointForModel(LunaChatAiBrain.MODEL_ID),
        )

        val tried = mutableListOf<String>()
        val fallbackResult = LunaChatAiBrain.executeWithModelFallback { modelId ->
            tried += modelId
            when (modelId) {
                "gemini-3.5-flash-lite" -> 404 to Result.failure(IllegalStateException("model not found"))
                "gemini-3-flash" -> 503 to Result.failure(IllegalStateException("temporarily busy"))
                else -> 200 to Result.success("Connected to Gemini ✅")
            }
        }
        assertEquals(listOf("gemini-3.5-flash-lite", "gemini-3-flash", "gemini-2.0-flash"), tried)
        assertEquals("Connected to Gemini ✅", fallbackResult.getOrNull())

        val authStopTried = mutableListOf<String>()
        val authFail = LunaChatAiBrain.executeWithModelFallback<String> { modelId ->
            authStopTried += modelId
            401 to Result.failure(IllegalStateException("API key invalid"))
        }
        assertEquals(listOf("gemini-3.5-flash-lite"), authStopTried)
        assertTrue(authFail.isFailure)
    }
}
