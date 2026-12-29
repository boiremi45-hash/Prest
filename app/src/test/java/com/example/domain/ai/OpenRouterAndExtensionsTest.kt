@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.example.domain.ai

import com.example.data.model.SpeedMode
import com.example.data.model.SpeedSettings
import com.example.data.model.TimelineSnapshot
import com.example.data.model.VideoClipSegment
import com.example.domain.assistant.AssistantActionKind
import com.example.domain.assistant.AssistantPlanResult
import com.example.domain.assistant.AssistantTimelineContext
import com.example.domain.assistant.LunaAssistantEngine
import com.example.domain.video.ProxyEffectPreviewCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenRouterAndExtensionsTest {

    @Test
    fun openRouterModels_curatedAndLiveParserFilterPaidAndPinAutoFree() {
        val curated = OpenRouterModels.curatedFreeModels
        assertTrue("Expected >= 15 curated free models, got ${curated.size}", curated.size >= 15)
        assertEquals(OpenRouterModels.AUTO_FREE_ID, curated.first().id)

        val payload = """
            {
              "data": [
                {
                  "id": "anthropic/claude-opus-paid",
                  "name": "Claude Paid",
                  "context_length": 200000,
                  "pricing": { "prompt": "0.000015", "completion": "0.000075" }
                },
                {
                  "id": "vendor/zero-cost-model",
                  "name": "Zero Cost Model",
                  "context_length": 64000,
                  "pricing": { "prompt": "0", "completion": "0" }
                },
                {
                  "id": "qwen/qwen3-coder:free",
                  "name": "Qwen3 Coder (free)",
                  "context_length": 262144,
                  "pricing": { "prompt": "0", "completion": "0" }
                },
                {
                  "id": "openrouter/free",
                  "name": "OpenRouter Free",
                  "context_length": 200000,
                  "pricing": { "prompt": "0", "completion": "0" }
                }
              ]
            }
        """.trimIndent()

        val parsed = OpenRouterModels.parseFreeModelsResponse(payload)
        assertEquals(OpenRouterModels.AUTO_FREE_ID, parsed.first().id)
        assertTrue(parsed.none { it.id == "anthropic/claude-opus-paid" })
        assertTrue(parsed.any { it.id == "vendor/zero-cost-model" })
        assertTrue(parsed.any { it.id == "qwen/qwen3-coder:free" })
        assertEquals("openrouter/free", OpenRouterModels.displayLabelFor("openrouter/free", parsed))
    }

    @Test
    fun openRouterClient_validatesConfiguredKey() {
        assertFalse(OpenRouterClient.isConfiguredKey(null))
        assertFalse(OpenRouterClient.isConfiguredKey(""))
        assertFalse(OpenRouterClient.isConfiguredKey("   "))
        assertFalse(OpenRouterClient.isConfiguredKey("MY_OPENROUTER_API_KEY"))
        assertFalse(OpenRouterClient.isConfiguredKey("MY_CUSTOM_KEY"))
        assertFalse(OpenRouterClient.isConfiguredKey("short"))
        assertTrue(OpenRouterClient.isConfiguredKey("sk-or-v1-1234567890abcdef"))
    }

    @Test
    fun proxySignature_respectsIncludeUnmodifiedClipsAndSpeedChanges() {
        val clip = VideoClipSegment(
            id = "c1",
            sourceUriString = "file:///tmp/raw4k.mp4",
            trimStartMs = 0L,
            trimEndMs = 4_000L,
            sourceDurationMs = 4_000L,
        )
        val snap = TimelineSnapshot(clips = listOf(clip), ccEnabled = false)

        val sigOff = ProxyEffectPreviewCache.buildClipEffectSignature(
            clip = clip,
            spanStartMs = 0L,
            allClips = listOf(clip),
            snapshot = snap,
            bypassEffects = false,
            proxyHeight = 540,
            proxyFps = 30,
            includeUnmodifiedClips = false,
        )
        assertNull("Unmodified clip should skip proxy when includeUnmodifiedClips=false", sigOff)

        val sigOn = ProxyEffectPreviewCache.buildClipEffectSignature(
            clip = clip,
            spanStartMs = 0L,
            allClips = listOf(clip),
            snapshot = snap,
            bypassEffects = false,
            proxyHeight = 540,
            proxyFps = 30,
            includeUnmodifiedClips = true,
        )
        assertNotNull("Unmodified clip should produce signature when includeUnmodifiedClips=true", sigOn)

        val fastClip = clip.copy(speed = SpeedSettings(mode = SpeedMode.NORMAL, normalSpeed = 2.0f))
        val sigFast = ProxyEffectPreviewCache.buildClipEffectSignature(
            clip = fastClip,
            spanStartMs = 0L,
            allClips = listOf(fastClip),
            snapshot = snap.copy(clips = listOf(fastClip)),
            bypassEffects = false,
            proxyHeight = 540,
            proxyFps = 30,
            includeUnmodifiedClips = true,
        )
        assertNotNull(sigFast)
        assertNotEquals("Speed change must invalidate proxy cache signature", sigOn, sigFast)
    }

    @Test
    fun assistantEngine_mapsPreRenderPromptLocally() {
        val plan = LunaAssistantEngine.interpretLocally(
            prompt = "Fix lag and pre-render my timeline",
            ctx = AssistantTimelineContext(activeClipHasMedia = true),
        )
        assertTrue(plan is AssistantPlanResult.ActionPlan)
        assertEquals(AssistantActionKind.PRE_RENDER, (plan as AssistantPlanResult.ActionPlan).action.kind)
    }
}
