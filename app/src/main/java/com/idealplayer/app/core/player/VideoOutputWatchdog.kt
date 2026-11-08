package com.idealplayer.app.core.player

/**
 * Detects "audio plays, picture frozen": the player keeps advancing (audio clock) while the video
 * decoder releases no new frames. Measured on a Mi TV Stick (Amlogic c2.amlogic.avc.decoder):
 * right after a live stream moves from the preview surface to the full-screen surface the codec
 * can stop consuming input (queued and rendered counters freeze) while audio keeps playing from
 * its buffer. Re-creating the video codec on the current surface brings the picture back.
 * Re-creating the codec on every surface change instead was measured and rejected: the new codec
 * waits for the next keyframe, which on 10 s GOP channels left full screen black for seconds.
 */
internal class VideoOutputWatchdog(
    private val stallThresholdMs: Long = STALL_THRESHOLD_MS,
    private val maxRecoveries: Int = MAX_RECOVERIES
) {
    private var lastRendered = -1
    private var lastProgressAtMs: Long? = null
    private var positionAtLastFrameMs = 0L
    private var decoderIdentity: Any? = null
    private var fastDetectionUntilMs: Long? = null
    var recoveries = 0
        private set

    /**
     * @param watching video track present, surface ready and the player is playing
     * @return true when video has been stuck long enough that a recovery should run now
     */
    fun observe(rendered: Int, positionMs: Long, watching: Boolean, nowMs: Long, decoder: Any? = null): Boolean {
        if (decoder !== decoderIdentity) {
            decoderIdentity = decoder
            lastRendered = -1
        }
        if (positionMs < positionAtLastFrameMs) {
            // The clock jumped back (live window reset, internal discontinuity): measure from here.
            positionAtLastFrameMs = positionMs
        }
        if (!watching || rendered != lastRendered || lastRendered < 0) {
            // Paused/buffering/no surface is not a freeze; a new frame resets the clock.
            lastRendered = rendered
            lastProgressAtMs = nowMs
            positionAtLastFrameMs = positionMs
            return false
        }
        val since = lastProgressAtMs ?: nowMs.also { lastProgressAtMs = it }
        val playbackAdvancedMs = positionMs - positionAtLastFrameMs
        val threshold = fastDetectionUntilMs?.takeIf { nowMs <= it }
            ?.let { minOf(stallThresholdMs, POST_SWAP_THRESHOLD_MS) } ?: stallThresholdMs
        if (nowMs - since < threshold || playbackAdvancedMs < threshold - POSITION_SLACK_MS) {
            return false
        }
        if (recoveries >= maxRecoveries) return false
        recoveries++
        // Give the re-created codec a fresh window before judging again.
        lastProgressAtMs = nowMs
        positionAtLastFrameMs = positionMs
        return true
    }

    fun isWithinPostSwapWindow(nowMs: Long): Boolean = fastDetectionUntilMs?.let { nowMs <= it } == true

    /** New stream or new surface: forget the old frame clock and allow recoveries again. */
    fun reset() {
        lastRendered = -1
        lastProgressAtMs = null
        positionAtLastFrameMs = 0L
        decoderIdentity = null
        recoveries = 0
        fastDetectionUntilMs = null
    }

    /**
     * The video output moved to another surface, where the known freeze happens. Judge the next
     * few seconds with a short window so a frozen picture is repaired before it is noticeable.
     */
    fun onSurfaceSwapped(nowMs: Long) {
        reset()
        fastDetectionUntilMs = nowMs + POST_SWAP_WINDOW_MS
    }

    companion object {
        /** A 25-50 fps stream renders a frame every 20-40 ms; 1.5 s without one is a freeze. */
        const val STALL_THRESHOLD_MS = 1_500L
        const val MAX_RECOVERIES = 2
        /** Healthy output renders 15+ frames in this time; polled every 500 ms. */
        const val POST_SWAP_THRESHOLD_MS = 700L
        const val POST_SWAP_WINDOW_MS = 6_000L
        private const val POSITION_SLACK_MS = 300L
    }
}
