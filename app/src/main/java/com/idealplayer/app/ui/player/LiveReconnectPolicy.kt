package com.idealplayer.app.ui.player

import com.idealplayer.app.core.player.LiveLatencyMode
import com.idealplayer.app.core.player.PlaybackState
import java.util.Locale

internal const val LIVE_SILENT_RECONNECT_DELAY_MS = 500L
internal const val LIVE_SILENT_RECONNECT_MAX_ATTEMPTS = 3
internal const val LIVE_SILENT_RECONNECT_WINDOW_MS = 60_000L
internal const val LIVE_BUFFERING_STALL_TIMEOUT_MS = 8_000L
internal const val LIVE_BUFFERING_STALL_LOW_LATENCY_MS = 5_000L
internal const val LIVE_BUFFERING_STALL_STABLE_MS = 12_000L
internal const val LIVE_BUFFERING_PROGRESS_BUCKET_MS = 500L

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

/**
 * Duration of uninterrupted BUFFERING (without buffer advancement) after confirmed live playback
 * before triggering a live-edge reconnect.
 */
internal fun resolveLiveBufferingStallTimeoutMs(liveLatencyMode: String): Long =
    when (liveLatencyMode.trim().uppercase(Locale.ROOT)) {
        LiveLatencyMode.LOW_LATENCY.name -> LIVE_BUFFERING_STALL_LOW_LATENCY_MS
        LiveLatencyMode.STABLE.name -> LIVE_BUFFERING_STALL_STABLE_MS
        else -> LIVE_BUFFERING_STALL_TIMEOUT_MS
    }

internal enum class LiveStallAction {
    IGNORE,
    SILENT_RECONNECT,
    ESCALATE_TO_RETRY,
    REPORT_ERROR_ONLY
}

/**
 * Pure decision rule for an uninterrupted BUFFERING stall on a confirmed live stream.
 * Shares [LiveReconnectBudget] with [resolveLiveEndedAction] so repeated stalls escalate
 * to the standard retry/error flow instead of reconnecting forever.
 */
internal fun resolveLiveStallAction(
    isLiveContent: Boolean,
    isCatchup: Boolean,
    playbackState: PlaybackState,
    hasConfirmedCurrentContent: Boolean,
    autoReconnectEnabled: Boolean,
    isRetryRunning: Boolean,
    isManagedLivePlaybackRunning: Boolean,
    hasReconnectBudget: Boolean
): LiveStallAction {
    if (!isLiveContent || isCatchup) return LiveStallAction.IGNORE
    if (playbackState != PlaybackState.BUFFERING) return LiveStallAction.IGNORE
    if (!hasConfirmedCurrentContent || isRetryRunning || isManagedLivePlaybackRunning) {
        return LiveStallAction.IGNORE
    }
    if (!autoReconnectEnabled) return LiveStallAction.REPORT_ERROR_ONLY
    return if (hasReconnectBudget) {
        LiveStallAction.SILENT_RECONNECT
    } else {
        LiveStallAction.ESCALATE_TO_RETRY
    }
}
