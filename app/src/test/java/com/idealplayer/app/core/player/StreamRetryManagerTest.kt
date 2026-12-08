package com.idealplayer.app.core.player

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StreamRetryManagerTest {

    // We test only the pure logic parts that don't need Android Context
    // The full StreamRetryManager requires Context, so we test the data classes
    // and classification logic via a testable wrapper.

    // ─── RetryState ────────────────────────────────────────────────────────────

    @Test
    fun `default RetryState is idle`() {
        val state = RetryState()
        assertThat(state.isRetrying).isFalse()
        assertThat(state.attempt).isEqualTo(0)
        assertThat(state.maxAttempts).isEqualTo(3)
        assertThat(state.nextRetryInSeconds).isEqualTo(0)
    }

    @Test
    fun `RetryState is retrying`() {
        val state = RetryState(
            isRetrying = true,
            attempt = 1,
            maxAttempts = 3,
            errorType = StreamErrorType.STREAM_OFFLINE,
            userMessage = "Yayın kapalı",
            nextRetryInSeconds = 2
        )
        assertThat(state.isRetrying).isTrue()
        assertThat(state.attempt).isEqualTo(1)
        assertThat(state.errorType).isEqualTo(StreamErrorType.STREAM_OFFLINE)
    }

    // ─── StreamErrorType enum ──────────────────────────────────────────────────

    @Test
    fun `StreamErrorType values are defined`() {
        assertThat(StreamErrorType.values()).asList().containsAtLeast(
            StreamErrorType.NO_INTERNET,
            StreamErrorType.STREAM_OFFLINE,
            StreamErrorType.PLAYBACK_ERROR,
            StreamErrorType.UNKNOWN
        )
    }

    // ─── PlayerState error detection ─────────────────────────────────────────

    @Test
    fun `PlayerState with errorMessage is ERROR state`() {
        val state = PlayerState(
            playbackState = PlaybackState.ERROR,
            errorMessage = "Stream offline"
        )
        assertThat(state.playbackState).isEqualTo(PlaybackState.ERROR)
        assertThat(state.errorMessage).isNotNull()
    }

    @Test
    fun `PlayerState without error is not ERROR`() {
        val state = PlayerState(playbackState = PlaybackState.PLAYING)
        assertThat(state.playbackState).isNotEqualTo(PlaybackState.ERROR)
        assertThat(state.errorMessage).isNull()
    }

    // ─── PlaybackState transitions ─────────────────────────────────────────────

    @Test
    fun `playback error triggers retry logic`() {
        // Simulate: error → retry state → playing
        val errorState = RetryState(
            isRetrying = true,
            attempt = 1,
            maxAttempts = 3,
            errorType = StreamErrorType.STREAM_OFFLINE,
            userMessage = "Yayın şu an kapalı, yeniden deneniyor... (1/3)",
            nextRetryInSeconds = 2
        )
        assertThat(errorState.isRetrying).isTrue()
        assertThat(errorState.userMessage).contains("1/3")

        val successState = RetryState()
        assertThat(successState.isRetrying).isFalse()
    }

    // ─── Backoff progression ──────────────────────────────────────────────────

    @Test
    fun `backoff delays progress 1s 3s 8s and enforce 5s floor for connection limit`() {
        assertThat(computeRetryDelayMs(1, StreamErrorType.STREAM_OFFLINE, 0.0)).isEqualTo(1_000L)
        assertThat(computeRetryDelayMs(2, StreamErrorType.STREAM_OFFLINE, 0.0)).isEqualTo(3_000L)
        assertThat(computeRetryDelayMs(3, StreamErrorType.STREAM_OFFLINE, 0.0)).isEqualTo(8_000L)

        // ±20% jitter stays within bounds
        assertThat(computeRetryDelayMs(2, StreamErrorType.STREAM_OFFLINE, -0.2)).isEqualTo(2_400L)
        assertThat(computeRetryDelayMs(2, StreamErrorType.STREAM_OFFLINE, 0.2)).isEqualTo(3_600L)

        // CONNECTION_LIMIT never retries sooner than 5 seconds even with negative jitter
        assertThat(computeRetryDelayMs(1, StreamErrorType.CONNECTION_LIMIT, -0.2)).isEqualTo(5_000L)
        assertThat(computeRetryDelayMs(2, StreamErrorType.CONNECTION_LIMIT, 0.0)).isEqualTo(5_000L)
        assertThat(computeRetryDelayMs(3, StreamErrorType.CONNECTION_LIMIT, 0.0)).isEqualTo(8_000L)
    }

    // ─── Virtual-time retry loop ──────────────────────────────────────────────

    private fun createTestManager(
        dispatcher: TestDispatcher,
        networkAvailable: () -> Boolean = { true }
    ): StreamRetryManager = StreamRetryManager(
        context = null,
        dispatcher = dispatcher,
        networkAvailableProvider = networkAvailable,
        waitForNetworkProvider = {},
        stringProvider = { resId, args ->
            if (args.isEmpty()) "res:$resId" else "res:$resId(${args.joinToString(",")})"
        },
        delayJitterFraction = { 0.0 }
    )

    @Test
    fun `retry loop awaits a slow 13s attempt before scheduling the next round`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val manager = createTestManager(dispatcher)
        try {
            val attempt1Gate = CompletableDeferred<Boolean>()
            var attemptCount = 0
            var exhaustedType: StreamErrorType? = null

            manager.startRetry(
                errorMessage = "Connection reset",
                failure = PlaybackFailure.Network,
                onRetry = {
                    attemptCount++
                    if (attemptCount == 1) attempt1Gate.await() else true
                },
                onExhausted = { exhaustedType = it }
            )
            runCurrent()
            assertThat(manager.state.value.isRetrying).isTrue()
            assertThat(manager.state.value.attempt).isEqualTo(1)
            assertThat(manager.state.value.nextRetryInSeconds).isEqualTo(1)

            // Wait for 1s countdown -> attempt 1 starts
            advanceTimeBy(1_000L)
            runCurrent()
            assertThat(attemptCount).isEqualTo(1)
            assertThat(manager.state.value.nextRetryInSeconds).isEqualTo(0)

            // Even after 13 seconds in flight, attempt 2 must NOT start prematurely
            advanceTimeBy(13_000L)
            runCurrent()
            assertThat(attemptCount).isEqualTo(1)
            assertThat(manager.state.value.isRetrying).isTrue()
            assertThat(exhaustedType).isNull()

            // Complete attempt 1 as failed -> attempt 2 countdown (3s) begins
            attempt1Gate.complete(false)
            runCurrent()
            assertThat(manager.state.value.attempt).isEqualTo(2)
            assertThat(manager.state.value.nextRetryInSeconds).isEqualTo(3)

            advanceTimeBy(3_000L)
            runCurrent()
            // Attempt 2 returned true -> cycle finishes cleanly without exhaustion
            assertThat(attemptCount).isEqualTo(2)
            assertThat(manager.state.value.isRetrying).isFalse()
            assertThat(exhaustedType).isNull()
        } finally {
            manager.release()
            runCurrent()
        }
    }

    @Test
    fun `exhausted fires only after the third attempt returns false`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val manager = createTestManager(dispatcher)
        try {
            val attempt3Gate = CompletableDeferred<Boolean>()
            var attemptCount = 0
            var exhaustedType: StreamErrorType? = null

            manager.startRetry(
                errorMessage = "Server offline",
                failure = PlaybackFailure.ServerError,
                onRetry = {
                    attemptCount++
                    if (attemptCount == 3) attempt3Gate.await() else false
                },
                onExhausted = { exhaustedType = it }
            )
            runCurrent()

            // Attempt 1 (1s) + Attempt 2 (3s) + Attempt 3 countdown (8s)
            advanceTimeBy(1_000L + 3_000L + 8_000L)
            runCurrent()
            assertThat(attemptCount).isEqualTo(3)
            // Attempt 3 is still running: must NOT report exhausted yet
            assertThat(exhaustedType).isNull()
            assertThat(manager.state.value.isRetrying).isTrue()

            attempt3Gate.complete(false)
            runCurrent()
            assertThat(exhaustedType).isEqualTo(StreamErrorType.STREAM_OFFLINE)
            assertThat(manager.state.value.isRetrying).isFalse()
        } finally {
            manager.release()
            runCurrent()
        }
    }

    @Test
    fun `onPlaybackSuccess and cancel stop pending retries immediately`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val manager = createTestManager(dispatcher)
        try {
            var attemptCount = 0
            var exhausted = false
            manager.startRetry(
                errorMessage = "HTTP 406",
                failure = PlaybackFailure.ConnectionLimit,
                onRetry = {
                    attemptCount++
                    false
                },
                onExhausted = { exhausted = true }
            )
            runCurrent()
            assertThat(manager.state.value.nextRetryInSeconds).isEqualTo(5)

            // Wait 4s (< 5s CONNECTION_LIMIT floor): attempt 1 must not have fired yet
            advanceTimeBy(4_000L)
            runCurrent()
            assertThat(attemptCount).isEqualTo(0)

            manager.onPlaybackSuccess()
            advanceTimeBy(20_000L)
            runCurrent()
            assertThat(attemptCount).isEqualTo(0)
            assertThat(exhausted).isFalse()
            assertThat(manager.state.value.isRetrying).isFalse()
        } finally {
            manager.release()
            runCurrent()
        }
    }

    // ─── User messages per error type ─────────────────────────────────────────

    @Test
    fun `no internet message contains network check text`() {
        assertThat(retryAttemptMessageRes(StreamErrorType.NO_INTERNET))
            .isEqualTo(R.string.retry_no_internet_attempt)
    }

    @Test
    fun `stream offline message contains retry text`() {
        assertThat(retryAttemptMessageRes(StreamErrorType.STREAM_OFFLINE))
            .isEqualTo(R.string.retry_stream_offline_attempt)
    }

    @Test
    fun `messages include attempt counter`() {
        assertThat(retryAttemptMessageRes(StreamErrorType.PLAYBACK_ERROR))
            .isEqualTo(R.string.retry_playback_error_attempt)
        assertThat(retryAttemptMessageRes(StreamErrorType.UNKNOWN))
            .isEqualTo(R.string.retry_unknown_attempt)
    }

    @Test
    fun `exhausted messages map each error type to a localized resource`() {
        assertThat(retryExhaustedMessageRes(StreamErrorType.NO_INTERNET))
            .isEqualTo(R.string.retry_no_internet_exhausted)
        assertThat(retryExhaustedMessageRes(StreamErrorType.STREAM_OFFLINE))
            .isEqualTo(R.string.retry_stream_offline_exhausted)
        assertThat(retryExhaustedMessageRes(StreamErrorType.PLAYBACK_ERROR))
            .isEqualTo(R.string.retry_playback_error_exhausted)
    }
}
