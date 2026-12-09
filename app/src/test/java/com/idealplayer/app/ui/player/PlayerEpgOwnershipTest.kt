package com.idealplayer.app.ui.player

import androidx.lifecycle.ViewModelStore
import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.datastore.AppSettings
import com.idealplayer.app.core.datastore.SettingsDataStore
import com.idealplayer.app.core.model.Channel
import com.idealplayer.app.core.player.PlaybackDiagnostics
import com.idealplayer.app.core.player.PlaybackMetricsSnapshot
import com.idealplayer.app.core.player.PlaybackSessionState
import com.idealplayer.app.core.player.PlayerManager
import com.idealplayer.app.core.player.PlayerState
import com.idealplayer.app.core.player.RetryState
import com.idealplayer.app.core.player.SleepTimerManager
import com.idealplayer.app.core.player.SleepTimerState
import com.idealplayer.app.core.player.StreamRetryManager
import com.idealplayer.app.data.parser.EpgProgram
import com.idealplayer.app.data.repository.ContentRepository
import com.idealplayer.app.data.repository.EpgRepository
import com.idealplayer.app.data.repository.PlaylistRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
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

/** Zapping must never surface the previous channel's now/next programme in the zap banner. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PlayerEpgOwnershipTest {
    private val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()
    private val epg = mockk<EpgRepository>(relaxed = true)
    private val slowLookup = CompletableDeferred<EpgProgram?>()
    private lateinit var viewModel: PlayerViewModel

    private val withGuide = Channel(id = 3L, playlistId = 1L, name = "Guide HD", streamUrl = "https://example.test/3.ts")
    private val withoutGuide = Channel(id = 2L, playlistId = 1L, name = "Mosaic", streamUrl = "https://example.test/2.ts")
    private val nowProgram = EpgProgram(channelId = "guide", title = "Now Show", startTime = 0L, endTime = Long.MAX_VALUE / 2)
    private val nextProgram = EpgProgram(channelId = "guide", title = "Next Show", startTime = 1L, endTime = 2L)

    @Before
    fun setup() {
        Dispatchers.setMain(dispatcher)
        val player = mockk<PlayerManager>(relaxed = true) {
            every { isOwner(any()) } returns true
            every { state } returns MutableStateFlow(PlayerState())
            every { diagnostics } returns MutableStateFlow(PlaybackDiagnostics())
            every { sessionState } returns MutableStateFlow(PlaybackSessionState.Idle)
            every { metrics } returns MutableStateFlow(PlaybackMetricsSnapshot())
        }
        val retry = mockk<StreamRetryManager>(relaxed = true) { every { state } returns MutableStateFlow(RetryState()) }
        val settings = mockk<SettingsDataStore> { every { settings } returns flowOf(AppSettings()) }
        val content = mockk<ContentRepository>(relaxed = true) { every { accessChanges } returns emptyFlow() }
        val playlists = mockk<PlaylistRepository> { every { getActivePlaylistSummary() } returns flowOf(null) }
        val sleep = mockk<SleepTimerManager>(relaxed = true) {
            every { state } returns MutableStateFlow(SleepTimerState())
            every { availableOptions } returns listOf(15)
        }
        coEvery { epg.getCurrentProgram(withGuide) } returns nowProgram
        coEvery { epg.getNextProgram(withGuide, any()) } returns nextProgram
        coEvery { epg.getCurrentProgram(withoutGuide) } coAnswers { slowLookup.await() }
        coEvery { epg.getNextProgram(withoutGuide, any()) } returns null
        viewModel = PlayerViewModel(
            player, settings, content, playlists, retry, sleep, epg,
            mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true)
        )
        store.put("player", viewModel)
    }

    @After
    fun cleanup() {
        store.clear()
        Dispatchers.resetMain()
    }

    // The ViewModel starts long-lived collectors on Main; clear it before runTest drains the scheduler.
    private fun viewModelTest(block: suspend kotlinx.coroutines.test.TestScope.() -> Unit) = runTest(dispatcher) {
        try {
            block()
        } finally {
            store.clear()
            runCurrent()
        }
    }

    @Test
    fun `switching channel clears previous now and next before the new lookup resolves`() = viewModelTest {
        viewModel.loadEpgForChannel(withGuide)
        runCurrent()
        assertThat(viewModel.currentEpgProgram.value).isEqualTo(nowProgram)
        assertThat(viewModel.nextEpgProgram.value).isEqualTo(nextProgram)

        viewModel.loadEpgForChannel(withoutGuide)
        runCurrent()
        assertThat(viewModel.currentEpgProgram.value).isNull()
        assertThat(viewModel.nextEpgProgram.value).isNull()

        slowLookup.complete(null)
        runCurrent()
        assertThat(viewModel.currentEpgProgram.value).isNull()
        assertThat(viewModel.nextEpgProgram.value).isNull()
    }

    @Test
    fun `refreshing the same channel keeps its programme visible while reloading`() = viewModelTest {
        viewModel.loadEpgForChannel(withGuide)
        runCurrent()
        viewModel.loadEpgForChannel(withGuide)
        assertThat(viewModel.currentEpgProgram.value).isEqualTo(nowProgram)
        assertThat(viewModel.nextEpgProgram.value).isEqualTo(nextProgram)
    }
}
