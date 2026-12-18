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
import com.example.domain.cc.XmlCcApplier
import com.example.domain.cc.XmlCcParser
import com.example.domain.video.CompositeLayerTemplate
import com.example.domain.video.DynamicEffectExtension
import com.example.domain.video.DynamicEffectMode
import com.example.domain.video.GlslShaderValidator
import com.example.domain.video.LunaDynamicEffectRegistry
import com.example.domain.video.ProxyEffectPreviewCache
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OpenRouterAndExtensionsTest {

    @Before
    fun setUp() {
        LunaDynamicEffectRegistry.resetForTest()
    }

    @After
    fun tearDown() {
        LunaDynamicEffectRegistry.resetForTest()
    }

    @Test
    fun glslValidator_acceptsValidBoundedShaderAndUnwrapsMain() {
        val validBody = """
            vec2 offset = vec2(sin(uv.y * 12.0 + uTimeSec * 4.0) * 0.01 * fxI, 0.0);
            vec3 acc = vec3(0.0);
            for (int i = 0; i < 6; i++) {
                float fi = float(i) / 6.0;
                acc += sampleTex(uv + offset * fi).rgb;
            }
            color = mix(color, acc / 6.0, fxI);
        """.trimIndent()

        val res = GlslShaderValidator.validateBody(validBody)
        assertTrue("Expected valid GLSL snippet, got: ${res.exceptionOrNull()?.message}", res.isSuccess)

        val wrapped = "void main() {\n    color = mix(color, 1.0 - color, fxI);\n}"
        val wrappedRes = GlslShaderValidator.validateBody(wrapped)
        assertTrue("Expected wrapped void main() snippet to unwrap", wrappedRes.isSuccess)
        assertFalse(wrappedRes.getOrThrow().contains("void main"))

        val fullShader = GlslShaderValidator.buildFragmentShader(wrappedRes.getOrThrow())
        assertTrue(fullShader.contains("precision mediump float;"))
        assertTrue(fullShader.contains("gl_FragColor"))
    }

    @Test
    fun glslValidator_rejectsUnsafeOrMalformedSnippets() {
        val badCases = listOf(
            "" to "empty",
            "while (true) { color = vec3(1.0); }" to "while loop",
            "do { color = vec3(0.0); } while (false);" to "do loop",
            "#include <foo>\ncolor = vec3(1.0);" to "preprocessor",
            "uniform float uHack;\ncolor = vec3(uHack);" to "uniform declaration",
            "gl_FragColor = vec4(1.0);" to "direct gl_FragColor",
            "for (int i = 0; i < 100; i++) { color *= 0.99; }" to "loop > 24",
            "int n = 4;\nfor (int i = 0; i < n; i++) { color *= 0.9; }" to "variable loop bound",
            "for (int i = 0; i < 5; i--) { color *= 0.9; }" to "diverging loop",
            "color = vec3(1.0, 0.0, 0.0;" to "unbalanced paren",
            "color = vec3(1.0); }" to "unbalanced brace",
            "float unused = sin(uTimeSec);" to "no output assignment",
            "color = vec3(1.0);\n" + " ".repeat(GlslShaderValidator.MAX_BODY_CHARS + 10) + "color *= 0.5;" to "too long",
        )
        for ((snippet, label) in badCases) {
            val res = GlslShaderValidator.validateBody(snippet)
            assertTrue("Expected rejection for $label", res.isFailure)
        }
    }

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
    fun aiXmlInterpreter_parsesThinkAndFencesAndDowngradesUnsafeGlsl() {
        val raw = """
            <think>Analyzing Alight Motion XML with custom ripple effect and unsafe test shader.</think>
            ```json
            {
              "presetName": "Cyber Prism CC",
              "summary": "Cool crisp contrast with custom prism wave shader.",
              "ccAdjustments": {
                "contrast": 0.25,
                "saturation": 18,
                "exposure": 0.1
              },
              "speedMultiplier": 0.5,
              "transform": {
                "zoomPercent": 115,
                "rotateDeg": 4
              },
              "newExtensions": [
                {
                  "id": "prism_wave",
                  "name": "Prism Wave",
                  "matchedXmlIds": ["com.alightcreative.effects.prismwave"],
                  "mode": "CUSTOM_GLSL",
                  "glslBody": "vec2 p = uv + vec2(sin(uv.y * 10.0) * 0.01 * fxI, 0.0); color = vec3(sampleTex(p + vec2(0.004, 0.0)).r, sampleTex(p).g, sampleTex(p - vec2(0.004, 0.0)).b);",
                  "fallbackShaderKey": "wave_warp",
                  "defaultIntensity": 0.8
                },
                {
                  "id": "bad_loop_fx",
                  "name": "Bad Loop",
                  "matchedXmlIds": ["com.test.badloop"],
                  "mode": "CUSTOM_GLSL",
                  "glslBody": "while (true) { color = vec3(1.0); }",
                  "fallbackShaderKey": "swirl"
                }
              ],
              "effectLayers": [
                { "shaderKey": "wave_warp", "name": "Wave Warp", "startMs": 0, "endMs": 2000, "intensity": 0.6 }
              ],
              "limitations": ["3D camera depth approximated in 2D"]
            }
            ```
        """.trimIndent()

        val result = AiXmlPresetInterpreter.parseModelJson(
            rawModelText = raw,
            fileName = "cyber_prism.xml",
            modelUsed = "deepseek/deepseek-r1-0528:free",
            clipDurationMs = 4_000L,
        )

        assertEquals("Cyber Prism CC", result.presetName)
        assertEquals(0.25f, result.ccAdjustments["contrast"] ?: 0f, 0.001f)
        assertEquals(0.5f, result.speedMultiplier ?: 0f, 0.001f)
        assertEquals(115f, result.transform?.zoomPercent ?: 0f, 0.001f)
        assertEquals(1, result.limitations.size)
        assertEquals(2, result.newExtensions.size)

        val prism = result.newExtensions.first { it.id == "prism_wave" }
        assertEquals(DynamicEffectMode.CUSTOM_GLSL, prism.mode)
        assertNull(prism.validationNote)

        val bad = result.newExtensions.first { it.id == "bad_loop_fx" }
        assertEquals(DynamicEffectMode.COMPOSITE, bad.mode)
        assertNotNull(bad.validationNote)
        assertEquals("swirl", bad.compositeLayers.first().shaderKey)

        // Auto-appended newly created extensions missing from effectLayers
        assertTrue(result.effectLayers.any { it.shaderKey == "wave_warp" })
        assertTrue(result.effectLayers.any { it.shaderKey == "ext:prism_wave" })
        assertTrue(result.effectLayers.any { it.shaderKey == "ext:bad_loop_fx" })
    }

    @Test
    fun registryAndXmlParserApplier_resolveInstalledExtensionsAutomatically() {
        val ext = DynamicEffectExtension(
            id = "halftone_glow",
            name = "Halftone Glow",
            matchedXmlIds = listOf("com.alightcreative.effects.customhalftone"),
            mode = DynamicEffectMode.COMPOSITE,
            compositeLayers = listOf(CompositeLayerTemplate(shaderKey = "pixelate", intensity = 0.6f)),
            defaultIntensity = 0.7f,
        )
        LunaDynamicEffectRegistry.registerExtension(ext)
        assertNotNull(LunaDynamicEffectRegistry.findByShaderKey("ext:halftone_glow"))
        assertNotNull(LunaDynamicEffectRegistry.findByXmlEffectId("com.alightcreative.effects.customhalftone"))

        val xml = """
            <scene title="Custom Ext Look" durationMs="3000" width="1080" height="1920">
              <layer type="video" name="Clip 1">
                <effects>
                  <effect id="com.alightcreative.effects.customhalftone" enabled="true" />
                </effects>
              </layer>
            </scene>
        """.trimIndent()

        val parsed = XmlCcParser.parseAlightMotionDocument("custom_ext.xml", xml)
        assertNotNull(parsed)
        assertTrue("Expected valid edits when matching extension is installed", parsed!!.hasAnyValidEdits)
        assertTrue("Expected no skipped effects, got: ${parsed.skippedEffects}", parsed.skippedEffects.isEmpty())

        val clip = VideoClipSegment(id = "c1", sourceUriString = "file:///tmp/test.mp4", trimStartMs = 0L, trimEndMs = 3_000L, sourceDurationMs = 3_000L)
        val snap = TimelineSnapshot(clips = listOf(clip))
        val applied = XmlCcApplier.apply(snap, "c1", parsed)
        assertTrue(applied.success)
        val extLayer = applied.updatedSnapshot?.effectLayers?.firstOrNull { it.shaderKey == "ext:halftone_glow" }
        assertNotNull("Expected XmlCcApplier to emit ext:halftone_glow VideoEffectLayer", extLayer)
        assertEquals(0.7f, extLayer!!.intensity, 0.001f)

        LunaDynamicEffectRegistry.removeExtension("halftone_glow")
        assertNull(LunaDynamicEffectRegistry.findByShaderKey("ext:halftone_glow"))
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
