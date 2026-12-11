package com.idealplayer.app.ui.player

import androidx.lifecycle.ViewModelStore
import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.datastore.AppSettings
import com.idealplayer.app.core.datastore.SettingsDataStore
import com.idealplayer.app.core.model.Channel
import com.idealplayer.app.core.model.Movie
import com.idealplayer.app.core.player.*
import com.idealplayer.app.data.repository.ContentRepository
import com.idealplayer.app.data.repository.PlaybackSourceResolver
import com.idealplayer.app.data.repository.PlaylistRepository
import io.mockk.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LiveReconnectViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()
    private val player = mockk<PlayerManager>(relaxed = true)
    private val state = MutableStateFlow(PlayerState())
    private val metrics = MutableStateFlow(PlaybackMetricsSnapshot())
    private val retryState = MutableStateFlow(RetryState())
    private val retry = mockk<StreamRetryManager>(relaxed = true)
    private val writer = mockk<PlaybackProgressWriter>(relaxed = true)
    private val resolver = mockk<PlaybackSourceResolver>(relaxed = true)
    private var nextRequestId = 0L
    private lateinit var viewModel: PlayerViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(dispatcher)
        every { player.isOwner(any()) } returns true
        every { player.state } returns state
        every { player.diagnostics } returns MutableStateFlow(PlaybackDiagnostics())
        every { player.sessionState } returns MutableStateFlow(PlaybackSessionState.Idle)
        every { player.metrics } returns metrics
        every { retry.state } returns retryState
        every { writer.enqueue(any()) } returns CompletableDeferred(true)
        coEvery { player.play(any(), any(), any(), any()) } coAnswers {
            val reqId = ++nextRequestId
            metrics.value = PlaybackMetricsSnapshot(requestId = reqId)
            state.value = PlayerState(
                requestId = reqId,
                playbackState = PlaybackState.PLAYING,
                isPlaying = true,
                isPlaybackConfirmed = true
            )
        }
        val settings = mockk<SettingsDataStore> {
            every { settings } returns flowOf(AppSettings(liveReconnectOnFailure = true))
        }
        val content = mockk<ContentRepository>(relaxed = true) {
            every { accessChanges } returns emptyFlow()
            coEvery { canPlay(any(), any()) } returns true
            coEvery { getChannel(7L) } returns Channel(
                id = 7L,
                playlistId = 1L,
                name = "News HD",
                streamUrl = "https://example.test/live/u/p/7.ts"
            )
            coEvery { getMovie(22L) } returns Movie(
                id = 22L,
                playlistId = 1L,
                name = "Sample Movie",
                streamUrl = "https://example.test/movie.mp4"
            )
        }
        val playlists = mockk<PlaylistRepository> {
            every { getActivePlaylistSummary() } returns flowOf(null)
        }
        val sleep = mockk<SleepTimerManager>(relaxed = true) {
            every { state } returns MutableStateFlow(SleepTimerState())
            every { availableOptions } returns listOf(15)
        }
        viewModel = PlayerViewModel(
            player,
            settings,
            content,
            playlists,
            retry,
            sleep,
            mockk(relaxed = true),
            mockk(relaxed = true),
            writer,
            resolver
        )
        store.put("player", viewModel)
    }

    @After
    fun cleanup() {
        store.clear()
        dispatcher.scheduler.runCurrent()
        Dispatchers.resetMain()
    }

    private fun viewModelTest(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        try {
            block()
        } finally {
            store.clear()
            runCurrent()
        }
    }

    @Test
    fun `confirmed live ENDED silently reconnects three times then escalates on fourth`() = viewModelTest {
        viewModel.init("https://example.test/live/u/p/7.ts", "News HD", 0L, 7L, "LIVE", "")
        advanceTimeBy(1_000L)
        runCurrent()
        viewModel.session.first { it.currentChannel?.id == 7L }
        advanceTimeBy(1_000L)
        runCurrent()
        assertThat(nextRequestId).isEqualTo(1L)

        // Three silent reconnects within the 60s window
        repeat(3) { index ->
            val expectedBefore = (index + 1).toLong()
            state.value = PlayerState(
                requestId = expectedBefore,
                playbackState = PlaybackState.ENDED,
                isPlaying = false,
                isPlaybackConfirmed = false
            )
            runCurrent()
            advanceTimeBy(LIVE_SILENT_RECONNECT_DELAY_MS + 1_000L)
            runCurrent()
            assertThat(nextRequestId).isEqualTo(expectedBefore + 1L)
        }
        verify(exactly = 0) { retry.startRetry(any(), any(), any(), any()) }

        // Fourth ENDED within 60s exhausts budget and escalates to normal retry/error flow
        state.value = PlayerState(
            requestId = 4L,
            playbackState = PlaybackState.ENDED,
            isPlaying = false,
            isPlaybackConfirmed = false
        )
        runCurrent()
        advanceTimeBy(LIVE_SILENT_RECONNECT_DELAY_MS + 1_000L)
        runCurrent()

        assertThat(nextRequestId).isEqualTo(4L)
        verify(exactly = 1) { player.reportPlaybackFailure(PlaybackFailure.Network, any()) }
        verify(exactly = 1) { retry.startRetry(any(), PlaybackFailure.Network, any(), any()) }
    }

    @Test
    fun `confirmed live ERROR escalates to retry manager`() = viewModelTest {
        viewModel.init("https://example.test/live/u/p/7.ts", "News HD", 0L, 7L, "LIVE", "")
        advanceTimeBy(1_000L)
        runCurrent()
        viewModel.session.first { it.currentChannel?.id == 7L }
        advanceTimeBy(1_000L)
        runCurrent()
        assertThat(nextRequestId).isEqualTo(1L)

        state.value = PlayerState(
            requestId = 1L,
            playbackState = PlaybackState.ERROR,
            errorMessage = "Connection reset",
            failure = PlaybackFailure.Network
        )
        runCurrent()

        verify(exactly = 1) { retry.startRetry("Connection reset", PlaybackFailure.Network, any(), any()) }
    }

    @Test
    fun `VOD movie ENDED does not trigger silent reconnect or retry`() = viewModelTest {
        viewModel.init("https://example.test/movie.mp4", "Sample Movie", 0L, 22L, "MOVIE", "")
        advanceTimeBy(500L)
        runCurrent()
        viewModel.session.first { it.movie?.id == 22L }
        advanceTimeBy(500L)
        runCurrent()
        assertThat(nextRequestId).isEqualTo(1L)
        clearMocks(player, answers = false, recordedCalls = true)

        state.value = PlayerState(
            requestId = 1L,
            playbackState = PlaybackState.ENDED,
            isPlaying = false,
            isPlaybackConfirmed = false
        )
        runCurrent()
        advanceTimeBy(2_000L)
        runCurrent()

        coVerify(exactly = 0) { player.play(any(), any(), any(), any()) }
        verify(exactly = 0) { player.reportPlaybackFailure(any(), any()) }
        verify(exactly = 0) { retry.startRetry(any(), any(), any(), any()) }
    }

    @Test
    fun `manual retryCurrent cancels automatic retry manager before replaying`() = viewModelTest {
        viewModel.init("https://example.test/live/u/p/7.ts", "News HD", 0L, 7L, "LIVE", "")
        advanceTimeBy(1_000L)
        runCurrent()
        viewModel.session.first { it.currentChannel?.id == 7L }
        advanceTimeBy(1_000L)
        runCurrent()
        clearMocks(player, retry, answers = false, recordedCalls = true)

        viewModel.retryCurrent(manual = true)
        advanceTimeBy(500L)
        runCurrent()

        verify(exactly = 1) { retry.cancel() }
        coVerify(exactly = 1) { player.play("https://example.test/live/u/p/7.ts", 0L, PlaybackProfile.LIVE, any()) }
    }

    @Test
    fun `confirmed live uninterrupted buffering over 8s triggers reconnect while recovery before 8s does not`() = viewModelTest {
        viewModel.init("https://example.test/live/u/p/7.ts", "News HD", 0L, 7L, "LIVE", "")
        advanceTimeBy(1_000L)
        runCurrent()
        viewModel.session.first { it.currentChannel?.id == 7L }
        advanceTimeBy(1_000L)
        runCurrent()
        assertThat(nextRequestId).isEqualTo(1L)

        // Transient buffering for 5s followed by PLAYING must NOT reconnect
        state.value = PlayerState(
            requestId = 1L,
            playbackState = PlaybackState.BUFFERING,
            isPlaying = false,
            bufferedPosition = 10_000L,
            isPlaybackConfirmed = false
        )
        runCurrent()
        advanceTimeBy(5_000L)
        runCurrent()
        assertThat(nextRequestId).isEqualTo(1L)

        state.value = PlayerState(
            requestId = 1L,
            playbackState = PlaybackState.PLAYING,
            isPlaying = true,
            bufferedPosition = 12_000L,
            isPlaybackConfirmed = true
        )
        runCurrent()
        advanceTimeBy(5_000L)
        runCurrent()
        assertThat(nextRequestId).isEqualTo(1L)

        // Uninterrupted buffering with frozen bufferPosition for 8s triggers reconnect
        state.value = PlayerState(
            requestId = 1L,
            playbackState = PlaybackState.BUFFERING,
            isPlaying = false,
            bufferedPosition = 12_000L,
            isPlaybackConfirmed = false
        )
        runCurrent()
        advanceTimeBy(7_999L)
        runCurrent()
        assertThat(nextRequestId).isEqualTo(1L)

        advanceTimeBy(500L)
        runCurrent()
        assertThat(nextRequestId).isEqualTo(2L)
    }

    @Test
    fun `VOD buffering over 8s does not trigger live stall reconnect`() = viewModelTest {
        viewModel.init("https://example.test/movie.mp4", "Sample Movie", 0L, 22L, "MOVIE", "")
        advanceTimeBy(500L)
        runCurrent()
        viewModel.session.first { it.movie?.id == 22L }
        advanceTimeBy(500L)
        runCurrent()
        clearMocks(player, answers = false, recordedCalls = true)

        state.value = PlayerState(
            requestId = 1L,
            playbackState = PlaybackState.BUFFERING,
            isPlaying = false,
            bufferedPosition = 12_000L,
            isPlaybackConfirmed = false
        )
        runCurrent()
        advanceTimeBy(15_000L)
        runCurrent()

        coVerify(exactly = 0) { player.play(any(), any(), any(), any()) }
        verify(exactly = 0) { retry.startRetry(any(), any(), any(), any()) }
    }
}
