package com.example.domain.video

import android.content.Context
import android.opengl.GLES20
import android.util.Log
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.example.data.model.isTimelineItemActiveAt
import kotlin.math.abs

/**
 * Media3 [GlEffect] that executes a validated AI-registered [DynamicEffectExtension] custom
 * GLSL ES 2.0 fragment shader in both live preview and MP4 export.
 *
 * If shader compilation or a frame draw fails on a device GPU, it logs a warning and gracefully
 * renders passthrough without crashing playback or export.
 */
@UnstableApi
class DynamicCustomGlEffect(
    private val extension: DynamicEffectExtension,
    private val layerId: String,
    private val paramsProvider: () -> LunaShaderParams,
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        val validated = GlslShaderValidator.validateBody(extension.glslBody)
        if (validated.isFailure) {
            return LunaChainGlEffect(
                layerId = layerId,
                paramsProvider = {
                    val base = paramsProvider()
                    base.copy(
                        effectLayers = base.effectLayers.map { fx ->
                            if (fx.id == layerId) fx.copy(shaderKey = extension.fallbackShaderKey) else fx
                        }
                    )
                },
            ).toGlShaderProgram(context, useHdr)
        }
        return DynamicCustomShaderProgram(
            useHdr = useHdr,
            extension = extension,
            fragmentShader = GlslShaderValidator.buildFragmentShader(validated.getOrThrow()),
            layerId = layerId,
            paramsProvider = paramsProvider,
        )
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false
}

@UnstableApi
private class DynamicCustomShaderProgram(
    useHdr: Boolean,
    private val extension: DynamicEffectExtension,
    private val fragmentShader: String,
    private val layerId: String,
    private val paramsProvider: () -> LunaShaderParams,
) : BaseGlShaderProgram(useHdr, 1) {

    private var glProgram: GlProgram? = null
    private var passthroughProgram: GlProgram? = null
    private var compileFailed = false
    private var width = 1
    private var height = 1
    private var frameCounter = 0

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        width = inputWidth.coerceAtLeast(1)
        height = inputHeight.coerceAtLeast(1)
        if (passthroughProgram == null) {
            runCatching {
                passthroughProgram = GlProgram(VERTEX_SHADER, PASSTHROUGH_FRAGMENT_SHADER).apply {
                    setBufferAttribute(
                        "aFramePosition",
                        GlUtil.getNormalizedCoordinateBounds(),
                        GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
                    )
                }
            }
        }
        if (glProgram == null && !compileFailed) {
            try {
                glProgram = GlProgram(VERTEX_SHADER, fragmentShader).apply {
                    setBufferAttribute(
                        "aFramePosition",
                        GlUtil.getNormalizedCoordinateBounds(),
                        GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
                    )
                }
            } catch (e: Throwable) {
                compileFailed = true
                glProgram = null
                runCatching {
                    Log.w(TAG, "Custom shader '${extension.id}' failed to compile on GPU; using passthrough: ${e.message}")
                }
                ExportEffectWarningTracker.recordSkippedEffect(extension.name)
            }
        }
        return Size(width, height)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        frameCounter++
        val program = glProgram
        if (program == null) {
            drawPassthrough(inputTexId)
            return
        }
        val params = paramsProvider()
        val speedScale = params.previewSpeedFactor.coerceIn(0.1f, 20f).toDouble()
        val effectiveTimeUs = (presentationTimeUs.toDouble() / speedScale).toLong().coerceAtLeast(0L)
        val timeMs = (effectiveTimeUs / 1_000L).coerceAtLeast(0L)
        val timelineMs = (timeMs + params.timelineOffsetMs).coerceAtLeast(0L)
        val tSec = (effectiveTimeUs / 1_000_000.0).toFloat()

        val layer = if (params.bypass) {
            null
        } else {
            params.effectLayers.firstOrNull { it.id == layerId }?.takeIf { fx ->
                fx.isEnabled && run {
                    val hasNextContiguous = params.effectLayers.any { other ->
                        other.id != fx.id && abs(other.startMs - fx.endMs) <= 20L
                    }
                    isTimelineItemActiveAt(
                        startMs = fx.startMs,
                        endMs = fx.endMs,
                        playheadMs = timelineMs,
                        hasNextContiguous = hasNextContiguous,
                    )
                }
            }
        }

        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.setFloatsUniform("uTexelSize", floatArrayOf(1f / width, 1f / height))
            program.setFloatUniform("uTimeSec", tSec)
            program.setFloatUniform("uIntensity", layer?.intensity?.coerceIn(0f, 1f) ?: 0f)
            program.setFloatUniform("uP1", layer?.param1?.coerceIn(0f, 1f) ?: extension.defaultP1)
            program.setFloatUniform("uP2", layer?.param2?.coerceIn(0f, 1f) ?: extension.defaultP2)
            program.setFloatUniform("uP3", layer?.param3?.coerceIn(0f, 1f) ?: extension.defaultP3)
            program.setFloatUniform("uP4", layer?.param4?.coerceIn(0f, 1f) ?: extension.defaultP4)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            if (frameCounter % 30 == 0) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            }
            val glErr = GLES20.glGetError()
            if (glErr != GLES20.GL_NO_ERROR) {
                runCatching { Log.w(TAG, "Cleared GL error 0x${Integer.toHexString(glErr)} on ext=${extension.id}") }
            }
        } catch (e: Throwable) {
            runCatching { Log.w(TAG, "Custom shader '${extension.id}' draw failed; passthrough", e) }
            ExportEffectWarningTracker.recordSkippedEffect(extension.name)
            drawPassthrough(inputTexId)
        }
    }

    private fun drawPassthrough(inputTexId: Int) {
        val copyProg = passthroughProgram ?: return
        runCatching {
            copyProg.use()
            copyProg.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            copyProg.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }
    }

    override fun release() {
        super.release()
        runCatching { glProgram?.delete() }
        runCatching { passthroughProgram?.delete() }
        glProgram = null
        passthroughProgram = null
    }

    private companion object {
        const val TAG = "DynamicCustomGlEffect"

        const val VERTEX_SHADER = """
attribute vec4 aFramePosition;
varying vec2 vTexSamplingCoord;
void main() {
    gl_Position = aFramePosition;
    vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
}
"""

        const val PASSTHROUGH_FRAGMENT_SHADER = """
precision mediump float;
uniform sampler2D uTexSampler;
varying vec2 vTexSamplingCoord;
void main() {
    gl_FragColor = texture2D(uTexSampler, vTexSamplingCoord);
}
"""
    }
}
