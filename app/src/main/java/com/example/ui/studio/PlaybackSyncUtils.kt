package com.example.ui.studio

import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Pure Kotlin helpers for zero-recomposition scrub/playback synchronization
 * and 30fps decoder seek throttling.
 */
object PlaybackSyncUtils {
    const val SCRUB_MIN_SEEK_INTERVAL_MS = 33L
    const val DECODER_SEEK_STALE_TIMEOUT_MS = 160L
    const val AUDIO_DRIFT_RESYNC_THRESHOLD_MS = 140L

    fun shouldDispatchScrubSeek(
        isDecoderSeeking: Boolean,
        nowElapsedMs: Long,
        lastSeekIssuedMs: Long,
        lastSeekDispatchedMs: Long,
        minIntervalMs: Long = SCRUB_MIN_SEEK_INTERVAL_MS,
        decoderStaleTimeoutMs: Long = DECODER_SEEK_STALE_TIMEOUT_MS,
    ): Boolean {
        val stillActivelySeeking = isDecoderSeeking &&
            (nowElapsedMs - lastSeekIssuedMs) in 0L until decoderStaleTimeoutMs
        if (stillActivelySeeking) return false
        return (nowElapsedMs - lastSeekDispatchedMs) >= minIntervalMs
    }

    fun computeScrubTargetMs(
        startMs: Long,
        dragDeltaPx: Float,
        pxPerSec: Float,
        maxDurationMs: Long,
    ): Long {
        val safePxPerSec = pxPerSec.coerceAtLeast(1f)
        val deltaMs = ((dragDeltaPx / safePxPerSec) * 1000f).roundToLong()
        return (startMs + deltaMs).coerceIn(0L, maxDurationMs.coerceAtLeast(0L))
    }

    fun computeScrollTimelineMs(
        scrollPx: Int,
        maxScrollPx: Int,
        pxPerSec: Float,
        maxDurationMs: Long,
    ): Long {
        val safePxPerSec = pxPerSec.coerceAtLeast(1f)
        val clampedPx = scrollPx.coerceIn(0, maxScrollPx.coerceAtLeast(0))
        return ((clampedPx / safePxPerSec) * 1000f)
            .roundToLong()
            .coerceIn(0L, maxDurationMs.coerceAtLeast(0L))
    }

    fun computePlayheadScrollPx(
        playheadMs: Long,
        pxPerSec: Float,
        maxScrollPx: Int,
        maxDurationMs: Long,
    ): Int {
        val clampedMs = playheadMs.coerceIn(0L, maxDurationMs.coerceAtLeast(0L))
        return ((clampedMs / 1000f) * pxPerSec.coerceAtLeast(1f))
            .roundToInt()
            .coerceIn(0, maxScrollPx.coerceAtLeast(0))
    }

    fun computeAudioDriftMs(
        playerPositionMs: Long,
        expectedMediaMs: Long,
    ): Long = kotlin.math.abs(playerPositionMs - expectedMediaMs)
}
