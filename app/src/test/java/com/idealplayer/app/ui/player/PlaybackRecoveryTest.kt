package com.idealplayer.app.ui.player

import androidx.lifecycle.ViewModelStore
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.idealplayer.app.core.datastore.AppSettings
import com.idealplayer.app.core.datastore.SettingsDataStore
import com.idealplayer.app.core.model.Channel
import com.idealplayer.app.core.model.Episode
import com.idealplayer.app.core.model.Movie
import com.idealplayer.app.core.model.PlaylistSummary
import com.idealplayer.app.core.model.PlaylistType
import com.idealplayer.app.core.model.Series
import com.idealplayer.app.core.model.VirtualLiveGroups
import com.idealplayer.app.core.player.*
import com.idealplayer.app.data.repository.ContentRepository
import com.idealplayer.app.data.repository.PlaybackSourceResolver
import com.idealplayer.app.data.repository.PlaylistRepository
import com.idealplayer.app.data.repository.ResolvedPlaybackSource
import io.mockk.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Real view model and retry manager against a player whose streams can be switched off. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PlaybackRecoveryTest {
    private val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()
    private val player = mockk<PlayerManager>(relaxed = true)
    private val state = MutableStateFlow(PlayerState())
    private val metrics = MutableStateFlow(PlaybackMetricsSnapshot())
    private var networkAvailable = true
    private lateinit var retry: StreamRetryManager
    private lateinit var viewModel: PlayerViewModel

    /** Failure per URL fragment; everything else plays. */
    private val dead = mutableMapOf<String, Pair<PlaybackFailure, String>>()
    private val opened = mutableListOf<Pair<String, Long>>()

    private val channels = listOf("A", "B", "C", "D").mapIndexed { index, name -> channel(index + 1L, name, "News") }
    private val favorites = listOf(channels[0], channel(9L, "Z", "Sports"), channels[3])

    private fun channel(id: Long, name: String, group: String) = Channel(
        id = id, playlistId = 1L, name = name, groupTitle = group, streamUrl = "https://example.test/ch$id"
    )

    @Before
    fun setup() {
        Dispatchers.setMain(dispatcher)
        retry = StreamRetryManager(
            context = null,
            dispatcher = dispatcher,
            networkAvailableProvider = { networkAvailable },
            waitForNetworkProvider = { while (!networkAvailable) kotlinx.coroutines.delay(1_000L) },
            stringProvider = { id, _ -> "message $id" },
            delayJitterFraction = { 0.0 }
        )
        every { player.isOwner(any()) } returns true
        every { player.state } returns state
        every { player.diagnostics } returns MutableStateFlow(PlaybackDiagnostics())
        every { player.sessionState } returns MutableStateFlow(PlaybackSessionState.Idle)
        every { player.metrics } returns metrics
        every { player.reportPlaybackFailure(any(), any()) } answers {
            state.value = state.value.copy(playbackState = PlaybackState.ERROR, failure = firstArg())
        }
        coEvery { player.stop(any()) } answers {
            state.value = PlayerState(requestId = state.value.requestId)
        }
        coEvery { player.play(any(), any(), any(), any()) } answers {
            val url = firstArg<String>()
            opened += url to secondArg<Long>()
            val requestId = metrics.value.requestId + 1
            metrics.value = PlaybackMetricsSnapshot(requestId = requestId)
            val failure = dead.entries.firstOrNull { it.key in url }?.value
            state.value = if (failure == null) playing(requestId) else failed(requestId, failure)
        }
        val settings = mockk<SettingsDataStore> {
            every { settings } returns flowOf(AppSettings(liveReconnectOnFailure = true, autoPlayNextEpisode = true))
        }
        val all = channels + favorites[1]
        val content = mockk<ContentRepository>(relaxed = true) {
            every { accessChanges } returns emptyFlow()
            every { observeCatalogRevision(any()) } returns emptyFlow()
            coEvery { canPlay(any(), any()) } returns true
            coEvery { getChannel(any()) } answers { all.first { it.id == firstArg<Long>() } }
            every { getChannels(1L) } returns flowOf(all)
            every { getChannelGroups(1L) } returns flowOf(listOf("News", "Sports"))
            every { getChannelsByGroup(1L, any()) } answers { flowOf(all.filter { it.groupTitle == secondArg<String>() }) }
            every { getFavoriteChannels(1L) } returns flowOf(favorites)
            every { getRecentlyWatchedChannels(1L) } returns flowOf(emptyList())
            coEvery { getMovie(any()) } returns Movie(id = 22L, playlistId = 1L, name = "Film", streamUrl = "https://example.test/film")
            coEvery { getEpisode(any()) } answers { episodes.first { it.id == firstArg<Long>() } }
            coEvery { getAllEpisodes(5L) } returns episodes
            coEvery { getSeriesById(5L) } returns Series(id = 5L, playlistId = 1L, name = "Show")
        }
        val resolver = mockk<PlaybackSourceResolver> {
            coEvery { resolve(any(), any(), any()) } answers {
                val id = firstArg<Long>()
                all.firstOrNull { it.id == id }?.let { ResolvedPlaybackSource(it.streamUrl, it.name, it.groupTitle) }
                    ?: ResolvedPlaybackSource("https://example.test/ep$id", "Episode $id")
            }
        }
        val playlists = mockk<PlaylistRepository>(relaxed = true) {
            every { getActivePlaylistSummary() } returns flowOf(
                PlaylistSummary(1L, "List", PlaylistType.M3U_URL, isActive = true, channelCount = 5, movieCount = 1, seriesCount = 1)
            )
        }
        val sleep = mockk<SleepTimerManager>(relaxed = true) {
            every { state } returns MutableStateFlow(SleepTimerState())
            every { availableOptions } returns listOf(15)
        }
        val writer = mockk<PlaybackProgressWriter>(relaxed = true) {
            every { enqueue(any()) } returns CompletableDeferred(true)
        }
        viewModel = PlayerViewModel(
            player, settings, content, playlists, retry, sleep,
            mockk(relaxed = true), mockk(relaxed = true), writer, resolver
        )
        store.put("player", viewModel)
    }

    private val episodes = (31L..34L).mapIndexed { index, id ->
        Episode(
            id = id, seriesId = 5L, seasonNumber = 1, episodeNumber = index + 1, name = "E$id",
            streamUrl = "https://example.test/ep$id", lastPosition = 1_000_000L, totalDuration = 1_000_000L
        )
    }

    @After
    fun cleanup() {
        store.clear()
        retry.release()
        dispatcher.scheduler.runCurrent()
        Dispatchers.resetMain()
    }

    private fun playing(requestId: Long, position: Long = 0L, duration: Long = 0L) = PlayerState(
        requestId = requestId, playbackState = PlaybackState.PLAYING, isPlaying = true,
        isPlaybackConfirmed = true, currentPosition = position, duration = duration
    )

    private fun failed(requestId: Long, failure: Pair<PlaybackFailure, String>) = PlayerState(
        requestId = requestId, playbackState = PlaybackState.ERROR,
        errorMessage = failure.second, failure = failure.first
    )

    private fun recoveryTest(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        try {
            block()
        } finally {
            store.clear()
            retry.cancel()
            runCurrent()
        }
    }

    /** The view model reads its lists on Dispatchers.IO; give those real threads time to answer. */
    private fun TestScope.settle(ms: Long = 1_500L) {
        var left = ms
        while (left > 0) {
            advanceTimeBy(100L)
            runCurrent()
            Thread.sleep(2)
            left -= 100L
        }
    }

    private fun TestScope.open(channelId: Long, group: String = "") {
        viewModel.init("", "", 0L, channelId, "LIVE", group)
        settle(3_000L)
        assertThat(viewModel.session.value.currentChannel?.id).isEqualTo(channelId)
    }

    @Test
    fun `a channel that dies while playing is retried a bounded number of times`() = recoveryTest {
        open(1L)
        dead["ch1"] = PlaybackFailure.Network to "Connection reset"
        opened.clear()
        state.value = failed(metrics.value.requestId, dead.getValue("ch1"))

        advanceTimeBy(60L * 60_000L)
        runCurrent()

        // Three quick retries plus five widely spaced ones.
        assertThat(opened.size).isAtMost(8)
        assertThat(opened.size).isAtLeast(4)
        assertThat(retry.state.value.isRetrying).isFalse()
        assertThat(viewModel.liveChannelSwitch.value.failure).isEqualTo(PlaybackFailure.Network)
    }

    @Test
    fun `a stream that returns after the quick retries recovers without the viewer`() = recoveryTest {
        open(1L)
        dead["ch1"] = PlaybackFailure.Network to "Connection reset"
        state.value = failed(metrics.value.requestId, dead.getValue("ch1"))
        advanceTimeBy(25_000L)
        dead.clear()
        advanceTimeBy(60_000L)
        runCurrent()

        assertThat(state.value.isPlaybackConfirmed).isTrue()
        assertThat(viewModel.liveChannelSwitch.value.errorMessage).isNull()
        assertThat(retry.state.value).isEqualTo(RetryState())
    }

    @Test
    fun `a long network outage recovers when the network returns`() = recoveryTest {
        open(1L)
        dead["ch1"] = PlaybackFailure.Network to "Connection reset"
        networkAvailable = false
        state.value = failed(metrics.value.requestId, dead.getValue("ch1"))
        advanceTimeBy(3 * 60 * 60_000L)
        assertThat(opened.size).isAtMost(6)
        networkAvailable = true
        dead.clear()
        advanceTimeBy(5_000L)
        runCurrent()

        assertThat(state.value.isPlaybackConfirmed).isTrue()
    }

    @Test
    fun `the reason of a refused first open survives the engine reset and is not retried`() = recoveryTest {
        dead["ch1"] = PlaybackFailure.Authorization to "Response code: 401"
        viewModel.init("", "", 0L, 1L, "LIVE", "")
        settle(3_000L)
        advanceTimeBy(60_000L)
        runCurrent()

        assertThat(viewModel.liveChannelSwitch.value.failure).isEqualTo(PlaybackFailure.Authorization)
        assertThat(opened).hasSize(1)
    }

    @Test
    fun `a failed zap returns to the previous channel and leaves no error card over it`() = recoveryTest {
        open(1L)
        dead["ch2"] = PlaybackFailure.NotFound to "Response code: 404"
        val notices = mutableListOf<String>()
        val collector = backgroundScope.launch { viewModel.failedSwitchNotice.collect(notices::add) }
        runCurrent()

        assertThat(viewModel.playNextChannel()?.id).isEqualTo(2L)
        settle()

        assertThat(opened.last().first).contains("ch1")
        assertThat(viewModel.liveChannelSwitch.value.errorMessage).isNull()
        assertThat(notices).containsExactly("B")
        // Zapping continues from the channel on screen, not from the one that failed.
        assertThat(viewModel.playNextChannel()?.id).isEqualTo(2L)
        collector.cancel()
    }

    @Test
    fun `an ended stream that is given up on releases the engine`() = recoveryTest {
        open(1L)
        repeat(4) {
            state.value = PlayerState(requestId = metrics.value.requestId, playbackState = PlaybackState.ENDED)
            if (it == 3) clearMocks(player, answers = false, recordedCalls = true)
            settle(200L)
            if (it < 3) settle(2_000L)
        }

        coVerifyOrder {
            player.stop(any())
            player.reportPlaybackFailure(PlaybackFailure.Network, any())
        }
    }

    @Test
    fun `a stalled stream that is given up on stops and still reports the failure`() = recoveryTest {
        open(1L)
        repeat(4) {
            state.value = PlayerState(requestId = metrics.value.requestId, playbackState = PlaybackState.BUFFERING)
            settle(9_000L)
        }

        verify { player.reportPlaybackFailure(PlaybackFailure.Timeout, any()) }
        coVerify { player.stop(any()) }
    }

    @Test
    fun `a finished episode starts over instead of chaining through the season`() = recoveryTest {
        viewModel.init("https://example.test/ep31", "E31", 0L, 31L, "SERIES", "")
        settle()
        opened.clear()
        viewModel.playNextEpisode()
        settle(5_000L)

        assertThat(opened).containsExactly("https://example.test/ep32" to 0L)
    }

    @Test
    fun `a film interrupted by the network resumes where it was`() = recoveryTest {
        viewModel.init("https://example.test/film", "Film", 0L, 22L, "MOVIE", "")
        settle()
        state.value = playing(metrics.value.requestId, position = 600_000L, duration = 6_000_000L)
        runCurrent()
        opened.clear()
        state.value = failed(metrics.value.requestId, PlaybackFailure.Network to "Connection reset")
            .copy(currentPosition = 600_000L)
        settle(4_000L)

        assertThat(opened).containsExactly("https://example.test/film" to 600_000L)
    }

    @Test
    fun `a film that does not exist fails at once`() = recoveryTest {
        dead["film"] = PlaybackFailure.NotFound to "Response code: 404"
        viewModel.init("https://example.test/film", "Film", 0L, 22L, "MOVIE", "")
        settle(20_000L)

        assertThat(opened).hasSize(1)
    }

    @Test
    fun `zapping from favorites stays in favorites`() = recoveryTest {
        open(1L, VirtualLiveGroups.FAVORITES)

        for (expected in listOf(9L, 4L)) {
            assertThat(viewModel.playNextChannel()?.id).isEqualTo(expected)
            settle()
            assertWithMessage("channel after zap").that(viewModel.session.value.currentChannel?.id).isEqualTo(expected)
            assertThat(viewModel.session.value.liveGroup).isEqualTo(VirtualLiveGroups.FAVORITES)
        }
        assertThat(viewModel.playNextChannel()).isNull()
    }

    @Test
    fun `a channel picked in another group continues in that group`() = recoveryTest {
        open(1L, VirtualLiveGroups.FAVORITES)
        viewModel.loadChannelBrowser("News")
        settle()
        viewModel.playChannel(channels[1], fromBrowser = true)
        settle()

        assertThat(viewModel.session.value.liveGroup).isEqualTo("News")
        assertThat(viewModel.playNextChannel()?.id).isEqualTo(3L)
    }

    @Test
    fun `recent channels keep their order while zapping`() {
        val (a, b, c) = channels
        assertThat(keepNavigationOrder(listOf(b, a, c), listOf(a, b, c), b.id)).containsExactly(a, b, c).inOrder()
        assertThat(keepNavigationOrder(listOf(b, c), listOf(a, b, c), b.id)).containsExactly(b, c).inOrder()
        assertThat(keepNavigationOrder(listOf(b, a), listOf(c), b.id)).containsExactly(b, a).inOrder()
    }
}
