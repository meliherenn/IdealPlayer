package com.idealplayer.app.ui.tv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.idealplayer.app.data.repository.ContentRepository
import com.idealplayer.app.data.repository.PlaylistRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import javax.inject.Inject

@HiltViewModel
class TvFavoritesViewModel @Inject constructor(
    playlistRepository: PlaylistRepository,
    contentRepository: ContentRepository
) : ViewModel() {
    private val _state = MutableStateFlow(TvFavoritesState())
    val state: StateFlow<TvFavoritesState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            playlistRepository.getActivePlaylistSummary()
                .distinctUntilChangedBy { it?.id to it?.sourceRevision }
                .collectLatest { playlist ->
                    _state.value = TvFavoritesState(isLoading = playlist != null)
                    if (playlist == null) return@collectLatest
                    coroutineScope {
                        launch {
                            contentRepository.getFavoriteMovies(playlist.id).collectLatest { movies ->
                                _state.value = _state.value.copy(movies = movies, isLoading = false)
                            }
                        }
                        launch {
                            contentRepository.getFavoriteSeries(playlist.id).collectLatest { series ->
                                _state.value = _state.value.copy(series = series, isLoading = false)
                            }
                        }
                        launch {
                            contentRepository.getFavoriteChannels(playlist.id).collectLatest { channels ->
                                _state.value = _state.value.copy(channels = channels, isLoading = false)
                            }
                        }
                    }
                }
        }
    }

}
