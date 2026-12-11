package com.example.domain

import com.example.domain.enhancer.CloudModelChoice
import com.example.domain.enhancer.EnhanceQueueStatus
import com.example.domain.enhancer.EnhanceResolution
import com.example.domain.enhancer.EnhancerAppSettings
import com.example.domain.enhancer.EnhancerComputeMode
import com.example.domain.enhancer.EnhancerPresets
import com.example.domain.enhancer.EnhancerVideoProcessor
import com.example.domain.enhancer.GradioApiMathAndParser
import com.example.domain.enhancer.GradioPollStatus
import com.example.domain.enhancer.huggingface_config
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnhancerEngineTest {

    @Test
    fun `huggingface_config matches exact required defaults and empty token`() {
        assertEquals("akhaliq/Real-ESRGAN", huggingface_config.SPACE_ID)
        assertEquals("akhaliq/Real-ESRGAN", huggingface_config.MODEL_UPSCALE)
        assertEquals("qingyunyang/Real-ESRGAN", huggingface_config.FALLBACK_UPSCALE_SPACE)
        assertEquals("akhaliq/GFPGAN", huggingface_config.MODEL_FACE)
        assertEquals("hzwer/RIFE", huggingface_config.MODEL_RIFE)
        assertEquals("", huggingface_config.API_TOKEN)
        assertEquals("https://huggingface.co/settings/tokens", huggingface_config.HF_TOKENS_URL)
        assertEquals(60_000L, huggingface_config.MAX_CLOUD_DURATION_MS)
        assertEquals(3_000L, huggingface_config.POLL_INTERVAL_MS)
        assertEquals(300_000L, huggingface_config.MAX_QUEUE_WAIT_MS)
        assertEquals(5_000L, huggingface_config.WAKE_POLL_INTERVAL_MS)
        assertEquals(120_000L, huggingface_config.WAKE_MAX_WAIT_MS)
        assertEquals(48, huggingface_config.MAX_SHORT_CLIP_FRAMES)
        assertEquals(500L, huggingface_config.LONG_CLIP_SAMPLE_INTERVAL_MS)
    }

    @Test
    fun `maskToken never exposes full token`() {
        assertEquals("hf_****1234", huggingface_config.maskToken("hf_abcdefghij1234"))
        assertEquals("hf_****", huggingface_config.maskToken("hf_12"))
        assertEquals("****9999", huggingface_config.maskToken("customtoken9999"))
        assertEquals("", huggingface_config.maskToken("   "))
    }

    @Test
    fun `resolveSpaceBaseUrl converts slugs and rejects untrusted hosts`() {
        val upscale = huggingface_config.resolveSpaceBaseUrl("akhaliq/Real-ESRGAN")
        assertTrue(upscale.isSuccess)
        assertEquals("https://akhaliq-real-esrgan.hf.space", upscale.getOrNull())

        val fallback = huggingface_config.resolveSpaceBaseUrl(huggingface_config.FALLBACK_UPSCALE_SPACE)
        assertTrue(fallback.isSuccess)
        assertEquals("https://qingyunyang-real-esrgan.hf.space", fallback.getOrNull())

        val hfWebUrl = huggingface_config.resolveSpaceBaseUrl("https://huggingface.co/spaces/akhaliq/GFPGAN")
        assertTrue(hfWebUrl.isSuccess)
        assertEquals("https://akhaliq-gfpgan.hf.space", hfWebUrl.getOrNull())

        assertTrue(huggingface_config.resolveSpaceBaseUrl("http://akhaliq-real-esrgan.hf.space").isFailure)
        assertTrue(huggingface_config.resolveSpaceBaseUrl("https://127.0.0.1/predict").isFailure)
        assertTrue(huggingface_config.resolveSpaceBaseUrl("https://localhost:7860").isFailure)
        assertTrue(huggingface_config.resolveSpaceBaseUrl("https://evil.example.com/spaces/a/b").isFailure)
        assertTrue(huggingface_config.resolveSpaceBaseUrl("https://user@akhaliq-real-esrgan.hf.space").isFailure)
    }

    @Test
    fun `validateHuggingFaceFileUrl validates https hf host`() {
        assertTrue(
            huggingface_config.validateHuggingFaceFileUrl(
                "https://akhaliq-real-esrgan.hf.space/gradio_api/file=/tmp/out.png"
            ).isSuccess
        )
        assertTrue(
            huggingface_config.validateHuggingFaceFileUrl("https://169.254.169.254/latest/meta-data").isFailure
        )
        assertTrue(
            huggingface_config.validateHuggingFaceFileUrl("http://huggingface.co/file.mp4").isFailure
        )
    }

    @Test
    fun `computeCloudFrameTimestampsMs samples short clips up to 48 frames and long clips at 0_5s`() {
        val short24 = EnhancerVideoProcessor.computeCloudFrameTimestampsMs(durationMs = 2_000L, fps = 24)
        assertEquals(48, short24.size)
        assertEquals(0L, short24.first())
        assertTrue(short24.last() <= 2_000L)

        val short60 = EnhancerVideoProcessor.computeCloudFrameTimestampsMs(durationMs = 2_000L, fps = 60)
        assertEquals(48, short60.size)

        val long10s = EnhancerVideoProcessor.computeCloudFrameTimestampsMs(durationMs = 10_000L, fps = 30)
        assertEquals(20, long10s.size)
        assertEquals(0L, long10s[0])
        assertEquals(500L, long10s[1])
        assertEquals(9500L, long10s.last())
    }

    @Test
    fun `parseHubSpaceStage reads runtime stage cleanly`() {
        assertEquals("RUNNING", GradioApiMathAndParser.parseHubSpaceStage("""{"id":"akhaliq/Real-ESRGAN","runtime":{"stage":"RUNNING"}}"""))
        assertEquals("SLEEPING", GradioApiMathAndParser.parseHubSpaceStage("""{"runtime":{"stage":"sleeping"}}"""))
        assertEquals("BUILDING", GradioApiMathAndParser.parseHubSpaceStage("""{"stage":"BUILDING"}"""))
        assertEquals("RUNTIME_ERROR", GradioApiMathAndParser.parseHubSpaceStage("""{"runtime":{"stage":"RUNTIME_ERROR"}}"""))
        assertEquals("UNKNOWN", GradioApiMathAndParser.parseHubSpaceStage("not-json"))
    }

    @Test
    fun `parseGradioEndpointPlan extracts endpoint name and parameter defaults`() {
        val sampleInfo = """
            {
              "named_endpoints": {
                "/inference": {
                  "parameters": [
                    {"parameter_name": "img", "component": "Image", "parameter_has_default": false, "parameter_default": null},
                    {"parameter_name": "version", "component": "Radio", "parameter_has_default": true, "parameter_default": "General"},
                    {"parameter_name": "scale", "component": "Slider", "parameter_has_default": true, "parameter_default": 4}
                  ]
                }
              }
            }
        """.trimIndent()

        val plan = GradioApiMathAndParser.parseGradioEndpointPlan(sampleInfo)
        assertNotNull(plan)
        assertEquals("inference", plan!!.endpointName)
        assertEquals(3, plan.params.size)
        assertEquals("img", plan.params[0].name)
        assertEquals("General", plan.params[1].defaultValueText)
        assertTrue(plan.params[1].isStringDefault)
        assertEquals(4.0, plan.params[2].defaultNumber)
    }

    @Test
    fun `formatCloudError always prefixes Cloud Error once`() {
        assertEquals("Cloud Error: Space is sleeping", GradioApiMathAndParser.formatCloudError("Space is sleeping"))
        assertEquals("Cloud Error: Quota exceeded", GradioApiMathAndParser.formatCloudError("Cloud Error: Quota exceeded"))
        assertEquals("Cloud Error: Unknown Hugging Face error", GradioApiMathAndParser.formatCloudError("  "))
    }

    @Test
    fun `Gradio SSE parser extracts QUEUED PROCESSING SUCCEEDED FAILED base64 and sleeping states`() {
        val queued = GradioApiMathAndParser.parseSseResponse(
            "event: generating\ndata: {\"msg\":\"estimation\",\"rank\":2}\n\n"
        )
        assertFalse(queued is GradioPollStatus.Failed)

        val processing = GradioApiMathAndParser.parseSseResponse(
            "event: process_starts\ndata: {\"msg\":\"process_starts\"}\n\n"
        )
        assertTrue(processing is GradioPollStatus.Processing)

        val complete = GradioApiMathAndParser.parseSseResponse(
            """
            event: complete
            data: [{"url":"https://akhaliq-real-esrgan.hf.space/gradio_api/file=/tmp/gradio/enhanced.png","path":"/tmp/gradio/enhanced.png"}]
            """.trimIndent()
        )
        assertTrue(complete is GradioPollStatus.Succeeded)
        assertEquals(
            "https://akhaliq-real-esrgan.hf.space/gradio_api/file=/tmp/gradio/enhanced.png",
            (complete as GradioPollStatus.Succeeded).outputPathOrUrl,
        )

        val base64Complete = GradioApiMathAndParser.parseSseResponse(
            """
            event: complete
            data: ["data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJ"]
            """.trimIndent()
        )
        assertTrue(base64Complete is GradioPollStatus.Succeeded)
        assertTrue((base64Complete as GradioPollStatus.Succeeded).outputPathOrUrl.startsWith("data:image/png;base64,"))

        val failed = GradioApiMathAndParser.parseSseResponse(
            "event: error\ndata: {\"message\":\"GPU quota exceeded\"}\n\n"
        )
        assertTrue(failed is GradioPollStatus.Failed)
        assertEquals("GPU quota exceeded", (failed as GradioPollStatus.Failed).reason)

        assertTrue(GradioApiMathAndParser.isSleepingResponse(503, ""))
        assertTrue(GradioApiMathAndParser.isSleepingResponse(200, "Space is sleeping right now"))
    }

    @Test
    fun `transfer byte progress calculation uses real byte ratios`() {
        assertEquals(0, GradioApiMathAndParser.computeTransferPercent(0L, 1000L))
        assertEquals(42, GradioApiMathAndParser.computeTransferPercent(420L, 1000L))
        assertEquals(100, GradioApiMathAndParser.computeTransferPercent(1000L, 1000L))
        assertEquals(0, GradioApiMathAndParser.computeTransferPercent(50L, 0L))
    }

    @Test
    fun `presets match LUNA Enhancer specification and contain zero banned branding`() {
        assertEquals(4, EnhancerPresets.ALL.size)
        val names = EnhancerPresets.ALL.map { it.name }
        assertEquals(
            listOf("Quick Enhance", "Restore Old Video", "4K Ultra", "Social Media Sharp"),
            names,
        )
        assertEquals(4, EnhanceResolution.K4.realEsrganScale)
        assertEquals(2, EnhanceResolution.P1080.realEsrganScale)
        assertEquals("ON-DEVICE", EnhancerComputeMode.ON_DEVICE.label)
        assertEquals("WAKING HF SPACE", EnhanceQueueStatus.WAKING_SPACE.displayLabel)
        assertEquals("EXTRACTING FRAMES", EnhanceQueueStatus.EXTRACTING_FRAMES.displayLabel)
        assertEquals(huggingface_config.MODEL_FACE, CloudModelChoice.GFPGAN.spaceId)

        val joined = EnhancerPresets.ALL.joinToString(" ") { "${it.name} ${it.description}" }.uppercase()
        assertFalse(joined.contains("NOVA"))
        assertFalse(joined.contains("REPLICATE"))
        assertFalse(joined.contains("DEMO"))
    }

    @Test
    fun `EnhancerAppSettings controls Christmas animated video vs static first frame fallback`() {
        val defaults = EnhancerAppSettings()
        assertTrue(defaults.christmasThemeEnabled)
        assertTrue(defaults.animatedBackgroundEnabled)
        assertFalse(defaults.reduceMotionEnabled)
        assertTrue(defaults.showOpeningAnimation)
        assertTrue(defaults.shouldPlayAnimatedChristmasVideo())
        assertFalse(defaults.shouldShowStaticChristmasFrame())

        val animatedOff = defaults.copy(animatedBackgroundEnabled = false)
        assertFalse(animatedOff.shouldPlayAnimatedChristmasVideo())
        assertTrue(animatedOff.shouldShowStaticChristmasFrame())

        val reduceMotionOn = defaults.copy(reduceMotionEnabled = true)
        assertFalse(reduceMotionOn.shouldPlayAnimatedChristmasVideo())
        assertTrue(reduceMotionOn.shouldShowStaticChristmasFrame())

        val themeOff = defaults.copy(christmasThemeEnabled = false)
        assertFalse(themeOff.shouldPlayAnimatedChristmasVideo())
        assertFalse(themeOff.shouldShowStaticChristmasFrame())

        val openingOff = defaults.copy(showOpeningAnimation = false)
        assertFalse(openingOff.showOpeningAnimation)

        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val custom = EnhancerAppSettings(
            christmasThemeEnabled = false,
            animatedBackgroundEnabled = false,
            reduceMotionEnabled = true,
            showOpeningAnimation = false,
        )
        val decoded = json.decodeFromString(
            EnhancerAppSettings.serializer(),
            json.encodeToString(EnhancerAppSettings.serializer(), custom),
        )
        assertEquals(custom, decoded)
    }
}
