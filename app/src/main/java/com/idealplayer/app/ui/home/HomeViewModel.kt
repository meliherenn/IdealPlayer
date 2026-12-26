package com.idealplayer.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.idealplayer.app.core.common.rethrowIfCancellation
import com.idealplayer.app.core.datastore.SettingsDataStore
import com.idealplayer.app.core.model.Channel
import com.idealplayer.app.core.model.Movie
import com.idealplayer.app.core.model.PlaylistSummary
import com.idealplayer.app.core.model.PlaylistType
import com.idealplayer.app.core.model.Series
import com.idealplayer.app.core.model.WatchHistoryItem
import com.idealplayer.app.data.parser.EpgProgram
import com.idealplayer.app.data.repository.ContentRepository
import com.idealplayer.app.data.repository.EpgRepository
import com.idealplayer.app.data.repository.PlaylistRepository
import com.idealplayer.app.data.repository.ProviderAccountRepository
import com.idealplayer.app.ui.live.LiveBrowseMemory
import com.idealplayer.app.ui.settings.ACCOUNT_EXPIRY_WARNING_DAYS
import com.idealplayer.app.ui.settings.accountDaysLeft
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

data class HomeState(
    val playlist: PlaylistSummary? = null,
    val continueWatching: List<WatchHistoryItem> = emptyList(),
    val upNext: List<WatchHistoryItem> = emptyList(),
    val favoriteChannels: List<Channel> = emptyList(),
    val recentChannels: List<Channel> = emptyList(),
    val previewChannels: List<Channel> = emptyList(),
    val channelGroups: List<ChannelGroupEntry> = emptyList(),
    val nowPlaying: Map<Long, EpgProgram> = emptyMap(),
    val favoriteMovies: List<Movie> = emptyList(),
    val favoriteSeries: List<Series> = emptyList(),
    val allMovies: List<Movie> = emptyList(),
    val allSeries: List<Series> = emptyList(),
    val latestMovies: List<Movie> = emptyList(),
    val latestSeries: List<Series> = emptyList(),
    val isLoading: Boolean = true
)

