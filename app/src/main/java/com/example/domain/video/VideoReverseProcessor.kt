package com.example.domain.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.SurfaceTexture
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
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Generates a real, frame-by-frame reversed MP4 file for any VideoClipSegment.
 *
 * Strictly sequential architecture:
 *  1) Decode ALL frames into memory FIRST using a HandlerThread-backed SurfaceTexture + EGL PBuffer
 *     (no disk I/O contention, no missed looper callbacks, explicit glClear + GL_CLAMP_TO_EDGE).
 *  2) Sort chronologically by PTS ascending and reverse in memory.
 *  3) Completely release decoder & DecoderOutputSurface resources.
 *  4) Encode reversed frames sequentially via MediaCodec + clean EGL input surface (no concurrent decode+encode).
 *  5) Reverse 16-bit PCM audio if requested and mux video + audio cleanly.
 */
object VideoReverseProcessor {

    private const val TAG = "VideoReverseProcessor"
    private const val RAW_IN_MEMORY_BUDGET_BYTES = 28L * 1024L * 1024L
    private const val MAX_EXTRACTED_FRAMES = 600

    data class ReverseResult(
        val reversedUri: Uri,
        val outputFile: File,
        val durationMs: Long,
        val frameCount: Int,
    )

    private class DecodedMemoryFrame(
        val ptsUs: Long,
        private val rawBitmap: Bitmap? = null,
        private val jpegBytes: ByteArray? = null,
    ) {
        fun loadArgb8888Bitmap(targetW: Int, targetH: Int): Bitmap? {
            val base = when {
                rawBitmap != null && !rawBitmap.isRecycled -> rawBitmap.copy(Bitmap.Config.ARGB_8888, false)
                jpegBytes != null && jpegBytes.isNotEmpty() -> {
                    val opts = BitmapFactory.Options().apply {
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, opts)
                }
                else -> null
            } ?: return null

            if (base.width == targetW && base.height == targetH && base.config == Bitmap.Config.ARGB_8888) {
                return base
            }
            val normalized = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(normalized)
            canvas.drawColor(0xFF000000.toInt())
            canvas.drawBitmap(base, null, Rect(0, 0, targetW, targetH), null)
            base.recycle()
            return normalized
        }

        fun recycle() {
            rawBitmap?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    internal fun <T> sortAndReverseChronologically(
        items: List<T>,
        ptsSelector: (T) -> Long,
    ): List<T> = items.sortedBy(ptsSelector).asReversed()

    internal fun computeDecodeGapThresholdUs(minFrameGapUs: Long): Long =
        ((minFrameGapUs.coerceAtLeast(8_000L) * 80L) / 100L).coerceAtLeast(6_000L)

    internal fun computeSequentialEncodePtsNs(
        frameCount: Int,
        totalDurationMs: Long,
    ): LongArray {
        if (frameCount <= 0) return LongArray(0)
        if (frameCount == 1) return longArrayOf(0L)
        val totalNs = totalDurationMs.coerceAtLeast(200L) * 1_000_000L
        val frameStepNs = (totalNs / frameCount.toLong()).coerceAtLeast(1_000_000L)
        val usableSpanNs = (totalNs - frameStepNs).coerceAtLeast((frameCount - 1).toLong() * 1_000_000L)
        val out = LongArray(frameCount)
        var lastPts = -1_000_000L
        for (i in 0 until frameCount) {
            val pts = if (i == 0) {
                0L
            } else {
                val raw = (i.toLong() * usableSpanNs) / (frameCount - 1).toLong()
                maxOf(raw, lastPts + 1_000_000L)
            }
            out[i] = pts
            lastPts = pts
        }
        return out
    }

    internal fun alignPcmToExactDuration(
        pcmBytes: ByteArray,
        sampleRate: Int,
        channelCount: Int,
        targetDurationMs: Long,
    ): ByteArray {
        val bytesPerFrame = (channelCount.coerceIn(1, 2) * 2)
        val expectedFrames = ((sampleRate.coerceAtLeast(8_000).toLong() * targetDurationMs.coerceAtLeast(1L)) / 1_000L)
            .coerceAtLeast(1L)
        val expectedLen = (expectedFrames * bytesPerFrame).toInt().coerceAtLeast(bytesPerFrame)
        val alignedSourceLen = (pcmBytes.size / bytesPerFrame) * bytesPerFrame
        if (alignedSourceLen == expectedLen) {
            return if (pcmBytes.size == expectedLen) pcmBytes else pcmBytes.copyOf(expectedLen)
        }
        val out = ByteArray(expectedLen)
        val copyLen = minOf(alignedSourceLen, expectedLen)
        if (copyLen > 0) {
            System.arraycopy(pcmBytes, 0, out, 0, copyLen)
        }
        return out
    }

    suspend fun generateReversedClipMp4(
        context: Context,
        sourceUri: Uri,
        clipId: String,
        trimStartMs: Long,
        trimEndMs: Long,
        reverseAudio: Boolean,
        targetWidth: Int,
        targetHeight: Int,
        minFrameGapUs: Long = 16_667L,
        isBoomerang: Boolean = false,
        onProgress: (percent: Int, label: String) -> Unit,
    ): Result<ReverseResult> = withContext(Dispatchers.IO) {
        val workDir = File(context.cacheDir, "rev_tmp_${UUID.randomUUID()}").apply { mkdirs() }
        val outDir = File(context.filesDir, "luna_media/reversed").apply { mkdirs() }
        val prefix = if (isBoomerang) "boom" else "rev"
        val qualityTag = if (minFrameGapUs < 25_000L) "_hq" else ""
        val outFile = File(outDir, "${prefix}_${clipId.take(12)}_${trimStartMs}_${trimEndMs}_${if (reverseAudio) "ra" else "fa"}$qualityTag.mp4")
        if (outFile.exists()) outFile.delete()

        val decodedFrames = mutableListOf<DecodedMemoryFrame>()
        try {
            onProgress(
                4,
                if (isBoomerang) "Preparing Boomerang clip..." else "Inspecting clip...",
            )
            val meta = VideoExportManager.readVideoMetadata(context, sourceUri)
            val srcDurMs = meta.durationMs.coerceAtLeast(250L)
            val safeStartMs = trimStartMs.coerceIn(0L, (srcDurMs - 200L).coerceAtLeast(0L))
            val safeEndMs = trimEndMs.coerceIn(safeStartMs + 200L, srcDurMs)
            val spanDurMs = (safeEndMs - safeStartMs).coerceAtLeast(200L)

            // Preserve display dimensions (already rotation-normalized by readVideoMetadata) up to 1080p even WxH
            val rawW = targetWidth.takeIf { it > 0 } ?: meta.width.takeIf { it > 0 } ?: 1280
            val rawH = targetHeight.takeIf { it > 0 } ?: meta.height.takeIf { it > 0 } ?: 720
            val scaleDown = minOf(1f, 1920f / maxOf(rawW, rawH).toFloat())
            val encW = (((rawW * scaleDown).roundToInt().coerceAtLeast(256)) / 2) * 2
            val encH = (((rawH * scaleDown).roundToInt().coerceAtLeast(256)) / 2) * 2

            // Decode ALL frames into memory FIRST, then completely release decoder before starting encoder
            onProgress(8, if (isBoomerang) "Capturing Boomerang frames..." else "Reversing...")
            decodedFrames += extractFramesIntoMemory(
                context = context,
                uri = sourceUri,
                startMs = safeStartMs,
                endMs = safeEndMs,
                targetW = encW,
                targetH = encH,
                minFrameGapUs = minFrameGapUs,
                onDecodeProgress = { p ->
                    val pct = 8 + (p * 42f).roundToInt().coerceIn(0, 42)
                    val msg = if (isBoomerang) "Capturing Boomerang frames..." else "Reversing... $pct%"
                    onProgress(pct, msg)
                },
            )

            if (decodedFrames.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("Unable to decode any video frames."))
            }

            // Sort chronologically and reverse order in memory
            val reversedFrames = sortAndReverseChronologically(decodedFrames) { it.ptsUs }

            onProgress(52, if (isBoomerang) "Encoding Boomerang clip..." else "Encoding reversed video...")
            val videoOnlyFile = File(workDir, "video_rev.mp4")
            encodeMemoryFramesSequential(
                reversedFrames = reversedFrames,
                width = encW,
                height = encH,
                totalDurationMs = spanDurMs,
                outputFile = videoOnlyFile,
                onEncodeProgress = { p ->
                    val pct = 52 + (p * 34f).roundToInt().coerceIn(0, 34)
                    val msg = if (isBoomerang) "Encoding Boomerang clip..." else "Encoding reversed video..."
                    onProgress(pct, msg)
                },
            )

            // Recycle bitmaps as soon as encoding finishes
            decodedFrames.forEach { it.recycle() }
            decodedFrames.clear()

            // Reverse audio ONLY when requested (never keep mismatched forward audio on reversed video)
            val audioFile = File(workDir, "audio_rev.mp4")
            val hasAudio = if (reverseAudio) {
                runCatching {
                    extractAndEncodeAudio(
                        context = context,
                        uri = sourceUri,
                        startMs = safeStartMs,
                        endMs = safeEndMs,
                        targetDurationMs = spanDurMs,
                        reversePcm = true,
                        outputFile = audioFile,
                    )
                }.onFailure { err ->
                    Log.w(TAG, "Audio reversal failed; proceeding video-only", err)
                }.getOrDefault(false)
            } else {
                false
            }

            onProgress(90, if (isBoomerang) "Finalizing Boomerang..." else "Finalizing reversed clip...")
            if (hasAudio && audioFile.exists() && audioFile.length() > 0L) {
                muxVideoAndAudio(videoOnlyFile, audioFile, outFile, spanDurMs)
            } else {
                videoOnlyFile.copyTo(outFile, overwrite = true)
            }

            onProgress(99, if (isBoomerang) "Boomerang ready" else "Video reversed")
            Result.success(
                ReverseResult(
                    reversedUri = Uri.fromFile(outFile),
                    outputFile = outFile,
                    durationMs = spanDurMs,
                    frameCount = reversedFrames.size,
                )
            )
        } catch (e: Exception) {
            runCatching { outFile.delete() }
            Result.failure(e)
        } finally {
            decodedFrames.forEach { it.recycle() }
            decodedFrames.clear()
            runCatching { workDir.deleteRecursively() }
        }
    }

    private fun packBitmapIntoMemoryFrame(
        ptsUs: Long,
        bmp: Bitmap,
        keepRawBitmap: Boolean,
    ): DecodedMemoryFrame {
        if (keepRawBitmap) {
            return DecodedMemoryFrame(ptsUs = ptsUs, rawBitmap = bmp, jpegBytes = null)
        }
        val baos = ByteArrayOutputStream(64 * 1024)
        bmp.compress(Bitmap.CompressFormat.JPEG, 92, baos)
        bmp.recycle()
        return DecodedMemoryFrame(ptsUs = ptsUs, rawBitmap = null, jpegBytes = baos.toByteArray())
    }

    private fun extractFramesIntoMemory(
        context: Context,
        uri: Uri,
        startMs: Long,
        endMs: Long,
        targetW: Int,
        targetH: Int,
        minFrameGapUs: Long,
        onDecodeProgress: (Float) -> Unit,
    ): List<DecodedMemoryFrame> {
        val codecFrames = runCatching {
            extractFramesViaMediaCodecToMemory(context, uri, startMs, endMs, targetW, targetH, minFrameGapUs, onDecodeProgress)
        }.onFailure { err ->
            Log.w(TAG, "MediaCodec frame decode failed; falling back to MediaMetadataRetriever", err)
        }.getOrDefault(emptyList())
        if (codecFrames.size >= 2) return codecFrames
        codecFrames.forEach { it.recycle() }

        // Robust fallback via MediaMetadataRetriever if hardware decoder SurfaceTexture yielded < 2 frames
        return extractFramesViaRetrieverToMemory(context, uri, startMs, endMs, targetW, targetH, minFrameGapUs, onDecodeProgress)
    }

    private fun extractFramesViaMediaCodecToMemory(
        context: Context,
        uri: Uri,
        startMs: Long,
        endMs: Long,
        targetW: Int,
        targetH: Int,
        minFrameGapUs: Long,
        onDecodeProgress: (Float) -> Unit,
    ): List<DecodedMemoryFrame> {
        val extractor = MediaExtractor()
        val results = mutableListOf<DecodedMemoryFrame>()
        try {
            extractor.setDataSource(context, uri, null)
            var videoTrackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("video/")) {
                    videoTrackIndex = i
                    format = f
                    break
                }
            }
            if (videoTrackIndex < 0 || format == null) return emptyList()
            extractor.selectTrack(videoTrackIndex)

            val mime = format.getString(MediaFormat.KEY_MIME) ?: return emptyList()
            val startUs = startMs * 1_000L
            val endUs = endMs * 1_000L
            val spanUs = (endUs - startUs).coerceAtLeast(1_000L)
            val gapThresholdUs = computeDecodeGapThresholdUs(minFrameGapUs)
            val estimatedFrameCount = ((spanUs / minFrameGapUs.coerceAtLeast(16_000L)) + 2L).coerceAtLeast(2L)
            val rawFrameBytes = targetW.toLong() * targetH.toLong() * 4L
            val keepRawBitmaps = (estimatedFrameCount * rawFrameBytes) <= RAW_IN_MEMORY_BUDGET_BYTES
            val maxFrames = ((spanUs / gapThresholdUs).toInt() + 16).coerceIn(12, MAX_EXTRACTED_FRAMES)

            val outputSurface = DecoderOutputSurface(targetW, targetH)
            val decoder = MediaCodec.createDecoderByType(mime)
            try {
                decoder.configure(format, outputSurface.surface, null, 0)
                decoder.start()

                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                val bufferInfo = MediaCodec.BufferInfo()
                var sawInputEOS = false
                var sawOutputEOS = false
                var lastSavedUs = Long.MIN_VALUE
                var idleCycles = 0

                while (!sawOutputEOS && results.size < maxFrames && idleCycles < 280) {
                    if (!sawInputEOS) {
                        val inIdx = decoder.dequeueInputBuffer(8_000L)
                        if (inIdx >= 0) {
                            val buf = decoder.getInputBuffer(inIdx)!!
                            val sampleSize = extractor.readSampleData(buf, 0)
                            val sampleTimeUs = extractor.sampleTime
                            if (sampleSize < 0 || sampleTimeUs > endUs + 500_000L) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                sawInputEOS = true
                            } else {
                                decoder.queueInputBuffer(inIdx, 0, sampleSize, sampleTimeUs, 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outIdx = decoder.dequeueOutputBuffer(bufferInfo, 8_000L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            idleCycles++
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED ||
                            outIdx == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED -> {
                            idleCycles = 0
                        }
                        outIdx >= 0 -> {
                            idleCycles = 0
                            val ptsUs = bufferInfo.presentationTimeUs
                            val eos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            val inWindow = bufferInfo.size > 0 && ptsUs >= startUs - 16_000L && ptsUs <= endUs + 16_000L
                            val spacedOk = lastSavedUs == Long.MIN_VALUE || (ptsUs - lastSavedUs) >= gapThresholdUs
                            val render = inWindow && spacedOk

                            decoder.releaseOutputBuffer(outIdx, render)
                            if (render) {
                                if (outputSurface.awaitNewImage(timeoutMs = 500L)) {
                                    outputSurface.drawImage()
                                    val bmp = outputSurface.readBitmap()
                                    results.add(packBitmapIntoMemoryFrame(ptsUs, bmp, keepRawBitmaps))
                                    lastSavedUs = ptsUs
                                    onDecodeProgress(((ptsUs - startUs).toFloat() / spanUs.toFloat()).coerceIn(0f, 1f))
                                } else {
                                    Log.w(TAG, "Timed out waiting for decoded SurfaceTexture frame at $ptsUs us; skipping corrupt frame read")
                                }
                            }
                            if (eos || ptsUs > endUs + 250_000L) {
                                sawOutputEOS = true
                            }
                        }
                    }
                }
            } finally {
                runCatching { decoder.stop() }
                runCatching { decoder.release() }
                runCatching { outputSurface.release() }
            }
        } finally {
            runCatching { extractor.release() }
        }
        return results
    }

    private fun extractFramesViaRetrieverToMemory(
        context: Context,
        uri: Uri,
        startMs: Long,
        endMs: Long,
        targetW: Int,
        targetH: Int,
        minFrameGapUs: Long,
        onDecodeProgress: (Float) -> Unit,
    ): List<DecodedMemoryFrame> {
        val retriever = MediaMetadataRetriever()
        val frames = mutableListOf<DecodedMemoryFrame>()
        try {
            retriever.setDataSource(context, uri)
            val spanMs = (endMs - startMs).coerceAtLeast(200L)
            val fps = if (minFrameGapUs <= 18_000L) 60 else 30
            val totalFrames = ((spanMs * fps) / 1000L).toInt().coerceIn(8, 360)
            val rawFrameBytes = targetW.toLong() * targetH.toLong() * 4L
            val keepRawBitmaps = (totalFrames.toLong() * rawFrameBytes) <= RAW_IN_MEMORY_BUDGET_BYTES

            for (i in 0 until totalFrames) {
                val frac = if (totalFrames <= 1) 0f else i.toFloat() / (totalFrames - 1).toFloat()
                val timeUs = (startMs + (spanMs * frac).toLong()) * 1_000L
                val bmp: Bitmap? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, targetW, targetH)
                        ?: retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, targetW, targetH)
                } else {
                    retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?.let { raw ->
                            val scaled = Bitmap.createScaledBitmap(raw, targetW, targetH, true)
                            if (scaled !== raw) raw.recycle()
                            scaled
                        }
                }
                if (bmp != null) {
                    frames.add(packBitmapIntoMemoryFrame(timeUs, bmp, keepRawBitmaps))
                }
                onDecodeProgress(frac)
            }
        } finally {
            runCatching { retriever.release() }
        }
        return frames
    }

    private fun encodeMemoryFramesSequential(
        reversedFrames: List<DecodedMemoryFrame>,
        width: Int,
        height: Int,
        totalDurationMs: Long,
        outputFile: File,
        onEncodeProgress: (Float) -> Unit,
    ) {
        val count = reversedFrames.size
        val encFps = ((count * 1_000L) / totalDurationMs.coerceAtLeast(100L)).toInt().coerceIn(24, 60)
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, (width * height * 10).coerceIn(4_000_000, 22_000_000))
            setInteger(MediaFormat.KEY_FRAME_RATE, encFps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            }
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        var inputSurface: EncoderInputSurface? = null
        val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        var videoTrackIndex = -1
        var muxerStarted = false

        try {
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = EncoderInputSurface(encoder.createInputSurface(), width, height)
            encoder.start()
            inputSurface.makeCurrent()

            val ptsScheduleNs = computeSequentialEncodePtsNs(count, totalDurationMs)
            val bufferInfo = MediaCodec.BufferInfo()

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) {
                    encoder.signalEndOfInputStream()
                }
                var eosTries = 0
                while (true) {
                    val outIdx = encoder.dequeueOutputBuffer(bufferInfo, 10_000L)
                    if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (!endOfStream) break
                        eosTries++
                        if (eosTries >= 350) {
                            Log.w(TAG, "Encoder EOS drain reached bounded timeout; closing stream cleanly")
                            break
                        }
                    } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        if (!muxerStarted) {
                            videoTrackIndex = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    } else if (outIdx == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) {
                        continue
                    } else if (outIdx >= 0) {
                        eosTries = 0
                        val encoded = encoder.getOutputBuffer(outIdx)
                        if (encoded != null && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && bufferInfo.size > 0 && muxerStarted) {
                            encoded.position(bufferInfo.offset)
                            encoded.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(videoTrackIndex, encoded, bufferInfo)
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                    }
                }
            }

            reversedFrames.forEachIndexed { idx, frame ->
                val sizedBmp = frame.loadArgb8888Bitmap(width, height) ?: return@forEachIndexed
                inputSurface.drawBitmap(sizedBmp)
                sizedBmp.recycle()
                inputSurface.setPresentationTime(ptsScheduleNs[idx])
                inputSurface.swapBuffers()
                drainEncoder(false)
                onEncodeProgress((idx + 1).toFloat() / count.toFloat())
            }
            drainEncoder(true)
        } finally {
            runCatching { inputSurface?.release() }
            runCatching { encoder.stop() }.onFailure { Log.w(TAG, "Encoder stop warning", it) }
            runCatching { encoder.release() }.onFailure { Log.w(TAG, "Encoder release warning", it) }
            if (muxerStarted) {
                runCatching { muxer.stop() }.onFailure { Log.e(TAG, "Muxer stop error in encodeMemoryFramesSequential", it) }
            }
            runCatching { muxer.release() }.onFailure { Log.w(TAG, "Muxer release warning", it) }
        }
    }

    private fun extractAndEncodeAudio(
        context: Context,
        uri: Uri,
        startMs: Long,
        endMs: Long,
        targetDurationMs: Long,
        reversePcm: Boolean,
        outputFile: File,
    ): Boolean {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIndex = -1
            var inFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inFormat = f
                    break
                }
            }
            if (audioTrackIndex < 0 || inFormat == null) return false
            extractor.selectTrack(audioTrackIndex)

            val mime = inFormat.getString(MediaFormat.KEY_MIME) ?: return false
            var sampleRate = inFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channelCount = inFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)

            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(inFormat, null, null, 0)
            decoder.start()

            val startUs = startMs * 1_000L
            val endUs = endMs * 1_000L
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val pcmOut = ByteArrayOutputStream()
            val info = MediaCodec.BufferInfo()
            var inEos = false
            var outEos = false
            var idleCycles = 0

            while (!outEos && idleCycles < 250) {
                if (!inEos) {
                    val inIdx = decoder.dequeueInputBuffer(8_000L)
                    if (inIdx >= 0) {
                        val buf = decoder.getInputBuffer(inIdx)!!
                        val sz = extractor.readSampleData(buf, 0)
                        val pts = extractor.sampleTime
                        if (sz < 0 || pts > endUs + 50_000L) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inEos = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sz, pts, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = decoder.dequeueOutputBuffer(info, 8_000L)
                if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    idleCycles++
                } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    idleCycles = 0
                    val df = decoder.outputFormat
                    if (df.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = df.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    if (df.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channelCount = df.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                } else if (outIdx >= 0) {
                    idleCycles = 0
                    val outBuf = decoder.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0 && info.presentationTimeUs in startUs..endUs) {
                        val chunk = ByteArray(info.size)
                        outBuf.position(info.offset)
                        outBuf.get(chunk)
                        pcmOut.write(chunk)
                    }
                    decoder.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 || info.presentationTimeUs > endUs) {
                        outEos = true
                    }
                }
            }
            runCatching { decoder.stop() }
            runCatching { decoder.release() }
            decoder = null

            val rawPcmBytes = pcmOut.toByteArray()
            if (rawPcmBytes.isEmpty()) return false

            val bytesPerSampleFrame = channelCount * 2
            val rawAlignedLen = (rawPcmBytes.size / bytesPerSampleFrame) * bytesPerSampleFrame
            if (rawAlignedLen <= 0) return false

            if (reversePcm) {
                var lo = 0
                var hi = rawAlignedLen - bytesPerSampleFrame
                while (lo < hi) {
                    for (b in 0 until bytesPerSampleFrame) {
                        val tmp = rawPcmBytes[lo + b]
                        rawPcmBytes[lo + b] = rawPcmBytes[hi + b]
                        rawPcmBytes[hi + b] = tmp
                    }
                    lo += bytesPerSampleFrame
                    hi -= bytesPerSampleFrame
                }
            }
            val pcmBytes = alignPcmToExactDuration(
                pcmBytes = rawPcmBytes,
                sampleRate = sampleRate,
                channelCount = channelCount,
                targetDurationMs = targetDurationMs,
            )
            val alignedLen = pcmBytes.size

            val encFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channelCount).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            var outTrack = -1
            var offset = 0
            var totalSamples = 0L
            var encDone = false
            var fedEos = false
            var encIdle = 0
            val encInfo = MediaCodec.BufferInfo()

            while (!encDone && encIdle < 250) {
                if (!fedEos) {
                    val inIdx = encoder.dequeueInputBuffer(8_000L)
                    if (inIdx >= 0) {
                        val buf = encoder.getInputBuffer(inIdx)!!
                        buf.clear()
                        if (offset >= alignedLen) {
                            encoder.queueInputBuffer(inIdx, 0, 0, (totalSamples * 1_000_000L) / sampleRate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            fedEos = true
                        } else {
                            val chunkSize = minOf(buf.capacity(), alignedLen - offset)
                            val usable = (chunkSize / bytesPerSampleFrame) * bytesPerSampleFrame
                            buf.put(pcmBytes, offset, usable)
                            val ptsUs = (totalSamples * 1_000_000L) / sampleRate
                            encoder.queueInputBuffer(inIdx, 0, usable, ptsUs, 0)
                            offset += usable
                            totalSamples += (usable / bytesPerSampleFrame)
                        }
                    }
                }
                val outIdx = encoder.dequeueOutputBuffer(encInfo, 8_000L)
                if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    encIdle++
                } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    encIdle = 0
                    outTrack = muxer.addTrack(encoder.outputFormat)
                    muxer.start()
                    muxerStarted = true
                } else if (outIdx >= 0) {
                    encIdle = 0
                    val encoded = encoder.getOutputBuffer(outIdx)
                    if (encoded != null && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && encInfo.size > 0 && muxerStarted) {
                        encoded.position(encInfo.offset)
                        encoded.limit(encInfo.offset + encInfo.size)
                        muxer.writeSampleData(outTrack, encoded, encInfo)
                    }
                    encoder.releaseOutputBuffer(outIdx, false)
                    if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) encDone = true
                }
            }
            return true
        } finally {
            runCatching { extractor.release() }
            decoder?.let { runCatching { it.stop(); it.release() } }
            encoder?.let { runCatching { it.stop(); it.release() } }
            muxer?.let { m ->
                if (muxerStarted) runCatching { m.stop() }
                runCatching { m.release() }
            }
        }
    }

    private fun muxVideoAndAudio(videoFile: File, audioFile: File, outputFile: File, targetDurationMs: Long) {
        val vExt = MediaExtractor()
        val aExt = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            vExt.setDataSource(videoFile.absolutePath)
            aExt.setDataSource(audioFile.absolutePath)
            if (vExt.trackCount == 0 || aExt.trackCount == 0) {
                videoFile.copyTo(outputFile, overwrite = true)
                return
            }
            vExt.selectTrack(0)
            aExt.selectTrack(0)
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val vTrack = muxer.addTrack(vExt.getTrackFormat(0))
            val aTrack = muxer.addTrack(aExt.getTrackFormat(0))
            muxer.start()
            muxerStarted = true

            val buf = ByteBuffer.allocate(1024 * 1024)
            val info = MediaCodec.BufferInfo()
            var maxVideoPtsUs = targetDurationMs.coerceAtLeast(200L) * 1_000L
            var lastVPts = -1L
            while (true) {
                val sz = vExt.readSampleData(buf, 0)
                if (sz < 0) break
                val pts = vExt.sampleTime.coerceAtLeast(lastVPts + 1L)
                lastVPts = pts
                maxVideoPtsUs = maxOf(maxVideoPtsUs, pts)
                info.set(0, sz, pts, vExt.sampleFlags)
                muxer.writeSampleData(vTrack, buf, info)
                vExt.advance()
            }
            var lastAPts = -1L
            while (true) {
                val sz = aExt.readSampleData(buf, 0)
                if (sz < 0) break
                val rawPts = aExt.sampleTime
                if (rawPts > maxVideoPtsUs + 20_000L) break
                val pts = rawPts.coerceAtLeast(lastAPts + 1L)
                lastAPts = pts
                info.set(0, sz, pts, aExt.sampleFlags)
                muxer.writeSampleData(aTrack, buf, info)
                aExt.advance()
            }
        } catch (e: Exception) {
            Log.e(TAG, "muxVideoAndAudio failed; retrying video-only fallback", e)
            runCatching { outputFile.delete() }
            videoFile.copyTo(outputFile, overwrite = true)
        } finally {
            runCatching { vExt.release() }
            runCatching { aExt.release() }
            muxer?.let { m ->
                if (muxerStarted) {
                    runCatching { m.stop() }.onFailure { Log.e(TAG, "MediaMuxer.stop() failed", it) }
                }
                runCatching { m.release() }.onFailure { Log.e(TAG, "MediaMuxer.release() failed", it) }
            }
        }
    }

    private class DecoderOutputSurface(
        private val width: Int,
        private val height: Int,
    ) : SurfaceTexture.OnFrameAvailableListener {
        private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
        private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
        private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
        private val frameSyncObj = Object()
        private var frameAvailable = false

        private val callbackThread = HandlerThread("LunaReverseDecodeSt").apply { start() }
        private val callbackHandler = Handler(callbackThread.looper)

        private val stMatrix = FloatArray(16)
        private val mvpMatrix = FloatArray(16)
        private var textureId = 0
        private var program = 0
        private var positionHandle = 0
        private var texCoordHandle = 0
        private var stMatrixHandle = 0
        private var mvpMatrixHandle = 0

        val surface: Surface
        private val surfaceTexture: SurfaceTexture
        private val quadBuffer: FloatBuffer
        private val readBuffer: ByteBuffer

        init {
            val quadData = floatArrayOf(
                -1f, -1f, 0f, 0f, 0f,
                1f, -1f, 0f, 1f, 0f,
                -1f, 1f, 0f, 0f, 1f,
                1f, 1f, 0f, 1f, 1f,
            )
            quadBuffer = ByteBuffer.allocateDirect(quadData.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .put(quadData)
            quadBuffer.position(0)
            readBuffer = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())

            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val vers = IntArray(2)
            EGL14.eglInitialize(eglDisplay, vers, 0, vers, 1)
            val attribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            EGL14.eglChooseConfig(eglDisplay, attribs, 0, configs, 0, 1, numConfigs, 0)
            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            val pbufferAttribs = intArrayOf(EGL14.EGL_WIDTH, width, EGL14.EGL_HEIGHT, height, EGL14.EGL_NONE)
            eglSurface = EGL14.eglCreatePbufferSurface(eglDisplay, configs[0], pbufferAttribs, 0)
            EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)

            val texIds = IntArray(1)
            GLES20.glGenTextures(1, texIds, 0)
            textureId = texIds[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            program = buildGlProgram(OES_VERTEX, OES_FRAGMENT)
            positionHandle = GLES20.glGetAttribLocation(program, "aPosition")
            texCoordHandle = GLES20.glGetAttribLocation(program, "aTextureCoord")
            mvpMatrixHandle = GLES20.glGetUniformLocation(program, "uMVPMatrix")
            stMatrixHandle = GLES20.glGetUniformLocation(program, "uSTMatrix")
            Matrix.setIdentityM(mvpMatrix, 0)
            // Flip vertically for glReadPixels bottom-to-top -> Bitmap top-to-bottom conversion
            Matrix.scaleM(mvpMatrix, 0, 1f, -1f, 1f)

            surfaceTexture = SurfaceTexture(textureId)
            surfaceTexture.setOnFrameAvailableListener(this, callbackHandler)
            surface = Surface(surfaceTexture)
        }

        override fun onFrameAvailable(st: SurfaceTexture?) {
            synchronized(frameSyncObj) {
                frameAvailable = true
                frameSyncObj.notifyAll()
            }
        }

        fun awaitNewImage(timeoutMs: Long = 500L): Boolean {
            val deadlineNs = System.nanoTime() + (timeoutMs * 1_000_000L)
            synchronized(frameSyncObj) {
                while (!frameAvailable) {
                    val remainingNs = deadlineNs - System.nanoTime()
                    if (remainingNs <= 0L) {
                        return false
                    }
                    val waitMs = (remainingNs / 1_000_000L).coerceAtLeast(1L)
                    frameSyncObj.wait(waitMs)
                }
                frameAvailable = false
            }
            surfaceTexture.updateTexImage()
            surfaceTexture.getTransformMatrix(stMatrix)
            return true
        }

        fun drawImage() {
            GLES20.glViewport(0, 0, width, height)
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            GLES20.glDisable(GLES20.GL_CULL_FACE)
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

            GLES20.glUseProgram(program)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)

            quadBuffer.position(0)
            GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, 20, quadBuffer)
            GLES20.glEnableVertexAttribArray(positionHandle)
            quadBuffer.position(3)
            GLES20.glVertexAttribPointer(texCoordHandle, 2, GLES20.GL_FLOAT, false, 20, quadBuffer)
            GLES20.glEnableVertexAttribArray(texCoordHandle)

            GLES20.glUniformMatrix4fv(mvpMatrixHandle, 1, false, mvpMatrix, 0)
            GLES20.glUniformMatrix4fv(stMatrixHandle, 1, false, stMatrix, 0)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glFinish()
        }

        fun readBitmap(): Bitmap {
            readBuffer.clear()
            GLES20.glPixelStorei(GLES20.GL_PACK_ALIGNMENT, 4)
            GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, readBuffer)
            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            readBuffer.rewind()
            bmp.copyPixelsFromBuffer(readBuffer)
            return bmp
        }

        fun release() {
            runCatching { surfaceTexture.setOnFrameAvailableListener(null) }
            runCatching { surface.release() }
            runCatching { surfaceTexture.release() }
            runCatching { callbackThread.quitSafely() }
            if (program != 0) runCatching { GLES20.glDeleteProgram(program) }
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(eglDisplay, eglSurface)
                EGL14.eglDestroyContext(eglDisplay, eglContext)
                EGL14.eglTerminate(eglDisplay)
            }
        }
    }

    private class EncoderInputSurface(
        private val surface: Surface,
        private val width: Int,
        private val height: Int,
    ) {
        private val eglDisplay: EGLDisplay
        private val eglContext: EGLContext
        private val eglSurface: EGLSurface
        private val program: Int
        private val texId: Int
        private val posHandle: Int
        private val texHandle: Int
        private val quadBuffer: FloatBuffer

        init {
            eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val vers = IntArray(2)
            EGL14.eglInitialize(eglDisplay, vers, 0, vers, 1)
            val attribs = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                0x3142, 1, // EGL_RECORDABLE_ANDROID (constant safe across minSdk 24+)
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            EGL14.eglChooseConfig(eglDisplay, attribs, 0, configs, 0, 1, numConfigs, 0)
            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], surface, intArrayOf(EGL14.EGL_NONE), 0)
            EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)

            val quadData = floatArrayOf(
                -1f, -1f, 0f, 0f, 1f,
                1f, -1f, 0f, 1f, 1f,
                -1f, 1f, 0f, 0f, 0f,
                1f, 1f, 0f, 1f, 0f,
            )
            quadBuffer = ByteBuffer.allocateDirect(quadData.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .put(quadData)
            quadBuffer.position(0)

            val texIds = IntArray(1)
            GLES20.glGenTextures(1, texIds, 0)
            texId = texIds[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            // GL_CLAMP_TO_EDGE is MANDATORY for Non-Power-Of-Two textures in OpenGL ES 2.0
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            program = buildGlProgram(TEX2D_VERTEX, TEX2D_FRAGMENT)
            posHandle = GLES20.glGetAttribLocation(program, "aPosition")
            texHandle = GLES20.glGetAttribLocation(program, "aTextureCoord")
        }

        fun makeCurrent() {
            EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
        }

        fun drawBitmap(bmp: Bitmap) {
            val uploadBmp = if (bmp.config == Bitmap.Config.ARGB_8888) {
                bmp
            } else {
                bmp.copy(Bitmap.Config.ARGB_8888, false)
            }
            try {
                GLES20.glViewport(0, 0, width, height)
                GLES20.glDisable(GLES20.GL_BLEND)
                GLES20.glDisable(GLES20.GL_DEPTH_TEST)
                GLES20.glDisable(GLES20.GL_CULL_FACE)
                GLES20.glClearColor(0f, 0f, 0f, 1f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

                GLES20.glUseProgram(program)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
                GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, uploadBmp, 0)

                quadBuffer.position(0)
                GLES20.glVertexAttribPointer(posHandle, 3, GLES20.GL_FLOAT, false, 20, quadBuffer)
                GLES20.glEnableVertexAttribArray(posHandle)
                quadBuffer.position(3)
                GLES20.glVertexAttribPointer(texHandle, 2, GLES20.GL_FLOAT, false, 20, quadBuffer)
                GLES20.glEnableVertexAttribArray(texHandle)

                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                GLES20.glFinish()
            } finally {
                if (uploadBmp !== bmp && !uploadBmp.isRecycled) {
                    uploadBmp.recycle()
                }
            }
        }

        fun setPresentationTime(nsecs: Long) {
            EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, nsecs)
        }

        fun swapBuffers() {
            EGL14.eglSwapBuffers(eglDisplay, eglSurface)
        }

        fun release() {
            if (texId != 0) runCatching { GLES20.glDeleteTextures(1, intArrayOf(texId), 0) }
            if (program != 0) runCatching { GLES20.glDeleteProgram(program) }
            if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroySurface(eglDisplay, eglSurface)
                EGL14.eglDestroyContext(eglDisplay, eglContext)
                EGL14.eglTerminate(eglDisplay)
            }
            runCatching { surface.release() }
        }
    }

    private fun buildGlProgram(vertexSrc: String, fragmentSrc: String): Int {
        fun compileShader(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
            return s
        }
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vs)
        GLES20.glAttachShader(p, fs)
        GLES20.glLinkProgram(p)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        return p
    }

    private const val OES_VERTEX = """
        uniform mat4 uMVPMatrix;
        uniform mat4 uSTMatrix;
        attribute vec4 aPosition;
        attribute vec4 aTextureCoord;
        varying vec2 vTextureCoord;
        void main() {
            gl_Position = uMVPMatrix * aPosition;
            vTextureCoord = (uSTMatrix * aTextureCoord).xy;
        }
    """

    private const val OES_FRAGMENT = """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;
        varying vec2 vTextureCoord;
        uniform samplerExternalOES sTexture;
        void main() {
            gl_FragColor = texture2D(sTexture, vTextureCoord);
        }
    """

    private const val TEX2D_VERTEX = """
        attribute vec4 aPosition;
        attribute vec2 aTextureCoord;
        varying vec2 vTextureCoord;
        void main() {
            gl_Position = aPosition;
            vTextureCoord = aTextureCoord;
        }
    """

    private const val TEX2D_FRAGMENT = """
        precision mediump float;
        varying vec2 vTextureCoord;
        uniform sampler2D sTexture;
        void main() {
            gl_FragColor = texture2D(sTexture, vTextureCoord);
        }
    """
}
