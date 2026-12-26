package com.idealplayer.app.ui.details

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.model.Episode
import com.idealplayer.app.core.model.Series
import com.idealplayer.app.data.repository.ContentRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DetailViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val access = MutableStateFlow(true)
    private val episodes = listOf(episode(11, 1, 1), episode(12, 1, 2), episode(21, 2, 1))
    private val content = mockk<ContentRepository>(relaxed = true) {
        every { observeContentAccess(any(), any()) } returns access
        coEvery { getSeriesById(5) } returns Series(id = 5, playlistId = 1, name = "Synthetic series")
        coEvery { getAllEpisodes(5) } returns episodes
        coEvery { getEpisodesForSeason(5, any()) } answers {
            episodes.filter { it.seasonNumber == secondArg<Int>() }
        }
        coEvery { getCachedMetadata(any(), any(), any()) } returns null
    }

    private fun episode(id: Long, season: Int, number: Int) =
        Episode(id = id, seriesId = 5, seasonNumber = season, episodeNumber = number, name = "E$number", streamUrl = "")

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `reload after playback keeps the page and the browsed season`() = runTest(dispatcher) {
        coEvery { content.getSeriesResumeEpisode(5) } returns episodes[0]
        val viewModel = DetailViewModel(content)
        viewModel.loadContent(5, "SERIES")
        advanceUntilIdle()
        assertThat(viewModel.state.value.selectedSeason).isEqualTo(1)
        viewModel.selectSeason(2)
        advanceUntilIdle()

        viewModel.loadContent(5, "SERIES")
        assertThat(viewModel.state.value.isLoading).isFalse()
        advanceUntilIdle()

        assertThat(viewModel.state.value.selectedSeason).isEqualTo(2)
        assertThat(viewModel.state.value.episodes.map { it.id }).containsExactly(21L)
    }

    @Test fun `reload follows playback into the next season`() = runTest(dispatcher) {
        var resume = episodes[1]
        coEvery { content.getSeriesResumeEpisode(5) } answers { resume }
        val viewModel = DetailViewModel(content)
        viewModel.loadContent(5, "SERIES")
        advanceUntilIdle()
        assertThat(viewModel.state.value.nextEpisode?.id).isEqualTo(21L)

        resume = episodes[2]
        viewModel.loadContent(5, "SERIES")
        advanceUntilIdle()

        assertThat(viewModel.state.value.selectedSeason).isEqualTo(2)
    }

    @Test fun `a parental lock removes the open page`() = runTest(dispatcher) {
        val viewModel = DetailViewModel(content)
        viewModel.loadContent(5, "SERIES")
        advanceUntilIdle()
        assertThat(viewModel.state.value.series).isNotNull()

        access.value = false
        advanceUntilIdle()

        assertThat(viewModel.state.value.series).isNull()
        assertThat(viewModel.state.value.episodes).isEmpty()
        assertThat(viewModel.state.value.isLoading).isFalse()
    }
}
