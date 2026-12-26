package com.idealplayer.app.ui.settings

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.datastore.AppSettings
import com.idealplayer.app.core.datastore.SettingsDataStore
import com.idealplayer.app.core.model.PlaylistSummary
import com.idealplayer.app.core.model.PlaylistType
import com.idealplayer.app.data.repository.PlaylistRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val playlists = mockk<PlaylistRepository>(relaxed = true) {
        every { getActivePlaylistSummary() } returns
            flowOf(PlaylistSummary(3, "Synthetic", PlaylistType.M3U_URL, true, 1, 0, 0))
    }
    private val settings = mockk<SettingsDataStore>(relaxed = true) {
        every { settings } returns flowOf(AppSettings())
    }

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `delete leaves the screen only when the list is gone, and runs once`() = runTest(dispatcher) {
        val finish = CompletableDeferred<Unit>()
        coEvery { playlists.deletePlaylist(3) } coAnswers { finish.await() }
        val viewModel = SettingsViewModel(
            settings, playlists, mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true)
        )
        backgroundScope.launch { viewModel.activePlaylist.collect { } }
        testScheduler.runCurrent()
        var closed = 0

        viewModel.deleteActivePlaylist { closed++ }
        viewModel.deleteActivePlaylist { closed++ }
        testScheduler.runCurrent()
        assertThat(viewModel.isDeletingPlaylist.value).isTrue()
        assertThat(closed).isEqualTo(0)

        finish.complete(Unit)
        advanceUntilIdle()

        assertThat(closed).isEqualTo(1)
        assertThat(viewModel.isDeletingPlaylist.value).isFalse()
        coVerify(exactly = 1) { playlists.deletePlaylist(3) }
    }
}
