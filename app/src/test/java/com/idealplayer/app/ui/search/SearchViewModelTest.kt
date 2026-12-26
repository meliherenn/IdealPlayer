package com.idealplayer.app.ui.search

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.model.Channel
import com.idealplayer.app.core.model.PlaylistSummary
import com.idealplayer.app.core.model.PlaylistType
import com.idealplayer.app.core.security.ParentalAccessState
import com.idealplayer.app.data.repository.ContentRepository
import com.idealplayer.app.data.repository.PlaylistRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val playlists = mockk<PlaylistRepository>()
    private val content = mockk<ContentRepository>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        mockkStatic(android.os.SystemClock::class)
        every { android.os.SystemClock.elapsedRealtime() } returns 0L
        every { playlists.getActivePlaylistSummary() } returns flowOf(
            PlaylistSummary(1, "Synthetic", PlaylistType.M3U_URL, true, 1, 0, 0)
        )
        every { content.accessChanges } returns flowOf(ParentalAccessState(ready = true))
        coEvery { content.searchChannelsNow(any(), any(), allowFullScanFallback = any()) } returns
            listOf(Channel(id = 7, playlistId = 1, name = "News one", streamUrl = ""))
        coEvery { content.searchMoviesNow(any(), any(), allowFullScanFallback = any()) } returns emptyList()
        coEvery { content.searchSeriesNow(any(), any(), allowFullScanFallback = any()) } returns emptyList()
    }

    @After
    fun tearDown() {
        unmockkStatic(android.os.SystemClock::class)
        Dispatchers.resetMain()
    }

    @Test
    fun `a trailing space keeps the results and does not start an endless search`() = runTest(dispatcher) {
        val viewModel = SearchViewModel(playlists, content)
        viewModel.updateQuery("news")
        advanceUntilIdle()
        assertThat(viewModel.state.value.results).hasSize(1)

        viewModel.updateQuery("news ")
        advanceUntilIdle()

        assertThat(viewModel.state.value.query).isEqualTo("news ")
        assertThat(viewModel.state.value.isSearching).isFalse()
        assertThat(viewModel.state.value.results).hasSize(1)
        coVerify(exactly = 1) { content.searchChannelsNow(any(), any(), allowFullScanFallback = any()) }
    }

    @Test
    fun `typing a letter and deleting it at once ends the search state`() = runTest(dispatcher) {
        val viewModel = SearchViewModel(playlists, content)
        viewModel.updateQuery("news")
        advanceUntilIdle()

        viewModel.updateQuery("newsx")
        advanceTimeBy(10)
        viewModel.updateQuery("news")
        advanceUntilIdle()

        assertThat(viewModel.state.value.isSearching).isFalse()
        assertThat(viewModel.state.value.results).hasSize(1)
    }
}
