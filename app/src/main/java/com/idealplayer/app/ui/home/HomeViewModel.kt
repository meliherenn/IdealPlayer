package com.idealplayer.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.idealplayer.app.core.model.*
import com.idealplayer.app.core.datastore.SettingsDataStore
import com.idealplayer.app.data.repository.ContentRepository
import com.idealplayer.app.data.repository.PlaylistRepository
import com.idealplayer.app.data.repository.ProviderAccountRepository
import com.idealplayer.app.ui.settings.ACCOUNT_EXPIRY_WARNING_DAYS
import com.idealplayer.app.ui.settings.accountDaysLeft
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import javax.inject.Inject

data class HomeState(
    val playlist: PlaylistSummary? = null,
    val recentMovies: List<Movie> = emptyList(),
    val continueWatching: List<WatchHistoryItem> = emptyList(),
    val recentChannels: List<Channel> = emptyList(),
    val favoriteMovies: List<Movie> = emptyList(),
    val allMovies: List<Movie> = emptyList(),
    val allSeries: List<Series> = emptyList(),
    val latestMovies: List<Movie> = emptyList(),
    val latestSeries: List<Series> = emptyList(),
    val selectedContent: Any? = null,
    val isLoading: Boolean = true
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val playlistRepository: PlaylistRepository,
    private val contentRepository: ContentRepository,
    private val settingsDataStore: SettingsDataStore,
    private val providerAccounts: ProviderAccountRepository
) : ViewModel() {

    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state.asStateFlow()

    /** Days left (0 = expired) for a one-time subscription notice, or null. */
    private val _expiryNotice = MutableStateFlow<Long?>(null)
    val expiryNotice: StateFlow<Long?> = _expiryNotice.asStateFlow()

    fun consumeExpiryNotice() { _expiryNotice.value = null }

    init {
        viewModelScope.launch {
            playlistRepository.getActivePlaylistSummary().map { it?.takeIf { p -> p.type == PlaylistType.XTREAM_CODES }?.id }
                .distinctUntilChanged()
                .collectLatest { playlistId ->
                    if (playlistId == null || !expiryNoticeShown.add(playlistId)) return@collectLatest
                    providerAccounts.refresh(playlistId, maxAgeMs = ACCOUNT_REFRESH_MAX_AGE_MS)
                    val daysLeft = providerAccounts.get(playlistId)?.expiresAt?.let { accountDaysLeft(it) }
                    if (daysLeft != null && daysLeft <= ACCOUNT_EXPIRY_WARNING_DAYS) _expiryNotice.value = daysLeft
                }
        }
        viewModelScope.launch {
            playlistRepository.getActivePlaylistSummary().distinctUntilChangedBy { it?.id to it?.sourceRevision }.collectLatest { playlist ->
                _state.value = HomeState(playlist = playlist, isLoading = playlist != null)
                if (playlist != null) loadContent(playlist.id)
            }
        }
    }

    private suspend fun loadContent(playlistId: Long) = coroutineScope {
        launch(Dispatchers.IO) {
            contentRepository.backfillMissingMovieArtwork(playlistId, limit = 12)
        }
        launch {
            contentRepository.getRecentMovies(playlistId).collect { movies ->
                _state.update { it.copy(recentMovies = movies) }
            }
        }
        launch {
            combine(
                contentRepository.getContinueWatching(playlistId),
                settingsDataStore.settings
            ) { items, settings ->
                if (settings.continueWatching) items else emptyList()
            }.collect { items ->
                _state.update { it.copy(continueWatching = items) }
            }
        }
        launch {
            contentRepository.getFavoriteMovies(playlistId).collect { movies ->
                _state.update { it.copy(favoriteMovies = movies) }
            }
        }
        launch {
            contentRepository.getLatestAddedMovies(playlistId).collect { movies ->
                _state.update { it.copy(latestMovies = movies) }
            }
        }
        launch {
            contentRepository.getLatestAddedSeries(playlistId).collect { series ->
                _state.update { it.copy(latestSeries = series) }
            }
        }
        launch {
            contentRepository.getMoviePreview(playlistId).collect { movies ->
                _state.update { it.copy(allMovies = movies, isLoading = false) }
            }
        }
        launch {
            contentRepository.getSeriesPreview(playlistId).collect { series ->
                _state.update { it.copy(allSeries = series) }
            }
        }
        launch {
            combine(
                contentRepository.getRecentlyWatchedChannels(playlistId),
                settingsDataStore.settings
            ) { channels, settings ->
                if (settings.rememberLastChannel) channels else emptyList()
            }.collect { channels ->
                _state.update { it.copy(recentChannels = channels.take(20)) }
            }
        }
    }

    fun selectContent(content: Any?) = _state.update { it.copy(selectedContent = content) }

    fun repairMovieArtwork(movieId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            contentRepository.repairMovieArtwork(movieId)
        }
    }
}

private const val ACCOUNT_REFRESH_MAX_AGE_MS = 6 * 60 * 60_000L

/** One notice per playlist per process; the settings screen always shows the state. */
private val expiryNoticeShown: MutableSet<Long> = java.util.concurrent.ConcurrentHashMap.newKeySet()
