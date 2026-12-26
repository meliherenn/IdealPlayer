package com.idealplayer.app.core.player

/**
 * LibVLC keeps reporting "playing" when a live connection stays open but stops delivering data.
 * The only reliable sign is a clock that no longer moves.
 */
internal class LivePositionStallDetector(private val stallAfterMs: Long = 5_000L) {
    private var lastPositionMs = Long.MIN_VALUE
    private var lastAdvanceAtMs = 0L

    fun reset() {
        lastPositionMs = Long.MIN_VALUE
    }

    /** Returns true while [positionMs] has not changed for [stallAfterMs]. */
    fun isStalled(positionMs: Long, nowMs: Long): Boolean {
        if (positionMs != lastPositionMs) {
            lastPositionMs = positionMs
            lastAdvanceAtMs = nowMs
            return false
        }
        return nowMs - lastAdvanceAtMs >= stallAfterMs
    }
}
