package com.example.domain

import com.example.domain.assistant.AssistantActionKind
import com.example.domain.assistant.AssistantPlanResult
import com.example.domain.assistant.AssistantTimelineContext
import com.example.domain.assistant.LunaAssistantEngine
import com.example.domain.enhancer.EnhanceResolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LunaAssistantEngineTest {

    private val sampleCtx = AssistantTimelineContext(
        clipCount = 1,
        activeClipId = "clip_1",
        activeClipName = "MatchGoal.mp4",
        activeClipHasMedia = true,
        activeClipSourceUri = "file:///tmp/goal.mp4",
        activeClipWidth = 1080,
        activeClipHeight = 1920,
        activeClipStartMs = 0L,
        activeClipEndMs = 8_000L,
        totalDurationMs = 8_000L,
        playheadMs = 1_500L,
    )

    @Test
    fun `shake without time bounds prompts user with range and intensity sliders`() {
        val result = LunaAssistantEngine.interpretLocally("add shake", sampleCtx)
        assertTrue(result is AssistantPlanResult.ActionPlan)
        val plan = result as AssistantPlanResult.ActionPlan
        assertEquals(AssistantActionKind.SHAKE, plan.action.kind)
        assertEquals("kinetic_shake", plan.action.shaderKey)
        assertTrue(plan.shouldAskBeforeApplying)
        assertTrue(plan.action.needsTimeRangePrompt)
    }

    @Test
    fun `shake with explicit time range and percent applies directly`() {
        val result = LunaAssistantEngine.interpretLocally("add hard shake from 1s to 3s at 85%", sampleCtx)
        assertTrue(result is AssistantPlanResult.ActionPlan)
        val plan = result as AssistantPlanResult.ActionPlan
        assertEquals(AssistantActionKind.SHAKE, plan.action.kind)
        assertFalse(plan.shouldAskBeforeApplying)
        assertEquals(1_000L, plan.action.startMs)
        assertEquals(3_000L, plan.action.endMs)
        assertEquals(0.85f, plan.action.intensity, 0.01f)
    }

    @Test
    fun `reverse prompt maps to true reverse action`() {
        val result = LunaAssistantEngine.interpretLocally("reverse clip", sampleCtx)
        assertTrue(result is AssistantPlanResult.ActionPlan)
        val plan = result as AssistantPlanResult.ActionPlan
        assertEquals(AssistantActionKind.REVERSE, plan.action.kind)
        assertFalse(plan.shouldAskBeforeApplying)
    }

    @Test
    fun `speed prompt parses numeric multiplier and applies cleanly`() {
        val result = LunaAssistantEngine.interpretLocally("make speed 0.5x", sampleCtx)
        assertTrue(result is AssistantPlanResult.ActionPlan)
        val plan = result as AssistantPlanResult.ActionPlan
        assertEquals(AssistantActionKind.SPEED, plan.action.kind)
        assertEquals(0.5f, plan.action.speedMultiplier, 0.01f)
        assertFalse(plan.shouldAskBeforeApplying)
    }

    @Test
    fun `transition on single clip offers split at playhead and transition config`() {
        val result = LunaAssistantEngine.interpretLocally("add transition", sampleCtx)
        assertTrue(result is AssistantPlanResult.ActionPlan)
        val plan = result as AssistantPlanResult.ActionPlan
        assertEquals(AssistantActionKind.TRANSITION, plan.action.kind)
        assertTrue(plan.action.needsSplitForTransition)
        assertTrue(plan.shouldAskBeforeApplying)
    }

    @Test
    fun `upscale 4k resolves immediately to K4 transformer target`() {
        val result = LunaAssistantEngine.interpretLocally("upscale to 4k", sampleCtx)
        assertTrue(result is AssistantPlanResult.ActionPlan)
        val plan = result as AssistantPlanResult.ActionPlan
        assertEquals(AssistantActionKind.UPSCALE, plan.action.kind)
        assertEquals(EnhanceResolution.K4, plan.action.upscaleResolution)
        assertFalse(plan.shouldAskBeforeApplying)
    }

    @Test
    fun `upscale without resolution asks target resolution`() {
        val result = LunaAssistantEngine.interpretLocally("upscale video", sampleCtx)
        assertTrue(result is AssistantPlanResult.ActionPlan)
        val plan = result as AssistantPlanResult.ActionPlan
        assertEquals(AssistantActionKind.UPSCALE, plan.action.kind)
        assertTrue(plan.shouldAskBeforeApplying)
    }

    @Test
    fun `unsupported effect returns not available yet with 3 real closest tools`() {
        val result = LunaAssistantEngine.interpretLocally("add 3d camera tracking", sampleCtx)
        assertTrue(result is AssistantPlanResult.NotAvailable)
        val notAvail = result as AssistantPlanResult.NotAvailable
        assertTrue(notAvail.replyText.lowercase().contains("not available yet"))
        assertEquals(3, notAvail.suggestions.size)
        assertTrue(notAvail.suggestions.all { it.title.isNotBlank() })
    }
}
