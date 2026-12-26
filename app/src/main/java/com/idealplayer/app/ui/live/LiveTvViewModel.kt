package com.idealplayer.app.ui.live

import androidx.compose.foundation.lazy.items
import com.idealplayer.app.ui.catalog.CatalogPager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.idealplayer.app.core.model.CatalogPage
import com.idealplayer.app.core.model.Channel
import com.idealplayer.app.core.model.VirtualLiveGroups
import com.idealplayer.app.data.repository.ContentRepository
import com.idealplayer.app.data.repository.PlaylistRepository
import com.idealplayer.app.ui.components.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.idealplayer.app.BuildConfig
import com.idealplayer.app.core.common.CompositionMetrics
import com.idealplayer.app.core.common.rethrowIfCancellation
import kotlinx.coroutines.ensureActive

@HiltViewModel
class LiveTvViewModel @Inject constructor(
    private val playlistRepository: PlaylistRepository,
    private val contentRepository: ContentRepository,
    private val epgRepository: com.idealplayer.app.data.repository.EpgRepository,
    private val browseMemory: LiveBrowseMemory = LiveBrowseMemory()
) : ViewModel() {
    // Restore the category synchronously so the first composition already sees the scope the
    // remembered focus anchor belongs to (see TvLiveTvContent's initial focus restore).
    private val _state = MutableStateFlow(LiveTvState(selectedGroup = browseMemory.position?.group))
    val state: StateFlow<LiveTvState> = _state.asStateFlow()

    private val pager = CatalogPager<Channel>(keyOf = Channel::id)
    private var activePlaylistId: Long? = null
    private var activeSourceRevision: Long = 0L
    private var sourceScope: kotlinx.coroutines.CoroutineScope? = null
    private var visibleEpgJob: kotlinx.coroutines.Job? = null
    private var catchupLoadJob: kotlinx.coroutines.Job? = null
    private var visibleEpgChannels: List<Channel> = emptyList()
    private var visibleEpgKeys: List<VisibleEpgKey> = emptyList()
    private var selectionGeneration = 0L

    private companion object {
        const val VISIBLE_EPG_DEBOUNCE_MS = 200L
        const val VISIBLE_EPG_REFRESH_MS = 30_000L
        const val MAX_VISIBLE_EPG_CHANNELS = 50
        const val CATCHUP_LOOKBACK_MS = 24L * 60L * 60L * 1000L
    }

    init {
        viewModelScope.launch {
            pager.state.collect { page ->
                _state.update { it.copy(
                    channels = page.items, mobileChannels = page.items, totalCount = page.totalCount,
                    isLoading = page.isLoading, isLoadingMore = page.isLoadingMore,
                    canLoadMore = page.canLoadMore, loadFailed = page.failed
                ) }
            }
        }
        viewModelScope.launch {
            playlistRepository.getActivePlaylistSummary().distinctUntilChangedBy { it?.id to it?.sourceRevision }
                .collectLatest { playlist ->
                    pager.clear(loadFollows = playlist != null)
                    selectionGeneration++
                    visibleEpgJob?.cancel()
                    catchupLoadJob?.cancel()
                    visibleEpgChannels = emptyList()
                    visibleEpgKeys = emptyList()
                    sourceScope = null
                    activePlaylistId = playlist?.id
                    activeSourceRevision = playlist?.sourceRevision ?: 0L
                    val remembered = playlist?.let { browseMemory.positionFor(it.id, it.sourceRevision) }
                    _state.value = LiveTvState(
                        isLoading = playlist != null,
                        selectedGroup = remembered?.group,
                        playlistType = playlist?.type
                    )
                    if (playlist == null) return@collectLatest
                    kotlinx.coroutines.coroutineScope {
                        sourceScope = this
                        pager.observeItems(this) { size ->
                            val selection = _state.value
                            when (selection.selectedGroup) {
                                VirtualLiveGroups.FAVORITES ->
                                    contentRepository.getFavoriteChannels(playlist.id)
                                        .map { VirtualLiveGroups.filterChannels(it, selection.query).take(size) }
                                VirtualLiveGroups.RECENT ->
                                    contentRepository.getRecentlyWatchedChannels(playlist.id)
                                        .map { VirtualLiveGroups.filterChannels(it, selection.query).take(size) }
                                else ->
                                    contentRepository.observeChannelsWindow(playlist.id, selection.selectedGroup, selection.query, size)
                            }
                        }
                        launch { playlistRepository.ensureEpgSynced(playlist.id) }
                        combine(
                            contentRepository.getChannelGroupCounts(playlist.id).map { it.toList() },
                            contentRepository.catalogAccessPolicy,
                            contentRepository.observeCatalogRevision(playlist.id),
                            contentRepository.getFavoriteChannels(playlist.id).map { it.size }.onStart { emit(0) },
                            contentRepository.getRecentlyWatchedChannels(playlist.id).map { it.size }.onStart { emit(0) }
                        ) { entries, policy, revision, favCount, recentCount ->
                            LiveGroupSnapshot(entries, policy, revision, favCount, recentCount)
                        }.distinctUntilChanged().collect { snapshot ->
                            val counts = VirtualLiveGroups.prependVirtualGroupCounts(
                                providerCounts = snapshot.entries.toMap(),
                                favoriteCount = snapshot.favoriteCount,
                                recentCount = snapshot.recentCount
                            )
                            val groups = counts.keys.toList()
                            val retained = _state.value.channels.filter { snapshot.policy.allows(it.groupTitle) }
                            _state.update { it.copy(
                                groups = groups, mobileGroups = groups, groupCounts = counts,
                                selectedGroup = it.selectedGroup?.takeIf(counts::containsKey),
                                channels = retained, mobileChannels = retained
                            ) }
                            if (BuildConfig.COMPOSITION_METRICS_ENABLED) {
                                val measured = _state.value
                                CompositionMetrics.gauge("live.groups.count", measured.groups.size.toLong())
                                CompositionMetrics.gauge("live.groups.same_reference", if (measured.groups === measured.mobileGroups) 1L else 0L)
                                CompositionMetrics.gauge("live.groups.equal_values", if (measured.groups == measured.mobileGroups) 1L else 0L)
                                CompositionMetrics.gauge("live.channels.same_reference", if (measured.channels === measured.mobileChannels) 1L else 0L)
                            }
                            reloadChannels(retained)
                        }
                    }
                }
        }
    }

    private fun reloadChannels(retained: List<Channel> = emptyList()) {
        val scope = sourceScope ?: return
        val playlistId = activePlaylistId ?: return
        val selection = _state.value
        selectionGeneration++
        visibleEpgJob?.cancel()
        val retainedById = retained.associateBy(Channel::id)
        val visible = visibleEpgChannels.mapNotNull { retainedById[it.id] }
        _state.update { it.copy(epgPrograms = it.epgPrograms.filterKeys(retainedById::containsKey)) }
        pager.reset(scope, retained) { offset, limit ->
            when (selection.selectedGroup) {
                VirtualLiveGroups.FAVORITES -> {
                    val all = VirtualLiveGroups.filterChannels(
                        contentRepository.getFavoriteChannels(playlistId).firstOrNull().orEmpty(),
                        selection.query
                    )
                    CatalogPage(all.drop(offset).take(limit), all.size)
                }
                VirtualLiveGroups.RECENT -> {
                    val all = VirtualLiveGroups.filterChannels(
                        contentRepository.getRecentlyWatchedChannels(playlistId).firstOrNull().orEmpty(),
                        selection.query
                    )
                    CatalogPage(all.drop(offset).take(limit), all.size)
                }
                else -> {
                    contentRepository.getChannelsPage(playlistId, selection.selectedGroup, limit, offset, selection.query)
                }
            }
        }
        // An unchanged viewport may not restart the UI effect after a publication refresh.
        // Retain permitted EPG entries and resume the bounded polling window explicitly.
        visibleEpgChannels = emptyList()
        visibleEpgKeys = emptyList()
        if (visible.isNotEmpty()) loadEpgForVisibleChannels(visible)
    }

    /** The anchor a recreated screen should restore when it has no saved UI state of its own. */
    fun rememberedFocus(): Pair<Long?, Int> {
        val playlistId = activePlaylistId
        val remembered = if (playlistId != null) {
            browseMemory.positionFor(playlistId, activeSourceRevision)
        } else {
            browseMemory.position
        }
        return remembered?.takeIf { it.group == _state.value.selectedGroup }
            ?.let { it.channelId to it.channelIndex } ?: (null to -1)
    }

    suspend fun channelForReturn(channelId: Long): Channel? =
        _state.value.channels.firstOrNull { it.id == channelId } ?: contentRepository.getChannel(channelId)

    fun rememberFocusedChannel(channelId: Long, index: Int) {
        val playlistId = activePlaylistId ?: return
        browseMemory.rememberChannel(playlistId, activeSourceRevision, _state.value.selectedGroup, channelId, index)
    }

    fun selectGroup(group: String?) {
        activePlaylistId?.let { browseMemory.rememberGroup(it, activeSourceRevision, group) }
        if (_state.value.selectedGroup == group) return
        _state.update { it.copy(
            selectedGroup = group, channels = emptyList(), mobileChannels = emptyList(),
            isLoading = activePlaylistId != null, isLoadingMore = false,
            canLoadMore = false, loadFailed = false, totalCount = 0
        ) }
        reloadChannels()
    }

    fun search(query: String) {
        if (_state.value.query == query) return
        _state.update { it.copy(
            query = query, channels = emptyList(), mobileChannels = emptyList(),
            isLoading = activePlaylistId != null, isLoadingMore = false,
            canLoadMore = false, loadFailed = false, totalCount = 0
        ) }
        reloadChannels()
    }

    fun loadMore() = pager.append()
    fun retryPage() = pager.retry()

    fun toggleFavorite(channel: Channel) {
        viewModelScope.launch { contentRepository.toggleChannelFavorite(channel.id, !channel.isFavorite) }
    }

    fun channelActions(channel: Channel): List<ChannelContextAction> =
        channelContextActions(channel, _state.value.playlistType)

    fun openChannelContextMenu(channel: Channel) {
        catchupLoadJob?.cancel()
        _state.update {
            it.copy(
                contextMenuChannel = channel,
                catchupPickerChannel = null,
                catchupPrograms = emptyList(),
                isLoadingCatchupPrograms = false
            )
        }
    }

    fun dismissChannelContextMenu() {
        catchupLoadJob?.cancel()
        _state.update {
            it.copy(
                contextMenuChannel = null,
                catchupPickerChannel = null,
                catchupPrograms = emptyList(),
                isLoadingCatchupPrograms = false
            )
        }
    }

    fun openCatchupPicker(channel: Channel) {
        catchupLoadJob?.cancel()
        _state.update {
            it.copy(
                contextMenuChannel = null,
                catchupPickerChannel = channel,
                catchupPrograms = emptyList(),
                isLoadingCatchupPrograms = true
            )
        }
        val scope = sourceScope ?: viewModelScope
        catchupLoadJob = scope.launch {
            val nowMs = System.currentTimeMillis()
            val past = try {
                val map = epgRepository.getGuideProgramsForChannels(
                    channels = listOf(channel),
                    windowStart = nowMs - CATCHUP_LOOKBACK_MS,
                    windowEnd = nowMs
                )
                filterPastCatchupPrograms(map[channel.id].orEmpty(), nowMs)
            } catch (error: Exception) {
                error.rethrowIfCancellation()
                timber.log.Timber.w("Catch-up program lookup failed: %s", error.javaClass.simpleName)
                emptyList()
            }
            _state.update { current ->
                if (current.catchupPickerChannel?.id != channel.id) current
                else current.copy(catchupPrograms = past, isLoadingCatchupPrograms = false)
            }
        }
    }

    fun loadEpgForVisibleChannels(channels: List<Channel>) {
        if (BuildConfig.COMPOSITION_METRICS_ENABLED) CompositionMetrics.count("epg.live.viewport_requests")
        val requested = channels.distinctBy(Channel::id).take(MAX_VISIBLE_EPG_CHANNELS)
        // Favorites/history and row order do not change the EPG lookup. Metadata/source edits do.
        // Compare the lookup inputs, not the derived keys: deriving them runs Unicode/regex work
        // for every visible row on the main thread at each D-pad step.
        val keys = requested.map(::VisibleEpgKey)
        val hadWindow = visibleEpgChannels.isNotEmpty()
        visibleEpgChannels = requested
        if (keys == visibleEpgKeys && visibleEpgJob?.isActive == true) return
        visibleEpgKeys = keys
        visibleEpgJob?.cancel()
        if (requested.isEmpty()) {
            _state.update { it.copy(epgPrograms = emptyMap()) }
            return
        }
        val generation = selectionGeneration
        visibleEpgJob = sourceScope?.launch {
            // First load stays immediate. Subsequent motion keeps its cached overlap until settled.
            if (hadWindow) kotlinx.coroutines.delay(VISIBLE_EPG_DEBOUNCE_MS)
            while (kotlinx.coroutines.currentCoroutineContext().isActive) {
                if (BuildConfig.COMPOSITION_METRICS_ENABLED) CompositionMetrics.count("epg.live.lookup_started")
                try {
                    val programs = epgRepository.getCurrentProgramsForChannels(requested)
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    if (generation != selectionGeneration) return@launch
                    if (BuildConfig.COMPOSITION_METRICS_ENABLED) CompositionMetrics.count("epg.live.lookup_completed")
                    // Replace the bounded window after success: absent/expired programs must disappear.
                    _state.update { it.copy(epgPrograms = programs) }
                } catch (error: Exception) {
                    error.rethrowIfCancellation()
                    // A read failure must not cancel the catalog source; retain data and retry.
                    timber.log.Timber.w("Visible EPG refresh failed: %s", error.javaClass.simpleName)
                }
                kotlinx.coroutines.delay(VISIBLE_EPG_REFRESH_MS)
            }
        }
    }

    private data class LiveGroupSnapshot(
        val entries: List<Pair<String, Int>>,
        val policy: com.idealplayer.app.core.security.ParentalAccessState,
        val revision: Long,
        val favoriteCount: Int,
        val recentCount: Int
    )

}
