package com.idealplayer.app.ui.live

import androidx.lifecycle.ViewModelStore
import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.model.*
import com.idealplayer.app.core.security.ParentalAccessState
import com.idealplayer.app.data.parser.EpgProgram
import com.idealplayer.app.data.repository.*
import io.mockk.*
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.json.JSONObject
import org.json.JSONArray
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LiveEpgRefreshTest {
    private val dispatcher = StandardTestDispatcher()
    private val playlists = mockk<PlaylistRepository>(relaxed = true)
    private val content = mockk<ContentRepository>(relaxed = true)
    private val epg = mockk<EpgRepository>(relaxed = true)
    private val revision = MutableStateFlow(0L)
    private val active = MutableStateFlow(Playlist(1, "Synthetic", PlaylistType.M3U_URL).toSummary())
    private val policy = MutableStateFlow(ParentalAccessState(ready = true, enabled = false))
    private val channels = (1L..120L).map { Channel(id = it, playlistId = 1, name = "Synthetic $it",
        groupTitle = "Alpha", streamUrl = "", epgChannelId = "synthetic-$it") }
    private var store: ViewModelStore? = null
    private fun own(): LiveTvViewModel {
        store?.clear()
        return LiveTvViewModel(playlists, content, epg).also { vm ->
            store = ViewModelStore().also { it.put("live", vm) }
        }
    }
    @Before fun before() {
        Dispatchers.setMain(dispatcher)
        every { playlists.getActivePlaylistSummary() } returns active
        every { content.catalogAccessPolicy } returns policy
        every { content.observeCatalogRevision(any()) } returns revision
        every { content.getChannelGroupCounts(any()) } returns flowOf(mapOf("Alpha" to channels.size))
        every { content.observeChannelsWindow(any(), any(), any(), any()) } returns emptyFlow()
        coEvery { content.getChannelsPage(any(), any(), any(), any(), any()) } coAnswers {
            CatalogPage(channels.drop(arg(3)).take(arg(2)), channels.size)
        }
        coEvery { playlists.ensureEpgSynced(any<Long>(), any()) } returns false
        coEvery { epg.getCurrentProgramsForChannels(any()) } coAnswers { programs(firstArg()) }
    }
    @After fun after() { store?.clear(); Dispatchers.resetMain() }
    private fun liveTest(block: suspend TestScope.() -> Unit) = runTest(dispatcher) {
        try { block() } finally { store?.clear(); runCurrent() }
    }
    private fun programs(rows: List<Channel>) = rows.associate { it.id to
        EpgProgram(it.epgChannelId, "Program ${it.id}", startTime = 0, endTime = Long.MAX_VALUE) }

    /** Virtual-time counts exercise the actual ViewModel; they are not frame/CPU measurements. */
    @Test fun `measure burst duplicates and the stationary refresh deadline`() = liveTest {
        val report = JSONObject()
        val times = mutableListOf<Long>()
        coEvery { epg.getCurrentProgramsForChannels(any()) } coAnswers {
            times += testScheduler.currentTime
            programs(firstArg())
        }
        var vm = own(); runCurrent()
        val burstStart = currentTime
        repeat(60) { index ->
            vm.loadEpgForVisibleChannels(channels.drop(index).take(12)); runCurrent()
            advanceTimeBy(20); runCurrent()
        }
        advanceTimeBy(200); runCurrent()
        report.put("burst_requests", 60).put("burst_lookups", times.size)
            .put("burst_lookup_at_ms", JSONArray(times.map { it - burstStart }))
        assertThat(vm.state.value.epgPrograms.keys).containsExactlyElementsIn(channels.drop(59).take(12).map { it.id })

        vm = own(); runCurrent(); times.clear()
        vm.loadEpgForVisibleChannels(channels.take(12)); runCurrent()
        repeat(10) { index ->
            advanceTimeBy(1_000); runCurrent()
            vm.loadEpgForVisibleChannels(channels.take(12).map { it.copy(isFavorite = index % 2 == 0, lastWatched = index.toLong()) })
            runCurrent()
        }
        report.put("same_window_requests", 11).put("same_window_lookups", times.size)

        vm = own(); runCurrent(); times.clear()
        val stationaryStart = currentTime
        vm.loadEpgForVisibleChannels(channels.take(12)); runCurrent()
        advanceTimeBy(29_000); runCurrent()
        vm.loadEpgForVisibleChannels(channels.take(12).map { it.copy(isFavorite = true) }); runCurrent()
        advanceTimeBy(1_000); runCurrent()
        report.put("stationary_lookup_at_ms", JSONArray(times.map { it - stationaryStart }))
        File("build/reports/epg-refresh-measurement.json").apply {
            parentFile?.mkdirs(); writeText(report.toString(2))
        }
        store?.clear()
    }

    @Test fun `favorite and order updates do not postpone the 30 second refresh`() = liveTest {
        val vm = own(); runCurrent()
        vm.loadEpgForVisibleChannels(channels.take(12)); runCurrent()
        advanceTimeBy(29_000); runCurrent()
        vm.loadEpgForVisibleChannels(channels.take(12).reversed().map { it.copy(isFavorite = true) }); runCurrent()
        coVerify(exactly = 1) { epg.getCurrentProgramsForChannels(any()) }
        advanceTimeBy(1_000); runCurrent()
        coVerify(exactly = 2) { epg.getCurrentProgramsForChannels(any()) }
    }

    @Test fun `a rapid burst looks up only the first and final windows`() = liveTest {
        val vm = own(); runCurrent()
        repeat(60) { index ->
            vm.loadEpgForVisibleChannels(channels.drop(index).take(12)); runCurrent()
            advanceTimeBy(20); runCurrent()
        }
        advanceTimeBy(250); runCurrent()
        coVerify(exactly = 2) { epg.getCurrentProgramsForChannels(any()) }
        assertThat(vm.state.value.epgPrograms.keys).containsExactlyElementsIn(channels.drop(59).take(12).map { it.id })
    }

    @Test fun `empty viewport cancels polling and clears the bounded window`() = liveTest {
        val vm = own(); runCurrent()
        vm.loadEpgForVisibleChannels(channels.take(12)); runCurrent()
        vm.loadEpgForVisibleChannels(emptyList()); runCurrent()
        advanceTimeBy(60_000); runCurrent()
        coVerify(exactly = 1) { epg.getCurrentProgramsForChannels(any()) }
        assertThat(vm.state.value.epgPrograms).isEmpty()
    }

    @Test fun `overlap stays visible while a new bounded window is loading and expired programs are removed`() = liveTest {
        val vm = own(); runCurrent()
        vm.loadEpgForVisibleChannels(channels); runCurrent()
        coVerify { epg.getCurrentProgramsForChannels(match { it.size == 50 }) }
        val release = CompletableDeferred<Unit>()
        coEvery { epg.getCurrentProgramsForChannels(any()) } coAnswers {
            val rows = firstArg<List<Channel>>()
            release.await(); programs(rows)
        }
        vm.loadEpgForVisibleChannels(channels.drop(20)); runCurrent()
        advanceTimeBy(250); runCurrent()
        assertThat(vm.state.value.epgPrograms.keys).containsAtLeastElementsIn(channels.subList(20, 50).map { it.id })
        release.complete(Unit); runCurrent()
        assertThat(vm.state.value.epgPrograms).hasSize(50)
        assertThat(vm.state.value.epgPrograms.keys).containsExactlyElementsIn(channels.drop(20).take(50).map { it.id })
        coEvery { epg.getCurrentProgramsForChannels(any()) } returns emptyMap()
        advanceTimeBy(30_000); runCurrent()
        assertThat(vm.state.value.epgPrograms).isEmpty()
    }

    @Test fun `changed EPG lookup metadata refreshes the same app channel ids`() = liveTest {
        val vm = own(); runCurrent()
        vm.loadEpgForVisibleChannels(channels.take(1)); runCurrent()
        val changed = channels.first().copy(epgChannelId = "changed-synthetic-id")
        vm.loadEpgForVisibleChannels(listOf(changed)); runCurrent()
        advanceTimeBy(250); runCurrent()
        coVerify(exactly = 2) { epg.getCurrentProgramsForChannels(any()) }
        assertThat(vm.state.value.epgPrograms[changed.id]?.channelId).isEqualTo(changed.epgChannelId)
    }

    @Test fun `a cancelled viewport lookup cannot overwrite a newer window`() = liveTest {
        val vm = own(); runCurrent()
        val release = CompletableDeferred<Unit>()
        coEvery { epg.getCurrentProgramsForChannels(any()) } coAnswers {
            val rows = firstArg<List<Channel>>()
            if (rows.first().id == 1L) withContext(NonCancellable) { release.await() }
            programs(rows)
        }
        vm.loadEpgForVisibleChannels(channels.take(1)); runCurrent()
        vm.loadEpgForVisibleChannels(channels.drop(1).take(1)); runCurrent()
        advanceTimeBy(250); runCurrent()
        release.complete(Unit); runCurrent()
        assertThat(vm.state.value.epgPrograms.keys).containsExactly(2L)
    }

    @Test fun `selection generation rejects late EPG after a category change`() = liveTest {
        val vm = own(); runCurrent()
        val release = CompletableDeferred<Unit>()
        coEvery { epg.getCurrentProgramsForChannels(any()) } coAnswers {
            val rows = firstArg<List<Channel>>()
            withContext(NonCancellable) { release.await() }
            programs(rows)
        }
        vm.loadEpgForVisibleChannels(channels.take(1)); runCurrent()
        vm.selectGroup("Other"); runCurrent()
        release.complete(Unit); runCurrent()
        assertThat(vm.state.value.epgPrograms).isEmpty()
    }

    @Test fun `a transient EPG failure does not cancel the catalog source or periodic retry`() = liveTest {
        val vm = own(); runCurrent()
        var attempts = 0
        coEvery { epg.getCurrentProgramsForChannels(any()) } coAnswers {
            if (++attempts == 1) throw IllegalStateException("Synthetic storage failure")
            programs(firstArg())
        }
        vm.loadEpgForVisibleChannels(channels.take(1)); runCurrent()
        advanceTimeBy(30_000); runCurrent()
        assertThat(attempts).isEqualTo(2)
        assertThat(vm.state.value.epgPrograms.keys).containsExactly(1L)
        revision.value++; runCurrent()
        vm.loadEpgForVisibleChannels(channels.take(1)); runCurrent()
        assertThat(vm.state.value.channels).isNotEmpty()
        assertThat(attempts).isAtLeast(3)
    }
}
