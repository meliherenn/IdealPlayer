package com.idealplayer.app.ui.search

import android.os.SystemClock
import androidx.compose.ui.input.key.type
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.idealplayer.app.core.common.Constants
import com.idealplayer.app.core.common.SearchMatcher
import com.idealplayer.app.core.model.*
import com.idealplayer.app.data.repository.ContentRepository
import com.idealplayer.app.data.repository.PlaylistRepository
import com.idealplayer.app.ui.components.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.Locale
import javax.inject.Inject

@OptIn(FlowPreview::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val playlistRepository: PlaylistRepository,
    private val contentRepository: ContentRepository
) : ViewModel() {
    private val _state = MutableStateFlow(SearchState())
    val state: StateFlow<SearchState> = _state.asStateFlow()

    /** The number makes every edit count, so typing a letter and deleting it still ends the search state. */
    private data class SearchInput(val query: String = "", val edit: Long = 0)

    private val _queryFlow = MutableStateFlow(SearchInput())
    private val _filterFlow = MutableStateFlow<ContentType?>(null)
    private val activePlaylist = playlistRepository.getActivePlaylistSummary()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch {
            combine(
                _queryFlow
                    .debounce(Constants.SEARCH_DEBOUNCE_MS)
                    .map { it.query },
                _filterFlow,
                activePlaylist,
                contentRepository.accessChanges
            ) { query, filter, playlist, _ ->
                SearchRequest(query = query, filter = filter, playlistId = playlist?.id)
            }
                .collectLatest { request ->
                    _state.update { it.copy(results = emptyList()) }
                    if (request.query.length >= MIN_SEARCH_QUERY_LENGTH && request.playlistId != null) {
                        performSearch(request.query, request.filter, request.playlistId)
                    } else {
                        _state.update { it.copy(results = emptyList(), isSearching = false) }
                    }
                }
        }
    }

    fun updateQuery(query: String) {
        val trimmed = query.trim()
        if (trimmed == _queryFlow.value.query) {
            // Only surrounding spaces changed: same search, same results.
            _state.update { it.copy(query = query) }
            return
        }
        val isSearchable = trimmed.length >= MIN_SEARCH_QUERY_LENGTH
        _state.update {
            it.copy(
                query = query,
                results = if (isSearchable) it.results else emptyList(),
                isSearching = isSearchable
            )
        }
        _queryFlow.update { SearchInput(trimmed, it.edit + 1) }
    }

    fun setFilter(type: ContentType?) {
        if (_state.value.contentTypeFilter == type) return
        _filterFlow.value = type
        _state.update {
            it.copy(
                contentTypeFilter = type,
                isSearching = it.query.trim().length >= MIN_SEARCH_QUERY_LENGTH
            )
        }
    }

    private suspend fun performSearch(query: String, filter: ContentType?, playlistId: Long) = coroutineScope {
        val startedAt = SystemClock.elapsedRealtime()
        val results = mutableListOf<RankedSearchResult>()
        val allowFullScanFallback = filter != null

        if (filter == null || filter == ContentType.LIVE) {
            addChannelResults(
                results = results,
                channels = contentRepository.searchChannelsNow(
                    playlistId = playlistId,
                    query = query,
                    allowFullScanFallback = allowFullScanFallback
                ),
                query = query
            )
            if (filter == null && results.isNotEmpty()) {
                publishSearchResults(results, isSearching = true)
            }
        }

        val movies = if (filter == null || filter == ContentType.MOVIE) {
            async {
                contentRepository.searchMoviesNow(
                    playlistId = playlistId,
                    query = query,
                    allowFullScanFallback = allowFullScanFallback
                )
            }
        } else {
            null
        }
        val series = if (filter == null || filter == ContentType.SERIES) {
            async {
                contentRepository.searchSeriesNow(
                    playlistId = playlistId,
                    query = query,
                    allowFullScanFallback = allowFullScanFallback
                )
            }
        } else {
            null
        }

        movies?.await()?.let { addMovieResults(results, it, query) }
        series?.await()?.let { addSeriesResults(results, it, query) }

        val sortedResults = publishSearchResults(results, isSearching = false)
        Timber.d(
            "Search completed length=${query.length}, filter=$filter, results=${sortedResults.size}, elapsedMs=${SystemClock.elapsedRealtime() - startedAt}"
        )
    }

    private fun publishSearchResults(
        results: List<RankedSearchResult>,
        isSearching: Boolean
    ): List<SearchResult> {
        val sortedResults = results
            .sortedWith(
                compareByDescending<RankedSearchResult> { it.score }
                    .thenBy { it.result.title.lowercase(Locale.ENGLISH) }
            )
            .take(MAX_COMBINED_SEARCH_RESULTS)
            .map { it.result }

        _state.update { it.copy(results = sortedResults, isSearching = isSearching) }
        return sortedResults
    }

    private fun addChannelResults(
        results: MutableList<RankedSearchResult>,
        channels: List<Channel>,
        query: String
    ) {
        channels.mapTo(results) {
            RankedSearchResult(
                result = SearchResult(it.id, it.name, it.logoUrl, ContentType.LIVE, it.groupTitle, streamUrl = it.streamUrl),
                score = SearchMatcher.score(query, it.name, listOf(it.groupTitle, it.epgChannelId))
            )
        }
    }

    private fun addMovieResults(
        results: MutableList<RankedSearchResult>,
        movies: List<Movie>,
        query: String
    ) {
        movies.mapTo(results) {
            RankedSearchResult(
                result = SearchResult(it.id, it.name, it.posterUrl, ContentType.MOVIE, it.genre, it.year, it.rating, it.streamUrl),
                score = SearchMatcher.score(query, it.name, listOf(it.categoryName, it.genre, it.releaseDate), it.year)
            )
        }
    }

    private fun addSeriesResults(
        results: MutableList<RankedSearchResult>,
        series: List<Series>,
        query: String
    ) {
        series.mapTo(results) {
            RankedSearchResult(
                result = SearchResult(it.id, it.name, it.posterUrl, ContentType.SERIES, it.genre, it.year, it.rating),
                score = SearchMatcher.score(query, it.name, listOf(it.categoryName, it.genre, it.releaseDate), it.year)
            )
        }
    }
}
