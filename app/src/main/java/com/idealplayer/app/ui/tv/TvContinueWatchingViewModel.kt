package com.idealplayer.app.ui.tv

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.idealplayer.app.data.repository.ContentRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class TvContinueWatchingViewModel @Inject constructor(
    private val contentRepository: ContentRepository
) : ViewModel() {
    private val _state = MutableStateFlow(TvContinueWatchingState())
    val state: StateFlow<TvContinueWatchingState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            contentRepository.getContinueWatching().collectLatest { items ->
                _state.value = TvContinueWatchingState(
                    items = items,
                    isLoading = false
                )
            }
        }
    }

    fun clearWatchHistory() = viewModelScope.launch {
        contentRepository.clearWatchHistory()
    }
}
