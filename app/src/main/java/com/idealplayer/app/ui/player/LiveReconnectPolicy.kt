package com.idealplayer.app.ui.player

import com.idealplayer.app.core.player.PlaybackState

internal const val LIVE_SILENT_RECONNECT_DELAY_MS = 500L
internal const val LIVE_SILENT_RECONNECT_MAX_ATTEMPTS = 3
internal const val LIVE_SILENT_RECONNECT_WINDOW_MS = 60_000L

/**
 * Sliding-window rate limiter shared by silent live recovery paths (unexpected EOF / stall).
 * Allows at most [maxAttempts] silent reconnects within [windowMs] before escalating to normal
 * retry/error UI so a broken stream never loops forever in the background.
 */
internal class LiveReconnectBudget(
    private val maxAttempts: Int = LIVE_SILENT_RECONNECT_MAX_ATTEMPTS,
    private val windowMs: Long = LIVE_SILENT_RECONNECT_WINDOW_MS
) {
    private val attemptTimestampsMs = ArrayDeque<Long>()

    fun tryAcquire(nowMs: Long): Boolean {
        if (maxAttempts <= 0) return false
        evictExpired(nowMs)
        if (attemptTimestampsMs.size >= maxAttempts) {
            return false
        }
        attemptTimestampsMs.addLast(nowMs)
        return true
    }

    fun recentCount(nowMs: Long): Int {
        evictExpired(nowMs)
        return attemptTimestampsMs.size
    }

    fun reset() {
        attemptTimestampsMs.clear()
    }

    private fun evictExpired(nowMs: Long) {
        while (attemptTimestampsMs.isNotEmpty()) {
            val oldest = attemptTimestampsMs.first()
            if (nowMs < oldest || nowMs - oldest >= windowMs) {
                attemptTimestampsMs.removeFirst()
            } else {
                break
            }
        }
    }
}

internal enum class LiveEndedAction {
    IGNORE,
    SILENT_RECONNECT,
    ESCALATE_TO_RETRY,
    REPORT_ERROR_ONLY
}

/**
 * Pure decision rule for [PlaybackState.ENDED] in [PlayerViewModel].
 * VOD and catch-up streams are ignored so normal completion and next-episode auto-play remain intact.
 * Confirmed live streams reconnect silently while within [LiveReconnectBudget], then escalate to
 * the standard retry/error flow.
 */
internal fun resolveLiveEndedAction(
    isLiveContent: Boolean,
    isCatchup: Boolean,
    playbackState: PlaybackState,
    hasConfirmedCurrentContent: Boolean,
    autoReconnectEnabled: Boolean,
    isRetryRunning: Boolean,
    isManagedLivePlaybackRunning: Boolean,
    hasReconnectBudget: Boolean
): LiveEndedAction {
    if (!isLiveContent || isCatchup) return LiveEndedAction.IGNORE
    if (playbackState != PlaybackState.ENDED) return LiveEndedAction.IGNORE
    if (!hasConfirmedCurrentContent || isRetryRunning || isManagedLivePlaybackRunning) {
        return LiveEndedAction.IGNORE
    }
    if (!autoReconnectEnabled) return LiveEndedAction.REPORT_ERROR_ONLY
    return if (hasReconnectBudget) {
        LiveEndedAction.SILENT_RECONNECT
    } else {
        LiveEndedAction.ESCALATE_TO_RETRY
    }
}
