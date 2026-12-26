package com.idealplayer.app.ui.movies

import androidx.compose.foundation.lazy.items
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.idealplayer.app.core.model.Movie
import com.idealplayer.app.data.repository.ContentRepository
import com.idealplayer.app.data.repository.PlaylistRepository
import com.idealplayer.app.ui.components.*
import com.idealplayer.app.ui.catalog.CatalogSortOption
import com.idealplayer.app.ui.catalog.CatalogPager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope

@HiltViewModel
class MoviesViewModel @Inject constructor(
    private val playlistRepository: PlaylistRepository,
    private val contentRepository: ContentRepository
) : ViewModel() {
    private val _state = MutableStateFlow(MoviesState())
    val state: StateFlow<MoviesState> = _state.asStateFlow()
    private val pager = CatalogPager<Movie>(keyOf = Movie::id)
    private var activePlaylistId: Long? = null
    private var sourceScope: CoroutineScope? = null

    companion object { const val PAGE_SIZE = 60 }

    init {
        viewModelScope.launch {
            pager.state.collect { page ->
                _state.update { it.copy(
                    movies = page.items, totalCount = page.totalCount,
                    isLoading = page.isLoading, isLoadingMore = page.isLoadingMore,
                    canLoadMore = page.canLoadMore, loadFailed = page.failed
                ) }
            }
        }
        viewModelScope.launch {
            playlistRepository.getActivePlaylistSummary()
                .distinctUntilChangedBy { it?.id to it?.sourceRevision }
                .collectLatest { playlist ->
                    pager.clear(loadFollows = playlist != null)
                    sourceScope = null
                    activePlaylistId = playlist?.id
                    _state.value = MoviesState(isLoading = playlist != null)
                    if (playlist == null) return@collectLatest
                    coroutineScope {
                        sourceScope = this
                        pager.observeItems(this) { size ->
                            val selection = _state.value
                            contentRepository.observeMoviesWindow(playlist.id, selection.selectedCategory, selection.sortOption, size)
                        }
                        launch(Dispatchers.IO) { contentRepository.backfillMissingMovieArtwork(playlist.id) }
                        combine(
                            contentRepository.getMovieCategoryCounts(playlist.id).map { it.toList() },
                            contentRepository.catalogAccessPolicy,
                            contentRepository.observeCatalogRevision(playlist.id)
                        ) { counts, policy, revision -> Triple(counts, policy, revision) }.distinctUntilChanged().collect { (entries, policy, _) ->
                            val counts = entries.toMap()
                            val retained = _state.value.movies.filter { policy.allows(it.categoryName) }
                            _state.update { it.copy(
                                categories = counts.keys.toList(), categoryCounts = counts,
                                selectedCategory = it.selectedCategory?.takeIf(counts::containsKey),
                                movies = retained
                            ) }
                            loadInitialPage(playlist.id, retained)
                        }
                    }
                }
        }
    }

    private fun loadInitialPage(playlistId: Long, retained: List<Movie> = emptyList()) {
        val scope = sourceScope ?: return
        val selection = _state.value
        pager.reset(scope, retained) { offset, limit ->
            contentRepository.getMoviesPage(playlistId, selection.selectedCategory, selection.sortOption, limit, offset)
        }
    }

    fun selectCategory(category: String?) {
        if (_state.value.selectedCategory == category) return
        _state.update { it.copy(
            selectedCategory = category, movies = emptyList(), isLoading = activePlaylistId != null,
            isLoadingMore = false, canLoadMore = false, loadFailed = false, totalCount = 0
        ) }
        activePlaylistId?.let { loadInitialPage(it) }
    }

    fun selectSortOption(option: CatalogSortOption) {
        if (_state.value.sortOption == option) return
        _state.update { it.copy(
            sortOption = option, movies = emptyList(), isLoading = activePlaylistId != null,
            isLoadingMore = false, canLoadMore = false, loadFailed = false, totalCount = 0
        ) }
        activePlaylistId?.let { loadInitialPage(it) }
    }

    fun loadMore() = pager.append()
    fun retryPage() = pager.retry()

    fun repairArtwork(movieId: Long) {
        viewModelScope.launch(Dispatchers.IO) { contentRepository.repairMovieArtwork(movieId) }
    }

    fun toggleFavorite(movie: Movie) {
        val updatedFavorite = !movie.isFavorite
        // The observed catalog window updates the pager after the database confirms the write.
        viewModelScope.launch(Dispatchers.IO) {
            contentRepository.toggleMovieFavorite(movie.id, updatedFavorite)
        }
    }
}
