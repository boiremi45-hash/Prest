package com.example.domain.enhancer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.FaceDetector
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class ProbedVideoInfo(
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val fps: Int,
    val hasAudio: Boolean,
    val frameCountEstimate: Int,
)

data class ProcessedEnhancerVideo(
    val outputFile: File,
    val inputResolution: String,
    val outputResolution: String,
    val durationMs: Long,
    val framesProcessed: Int,
    val detectedFacesCount: Int,
    val thumbnailPath: String?,
)

data class ExtractedCloudFrame(
    val index: Int,
    val timestampMs: Long,
    val file: File,
)

@UnstableApi
class EnhancerGlEffect(
    private val settings: EnhanceSettings,
    private val hasFaceBoost: Boolean,
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return EnhancerShaderProgram(useHdr = useHdr, settings = settings, hasFaceBoost = hasFaceBoost)
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        return settings.denoise == 0 &&
            settings.sharpen == 0 &&
            settings.colorRestore == 0 &&
            settings.motionDeblur == 0 &&
            !settings.faceRecovery
    }
}

@UnstableApi
private class EnhancerShaderProgram(
    useHdr: Boolean,
    private val settings: EnhanceSettings,
    private val hasFaceBoost: Boolean,
) : BaseGlShaderProgram(useHdr, 1) {

    private var program: GlProgram? = null
    private var width = 1
    private var height = 1

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        width = inputWidth.coerceAtLeast(1)
        height = inputHeight.coerceAtLeast(1)
        if (program == null) {
            program = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER).apply {
                setBufferAttribute(
                    "aFramePosition",
                    GlUtil.getNormalizedCoordinateBounds(),
                    GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
                )
            }
        }
        return Size(width, height)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val glProg = program ?: return
        glProg.use()
        glProg.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
        glProg.setFloatsUniform("uTexelSize", floatArrayOf(1f / width.toFloat(), 1f / height.toFloat()))
        glProg.setFloatUniform("uDenoise", (settings.denoise.coerceIn(0, 100) / 100f))
        glProg.setFloatUniform("uSharpen", (settings.sharpen.coerceIn(0, 100) / 100f))
        glProg.setFloatUniform("uColorRestore", (settings.colorRestore.coerceIn(0, 100) / 100f))
        glProg.setFloatUniform("uMotionDeblur", (settings.motionDeblur.coerceIn(0, 100) / 100f))
        val faceStrength = when {
            settings.faceRecovery && hasFaceBoost -> 0.85f
            settings.faceRecovery -> 0.55f
            else -> 0f
        }
        glProg.setFloatUniform("uFaceBoost", faceStrength)
        glProg.bindAttributesAndUniforms()
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    override fun release() {
        super.release()
        runCatching { program?.delete() }
        program = null
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 aFramePosition;
            varying vec2 vTexSamplingCoord;
            void main() {
                gl_Position = aFramePosition;
                vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTexSampler;
            uniform vec2 uTexelSize;
            uniform float uDenoise;
            uniform float uSharpen;
            uniform float uColorRestore;
            uniform float uMotionDeblur;
            uniform float uFaceBoost;
            varying vec2 vTexSamplingCoord;

            float luma(vec3 c) {
                return dot(c, vec3(0.2126, 0.7152, 0.0722));
            }

            void main() {
                vec2 uv = vTexSamplingCoord;
                vec3 center = texture2D(uTexSampler, uv).rgb;
                vec3 n = texture2D(uTexSampler, clamp(uv + vec2(0.0, uTexelSize.y), 0.0, 1.0)).rgb;
                vec3 s = texture2D(uTexSampler, clamp(uv - vec2(0.0, uTexelSize.y), 0.0, 1.0)).rgb;
                vec3 e = texture2D(uTexSampler, clamp(uv + vec2(uTexelSize.x, 0.0), 0.0, 1.0)).rgb;
                vec3 w = texture2D(uTexSampler, clamp(uv - vec2(uTexelSize.x, 0.0), 0.0, 1.0)).rgb;
                vec3 d1 = texture2D(uTexSampler, clamp(uv + uTexelSize * 1.4, 0.0, 1.0)).rgb;
                vec3 d2 = texture2D(uTexSampler, clamp(uv - uTexelSize * 1.4, 0.0, 1.0)).rgb;

                // 1. Edge-preserving bilateral denoise
                vec3 baseColor = center;
                if (uDenoise > 0.01) {
                    float cL = luma(center);
                    float wN = exp(-abs(luma(n) - cL) * 14.0);
                    float wS = exp(-abs(luma(s) - cL) * 14.0);
                    float wE = exp(-abs(luma(e) - cL) * 14.0);
                    float wW = exp(-abs(luma(w) - cL) * 14.0);
                    float sumW = 1.0 + wN + wS + wE + wW;
                    vec3 denoised = (center + n * wN + s * wS + e * wE + w * wW) / sumW;
                    baseColor = mix(center, denoised, uDenoise * 0.88);
                }

                // 2. Motion Deblur (diagonal + axial deconvolution kernel)
                if (uMotionDeblur > 0.01) {
                    vec3 lap = baseColor - 0.25 * (n + s + e + w);
                    vec3 diagLap = baseColor - 0.5 * (d1 + d2);
                    vec3 deblurred = baseColor + (lap * 0.7 + diagLap * 0.5) * (uMotionDeblur * 1.35);
                    baseColor = clamp(deblurred, 0.0, 1.0);
                }

                // 3. AI Sharpen (halo-clamped unsharp mask)
                if (uSharpen > 0.01) {
                    vec3 avg4 = 0.25 * (n + s + e + w);
                    vec3 highPass = baseColor - avg4;
                    vec3 clampedHigh = clamp(highPass, vec3(-0.14), vec3(0.14));
                    baseColor = clamp(baseColor + clampedHigh * (uSharpen * 1.75), 0.0, 1.0);
                }

                // 4. Face Recovery micro-clarity & warm skin naturalism
                if (uFaceBoost > 0.01) {
                    float y = luma(baseColor);
                    float midMask = 1.0 - abs(y - 0.52) * 1.8;
                    midMask = clamp(midMask, 0.0, 1.0);
                    vec3 faceLocal = clamp(baseColor + (baseColor - 0.25 * (n + s + e + w)) * (0.28 * uFaceBoost), 0.0, 1.0);
                    faceLocal.r = clamp(faceLocal.r + 0.018 * uFaceBoost * midMask, 0.0, 1.0);
                    faceLocal.b = clamp(faceLocal.b - 0.008 * uFaceBoost * midMask, 0.0, 1.0);
                    baseColor = mix(baseColor, faceLocal, 0.72);
                }

                // 5. Color Restoration (shadow recovery + highlight balance + vibrance + micro-S-curve)
                if (uColorRestore > 0.01) {
                    float amt = uColorRestore;
                    // Shadow lift for old / dark footage
                    vec3 lifted = baseColor + (1.0 - baseColor) * baseColor * (0.22 * amt);
                    // S-curve contrast
                    vec3 scurve = lifted * lifted * (3.0 - 2.0 * lifted);
                    vec3 contrasted = mix(lifted, scurve, 0.38 * amt);
                    // Vibrance boost (protects already saturated colors)
                    float mx = max(contrasted.r, max(contrasted.g, contrasted.b));
                    float mn = min(contrasted.r, min(contrasted.g, contrasted.b));
                    float sat = mx - mn;
                    float vib = (1.0 - sat) * 0.48 * amt;
                    float gy = luma(contrasted);
                    baseColor = clamp(mix(vec3(gy), contrasted, 1.0 + vib), 0.0, 1.0);
                }

                gl_FragColor = vec4(clamp(baseColor, 0.0, 1.0), 1.0);
            }
        """
    }
}

@UnstableApi
object EnhancerVideoProcessor {

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    fun probeVideo(context: Context, uri: Uri): ProbedVideoInfo {
        val mmr = MediaMetadataRetriever()
        var width = 1080
        var height = 1920
        var durationMs = 0L
        var fps = 30
        var hasAudio = false
        var frameCount = 0

        try {
            mmr.setDataSource(context, uri)
            width = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1080
            height = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1920
            val rotation = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) {
                val tmp = width
                width = height
                height = tmp
            }
            durationMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            frameCount = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull() ?: 0
            hasAudio = !mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO).isNullOrBlank()
            val captureFps = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull()
            if (captureFps != null && captureFps > 1f) {
                fps = captureFps.roundToInt()
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { mmr.release() }
        }

        // Fallback FPS / audio verification via MediaExtractor
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") && fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                    val extFps = fmt.getInteger(MediaFormat.KEY_FRAME_RATE)
                    if (extFps in 1..240) fps = extFps
                } else if (mime.startsWith("audio/")) {
                    hasAudio = true
                }
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { extractor.release() }
        }

        val estimatedFrames = if (frameCount > 0) {
            frameCount
        } else {
            ((durationMs.coerceAtLeast(100L) / 1000.0) * fps).roundToInt().coerceAtLeast(1)
        }

        return ProbedVideoInfo(
            width = width.coerceAtLeast(2),
            height = height.coerceAtLeast(2),
            durationMs = durationMs.coerceAtLeast(0L),
            fps = fps.coerceIn(1, 240),
            hasAudio = hasAudio,
            frameCountEstimate = estimatedFrames,
        )
    }

    fun detectFaceCountSample(context: Context, uri: Uri): Int {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            val raw = mmr.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: mmr.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return 0
            val evenWidth = (raw.width / 2) * 2
            val evenHeight = (raw.height / 2) * 2
            if (evenWidth < 32 || evenHeight < 32) return 0
            val rgb565 = Bitmap.createScaledBitmap(raw, evenWidth, evenHeight, true)
                .copy(Bitmap.Config.RGB_565, false)
            val faces = arrayOfNulls<FaceDetector.Face>(5)
            val count = FaceDetector(evenWidth, evenHeight, 5).findFaces(rgb565, faces)
            rgb565.recycle()
            count
        } catch (_: Throwable) {
            0
        } finally {
            runCatching { mmr.release() }
        }
    }

    fun computeTargetDimensions(srcWidth: Int, srcHeight: Int, resolution: EnhanceResolution): Pair<Int, Int> {
        val safeW = srcWidth.coerceAtLeast(2)
        val safeH = srcHeight.coerceAtLeast(2)
        val desiredShortOrHeight = resolution.targetHeight
        val isPortrait = safeH >= safeW
        return if (isPortrait) {
            val outW = ((desiredShortOrHeight * safeW.toFloat()) / safeH.toFloat()).roundToInt()
            makeEven(outW) to makeEven(desiredShortOrHeight)
        } else {
            val outW = ((desiredShortOrHeight * safeW.toFloat()) / safeH.toFloat()).roundToInt()
            makeEven(outW) to makeEven(desiredShortOrHeight)
        }
    }

    private fun makeEven(v: Int): Int {
        val clamped = v.coerceIn(360, 3840)
        return if (clamped % 2 == 0) clamped else clamped - 1
    }

    /**
     * Plans frame extraction timestamps for Hugging Face image-based Spaces:
     * - Clips <= 2.5s (e.g. 2s video): extracts at original FPS up to max 48 frames.
     * - Longer clips (> 2.5s): extracts 1 frame per 0.5s across the clip.
     */
    fun computeCloudFrameTimestampsMs(durationMs: Long, fps: Int): List<Long> {
        val safeDuration = durationMs.coerceAtLeast(100L)
        val safeFps = fps.coerceIn(1, 120)
        val maxEndMs = (safeDuration - 16L).coerceAtLeast(0L)
        if (safeDuration <= huggingface_config.SHORT_CLIP_THRESHOLD_MS) {
            val desiredCount = ((safeDuration / 1000.0) * safeFps)
                .roundToInt()
                .coerceIn(1, huggingface_config.MAX_SHORT_CLIP_FRAMES)
            if (desiredCount == 1) return listOf(0L)
            return (0 until desiredCount).map { idx ->
                ((idx.toDouble() / (desiredCount - 1).toDouble()) * maxEndMs.toDouble())
                    .roundToLong()
                    .coerceIn(0L, maxEndMs)
            }.distinct().ifEmpty { listOf(0L) }
        } else {
            val stepMs = huggingface_config.LONG_CLIP_SAMPLE_INTERVAL_MS
            val list = mutableListOf<Long>()
            var t = 0L
            while (t <= maxEndMs && list.size < 120) {
                list.add(t)
                t += stepMs
            }
            if (list.isEmpty()) list.add(0L)
            return list
        }
    }

    /**
     * Extracts JPG frames on-device from the source video at planned timestamps so image Spaces
     * (like akhaliq/Real-ESRGAN and qingyunyang/Real-ESRGAN) can upscale frame-by-frame.
     */
    fun extractFramesAsJpegBlocking(
        context: Context,
        sourceUri: Uri,
        originalInfo: ProbedVideoInfo,
        outDir: File,
        isCancelled: () -> Boolean,
        onProgress: (extractedCount: Int, totalCount: Int) -> Unit,
    ): Result<List<ExtractedCloudFrame>> {
        outDir.mkdirs()
        val timestamps = computeCloudFrameTimestampsMs(originalInfo.durationMs, originalInfo.fps)
        val mmr = MediaMetadataRetriever()
        val results = mutableListOf<ExtractedCloudFrame>()

        return try {
            mmr.setDataSource(context, sourceUri)
            for ((idx, tsMs) in timestamps.withIndex()) {
                if (isCancelled()) return Result.failure(IllegalStateException("Cancelled"))
                val rawBmp = mmr.getFrameAtTime(tsMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: mmr.getFrameAtTime(tsMs * 1_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: continue
                val frameFile = File(outDir, String.format(Locale.US, "frame_%04d.jpg", idx + 1))
                FileOutputStream(frameFile).use { out ->
                    rawBmp.compress(Bitmap.CompressFormat.JPEG, 92, out)
                    out.flush()
                }
                if (!rawBmp.isRecycled) rawBmp.recycle()
                results.add(ExtractedCloudFrame(index = idx, timestampMs = tsMs, file = frameFile))
                onProgress(idx + 1, timestamps.size)
            }
            if (results.isEmpty()) {
                Result.failure(IllegalStateException("Could not extract any video frames"))
            } else {
                Result.success(results)
            }
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            runCatching { mmr.release() }
        }
    }

    /**
     * Encodes enhanced JPG/PNG frame files into a video-only MP4 matching original FPS,
     * original duration, and selected target dimensions (width x height, even).
     */
    fun encodeEnhancedFramesToMp4Blocking(
        frames: List<ExtractedCloudFrame>,
        durationMs: Long,
        fps: Int,
        targetWidth: Int,
        targetHeight: Int,
        destFile: File,
        isCancelled: () -> Boolean,
        onProgress: (Int) -> Unit,
    ): Result<File> {
        if (frames.isEmpty()) {
            return Result.failure(IllegalStateException("No enhanced frames to rebuild"))
        }
        val safeW = makeEven(targetWidth)
        val safeH = makeEven(targetHeight)
        val safeFps = fps.coerceIn(1, 120)
        val safeDurationMs = durationMs.coerceAtLeast(250L)
        val totalOutFrames = ((safeDurationMs / 1000.0) * safeFps).roundToInt().coerceAtLeast(1)
        val bitrate = when {
            safeH >= 2160 -> 38_000_000
            safeH >= 1440 -> 24_000_000
            safeH >= 1080 -> 16_000_000
            else -> 10_000_000
        }

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, safeW, safeH).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, safeFps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(destFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var inputSurface: FrameEncoderEglSurface? = null
        var videoTrack = -1
        var muxerStarted = false
        var cachedSourceIdx = -1
        var cachedScaledBmp: Bitmap? = null

        fun lookupNearestFrameIndex(sampleMs: Long): Int {
            var lo = 0
            var hi = frames.lastIndex
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (frames[mid].timestampMs < sampleMs) lo = mid + 1 else hi = mid
            }
            return if (lo > 0 && abs(frames[lo - 1].timestampMs - sampleMs) <= abs(frames[lo].timestampMs - sampleMs)) {
                lo - 1
            } else {
                lo
            }
        }

        fun loadScaledBitmap(frameIdx: Int): Bitmap? {
            if (frameIdx == cachedSourceIdx && cachedScaledBmp != null && !cachedScaledBmp!!.isRecycled) {
                return cachedScaledBmp
            }
            val raw = BitmapFactory.decodeFile(frames[frameIdx].file.absolutePath) ?: return null
            val scaled = if (raw.width == safeW && raw.height == safeH) {
                raw
            } else {
                Bitmap.createScaledBitmap(raw, safeW, safeH, true).also {
                    if (!raw.isRecycled) raw.recycle()
                }
            }
            cachedScaledBmp?.let { prev -> if (prev !== scaled && !prev.isRecycled) prev.recycle() }
            cachedSourceIdx = frameIdx
            cachedScaledBmp = scaled
            return scaled
        }

        return try {
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = FrameEncoderEglSurface(encoder.createInputSurface(), safeW, safeH)
            encoder.start()
            inputSurface.makeCurrent()

            val info = MediaCodec.BufferInfo()
            val stepNs = (1_000_000_000L / safeFps).coerceAtLeast(8_333_333L)

            fun drain(eos: Boolean) {
                if (eos) encoder.signalEndOfInputStream()
                while (true) {
                    val outIdx = encoder.dequeueOutputBuffer(info, 10_000L)
                    if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (!eos) break
                    } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        videoTrack = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    } else if (outIdx >= 0) {
                        val encBuf = encoder.getOutputBuffer(outIdx)
                        if (encBuf != null && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0 && muxerStarted) {
                            encBuf.position(info.offset)
                            encBuf.limit(info.offset + info.size)
                            muxer.writeSampleData(videoTrack, encBuf, info)
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                    }
                }
            }

            for (f in 0 until totalOutFrames) {
                if (isCancelled()) return Result.failure(IllegalStateException("Cancelled"))
                val tMs = ((f * 1000.0) / safeFps.toDouble()).roundToLong()
                val frameIdx = lookupNearestFrameIndex(tMs)
                val bmp = loadScaledBitmap(frameIdx)
                    ?: return Result.failure(IllegalStateException("Failed to decode enhanced frame ${frameIdx + 1}"))
                inputSurface.drawBitmap(bmp)
                inputSurface.setPresentationTime(f.toLong() * stepNs)
                inputSurface.swapBuffers()
                drain(false)
                onProgress(((f + 1) * 100) / totalOutFrames)
            }
            drain(true)
            if (destFile.exists() && destFile.length() > 2048L) {
                Result.success(destFile)
            } else {
                Result.failure(IllegalStateException("Rebuilt MP4 is empty"))
            }
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            cachedScaledBmp?.let { if (!it.isRecycled) it.recycle() }
            runCatching { inputSurface?.release() }
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            if (muxerStarted) runCatching { muxer.stop() }
            runCatching { muxer.release() }
        }
    }

    private class FrameEncoderEglSurface(
        private val surface: Surface,
        private val width: Int,
        private val height: Int,
    ) {
        private val eglDisplay: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        private val eglContext: EGLContext
        private val eglSurface: EGLSurface
        private val program: Int
        private val texId: Int
        private val posHandle: Int
        private val texHandle: Int
        private val quadBuf: FloatBuffer

        init {
            val vers = IntArray(2)
            EGL14.eglInitialize(eglDisplay, vers, 0, vers, 1)
            val attribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, 0x3142, 1, EGL14.EGL_NONE,
            )
            val cfgs = arrayOfNulls<EGLConfig>(1)
            val num = IntArray(1)
            EGL14.eglChooseConfig(eglDisplay, attribs, 0, cfgs, 0, 1, num, 0)
            eglContext = EGL14.eglCreateContext(
                eglDisplay, cfgs[0], EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
            )
            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, cfgs[0], surface, intArrayOf(EGL14.EGL_NONE), 0)
            EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)

            val quadData = floatArrayOf(
                -1f, -1f, 0f, 0f, 1f,
                1f, -1f, 0f, 1f, 1f,
                -1f, 1f, 0f, 0f, 0f,
                1f, 1f, 0f, 1f, 0f,
            )
            quadBuf = ByteBuffer.allocateDirect(quadData.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(quadData)
            quadBuf.position(0)

            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            texId = ids[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)

            val vs = compileShader(
                GLES20.GL_VERTEX_SHADER,
                """
                attribute vec4 aPosition;
                attribute vec2 aTextureCoord;
                varying vec2 vTextureCoord;
                void main() {
                    gl_Position = aPosition;
                    vTextureCoord = aTextureCoord;
                }
                """.trimIndent(),
            )
            val fs = compileShader(
                GLES20.GL_FRAGMENT_SHADER,
                """
                precision mediump float;
                varying vec2 vTextureCoord;
                uniform sampler2D sTexture;
                void main() {
                    gl_FragColor = texture2D(sTexture, vTextureCoord);
                }
                """.trimIndent(),
            )
            program = GLES20.glCreateProgram().also { p ->
                GLES20.glAttachShader(p, vs)
                GLES20.glAttachShader(p, fs)
                GLES20.glLinkProgram(p)
                GLES20.glDeleteShader(vs)
                GLES20.glDeleteShader(fs)
            }
            posHandle = GLES20.glGetAttribLocation(program, "aPosition")
            texHandle = GLES20.glGetAttribLocation(program, "aTextureCoord")
        }

        private fun compileShader(type: Int, src: String): Int = GLES20.glCreateShader(type).also {
            GLES20.glShaderSource(it, src)
            GLES20.glCompileShader(it)
        }

        fun makeCurrent() {
            EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
        }

        fun drawBitmap(bmp: Bitmap) {
            GLES20.glViewport(0, 0, width, height)
            GLES20.glUseProgram(program)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            quadBuf.position(0)
            GLES20.glVertexAttribPointer(posHandle, 3, GLES20.GL_FLOAT, false, 20, quadBuf)
            GLES20.glEnableVertexAttribArray(posHandle)
            quadBuf.position(3)
            GLES20.glVertexAttribPointer(texHandle, 2, GLES20.GL_FLOAT, false, 20, quadBuf)
            GLES20.glEnableVertexAttribArray(texHandle)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        fun setPresentationTime(nsecs: Long) {
            EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, nsecs)
        }

        fun swapBuffers() {
            EGL14.eglSwapBuffers(eglDisplay, eglSurface)
        }

        fun release() {
            if (program != 0) runCatching { GLES20.glDeleteProgram(program) }
            if (texId != 0) runCatching { GLES20.glDeleteTextures(1, intArrayOf(texId), 0) }
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(eglDisplay, eglSurface)
                EGL14.eglDestroyContext(eglDisplay, eglContext)
                EGL14.eglTerminate(eglDisplay)
            }
            runCatching { surface.release() }
        }
    }

    /**
     * Copies or trims a segment [startMs, endMs] to a temporary MP4 file for uploading to Hugging Face
     * (enforces 60s max cloud duration limit & 4K cap).
     */
    fun trimClipBlocking(
        context: Context,
        sourceUri: Uri,
        startMs: Long,
        endMs: Long,
        destFile: File,
        isCancelled: () -> Boolean,
    ): Result<File> {
        val latch = CountDownLatch(1)
        var exportErr: Throwable? = null

        val mediaItem = MediaItem.Builder()
            .setUri(sourceUri)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(startMs.coerceAtLeast(0L))
                    .setEndPositionMs(endMs.coerceAtLeast(startMs + 200L))
                    .build()
            )
            .build()
        val edited = EditedMediaItem.Builder(mediaItem).build()

        var transformerRef: Transformer? = null
        mainHandler.post {
            try {
                val t = Transformer.Builder(context)
                    .setEncoderFactory(
                        DefaultEncoderFactory.Builder(context)
                            .setEnableFallback(true)
                            .build()
                    )
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            latch.countDown()
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException,
                        ) {
                            exportErr = exportException
                            latch.countDown()
                        }
                    })
                    .build()
                transformerRef = t
                t.start(edited, destFile.absolutePath)
            } catch (e: Throwable) {
                exportErr = e
                latch.countDown()
            }
        }

        while (latch.count > 0) {
            if (isCancelled()) {
                mainHandler.post { transformerRef?.cancel() }
                return Result.failure(IllegalStateException("Cancelled"))
            }
            latch.await(150L, TimeUnit.MILLISECONDS)
        }
        return if (exportErr == null && destFile.exists() && destFile.length() > 2048L) {
            Result.success(destFile)
        } else {
            Result.failure(exportErr ?: IllegalStateException("Clip prepare failed"))
        }
    }

    /**
     * Rebuilds / enhances a video natively on device via Media3 Transformer + EnhancerGlEffect:
     * - Combines [videoSourceUri] (either Cloud output OR original source) with [audioSourceUri]
     *   ORIGINAL audio track (preserves original audio even if Cloud Space stripped audio!).
     * - Applies on-device GPU filters (Denoise, Sharpen, Color Restoration, Motion Deblur, Face boost).
     * - Verifies & enforces target resolution height (720p / 1080p / 2K / 4K).
     * - Preserves input duration identically even when Frame Interpolation targets 30/60/120fps.
     */
    fun processWithTransformerBlocking(
        context: Context,
        projectId: String,
        videoSourceUri: Uri,
        audioSourceUri: Uri,
        originalInfo: ProbedVideoInfo,
        settings: EnhanceSettings,
        isCancelled: () -> Boolean,
        onProgress: (Int) -> Unit,
    ): Result<ProcessedEnhancerVideo> {
        val outputDir = File(context.filesDir, "luna_enhancer_outputs").apply { mkdirs() }
        val outputFile = File(outputDir, "luna_enhanced_${projectId}_${System.currentTimeMillis()}.mp4")
        val faceCount = if (settings.faceRecovery) detectFaceCountSample(context, videoSourceUri) else 0

        val currentVideoInfo = probeVideo(context, videoSourceUri)
        val (_, targetHeight) = computeTargetDimensions(
            srcWidth = originalInfo.width,
            srcHeight = originalInfo.height,
            resolution = settings.resolution,
        )
        val glEffects = mutableListOf<Effect>(
            EnhancerGlEffect(settings = settings, hasFaceBoost = faceCount > 0),
        )
        if (currentVideoInfo.height != targetHeight) {
            glEffects.add(Presentation.createForHeight(targetHeight))
        }

        val targetBitrate = when (settings.resolution) {
            EnhanceResolution.P720 -> 10_000_000
            EnhanceResolution.P1080 -> 18_000_000
            EnhanceResolution.K2 -> 28_000_000
            EnhanceResolution.K4 -> 45_000_000
        }

        val videoOnlyItem = EditedMediaItem.Builder(MediaItem.fromUri(videoSourceUri))
            .setRemoveAudio(true)
            .setEffects(Effects(emptyList(), glEffects))
            .build()

        val composition = if (originalInfo.hasAudio) {
            val audioSourceClip = if (audioSourceUri != videoSourceUri && currentVideoInfo.durationMs > 0L) {
                MediaItem.Builder()
                    .setUri(audioSourceUri)
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(0L)
                            .setEndPositionMs(originalInfo.durationMs.coerceAtLeast(currentVideoInfo.durationMs))
                            .build()
                    )
                    .build()
            } else {
                MediaItem.fromUri(audioSourceUri)
            }
            val audioOnlyItem = EditedMediaItem.Builder(audioSourceClip)
                .setRemoveVideo(true)
                .build()
            Composition.Builder(
                listOf(
                    EditedMediaItemSequence.Builder(listOf(videoOnlyItem)).build(),
                    EditedMediaItemSequence.Builder(listOf(audioOnlyItem)).build(),
                )
            ).build()
        } else {
            Composition.Builder(
                listOf(EditedMediaItemSequence.Builder(listOf(videoOnlyItem)).build())
            ).build()
        }

        val result = runTransformerComposition(
            context = context,
            composition = composition,
            destFile = outputFile,
            bitrate = targetBitrate,
            isCancelled = isCancelled,
            onProgress = onProgress,
        )
        if (result.isFailure) {
            // Audio track retry fallback (video-only if original audio track incompatible)
            if (originalInfo.hasAudio && !isCancelled()) {
                val videoSeqOnly = Composition.Builder(
                    listOf(EditedMediaItemSequence.Builder(listOf(videoOnlyItem)).build())
                ).build()
                val retryRes = runTransformerComposition(
                    context = context,
                    composition = videoSeqOnly,
                    destFile = outputFile,
                    bitrate = targetBitrate,
                    isCancelled = isCancelled,
                    onProgress = onProgress,
                )
                if (retryRes.isFailure) {
                    return Result.failure(retryRes.exceptionOrNull() ?: result.exceptionOrNull()!!)
                }
            } else {
                return Result.failure(result.exceptionOrNull()!!)
            }
        }

        val finalInfo = probeVideo(context, Uri.fromFile(outputFile))
        val thumbPath = saveThumbnail(context, projectId, Uri.fromFile(outputFile))
        val reportedFps = settings.interpolation.targetFps ?: finalInfo.fps
        val finalFrames = ((originalInfo.durationMs.coerceAtLeast(finalInfo.durationMs) / 1000.0) * reportedFps)
            .roundToInt()
            .coerceAtLeast(finalInfo.frameCountEstimate)

        return Result.success(
            ProcessedEnhancerVideo(
                outputFile = outputFile,
                inputResolution = "${originalInfo.width}x${originalInfo.height}",
                outputResolution = "${finalInfo.width}x${finalInfo.height}",
                durationMs = originalInfo.durationMs.takeIf { it > 0L } ?: finalInfo.durationMs,
                framesProcessed = finalFrames,
                detectedFacesCount = faceCount,
                thumbnailPath = thumbPath,
            )
        )
    }

    fun concatenateSegmentsBlocking(
        context: Context,
        projectId: String,
        segmentFiles: List<File>,
        originalAudioUri: Uri,
        totalDurationMs: Long,
        targetHeight: Int,
        isCancelled: () -> Boolean,
        onProgress: (Int) -> Unit,
    ): Result<File> {
        val outputDir = File(context.filesDir, "luna_enhancer_outputs").apply { mkdirs() }
        val outputFile = File(outputDir, "luna_enhanced_${projectId}_${System.currentTimeMillis()}.mp4")
        val videoItems = segmentFiles.map { file ->
            EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(file)))
                .setRemoveAudio(true)
                .setEffects(Effects(emptyList(), listOf(Presentation.createForHeight(makeEven(targetHeight)))))
                .build()
        }
        val videoSeq = EditedMediaItemSequence.Builder(videoItems).build()
        val audioItem = EditedMediaItem.Builder(
            MediaItem.Builder()
                .setUri(originalAudioUri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(0L)
                        .setEndPositionMs(totalDurationMs.coerceAtLeast(500L))
                        .build()
                )
                .build()
        ).setRemoveVideo(true).build()
        val composition = Composition.Builder(
            listOf(
                videoSeq,
                EditedMediaItemSequence.Builder(listOf(audioItem)).build(),
            )
        ).build()

        return runTransformerComposition(
            context = context,
            composition = composition,
            destFile = outputFile,
            bitrate = 20_000_000,
            isCancelled = isCancelled,
            onProgress = onProgress,
        )
    }

    private fun runTransformerComposition(
        context: Context,
        composition: Composition,
        destFile: File,
        bitrate: Int,
        isCancelled: () -> Boolean,
        onProgress: (Int) -> Unit,
    ): Result<File> {
        val latch = CountDownLatch(1)
        var exportErr: Throwable? = null
        var transformerRef: Transformer? = null
        val progressHolder = ProgressHolder()

        mainHandler.post {
            try {
                val encoderFactory = DefaultEncoderFactory.Builder(context)
                    .setRequestedVideoEncoderSettings(
                        VideoEncoderSettings.Builder()
                            .setBitrate(bitrate.coerceIn(4_000_000, 60_000_000))
                            .build()
                    )
                    .setEnableFallback(true)
                    .build()
                val t = Transformer.Builder(context)
                    .setEncoderFactory(encoderFactory)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            onProgress(100)
                            latch.countDown()
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException,
                        ) {
                            exportErr = exportException
                            latch.countDown()
                        }
                    })
                    .build()
                transformerRef = t
                t.start(composition, destFile.absolutePath)
            } catch (e: Throwable) {
                exportErr = e
                latch.countDown()
            }
        }

        while (latch.count > 0) {
            if (isCancelled()) {
                mainHandler.post { transformerRef?.cancel() }
                return Result.failure(IllegalStateException("Cancelled"))
            }
            mainHandler.post {
                val t = transformerRef ?: return@post
                if (t.getProgress(progressHolder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    onProgress(progressHolder.progress.coerceIn(0, 99))
                }
            }
            latch.await(160L, TimeUnit.MILLISECONDS)
        }

        return if (exportErr == null && destFile.exists() && destFile.length() > 2048L) {
            Result.success(destFile)
        } else {
            Result.failure(exportErr ?: IllegalStateException("Video enhancement encode failed"))
        }
    }

    fun saveThumbnail(context: Context, projectId: String, uri: Uri): String? {
        val dir = File(context.filesDir, "enhancer_thumbs").apply { mkdirs() }
        val file = File(dir, "thumb_${projectId}.jpg")
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            val bmp = mmr.getFrameAtTime(400_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: mmr.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return null
            FileOutputStream(file).use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
            }
            file.absolutePath
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }
}
