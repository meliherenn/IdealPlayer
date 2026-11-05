package com.idealplayer.app.ui.catalog

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.model.*
import com.idealplayer.app.core.security.ParentalAccessState
import com.idealplayer.app.data.parser.EpgProgram
import com.idealplayer.app.data.repository.*
import com.idealplayer.app.ui.guide.TvGuideViewModel
import com.idealplayer.app.ui.live.LiveTvViewModel
import com.idealplayer.app.ui.movies.MoviesViewModel
import com.idealplayer.app.ui.series.SeriesViewModel
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CatalogRefreshConsistencyTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val stores = mutableListOf<ViewModelStore>()
    private val content = mockk<ContentRepository>(relaxed = true)
    private val playlists = mockk<PlaylistRepository>(relaxed = true)
    private val epg = mockk<EpgRepository>(relaxed = true)
    private val counts = MutableSharedFlow<Map<String, Int>>(replay = 1)
    private val groups = MutableSharedFlow<List<String>>(replay = 1)
    private val revision = MutableStateFlow(10L)
    private val policy = MutableStateFlow(ParentalAccessState(ready = true, enabled = false))
    private val channelsWindow = MutableSharedFlow<List<Channel>>()
    private val moviesWindow = MutableSharedFlow<List<Movie>>()
    private val seriesWindow = MutableSharedFlow<List<Series>>()
    private var channels = (1L..61).map { Channel(id = it, playlistId = 1, name = "Synthetic $it", groupTitle = "Alpha", streamUrl = "") }
    private var movies = (1L..61).map { Movie(id = it, playlistId = 1, name = "Synthetic $it", categoryName = "Alpha", streamUrl = "") }
    private var series = (1L..61).map { Series(id = it, playlistId = 1, name = "Synthetic $it", categoryName = "Alpha") }
    private val program = EpgProgram("synthetic", "Synthetic program", startTime = 0, endTime = Long.MAX_VALUE)

    @Before fun before() {
        Dispatchers.setMain(dispatcher)
        counts.tryEmit(mapOf("Alpha" to 61))
        groups.tryEmit(listOf("Alpha"))
        every { playlists.getActivePlaylistSummary() } returns flowOf(Playlist(id = 1, name = "Synthetic", type = PlaylistType.M3U_URL).toSummary())
        every { content.catalogAccessPolicy } returns policy
        every { content.observeCatalogRevision(1) } returns revision
        every { content.getChannelGroupCounts(1) } returns counts
        every { content.getMovieCategoryCounts(1) } returns counts
        every { content.getSeriesCategoryCounts(1) } returns counts
        every { content.getChannelGroups(1) } returns groups
        every { content.observeChannelsWindow(1, any(), any(), any()) } answers {
            val size = arg<Int>(3); channelsWindow.map { it.take(size) }
        }
        every { content.observeMoviesWindow(1, any(), any(), any()) } answers {
            val size = arg<Int>(3); moviesWindow.map { it.take(size) }
        }
        every { content.observeSeriesWindow(1, any(), any(), any()) } answers {
            val size = arg<Int>(3); seriesWindow.map { it.take(size) }
        }
        coEvery { content.getChannelsPage(1, any(), any(), any(), any()) } coAnswers {
            val rows = channels.filter { policy.value.allows(it.groupTitle) }
            CatalogPage(rows.drop(arg(3)).take(arg(2)), rows.size)
        }
        coEvery { content.getMoviesPage(1, any(), any(), any(), any()) } coAnswers {
            val rows = movies.filter { policy.value.allows(it.categoryName) }
            CatalogPage(rows.drop(arg(4)).take(arg(3)), rows.size)
        }
        coEvery { content.getSeriesPage(1, any(), any(), any(), any()) } coAnswers {
            val rows = series.filter { policy.value.allows(it.categoryName) }
            CatalogPage(rows.drop(arg(4)).take(arg(3)), rows.size)
        }
        coEvery { content.backfillMissingMovieArtwork(any(), any()) } returns 0
        coEvery { content.backfillMissingSeriesArtwork(any(), any()) } returns 0
        coEvery { playlists.ensureEpgSynced(any<Long>(), any()) } returns false
        every { epg.observeSyncState(1) } returns flowOf(null)
        coEvery { epg.getGuideProgramsForChannels(any(), any(), any()) } returns mapOf(1L to listOf(program))
        coEvery { epg.getCurrentProgramsForChannels(any()) } returns mapOf(1L to program)
    }

    @After fun after() { stores.forEach(ViewModelStore::clear); Dispatchers.resetMain() }
    private fun <T : ViewModel> own(vm: T): T = vm.also { stores += ViewModelStore().also { store -> store.put("test", it) } }

    @Test fun `duplicate counts and confirmed row writes do not reload any screen or clear live EPG`() = runTest(dispatcher) {
        try {
            val live = own(LiveTvViewModel(playlists, content, epg))
            val films = own(MoviesViewModel(playlists, content))
            val shows = own(SeriesViewModel(playlists, content))
            val guide = own(TvGuideViewModel(playlists, content, epg))
            runCurrent()
            live.loadMore(); films.loadMore(); shows.loadMore(); guide.loadMoreChannels()
            runCurrent()
            live.loadEpgForVisibleChannels(channels.take(1))
            runCurrent()
            assertThat(live.state.value.channels).hasSize(61)
            assertThat(films.state.value.movies).hasSize(61)
            assertThat(shows.state.value.series).hasSize(61)
            assertThat(guide.state.value.rows).hasSize(61)

            channels = channels.map { if (it.id == 1L) it.copy(isFavorite = true, lastWatched = 123) else it }
            movies = movies.map { if (it.id == 1L) it.copy(isFavorite = true, lastPosition = 100) else it }
            series = series.map { if (it.id == 1L) it.copy(isFavorite = true) else it }
            channelsWindow.emit(channels); moviesWindow.emit(movies); seriesWindow.emit(series)
            counts.emit(mapOf("Alpha" to 61)); groups.emit(listOf("Alpha"))
            runCurrent()

            assertThat(live.state.value.channels.first().isFavorite).isTrue()
            assertThat(films.state.value.movies.first().isFavorite).isTrue()
            assertThat(films.state.value.movies.first().lastPosition).isEqualTo(100)
            assertThat(shows.state.value.series.first().isFavorite).isTrue()
            assertThat(guide.state.value.rows.first().channel.isFavorite).isTrue()
            assertThat(guide.state.value.rows.first().programs).containsExactly(program)
            assertThat(live.state.value.epgPrograms).containsExactly(1L, program)
            coVerify(exactly = 2) { content.getMoviesPage(1, any(), any(), any(), any()) }
            coVerify(exactly = 2) { content.getSeriesPage(1, any(), any(), any(), any()) }
            coVerify(exactly = 4) { content.getChannelsPage(1, any(), any(), any(), any()) }
        } finally {
            stores.forEach(ViewModelStore::clear)
            stores.clear()
        }
    }

    @Test fun `equal-count publication refreshes loaded pages while preserving the selection and sort`() = runTest(dispatcher) {
        try {
            val live = own(LiveTvViewModel(playlists, content, epg))
            val films = own(MoviesViewModel(playlists, content))
            val shows = own(SeriesViewModel(playlists, content))
            val guide = own(TvGuideViewModel(playlists, content, epg))
            runCurrent()
            live.selectGroup("Alpha"); films.selectCategory("Alpha"); shows.selectCategory("Alpha"); guide.selectGroup("Alpha")
            films.selectSortOption(CatalogSortOption.RATING); shows.selectSortOption(CatalogSortOption.RECENT)
            runCurrent()
            live.loadMore(); films.loadMore(); shows.loadMore(); guide.loadMoreChannels()
            runCurrent()
            live.loadEpgForVisibleChannels(channels.take(1))
            runCurrent()
            channels = channels.reversed().map { it.copy(name = "Updated ${it.id}") }
            movies = movies.reversed().map { it.copy(name = "Updated ${it.id}") }
            series = series.reversed().map { it.copy(name = "Updated ${it.id}") }
            // Counts do not change, and no window event is sent: publication must independently refresh.
            revision.value++
            runCurrent()
            assertThat(live.state.value.channels).hasSize(61)
            assertThat(live.state.value.channels.first().name).isEqualTo("Updated 61")
            assertThat(films.state.value.movies.first().name).isEqualTo("Updated 61")
            assertThat(shows.state.value.series.first().name).isEqualTo("Updated 61")
            assertThat(guide.state.value.rows.first().channel.name).isEqualTo("Updated 61")
            assertThat(live.state.value.selectedGroup).isEqualTo("Alpha")
            assertThat(films.state.value.selectedCategory).isEqualTo("Alpha")
            assertThat(films.state.value.sortOption).isEqualTo(CatalogSortOption.RATING)
            assertThat(shows.state.value.sortOption).isEqualTo(CatalogSortOption.RECENT)
            assertThat(guide.state.value.selectedGroup).isEqualTo("Alpha")
            assertThat(live.state.value.epgPrograms).containsExactly(1L, program)
            advanceTimeBy(30_000)
            runCurrent()
            coVerify(exactly = 3) { epg.getCurrentProgramsForChannels(any()) }
        } finally {
            stores.forEach(ViewModelStore::clear)
            stores.clear()
        }
    }

    @Test fun `access revocation removes retained rows and EPG before a new load`() = runTest(dispatcher) {
        try {
            val live = own(LiveTvViewModel(playlists, content, epg))
            val films = own(MoviesViewModel(playlists, content))
            val shows = own(SeriesViewModel(playlists, content))
            val guide = own(TvGuideViewModel(playlists, content, epg))
            runCurrent()
            live.loadEpgForVisibleChannels(channels.take(1))
            runCurrent()
            policy.value = ParentalAccessState(ready = true, enabled = true)
            runCurrent()
            assertThat(live.state.value.channels).isEmpty()
            assertThat(live.state.value.epgPrograms).isEmpty()
            assertThat(films.state.value.movies).isEmpty()
            assertThat(shows.state.value.series).isEmpty()
            assertThat(guide.state.value.rows).isEmpty()
        } finally {
            stores.forEach(ViewModelStore::clear)
            stores.clear()
        }
    }
}