/** Sources that decide which hero Home shows and whether it is empty. */
private enum class HomeSource {
    ContinueWatching, UpNext, RecentChannels, PreviewChannels, LatestMovies, LatestSeries, AllMovies, AllSeries
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val playlistRepository: PlaylistRepository,
    private val contentRepository: ContentRepository,
    private val epgRepository: EpgRepository,
    private val settingsDataStore: SettingsDataStore,
    private val providerAccounts: ProviderAccountRepository,
    private val liveBrowseMemory: LiveBrowseMemory = LiveBrowseMemory()
) : ViewModel() {

    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state.asStateFlow()

    /**
     * Focus tracking isolated from [state] so D-pad navigation across TV rails does not
     * re-emit [HomeState] and recompose the entire home screen on every step (TV-03).
     */
    private val _focusedContent = MutableStateFlow<Any?>(null)
    val focusedContent: StateFlow<Any?> = _focusedContent.asStateFlow()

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
                _focusedContent.value = null
                _state.value = HomeState(playlist = playlist, isLoading = playlist != null)
                if (playlist != null) loadContent(playlist.id)
            }
        }
    }

    private suspend fun loadContent(playlistId: Long) = coroutineScope {
        // Home counts as loaded once every source that decides the hero and the empty state has
        // answered. Ending the load earlier gave TV focus to a provisional hero that was replaced
        // a moment later, which dropped focus into the side menu. All collectors run on Main.
        val awaited = HomeSource.entries.toMutableSet()
        fun stillLoading(answered: HomeSource): Boolean {
            awaited -= answered
            return awaited.isNotEmpty()
        }
        launch(Dispatchers.IO) {
            contentRepository.backfillMissingMovieArtwork(playlistId, limit = 12)
        }
        launch {
            combine(
                contentRepository.getContinueWatching(playlistId),
                settingsDataStore.settings
            ) { items, settings ->
                if (settings.continueWatching) items else emptyList()
            }.collect { items ->
                val loading = stillLoading(HomeSource.ContinueWatching)
                _state.update { it.copy(continueWatching = items, isLoading = loading) }
            }
        }
        launch {
            combine(
                contentRepository.getUpNextEpisodes(playlistId),
                settingsDataStore.settings
            ) { items, settings ->
                if (settings.continueWatching) items else emptyList()
            }.collect { items ->
                val loading = stillLoading(HomeSource.UpNext)
                _state.update { it.copy(upNext = items, isLoading = loading) }
            }
        }
        launch {
            contentRepository.getFavoriteChannels(playlistId).collect { channels ->
                _state.update { it.copy(favoriteChannels = channels.take(MAX_HOME_CHANNELS_PER_RAIL)) }
            }
        }
        launch {
            combine(
                contentRepository.getRecentlyWatchedChannels(playlistId),
                settingsDataStore.settings
            ) { channels, settings ->
                if (settings.rememberLastChannel) channels else emptyList()
            }.collect { channels ->
                val loading = stillLoading(HomeSource.RecentChannels)
                _state.update {
                    it.copy(recentChannels = channels.take(MAX_HOME_CHANNELS_PER_RAIL), isLoading = loading)
                }
            }
        }
        launch {
            contentRepository.getChannelPreview(playlistId, limit = MAX_HOME_CHANNELS_PER_RAIL).collect { channels ->
                val loading = stillLoading(HomeSource.PreviewChannels)
                _state.update {
                    it.copy(previewChannels = channels.take(MAX_HOME_CHANNELS_PER_RAIL), isLoading = loading)
                }
            }
        }
        launch {
            contentRepository.getChannelGroupCounts(playlistId).collect { counts ->
                val entries = counts.entries
                    .filter { (name, count) -> name.isNotBlank() && count > 0 }
                    .map { (name, count) -> ChannelGroupEntry(name = name, count = count) }
                _state.update { it.copy(channelGroups = entries) }
            }
        }
        launch {
            contentRepository.getFavoriteMovies(playlistId).collect { movies ->
                _state.update { it.copy(favoriteMovies = movies) }
            }
        }
        launch {
            contentRepository.getFavoriteSeries(playlistId).collect { series ->
                _state.update { it.copy(favoriteSeries = series) }
            }
        }
        launch {
            contentRepository.getLatestAddedMovies(playlistId).collect { movies ->
                val loading = stillLoading(HomeSource.LatestMovies)
                _state.update { it.copy(latestMovies = movies, isLoading = loading) }
            }
        }
        launch {
            contentRepository.getLatestAddedSeries(playlistId).collect { series ->
                val loading = stillLoading(HomeSource.LatestSeries)
                _state.update { it.copy(latestSeries = series, isLoading = loading) }
            }
        }
        launch {
            contentRepository.getMoviePreview(playlistId).collect { movies ->
                val loading = stillLoading(HomeSource.AllMovies)
                _state.update { it.copy(allMovies = movies, isLoading = loading) }
            }
        }
        launch {
            contentRepository.getSeriesPreview(playlistId).collect { series ->
                val loading = stillLoading(HomeSource.AllSeries)
                _state.update { it.copy(allSeries = series, isLoading = loading) }
            }
        }
        launch {
            state
                .map { current ->
                    val primary = current.favoriteChannels + current.recentChannels
                    (primary.ifEmpty { current.previewChannels })
                        .distinctBy(Channel::id)
                        .take(MAX_HOME_EPG_CHANNELS)
                }
                .distinctUntilChangedBy { channels ->
                    channels.map { Triple(it.id, it.epgChannelId, it.name) }
                }
                .collectLatest { channels ->
                    if (channels.isEmpty()) {
                        _state.update { it.copy(nowPlaying = emptyMap()) }
                        return@collectLatest
                    }
                    while (currentCoroutineContext().isActive) {
                        try {
                            val programs = epgRepository.getCurrentProgramsForChannels(channels)
                            currentCoroutineContext().ensureActive()
                            _state.update { it.copy(nowPlaying = programs) }
                        } catch (error: Exception) {
                            error.rethrowIfCancellation()
                            Timber.w("Home EPG refresh failed: %s", error.javaClass.simpleName)
                        }
                        delay(HOME_EPG_REFRESH_MS)
                    }
                }
        }
    }

    fun selectContent(content: Any?) {
        _focusedContent.value = content
    }

    fun openLiveGroup(group: String?) {
        val playlist = _state.value.playlist ?: return
        liveBrowseMemory.rememberGroup(playlist.id, playlist.sourceRevision, group)
    }

    fun repairMovieArtwork(movieId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            contentRepository.repairMovieArtwork(movieId)
        }
    }
}

internal const val MAX_HOME_CHANNELS_PER_RAIL = 16
internal const val MAX_HOME_EPG_CHANNELS = 32
private const val HOME_EPG_REFRESH_MS = 60_000L
private const val ACCOUNT_REFRESH_MAX_AGE_MS = 6 * 60 * 60_000L

/** One notice per playlist per process; the settings screen always shows the state. */
private val expiryNoticeShown: MutableSet<Long> = java.util.concurrent.ConcurrentHashMap.newKeySet()
