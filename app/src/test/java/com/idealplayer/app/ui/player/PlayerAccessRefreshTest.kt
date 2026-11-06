package com.idealplayer.app.ui.player

import androidx.lifecycle.ViewModelStore
import com.idealplayer.app.core.datastore.AppSettings
import com.idealplayer.app.core.datastore.SettingsDataStore
import com.idealplayer.app.core.player.*
import com.idealplayer.app.core.security.ParentalAccessState
import com.idealplayer.app.data.repository.ContentRepository
import com.idealplayer.app.data.repository.PlaylistRepository
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Table-level invalidations fire for every progress, favorite and last-watched write. They must
 * re-check permission, but only a changed parental policy may rebuild the session context.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PlayerAccessRefreshTest {
    private val store = ViewModelStore()
    private val accessChanges = MutableSharedFlow<ParentalAccessState>(replay = 1)
    private val player = mockk<PlayerManager>(relaxed = true)
    private val content = mockk<ContentRepository>(relaxed = true)
    private lateinit var viewModel: PlayerViewModel

    @Before fun before() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        every { player.isOwner(any()) } returns true
        every { player.state } returns MutableStateFlow(PlayerState())
        every { player.diagnostics } returns MutableStateFlow(PlaybackDiagnostics())
        every { player.sessionState } returns MutableStateFlow(PlaybackSessionState.Idle)
        every { player.metrics } returns MutableStateFlow(PlaybackMetricsSnapshot())
        every { content.accessChanges } returns accessChanges
        coEvery { content.canPlay(any(), any()) } returns true
        coEvery { content.getMovie(any()) } returns null
        val settings = mockk<SettingsDataStore> { every { settings } returns flowOf(AppSettings()) }
        val playlists = mockk<PlaylistRepository> { every { getActivePlaylistSummary() } returns flowOf(null) }
        val retry = mockk<StreamRetryManager>(relaxed = true) { every { state } returns MutableStateFlow(RetryState()) }
        val sleep = mockk<SleepTimerManager>(relaxed = true) {
            every { state } returns MutableStateFlow(SleepTimerState())
            every { availableOptions } returns listOf(15, 30)
        }
        viewModel = PlayerViewModel(
            player, settings, content, playlists, retry, sleep,
            mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true)
        )
        store.put("player", viewModel)
    }

    @After fun after() { store.clear(); Dispatchers.resetMain() }

    @Test fun `user state writes do not rebuild the session but a policy change does`() = runBlocking<Unit> {
        val open = ParentalAccessState(ready = true, enabled = false)
        accessChanges.emit(open)
        viewModel.init("https://example.test/movie.mp4", "Movie", 0L, 7L, "MOVIE", "")
        // Session loading continues on Dispatchers.IO; wait for it instead of racing it (the
        // immediate count was flaky when the full suite loaded the machine).
        coVerify(timeout = 5_000, atLeast = 1) { content.getMovie(7L) }
        Thread.sleep(200)
        val baseline = mockkCallCount { content.getMovie(7L) }

        // Same policy re-emitted by a progress/favorite/last-watched invalidation.
        repeat(3) { accessChanges.emit(open) }
        Thread.sleep(300) // give a (wrong) asynchronous rebuild the chance to show up
        coVerify(exactly = baseline) { content.getMovie(7L) }
        coVerify(exactly = 0) { content.getChannels(any()) }

        accessChanges.emit(open.copy(enabled = true, isPinSet = true))
        coVerify(timeout = 5_000, atLeast = baseline + 1) { content.getMovie(7L) }
        // VOD never needs the live channel browser.
        coVerify(exactly = 0) { content.getChannels(any()) }
    }

    private fun mockkCallCount(call: suspend MockKVerificationScope.() -> Unit): Int {
        var count = 0
        while (count < 10) {
            val matched = runCatching { coVerify(exactly = count, verifyBlock = call) }.isSuccess
            if (matched) return count
            count++
        }
        error("Unexpectedly many session loads")
    }
}
