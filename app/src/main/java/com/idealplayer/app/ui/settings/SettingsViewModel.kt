package com.idealplayer.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.idealplayer.app.core.datastore.AppSettings
import com.idealplayer.app.core.datastore.SettingsDataStore
import com.idealplayer.app.core.model.CatalogSyncProgress
import com.idealplayer.app.core.model.CatalogSyncStage
import com.idealplayer.app.core.model.catalogSyncFailure
import com.idealplayer.app.core.model.PlayerEngineType
import com.idealplayer.app.core.player.PlayerManager
import com.idealplayer.app.core.catchup.CatchupTimeMode
import com.idealplayer.app.core.database.ProviderAccountEntity
import com.idealplayer.app.core.model.ContentType
import com.idealplayer.app.data.repository.CategoryEditorEntry
import com.idealplayer.app.data.repository.CategoryPreferenceRepository
import com.idealplayer.app.data.repository.ContentRepository
import com.idealplayer.app.data.repository.PlaylistRepository
import com.idealplayer.app.data.repository.ProviderAccountRepository
import com.idealplayer.app.ui.components.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SettingsViewModel @Inject constructor(
    private val settingsDataStore: SettingsDataStore,
    private val playlistRepository: PlaylistRepository,
    private val contentRepository: ContentRepository,
    private val playerManager: PlayerManager,
    private val providerAccounts: ProviderAccountRepository,
    private val categoryPreferences: CategoryPreferenceRepository
) : ViewModel() {
    val settings: StateFlow<AppSettings> = settingsDataStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())


    val activePlaylist = playlistRepository.getActivePlaylistSummary()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** Stored Xtream account state for the active playlist; null for M3U sources. */
    val providerAccount: StateFlow<ProviderAccountEntity?> = activePlaylist
        .flatMapLatest { playlist ->
            if (playlist?.type == com.idealplayer.app.core.model.PlaylistType.XTREAM_CODES) {
                providerAccounts.observe(playlist.id)
            } else {
                flowOf(null)
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _accountRefreshFailed = MutableStateFlow(false)
    val accountRefreshFailed: StateFlow<Boolean> = _accountRefreshFailed.asStateFlow()

    init {
        // Keep connection counts and expiry fresh while settings are open, without polling.
        viewModelScope.launch {
            activePlaylist.map { it?.takeIf { p -> p.type == com.idealplayer.app.core.model.PlaylistType.XTREAM_CODES }?.id }
                .distinctUntilChanged()
                .collectLatest { id -> if (id != null) refreshAccount(id, ACCOUNT_REFRESH_MAX_AGE_MS) }
        }
    }

    fun refreshAccount() {
        val id = activePlaylist.value?.id ?: return
        viewModelScope.launch { refreshAccount(id, maxAgeMs = 0L) }
    }

    private suspend fun refreshAccount(playlistId: Long, maxAgeMs: Long) {
        _accountRefreshFailed.value = !providerAccounts.refresh(playlistId, maxAgeMs)
    }

    fun updateCatchupTimeMode(mode: CatchupTimeMode) = viewModelScope.launch {
        settingsDataStore.updateCatchupTimeMode(mode.name)
    }

    fun updateCatchupOffsetMinutes(minutes: Int) = viewModelScope.launch {
        settingsDataStore.updateCatchupOffsetMinutes(minutes)
    }

    // ── Category editor ──
    private val _categoryEditorType = MutableStateFlow<ContentType?>(null)
    val categoryEditorType: StateFlow<ContentType?> = _categoryEditorType.asStateFlow()
    val categoryEditorEntries: StateFlow<List<CategoryEditorEntry>> =
        combine(activePlaylist, _categoryEditorType) { playlist, type -> playlist?.id to type }
            .flatMapLatest { (playlistId, type) ->
                if (playlistId == null || type == null) flowOf(emptyList())
                else contentRepository.observeCategoryEditorEntries(playlistId, type)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun openCategoryEditor(type: ContentType = ContentType.LIVE) { _categoryEditorType.value = type }
    fun closeCategoryEditor() { _categoryEditorType.value = null }

    fun setCategoryHidden(name: String, hidden: Boolean) {
        val playlistId = activePlaylist.value?.id ?: return
        val type = _categoryEditorType.value ?: return
        viewModelScope.launch { categoryPreferences.setHidden(playlistId, type, name, hidden) }
    }

    fun moveCategory(name: String, delta: Int) {
        val playlistId = activePlaylist.value?.id ?: return
        val type = _categoryEditorType.value ?: return
        val names = categoryEditorEntries.value.map(CategoryEditorEntry::name).toMutableList()
        val from = names.indexOf(name)
        val to = from + delta
        if (from < 0 || to !in names.indices) return
        names.add(to, names.removeAt(from))
        viewModelScope.launch { categoryPreferences.saveOrder(playlistId, type, names) }
    }

    fun resetCategories() {
        val playlistId = activePlaylist.value?.id ?: return
        val type = _categoryEditorType.value ?: return
        viewModelScope.launch { categoryPreferences.reset(playlistId, type) }
    }

    private val _catalogRefresh = MutableStateFlow(CatalogRefreshUiState())
    val catalogRefresh: StateFlow<CatalogRefreshUiState> = _catalogRefresh.asStateFlow()
    private var catalogRefreshJob: Job? = null



    // ━━━ App General ━━━
    fun updateAppLanguage(lang: String) = viewModelScope.launch { settingsDataStore.updateAppLanguage(lang) }

    // ━━━ Player ━━━
    fun updatePlayerEngine(engine: String) = viewModelScope.launch {
        playerManager.updatePreferredEngine(PlayerEngineType.fromStoredValue(engine))
    }
    fun updateDisplayMode(mode: String) = viewModelScope.launch { settingsDataStore.updateDefaultDisplayMode(mode) }
    fun updateDefaultSpeed(speed: Float) = viewModelScope.launch { settingsDataStore.updateDefaultPlaybackSpeed(speed) }
    fun updateSeekForward(ms: Long) = viewModelScope.launch { settingsDataStore.updateSeekForward(ms) }
    fun updateSeekBackward(ms: Long) = viewModelScope.launch { settingsDataStore.updateSeekBackward(ms) }
    fun updateAutoResume(v: Boolean) = viewModelScope.launch { settingsDataStore.updateAutoResume(v) }
    fun updateContinueWatching(v: Boolean) = viewModelScope.launch {
        settingsDataStore.updateContinueWatching(v)
        if (!v) contentRepository.clearContinueWatchingHistory()
    }
    fun updateAutoPlayNext(v: Boolean) = viewModelScope.launch { settingsDataStore.updateAutoPlayNext(v) }
    /** Turning it off removes the cards via WatchNextMaintenance. */
    fun updateWatchNextEnabled(v: Boolean) = viewModelScope.launch { settingsDataStore.updateWatchNextEnabled(v) }
    fun clearWatchHistory() = viewModelScope.launch { contentRepository.clearWatchHistory() }

    // ━━━ Audio & Subtitle ━━━
    fun updateSubtitleLang(lang: String) = viewModelScope.launch { settingsDataStore.updateSubtitleLanguage(lang) }
    fun updateAudioLang(lang: String) = viewModelScope.launch { settingsDataStore.updateAudioLanguage(lang) }
    fun updateAutoEnableSubtitles(v: Boolean) = viewModelScope.launch { settingsDataStore.updateAutoEnableSubtitles(v) }
    fun updateSubtitleSize(size: Int) = viewModelScope.launch { settingsDataStore.updateSubtitleSize(size) }
    fun updateRememberTrack(v: Boolean) = viewModelScope.launch { settingsDataStore.updateRememberTrackPerContent(v) }

    // ━━━ Quality ━━━
    fun updateQualityMode(mode: String) = viewModelScope.launch { settingsDataStore.updateVideoQualityMode(mode) }
    fun updatePreferHw(v: Boolean) = viewModelScope.launch { settingsDataStore.updatePreferHwDecoding(v) }
    fun updateAllowFallback(v: Boolean) = viewModelScope.launch { settingsDataStore.updateAllowQualityFallback(v) }
    fun updateAutoPlayerFallback(v: Boolean) = viewModelScope.launch { settingsDataStore.updateAutoPlayerFallback(v) }
    fun updateFrameRateMatchingMode(mode: String) = viewModelScope.launch {
        settingsDataStore.updateFrameRateMatchingMode(mode)
    }

    // ━━━ Live TV ━━━
    fun updateLiveMode(mode: String) = viewModelScope.launch { settingsDataStore.updateLiveLatencyMode(mode) }
    fun updateLiveStreamFormat(format: String) = viewModelScope.launch {
        settingsDataStore.updatePreferredLiveStreamFormat(format)
    }
    fun updateLiveReconnect(v: Boolean) = viewModelScope.launch { settingsDataStore.updateLiveReconnect(v) }
    fun updateRememberChannel(v: Boolean) = viewModelScope.launch {
        settingsDataStore.updateRememberLastChannel(v)
        if (!v) contentRepository.clearRecentlyWatchedChannels()
    }
    fun updateStartFullscreen(v: Boolean) = viewModelScope.launch { settingsDataStore.updateStartFullscreenLive(v) }
    fun updateOpenLastPlaylist(v: Boolean) = viewModelScope.launch { settingsDataStore.updateOpenLastPlaylist(v) }

    // ━━━ Playlist / Account ━━━
    private val _isDeletingPlaylist = MutableStateFlow(false)
    val isDeletingPlaylist: StateFlow<Boolean> = _isDeletingPlaylist.asStateFlow()

    /**
     * Deleting a large list takes seconds. [onDeleted] navigates away and ends this scope, so it
     * runs only afterwards, and leaving the screen earlier does not abandon the deletion.
     */
    fun deleteActivePlaylist(onDeleted: () -> Unit) {
        val active = activePlaylist.value ?: return
        if (!_isDeletingPlaylist.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
            try {
                withContext(NonCancellable) { playlistRepository.deletePlaylist(active.id) }
                onDeleted()
            } finally {
                _isDeletingPlaylist.value = false
            }
        }
    }

    fun refreshPlaylist() {
        if (catalogRefreshJob?.isActive == true) return
        val active = activePlaylist.value ?: return
        catalogRefreshJob = viewModelScope.launch {
            _catalogRefresh.value = CatalogRefreshUiState(
                isRefreshing = true,
                progress = CatalogSyncProgress(active.id, CatalogSyncStage.PREPARING)
            )
            val progressCollector = launch {
                playlistRepository.observeCatalogSyncProgress(active.id).collect { progress ->
                    if (progress != null) {
                        _catalogRefresh.update { current -> current.copy(progress = progress) }
                    }
                }
            }
            try {
                val result = playlistRepository.syncPlaylist(active.id)
                if (result is com.idealplayer.app.core.common.Resource.Error) {
                    _catalogRefresh.update {
                        it.copy(
                            failed = true,
                            failure = result.catalogSyncFailure()
                        )
                    }
                } else if (result is com.idealplayer.app.core.common.Resource.Success) {
                    _catalogRefresh.update { it.copy(isPartial = result.data.failedSections.isNotEmpty()) }
                }
                if (active.type == com.idealplayer.app.core.model.PlaylistType.XTREAM_CODES) {
                    refreshAccount(active.id, maxAgeMs = 0L)
                }
            } catch (error: CancellationException) {
                throw error
            } finally {
                progressCollector.cancel()
                _catalogRefresh.update { it.copy(isRefreshing = false, progress = null) }
                catalogRefreshJob = null
            }
        }
    }

    fun cancelCatalogRefresh() {
        catalogRefreshJob?.cancel(CancellationException("Catalog refresh cancelled by user"))
    }

}
