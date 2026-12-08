package com.idealplayer.app.ui.player

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.player.PlaybackState
import org.junit.Test

class LiveReconnectPolicyTest {

    @Test
    fun `budget allows at most three attempts within 60s window and refills once expired`() {
        val budget = LiveReconnectBudget(maxAttempts = 3, windowMs = 60_000L)

        assertThat(budget.tryAcquire(1_000L)).isTrue()
        assertThat(budget.tryAcquire(10_000L)).isTrue()
        assertThat(budget.tryAcquire(25_000L)).isTrue()
        assertThat(budget.tryAcquire(59_999L)).isFalse()

        // First attempt at 1_000L expires at 61_000L.
        assertThat(budget.tryAcquire(61_000L)).isTrue()
        assertThat(budget.tryAcquire(62_000L)).isFalse()
        assertThat(budget.recentCount(62_000L)).isEqualTo(3)
    }

    @Test
    fun `budget reset clears prior attempts`() {
        val budget = LiveReconnectBudget(maxAttempts = 2, windowMs = 60_000L)
        assertThat(budget.tryAcquire(1_000L)).isTrue()
        assertThat(budget.tryAcquire(2_000L)).isTrue()
        assertThat(budget.tryAcquire(3_000L)).isFalse()

        budget.reset()
        assertThat(budget.tryAcquire(3_000L)).isTrue()
    }

    @Test
    fun `confirmed live ENDED silently reconnects while budget permits then escalates`() {
        assertThat(
            resolveLiveEndedAction(
                isLiveContent = true,
                isCatchup = false,
                playbackState = PlaybackState.ENDED,
                hasConfirmedCurrentContent = true,
                autoReconnectEnabled = true,
                isRetryRunning = false,
                isManagedLivePlaybackRunning = false,
                hasReconnectBudget = true
            )
        ).isEqualTo(LiveEndedAction.SILENT_RECONNECT)

        assertThat(
            resolveLiveEndedAction(
                isLiveContent = true,
                isCatchup = false,
                playbackState = PlaybackState.ENDED,
                hasConfirmedCurrentContent = true,
                autoReconnectEnabled = true,
                isRetryRunning = false,
                isManagedLivePlaybackRunning = false,
                hasReconnectBudget = false
            )
        ).isEqualTo(LiveEndedAction.ESCALATE_TO_RETRY)
    }

    @Test
    fun `confirmed live ENDED reports failure without auto-retry when reconnect setting is off`() {
        assertThat(
            resolveLiveEndedAction(
                isLiveContent = true,
                isCatchup = false,
                playbackState = PlaybackState.ENDED,
                hasConfirmedCurrentContent = true,
                autoReconnectEnabled = false,
                isRetryRunning = false,
                isManagedLivePlaybackRunning = false,
                hasReconnectBudget = true
            )
        ).isEqualTo(LiveEndedAction.REPORT_ERROR_ONLY)
    }

    @Test
    fun `VOD catchup unconfirmed and in-flight live states ignore ENDED`() {
        assertThat(
            resolveLiveEndedAction(
                isLiveContent = false,
                isCatchup = false,
                playbackState = PlaybackState.ENDED,
                hasConfirmedCurrentContent = true,
                autoReconnectEnabled = true,
                isRetryRunning = false,
                isManagedLivePlaybackRunning = false,
                hasReconnectBudget = true
            )
        ).isEqualTo(LiveEndedAction.IGNORE)

        assertThat(
            resolveLiveEndedAction(
                isLiveContent = true,
                isCatchup = true,
                playbackState = PlaybackState.ENDED,
                hasConfirmedCurrentContent = true,
                autoReconnectEnabled = true,
                isRetryRunning = false,
                isManagedLivePlaybackRunning = false,
                hasReconnectBudget = true
            )
        ).isEqualTo(LiveEndedAction.IGNORE)

        assertThat(
            resolveLiveEndedAction(
                isLiveContent = true,
                isCatchup = false,
                playbackState = PlaybackState.ENDED,
                hasConfirmedCurrentContent = false,
                autoReconnectEnabled = true,
                isRetryRunning = false,
                isManagedLivePlaybackRunning = false,
                hasReconnectBudget = true
            )
        ).isEqualTo(LiveEndedAction.IGNORE)

        assertThat(
            resolveLiveEndedAction(
                isLiveContent = true,
                isCatchup = false,
                playbackState = PlaybackState.ENDED,
                hasConfirmedCurrentContent = true,
                autoReconnectEnabled = true,
                isRetryRunning = true,
                isManagedLivePlaybackRunning = false,
                hasReconnectBudget = true
            )
        ).isEqualTo(LiveEndedAction.IGNORE)

        assertThat(
            resolveLiveEndedAction(
                isLiveContent = true,
                isCatchup = false,
                playbackState = PlaybackState.ENDED,
                hasConfirmedCurrentContent = true,
                autoReconnectEnabled = true,
                isRetryRunning = false,
                isManagedLivePlaybackRunning = true,
                hasReconnectBudget = true
            )
        ).isEqualTo(LiveEndedAction.IGNORE)
    }
}
