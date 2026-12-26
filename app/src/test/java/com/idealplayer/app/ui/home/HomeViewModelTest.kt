package com.idealplayer.app.ui.home

import androidx.lifecycle.ViewModelStore
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.datastore.AppSettings
import com.idealplayer.app.core.datastore.SettingsDataStore
import com.idealplayer.app.core.model.Channel
import com.idealplayer.app.core.model.WatchHistoryItem
import com.idealplayer.app.core.model.Movie
import com.idealplayer.app.core.model.PlaylistSummary
import com.idealplayer.app.core.model.PlaylistType
import com.idealplayer.app.core.model.Series
import com.idealplayer.app.data.parser.EpgProgram
import com.idealplayer.app.data.repository.ContentRepository
import com.idealplayer.app.data.repository.EpgRepository
import com.idealplayer.app.data.repository.PlaylistRepository
import com.idealplayer.app.data.repository.ProviderAccountRepository
import com.idealplayer.app.ui.live.LiveBrowseMemory
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HomeViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()
    private val activePlaylist = MutableStateFlow<PlaylistSummary?>(null)
    private val settingsFlow = MutableStateFlow(AppSettings())
    private val favoriteChannelsFlow = MutableStateFlow<List<Channel>>(emptyList())
    private val recentChannelsFlow = MutableStateFlow<List<Channel>>(emptyList())
    private val previewChannelsFlow = MutableStateFlow<List<Channel>>(emptyList())
    private val channelGroupCountsFlow = MutableStateFlow<Map<String, Int>>(emptyMap())
    private val favoriteMoviesFlow = MutableStateFlow<List<Movie>>(emptyList())
    private val favoriteSeriesFlow = MutableStateFlow<List<Series>>(emptyList())
    private val latestMoviesFlow = MutableStateFlow<List<Movie>>(emptyList())
    private val latestSeriesFlow = MutableStateFlow<List<Series>>(emptyList())
    private val moviePreviewFlow = MutableStateFlow<List<Movie>>(emptyList())
    private val seriesPreviewFlow = MutableStateFlow<List<Series>>(emptyList())

    private lateinit var playlistRepository: PlaylistRepository
    private lateinit var contentRepository: ContentRepository
    private lateinit var epgRepository: EpgRepository
    private lateinit var settingsDataStore: SettingsDataStore
    private lateinit var providerAccounts: ProviderAccountRepository
    private lateinit var browseMemory: LiveBrowseMemory

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        playlistRepository = mockk(relaxed = true)
        contentRepository = mockk(relaxed = true)
        epgRepository = mockk(relaxed = true)
        settingsDataStore = mockk { every { settings } returns settingsFlow }
        providerAccounts = mockk(relaxed = true)
        browseMemory = LiveBrowseMemory()

        every { playlistRepository.getActivePlaylistSummary() } returns activePlaylist
        coEvery { contentRepository.backfillMissingMovieArtwork(any(), any()) } returns 0
        every { contentRepository.getContinueWatching(any()) } returns flowOf(emptyList())
        every { contentRepository.getUpNextEpisodes(any()) } returns flowOf(emptyList())
        every { contentRepository.getFavoriteChannels(any()) } returns favoriteChannelsFlow
        every { contentRepository.getRecentlyWatchedChannels(any()) } returns recentChannelsFlow
        every { contentRepository.getChannelPreview(any(), any()) } returns previewChannelsFlow
        every { contentRepository.getChannelGroupCounts(any()) } returns channelGroupCountsFlow
        every { contentRepository.getFavoriteMovies(any()) } returns favoriteMoviesFlow
        every { contentRepository.getFavoriteSeries(any()) } returns favoriteSeriesFlow
        every { contentRepository.getLatestAddedMovies(any()) } returns latestMoviesFlow
        every { contentRepository.getLatestAddedSeries(any()) } returns latestSeriesFlow
        every { contentRepository.getMoviePreview(any()) } returns moviePreviewFlow
        every { contentRepository.getSeriesPreview(any()) } returns seriesPreviewFlow
        coEvery { epgRepository.getCurrentProgramsForChannels(any()) } returns emptyMap()
    }

    @After
    fun tearDown() {
        store.clear()
        dispatcher.scheduler.runCurrent()
        Dispatchers.resetMain()
    }

    private fun createViewModel(): HomeViewModel = HomeViewModel(
        playlistRepository = playlistRepository,
        contentRepository = contentRepository,
        epgRepository = epgRepository,
        settingsDataStore = settingsDataStore,
        providerAccounts = providerAccounts,
        liveBrowseMemory = browseMemory
    ).also { store.put("home", it) }

    private fun viewModelTest(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        try {
            block()
        } finally {
            store.clear()
            runCurrent()
        }
    }

    @Test
    fun `selectContent updates focusedContent without re-emitting HomeState`() = viewModelTest {
        val channel = Channel(id = 42L, playlistId = 1L, name = "News HD", streamUrl = "https://example.test/42.ts")
        activePlaylist.value = PlaylistSummary(
            id = 1L,
            name = "Living Room",
            type = PlaylistType.M3U_URL,
            isActive = true,
            channelCount = 10,
            movieCount = 0,
            seriesCount = 0
        )

        val viewModel = createViewModel()
        runCurrent()

        viewModel.state.test {
            val settled = awaitItem()
            assertThat(settled.isLoading).isFalse()

            viewModel.selectContent(channel)
            runCurrent()

            assertThat(viewModel.focusedContent.value).isEqualTo(channel)
            expectNoEvents()
        }
    }

    @Test
    fun `stays loading until every source that decides the hero has answered`() = viewModelTest {
        val lateContinueWatching = MutableSharedFlow<List<WatchHistoryItem>>(replay = 1)
        every { contentRepository.getContinueWatching(any()) } returns lateContinueWatching
        recentChannelsFlow.value = listOf(
            Channel(id = 1L, playlistId = 1L, name = "Demo", streamUrl = "https://example.test/1.ts")
        )
        activePlaylist.value = PlaylistSummary(
            id = 1L,
            name = "Demo",
            type = PlaylistType.M3U_URL,
            isActive = true,
            channelCount = 1,
            movieCount = 0,
            seriesCount = 0
        )

        val viewModel = createViewModel()
        runCurrent()
        assertThat(viewModel.state.value.recentChannels).hasSize(1)
        assertThat(viewModel.state.value.isLoading).isTrue()

        lateContinueWatching.emit(emptyList())
        runCurrent()
        assertThat(viewModel.state.value.isLoading).isFalse()
    }

    @Test
    fun `loads favorite channels, recent channels, channel groups, and bounded EPG nowPlaying`() = viewModelTest {
        val favs = (1L..20L).map { id ->
            Channel(id = id, playlistId = 1L, name = "Fav $id", streamUrl = "https://example.test/$id.ts", isFavorite = true)
        }
        val recents = (15L..35L).map { id ->
            Channel(id = id, playlistId = 1L, name = "Recent $id", streamUrl = "https://example.test/$id.ts")
        }
        val program = EpgProgram(
            channelId = "fav-1",
            title = "Morning News",
            startTime = 1_000L,
            endTime = 5_000L
        )
        favoriteChannelsFlow.value = favs
        recentChannelsFlow.value = recents
        channelGroupCountsFlow.value = linkedMapOf("News" to 12, "Sports" to 8, "" to 2, "Zero" to 0)
        coEvery { epgRepository.getCurrentProgramsForChannels(any()) } returns mapOf(1L to program)

        activePlaylist.value = PlaylistSummary(
            id = 1L,
            name = "IPTV",
            type = PlaylistType.M3U_URL,
            isActive = true,
            channelCount = 20,
            movieCount = 0,
            seriesCount = 0,
            sourceRevision = 7L
        )

        val viewModel = createViewModel()
        runCurrent()

        val state = viewModel.state.value
        assertThat(state.isLoading).isFalse()
        assertThat(state.favoriteChannels).hasSize(MAX_HOME_CHANNELS_PER_RAIL)
        assertThat(state.recentChannels).hasSize(MAX_HOME_CHANNELS_PER_RAIL)
        assertThat(state.channelGroups).containsExactly(
            ChannelGroupEntry("News", 12),
            ChannelGroupEntry("Sports", 8)
        ).inOrder()
        assertThat(state.nowPlaying).containsEntry(1L, program)
        coVerify(atLeast = 1) {
            epgRepository.getCurrentProgramsForChannels(match { it.size <= MAX_HOME_EPG_CHANNELS })
        }
    }

    @Test
    fun `openLiveGroup stores group scoped to active playlist and revision`() = viewModelTest {
        activePlaylist.value = PlaylistSummary(
            id = 9L,
            name = "Main",
            type = PlaylistType.XTREAM_CODES,
            isActive = true,
            channelCount = 50,
            movieCount = 0,
            seriesCount = 0,
            sourceRevision = 3L
        )

        val viewModel = createViewModel()
        runCurrent()

        viewModel.openLiveGroup("Sports")

        val remembered = browseMemory.positionFor(playlistId = 9L, sourceRevision = 3L)
        assertThat(remembered?.group).isEqualTo("Sports")
    }

    @Test
    fun `openLiveGroup with null resets previously selected group back to all channels`() = viewModelTest {
        activePlaylist.value = PlaylistSummary(
            id = 9L,
            name = "Main",
            type = PlaylistType.M3U_URL,
            isActive = true,
            channelCount = 9,
            movieCount = 0,
            seriesCount = 0,
            sourceRevision = 3L
        )
        browseMemory.rememberChannel(playlistId = 9L, sourceRevision = 3L, group = "Haber", channelId = 1L, index = 0)

        val viewModel = createViewModel()
        runCurrent()

        viewModel.openLiveGroup(null)

        val remembered = browseMemory.positionFor(playlistId = 9L, sourceRevision = 3L)
        assertThat(remembered?.group).isNull()
        assertThat(remembered?.channelId).isNull()
        assertThat(remembered?.channelIndex).isEqualTo(-1)
    }

    @Test
    fun `disabling rememberLastChannel clears recentChannels while keeping favoriteChannels`() = viewModelTest {
        val fav = Channel(id = 1L, playlistId = 1L, name = "Fav 1", streamUrl = "https://example.test/1.ts", isFavorite = true)
        val recent = Channel(id = 2L, playlistId = 1L, name = "Recent 2", streamUrl = "https://example.test/2.ts")
        favoriteChannelsFlow.value = listOf(fav)
        recentChannelsFlow.value = listOf(recent)
        settingsFlow.value = AppSettings(rememberLastChannel = false)

        activePlaylist.value = PlaylistSummary(
            id = 1L,
            name = "Live",
            type = PlaylistType.M3U_URL,
            isActive = true,
            channelCount = 2,
            movieCount = 0,
            seriesCount = 0
        )

        val viewModel = createViewModel()
        runCurrent()

        assertThat(viewModel.state.value.recentChannels).isEmpty()
        assertThat(viewModel.state.value.favoriteChannels).containsExactly(fav)
    }

    @Test
    fun `first-run live-only playlist populates previewChannels and loads nowPlaying EPG for them`() = viewModelTest {
        val ch1 = Channel(id = 11L, playlistId = 1L, name = "News 1", streamUrl = "https://example.test/11.ts", epgChannelId = "news-1")
        val program = EpgProgram(channelId = "news-1", title = "Evening Bulletin", startTime = 1_000L, endTime = 5_000L)
        previewChannelsFlow.value = listOf(ch1)
        coEvery { epgRepository.getCurrentProgramsForChannels(listOf(ch1)) } returns mapOf(11L to program)

        activePlaylist.value = PlaylistSummary(
            id = 1L,
            name = "Live Only",
            type = PlaylistType.M3U_URL,
            isActive = true,
            channelCount = 1,
            movieCount = 0,
            seriesCount = 0
        )

        val viewModel = createViewModel()
        runCurrent()

        assertThat(viewModel.state.value.previewChannels).containsExactly(ch1)
        assertThat(viewModel.state.value.nowPlaying).containsEntry(11L, program)
    }
}
