package com.idealplayer.app.ui.details

import com.idealplayer.app.R
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.idealplayer.app.core.common.isUsableArtworkUrl
import com.idealplayer.app.core.model.*
import com.idealplayer.app.data.repository.ContentRepository
import com.idealplayer.app.ui.components.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DetailViewModel @Inject constructor(
    private val contentRepository: ContentRepository
) : ViewModel() {
    private val _state = MutableStateFlow(DetailState())
    val state: StateFlow<DetailState> = _state.asStateFlow()

    private var contentJob: kotlinx.coroutines.Job? = null
    private var activeContentScope: kotlinx.coroutines.CoroutineScope? = null

    fun loadContent(id: Long, type: String) {
        contentJob?.cancel()
        contentJob = viewModelScope.launch {
            val contentType = runCatching { ContentType.valueOf(type) }.getOrNull()
            if (contentType == null) { _state.value = DetailState(isLoading = false); return@launch }
            contentRepository.observeContentAccess(id, contentType).collectLatest { allowed ->
                kotlinx.coroutines.coroutineScope {
                    activeContentScope = this
                    // Coming back from the player loads the same title again. Keep it on screen
                    // meanwhile, or the page jumps to the top behind a spinner.
                    if (!allowed || !isShowing(id, contentType)) _state.value = DetailState(isLoading = allowed)
                    when (if (allowed) type else "") {
                        "MOVIE" -> loadMovie(id)
                        "SERIES" -> loadSeries(id)
                        else -> _state.update { it.copy(isLoading = false) }
                    }
                    // All metadata/episode and UI work below is a child of this policy revision.
                    kotlinx.coroutines.awaitCancellation()
                }
            }
        }
    }

    private fun isShowing(id: Long, type: ContentType): Boolean = when (type) {
        ContentType.MOVIE -> _state.value.movie?.id == id
        ContentType.SERIES -> _state.value.series?.id == id
        ContentType.LIVE -> false
    }

    private suspend fun loadMovie(id: Long) {
        val movie = contentRepository.getMovie(id)
        if (movie == null) {
            _state.update { it.copy(isLoading = false) }
            return
        }

        val cachedMetadata = contentRepository.getCachedMetadata(movie.name, movie.year, ContentType.MOVIE)
        val hydratedMovie = movie.mergeWith(cachedMetadata)

        _state.value = DetailState(
            movie = hydratedMovie,
            isFavorite = hydratedMovie.isFavorite,
            isLoading = false,
            tagline = cachedMetadata?.tagline.orEmpty(),
            trailerUrl = cachedMetadata?.trailerUrl.orEmpty(),
            castMembers = cachedMetadata?.castMembers.orEmpty()
        )

        if (cachedMetadata == null || needsMetadataEnrichment(hydratedMovie)) {
            enrichMovieMetadata(movie)
        }
        if (!hasUsableMovieArtwork(hydratedMovie)) {
            repairMovieArtwork(movie.id, artworkFailed = false)
        }
    }

    private suspend fun loadSeries(id: Long) {
        val series = contentRepository.getSeriesById(id)
        if (series == null) {
            _state.update { it.copy(isLoading = false) }
            return
        }

        val cachedMetadata = contentRepository.getCachedMetadata(series.name, series.year, ContentType.SERIES)
        val hydratedSeries = series.mergeWith(cachedMetadata)
        val allEpisodes = contentRepository.getAllEpisodes(series.id)
        val resumeEpisode = contentRepository.getSeriesResumeEpisode(series.id)
        val seasons = allEpisodes.map { it.seasonNumber }.distinct().sorted()
        // On a reload keep the season being browsed, unless playback has moved on to another episode.
        val browsedSeason = _state.value
            .takeIf { it.series?.id == id && it.resumeEpisode?.id == resumeEpisode?.id }
            ?.selectedSeason?.takeIf(seasons::contains)
        val selectedSeason = browsedSeason ?: resumeEpisode?.seasonNumber ?: seasons.firstOrNull() ?: 1
        val seasonEpisodes = allEpisodes.filter { it.seasonNumber == selectedSeason }

        _state.value = DetailState(
            series = hydratedSeries,
            episodes = seasonEpisodes,
            seasons = seasons,
            selectedSeason = selectedSeason,
            resumeEpisode = resumeEpisode,
            nextEpisode = findAdjacentEpisode(allEpisodes, resumeEpisode, direction = 1),
            isLoading = false,
            isFavorite = hydratedSeries.isFavorite,
            isLoadingEpisodes = allEpisodes.isEmpty(),
            tagline = cachedMetadata?.tagline.orEmpty(),
            trailerUrl = cachedMetadata?.trailerUrl.orEmpty(),
            castMembers = cachedMetadata?.castMembers.orEmpty()
        )

        if (cachedMetadata == null || needsSeriesMetadataEnrichment(hydratedSeries)) {
            enrichSeriesMetadata(series)
        }

        refreshSeriesEpisodes(series, showLoader = allEpisodes.isEmpty())
    }

    private fun needsMetadataEnrichment(movie: Movie): Boolean {
        return !isUsableArtworkUrl(movie.posterUrl) ||
            movie.plot.isBlank() ||
            movie.cast.isBlank() ||
            !isUsableArtworkUrl(movie.backdropUrl) ||
            movie.genre.isBlank() ||
            movie.duration == 0 ||
            movie.tmdbId == 0
    }

    private fun needsSeriesMetadataEnrichment(series: Series): Boolean {
        return !isUsableArtworkUrl(series.posterUrl) ||
            series.plot.isBlank() ||
            series.cast.isBlank() ||
            !isUsableArtworkUrl(series.backdropUrl) ||
            series.genre.isBlank() ||
            series.tmdbId == 0
    }

    private fun hasUsableMovieArtwork(movie: Movie): Boolean =
        isUsableArtworkUrl(movie.posterUrl) && isUsableArtworkUrl(movie.backdropUrl)

    private fun enrichMovieMetadata(movie: Movie) {
        activeContentScope?.launch {
            _state.update { it.copy(isEnrichingMetadata = true) }
            val metadata = contentRepository.enrichMovieDetails(movie)
            if (metadata != null) {
                val identityCorrected = movie.tmdbId > 0 && metadata.tmdbId > 0 &&
                    movie.tmdbId != metadata.tmdbId
                contentRepository.updateMovieWithMetadata(
                    movieId = movie.id,
                    metadata = metadata,
                    replaceExistingArtwork = identityCorrected,
                    replaceExistingIdentity = identityCorrected
                )
                val updated = contentRepository.getMovie(movie.id)?.mergeWith(metadata)
                _state.update { 
                    it.copy(
                        movie = updated, 
                        isEnrichingMetadata = false, 
                        metadataEnriched = true,
                        tagline = metadata.tagline,
                        trailerUrl = metadata.trailerUrl,
                        castMembers = metadata.castMembers
                    ) 
                }
            } else {
                _state.update { it.copy(isEnrichingMetadata = false) }
            }
        }
    }

    fun repairMovieArtwork(movieId: Long) = repairMovieArtwork(movieId, artworkFailed = true)

    private fun repairMovieArtwork(movieId: Long, artworkFailed: Boolean) {
        activeContentScope?.launch {
            _state.update { it.copy(isEnrichingMetadata = true) }
            val repaired = contentRepository.repairMovieArtwork(movieId, artworkFailed)
            val updatedMovie = contentRepository.getMovie(movieId)
            if (updatedMovie == null) {
                _state.update { it.copy(isEnrichingMetadata = false) }
                return@launch
            }

            val cachedMetadata = contentRepository.getCachedMetadata(
                updatedMovie.name,
                updatedMovie.year,
                ContentType.MOVIE
            )
            _state.update {
                it.copy(
                    movie = updatedMovie.mergeWith(cachedMetadata),
                    isEnrichingMetadata = false,
                    metadataEnriched = it.metadataEnriched || repaired,
                    tagline = cachedMetadata?.tagline ?: it.tagline,
                    trailerUrl = cachedMetadata?.trailerUrl ?: it.trailerUrl,
                    castMembers = cachedMetadata?.castMembers?.takeIf { cast -> cast.isNotEmpty() } ?: it.castMembers
                )
            }
        }
    }

    private fun enrichSeriesMetadata(series: Series) {
        activeContentScope?.launch {
            _state.update { it.copy(isEnrichingMetadata = true) }
            val metadata = contentRepository.enrichSeriesDetails(series)
            if (metadata != null) {
                val identityCorrected = series.tmdbId > 0 && metadata.tmdbId > 0 &&
                    series.tmdbId != metadata.tmdbId
                contentRepository.updateSeriesWithMetadata(
                    seriesId = series.id,
                    metadata = metadata,
                    replaceExistingArtwork = identityCorrected,
                    replaceExistingIdentity = identityCorrected
                )
                val updated = contentRepository.getSeriesById(series.id)?.mergeWith(metadata)
                _state.update { 
                    it.copy(
                        series = updated, 
                        isEnrichingMetadata = false, 
                        metadataEnriched = true,
                        tagline = metadata.tagline,
                        trailerUrl = metadata.trailerUrl,
                        castMembers = metadata.castMembers
                    ) 
                }
            } else {
                _state.update { it.copy(isEnrichingMetadata = false) }
            }
        }
    }

    private fun refreshSeriesEpisodes(series: Series, showLoader: Boolean, force: Boolean = false) {
        activeContentScope?.launch {
            if (showLoader) {
                _state.update { it.copy(isLoadingEpisodes = true, episodeError = null) }
            }
            try {
                contentRepository.syncSeriesEpisodes(series, force = force)
                val allEpisodes = contentRepository.getAllEpisodes(series.id)
                val resumeEpisode = contentRepository.getSeriesResumeEpisode(series.id)
                val seasons = allEpisodes.map { it.seasonNumber }.distinct().sorted()
                val selectedSeason = _state.value.selectedSeason
                    .takeIf { season -> allEpisodes.any { it.seasonNumber == season } }
                    ?: resumeEpisode?.seasonNumber
                    ?: seasons.firstOrNull()
                    ?: 1

                _state.update {
                    it.copy(
                        episodes = allEpisodes.filter { episode -> episode.seasonNumber == selectedSeason },
                        seasons = seasons,
                        selectedSeason = selectedSeason,
                        resumeEpisode = resumeEpisode,
                        nextEpisode = findAdjacentEpisode(allEpisodes, resumeEpisode, direction = 1),
                        isLoadingEpisodes = false,
                        episodeError = null
                    )
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                _state.update { it.copy(isLoadingEpisodes = false, episodeError = R.string.error_episodes_load) }
            }
        }
    }

    fun retryEpisodes() {
        val series = _state.value.series ?: return
        refreshSeriesEpisodes(series, showLoader = true, force = true)
    }

    fun selectSeason(season: Int) {
        val seriesId = _state.value.series?.id ?: return
        activeContentScope?.launch {
            val episodes = contentRepository.getEpisodesForSeason(seriesId, season)
            _state.update { it.copy(selectedSeason = season, episodes = episodes) }
        }
    }

    fun toggleFavorite() {
        activeContentScope?.launch {
            val s = _state.value
            val newFav = !s.isFavorite
            _state.update { it.copy(isFavorite = newFav) }
            when {
                s.movie != null -> contentRepository.toggleMovieFavorite(s.movie.id, newFav)
                s.series != null -> contentRepository.toggleSeriesFavorite(s.series.id, newFav)
            }
        }
    }
}
