package com.idealplayer.app.ui.catalog

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.model.CatalogPage
import com.idealplayer.app.core.model.Channel
import com.idealplayer.app.core.model.Movie
import com.idealplayer.app.core.model.Playlist
import com.idealplayer.app.core.model.PlaylistType
import com.idealplayer.app.core.model.Series
import com.idealplayer.app.core.model.toSummary
import com.idealplayer.app.core.security.ParentalAccessState
import com.idealplayer.app.data.repository.ContentRepository
import com.idealplayer.app.data.repository.EpgRepository
import com.idealplayer.app.data.repository.PlaylistRepository
import com.idealplayer.app.ui.guide.TvGuideViewModel
import com.idealplayer.app.ui.live.LiveTvViewModel
import com.idealplayer.app.ui.movies.MoviesViewModel
import com.idealplayer.app.ui.series.SeriesViewModel
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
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
class CatalogSelectionLoadingTest {
    private val dispatcher = StandardTestDispatcher()
    private val stores = mutableListOf<ViewModelStore>()
    private val playlists = mockk<PlaylistRepository>(relaxed = true)
    private val content = mockk<ContentRepository>(relaxed = true)
    private val epg = mockk<EpgRepository>(relaxed = true)
    private val counts = MutableStateFlow(mapOf("Alpha" to 1, "Beta" to 1))
    private val channel = Channel(id = 1, playlistId = 1, name = "Synthetic channel", streamUrl = "")

    @Before fun before() {
        Dispatchers.setMain(dispatcher)
        every { playlists.getActivePlaylistSummary() } returns flowOf(
            Playlist(id = 1, name = "Synthetic", type = PlaylistType.M3U_URL).toSummary()
        )
        every { content.catalogAccessPolicy } returns MutableStateFlow(ParentalAccessState(ready = true, enabled = false))
        every { content.accessChanges } returns flowOf(ParentalAccessState(ready = true, enabled = false))
        every { content.observeCatalogRevision(any()) } returns flowOf(0L)
        every { content.observeChannelsWindow(any(), any(), any(), any()) } returns emptyFlow()
        every { content.observeMoviesWindow(any(), any(), any(), any()) } returns emptyFlow()
        every { content.observeSeriesWindow(any(), any(), any(), any()) } returns emptyFlow()
        every { content.getMovieCategoryCounts(1) } returns counts
        every { content.getSeriesCategoryCounts(1) } returns counts
        every { content.getChannelGroupCounts(1) } returns counts
        every { content.getChannelGroups(1) } returns MutableStateFlow(listOf("Alpha", "Beta"))
        every { epg.observeSyncState(1) } returns flowOf(null)
        coEvery { playlists.ensureEpgSynced(any<Long>(), any()) } returns false
        coEvery { content.backfillMissingMovieArtwork(any(), any()) } returns 0
        coEvery { content.backfillMissingSeriesArtwork(any(), any()) } returns 0
        coEvery { content.getChannelsPage(any(), any(), any(), any(), any()) } returns CatalogPage(listOf(channel), 1)
        coEvery { epg.getGuideProgramsForChannels(any(), any(), any()) } returns emptyMap()
    }

    @After fun after() {
        stores.forEach(ViewModelStore::clear)
        Dispatchers.resetMain()
    }

    private fun <T : ViewModel> own(viewModel: T): T = viewModel.also {
        stores += ViewModelStore().also { store -> store.put("test", it) }
    }

    @Test fun `no list claims to be empty while its categories are still being read`() = runTest(dispatcher) {
        // A running refresh holds these reads back for as long as it writes.
        every { content.getMovieCategoryCounts(1) } returns kotlinx.coroutines.flow.flow { kotlinx.coroutines.awaitCancellation() }
        every { content.getSeriesCategoryCounts(1) } returns kotlinx.coroutines.flow.flow { kotlinx.coroutines.awaitCancellation() }
        every { content.getChannelGroups(1) } returns kotlinx.coroutines.flow.flow { kotlinx.coroutines.awaitCancellation() }
        val movies = own(MoviesViewModel(playlists, content))
        val series = own(SeriesViewModel(playlists, content))
        val guide = own(TvGuideViewModel(playlists, content, epg))
        runCurrent()
        assertThat(movies.state.value.isLoading).isTrue()
        assertThat(series.state.value.isLoading).isTrue()
        assertThat(guide.state.value.isLoading).isTrue()
        assertThat(guide.state.value.status).isNull()
    }

    @Test fun `without a playlist nothing is loading`() = runTest(dispatcher) {
        every { playlists.getActivePlaylistSummary() } returns flowOf(null)
        val movies = own(MoviesViewModel(playlists, content))
        runCurrent()
        assertThat(movies.state.value.isLoading).isFalse()
    }

