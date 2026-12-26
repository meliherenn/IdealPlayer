package com.idealplayer.app.ui.guide

import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.idealplayer.app.ui.catalog.CatalogPager
import com.idealplayer.app.core.model.CatalogPage
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.idealplayer.app.core.catchup.CatchupUrlResolver
import com.idealplayer.app.core.catchup.supportsCatchupFor
import com.idealplayer.app.core.model.Channel
import com.idealplayer.app.core.model.ContentType
import com.idealplayer.app.core.model.CatchupWindow
import com.idealplayer.app.core.model.PlaylistType
import com.idealplayer.app.data.parser.EpgProgram
import com.idealplayer.app.data.repository.ContentRepository
import com.idealplayer.app.data.repository.EpgRepository
import com.idealplayer.app.data.repository.PlaylistRepository
import com.idealplayer.app.ui.navigation.PlaybackDestination
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class TvGuideViewModel @Inject constructor(
    private val playlistRepository: PlaylistRepository,
    private val contentRepository: ContentRepository,
    private val epgRepository: EpgRepository,
    private val catchupUrlResolver: CatchupUrlResolver = CatchupUrlResolver()
) : ViewModel() {
    private val _state = MutableStateFlow(TvGuideState())
    val state: StateFlow<TvGuideState> = _state.asStateFlow()
    private val pager = CatalogPager<GuideRow>(keyOf = { it.channel.id })
    private var sourceScope: kotlinx.coroutines.CoroutineScope? = null

    init {
        viewModelScope.launch {
            pager.state.collect { page ->
                _state.update { it.copy(
                    rows = page.items, isLoading = page.isLoading, isLoadingMore = page.isLoadingMore,
                    canLoadMore = page.canLoadMore, loadFailed = page.failed,
                    status = when {
                        page.isLoading || page.failed -> null
                        page.totalCount == 0 -> GuideStatus.NO_CHANNELS
                        !page.canLoadMore && page.items.all { row -> row.programs.isEmpty() } -> GuideStatus.NO_EPG_MATCH
                        else -> null
                    }
                ) }
            }
        }
        viewModelScope.launch {
            playlistRepository.getActivePlaylistSummary()
                .distinctUntilChangedBy { it?.id to it?.sourceRevision }
                .collectLatest { playlist ->
                    pager.clear(loadFollows = playlist != null)
                    sourceScope = null
                    _state.value = TvGuideState(playlist = playlist, isLoading = playlist != null)
                    if (playlist == null) return@collectLatest
                    coroutineScope {
                        sourceScope = this
                        pager.observeItems(this) { size ->
                            contentRepository.observeChannelsWindow(playlist.id, _state.value.selectedGroup, "", size)
                                .map { channels ->
                                    val programs = pager.state.value.items.associate { it.channel.id to it.programs }
                                    channels.map { GuideRow(it, programs[it.id].orEmpty()) }
                                }
                        }
                        launch { playlistRepository.ensureEpgSynced(playlist.id) }
                        combine(
                            contentRepository.getChannelGroups(playlist.id),
                            contentRepository.catalogAccessPolicy,
                            epgRepository.observeSyncState(playlist.id),
                            contentRepository.observeCatalogRevision(playlist.id)
                        ) { groups, policy, epg, revision -> Triple(groups, policy, revision) to epg }.distinctUntilChanged().collect { (catalog, _) ->
                            val (groups, policy, _) = catalog
                            val retained = _state.value.rows.filter { policy.allows(it.channel.groupTitle) }
                            _state.update { it.copy(
                                groups = groups, selectedGroup = it.selectedGroup?.takeIf(groups::contains), rows = retained
                            ) }
                            reloadGuide(retained)
                        }
                    }
                }
        }
    }

    fun selectGroup(group: String?) {
        if (_state.value.selectedGroup == group) return
        _state.update { it.copy(
            selectedGroup = group, rows = emptyList(), isLoading = it.playlist != null,
            isLoadingMore = false, canLoadMore = false, loadFailed = false, status = null
        ) }
        reloadGuide()
    }

    fun shiftWindow(deltaMs: Long) {
        _state.update { current -> current.copy(windowStart = current.windowStart + deltaMs) }
        reloadGuide()
    }

    fun goToNow() {
        _state.update { it.copy(windowStart = guideWindowStart(System.currentTimeMillis())) }
        reloadGuide()
    }

    fun refresh() {
        val playlist = _state.value.playlist ?: return
        sourceScope?.launch {
            _state.update { it.copy(isSyncing = true) }
            try {
                playlistRepository.ensureEpgSynced(playlist.id, forceRefresh = true)
                reloadGuide(_state.value.rows)
            } finally {
                _state.update { it.copy(isSyncing = false) }
            }
        }
    }

    fun playChannel(channel: Channel) {
        _state.update {
            it.copy(
                playbackRequest = PlaybackDestination(
                    contentId = channel.id,
                    contentType = ContentType.LIVE
                ),
                status = null
            )
        }
    }

    fun playProgram(channel: Channel, program: EpgProgram) {
        val now = System.currentTimeMillis()
        if (program.startTime > now) {
            _state.update { it.copy(status = GuideStatus.PROGRAM_NOT_STARTED) }
            return
        }
        if (program.endTime > now) {
            playChannel(channel)
            return
        }

        val supported = channel.supportsCatchupFor(_state.value.playlist?.type)
        val window = runCatching { CatchupWindow(program.startTime, program.endTime) }.getOrNull()
        if (!supported || window == null) {
            _state.update { it.copy(status = GuideStatus.CATCHUP_UNAVAILABLE) }
            return
        }

        _state.update {
            it.copy(
                playbackRequest = PlaybackDestination(
                    contentId = channel.id,
                    contentType = ContentType.LIVE,
                    catchup = window
                ),
                status = null
            )
        }
    }

    fun consumePlaybackRequest() {
        _state.update { it.copy(playbackRequest = null) }
    }

    fun loadMoreChannels() {
        if (_state.value.loadFailed) pager.retry() else pager.append()
    }

    private fun reloadGuide(retained: List<GuideRow> = emptyList()) {
        val scope = sourceScope ?: return
        val snapshot = _state.value
        val playlist = snapshot.playlist ?: return
        pager.reset(scope, retained) { offset, limit ->
            val channels = contentRepository.getChannelsPage(
                playlist.id, snapshot.selectedGroup, limit, offset
            )
            val programs = epgRepository.getGuideProgramsForChannels(
                channels.items, snapshot.windowStart, snapshot.windowStart + GUIDE_WINDOW_MS
            )
            CatalogPage(channels.items.map { GuideRow(it, programs[it.id].orEmpty()) }, channels.totalCount)
        }
    }

}
