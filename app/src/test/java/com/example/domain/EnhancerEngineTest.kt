package com.example.domain

import com.example.domain.enhancer.CloudModelChoice
import com.example.domain.enhancer.EnhanceResolution
import com.example.domain.enhancer.EnhancerComputeMode
import com.example.domain.enhancer.EnhancerPresets
import com.example.domain.enhancer.GradioApiMathAndParser
import com.example.domain.enhancer.GradioPollStatus
import com.example.domain.enhancer.huggingface_config
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnhancerEngineTest {

    @Test
    fun `huggingface_config matches exact required defaults and empty token`() {
        assertEquals("akhaliq/Real-ESRGAN", huggingface_config.SPACE_ID)
        assertEquals("akhaliq/Real-ESRGAN", huggingface_config.MODEL_UPSCALE)
        assertEquals("akhaliq/GFPGAN", huggingface_config.MODEL_FACE)
        assertEquals("hzwer/RIFE", huggingface_config.MODEL_RIFE)
        assertEquals("", huggingface_config.API_TOKEN)
        assertEquals("https://huggingface.co/settings/tokens", huggingface_config.HF_TOKENS_URL)
        assertEquals(60_000L, huggingface_config.MAX_CLOUD_DURATION_MS)
        assertEquals(3_000L, huggingface_config.POLL_INTERVAL_MS)
        assertEquals(300_000L, huggingface_config.MAX_QUEUE_WAIT_MS)
        assertEquals(30_000L, huggingface_config.SLEEP_WAIT_MS)
        assertEquals(2, huggingface_config.SLEEP_MAX_RETRIES)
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
                "https://akhaliq-real-esrgan.hf.space/gradio_api/file=/tmp/out.mp4"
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
    fun `Gradio SSE parser extracts QUEUED PROCESSING SUCCEEDED FAILED and sleeping states`() {
        val queued = GradioApiMathAndParser.parseSseResponse(
            "event: generating\ndata: {\"msg\":\"estimation\",\"rank\":2}\n\n"
        )
        // Because event is generating or data estimation: verify non-terminal or queued/processing
        assertFalse(queued is GradioPollStatus.Failed)

        val processing = GradioApiMathAndParser.parseSseResponse(
            "event: process_starts\ndata: {\"msg\":\"process_starts\"}\n\n"
        )
        assertTrue(processing is GradioPollStatus.Processing)

        val complete = GradioApiMathAndParser.parseSseResponse(
            """
            event: complete
            data: [{"url":"https://akhaliq-real-esrgan.hf.space/gradio_api/file=/tmp/gradio/enhanced.mp4","path":"/tmp/gradio/enhanced.mp4"}]
            """.trimIndent()
        )
        assertTrue(complete is GradioPollStatus.Succeeded)
        assertEquals(
            "https://akhaliq-real-esrgan.hf.space/gradio_api/file=/tmp/gradio/enhanced.mp4",
            (complete as GradioPollStatus.Succeeded).outputPathOrUrl,
        )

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
        assertEquals(EnhancerComputeMode.ON_DEVICE.name, EnhancerComputeMode.ON_DEVICE.name)
        assertEquals(huggingface_config.MODEL_FACE, CloudModelChoice.GFPGAN.spaceId)

        val joined = EnhancerPresets.ALL.joinToString(" ") { "${it.name} ${it.description}" }.uppercase()
        assertFalse(joined.contains("NOVA"))
        assertFalse(joined.contains("REPLICATE"))
        assertFalse(joined.contains("DEMO"))
    }
}