    @Test fun `movie category and sort changes publish loading atomically and clear a prior failure`() = runTest(dispatcher) {
        var pending: CompletableDeferred<CatalogPage<Movie>>? = null
        coEvery { content.getMoviesPage(any(), any(), any(), any(), any()) } coAnswers {
            pending?.await() ?: CatalogPage(listOf(Movie(id = 1, playlistId = 1, name = "Synthetic movie", streamUrl = "")), 1)
        }
        val vm = own(MoviesViewModel(playlists, content))
        runCurrent()
        assertThat(vm.state.value.movies).hasSize(1)
        pending = CompletableDeferred()
        vm.selectCategory("Alpha")
        assertThat(vm.state.value.movies).isEmpty()
        assertThat(vm.state.value.isLoading).isTrue()
        runCurrent()
        pending.completeExceptionally(IllegalStateException("synthetic failure"))
        runCurrent()
        assertThat(vm.state.value.loadFailed).isTrue()
        pending = CompletableDeferred()
        vm.selectSortOption(CatalogSortOption.RATING)
        assertThat(vm.state.value.isLoading).isTrue()
        assertThat(vm.state.value.loadFailed).isFalse()
        runCurrent()
        pending.complete(CatalogPage(emptyList(), 0))
        runCurrent()
        assertThat(vm.state.value.isLoading).isFalse()
        vm.selectCategory("Alpha")
        vm.selectSortOption(CatalogSortOption.RATING)
        runCurrent()
        coVerify(exactly = 3) { content.getMoviesPage(any(), any(), any(), any(), any()) }
    }

    @Test fun `series category and sort changes remain loading while each page is pending`() = runTest(dispatcher) {
        var pending: CompletableDeferred<CatalogPage<Series>>? = null
        coEvery { content.getSeriesPage(any(), any(), any(), any(), any()) } coAnswers {
            pending?.await() ?: CatalogPage(listOf(Series(id = 1, playlistId = 1, name = "Synthetic series")), 1)
        }
        val vm = own(SeriesViewModel(playlists, content))
        runCurrent()
        assertThat(vm.state.value.series).hasSize(1)
        pending = CompletableDeferred()
        vm.selectCategory("Beta")
        assertThat(vm.state.value.series).isEmpty()
        assertThat(vm.state.value.isLoading).isTrue()
        runCurrent()
        pending.complete(CatalogPage(emptyList(), 0))
        runCurrent()
        pending = CompletableDeferred()
        vm.selectSortOption(CatalogSortOption.RECENT)
        assertThat(vm.state.value.isLoading).isTrue()
        runCurrent()
        pending.complete(CatalogPage(emptyList(), 0))
        runCurrent()
        assertThat(vm.state.value.isLoading).isFalse()
    }

    @Test fun `live group and query changes clear old channels with loading in the same state`() = runTest(dispatcher) {
        var pending: CompletableDeferred<CatalogPage<Channel>>? = null
        coEvery { content.getChannelsPage(any(), any(), any(), any(), any()) } coAnswers {
            pending?.await() ?: CatalogPage(listOf(channel), 1)
        }
        val vm = own(LiveTvViewModel(playlists, content, epg))
        runCurrent()
        assertThat(vm.state.value.channels).hasSize(1)
        pending = CompletableDeferred()
        vm.selectGroup("Alpha")
        assertThat(vm.state.value.channels).isEmpty()
        assertThat(vm.state.value.mobileChannels).isEmpty()
        assertThat(vm.state.value.isLoading).isTrue()
        runCurrent()
        pending.complete(CatalogPage(listOf(channel), 1))
        runCurrent()
        pending = CompletableDeferred()
        vm.search("Synthetic")
        assertThat(vm.state.value.channels).isEmpty()
        assertThat(vm.state.value.isLoading).isTrue()
        runCurrent()
        pending.complete(CatalogPage(emptyList(), 0))
        runCurrent()
        assertThat(vm.state.value.isLoading).isFalse()
    }

    @Test fun `mobile and TV publish the same category snapshot across catalogue refreshes`() = runTest(dispatcher) {
        val vm = own(LiveTvViewModel(playlists, content, epg))
        runCurrent()
        assertThat(vm.state.value.groups).containsExactly("Alpha", "Beta").inOrder()
        assertThat(vm.state.value.mobileGroups).isSameInstanceAs(vm.state.value.groups)
        assertThat(vm.state.value.mobileChannels).isSameInstanceAs(vm.state.value.channels)

        counts.value = linkedMapOf("Beta" to 1, "All" to 1, "Alpha" to 1)
        runCurrent()
        assertThat(vm.state.value.groups).containsExactly("Beta", "All", "Alpha").inOrder()
        assertThat(vm.state.value.mobileGroups).isSameInstanceAs(vm.state.value.groups)
        assertThat(vm.state.value.mobileChannels).isSameInstanceAs(vm.state.value.channels)
        assertThat(vm.state.value.channels).containsExactly(channel)
    }

    @Test fun `guide keeps loading distinct from empty and ignores the already selected group`() = runTest(dispatcher) {
        val vm = own(TvGuideViewModel(playlists, content, epg))
        runCurrent()
        assertThat(vm.state.value.rows).hasSize(1)
        val pending = CompletableDeferred<CatalogPage<Channel>>()
        coEvery { content.getChannelsPage(any(), any(), any(), any(), any()) } coAnswers { pending.await() }
        vm.selectGroup("Beta")
        assertThat(vm.state.value.rows).isEmpty()
        assertThat(vm.state.value.isLoading).isTrue()
        assertThat(vm.state.value.status).isNull()
        runCurrent()
        vm.selectGroup("Beta")
        pending.complete(CatalogPage(emptyList(), 0))
        runCurrent()
        assertThat(vm.state.value.isLoading).isFalse()
        coVerify(exactly = 2) { content.getChannelsPage(any(), any(), any(), any(), any()) }
    }
}
