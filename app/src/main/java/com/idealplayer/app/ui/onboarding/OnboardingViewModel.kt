package com.idealplayer.app.ui.onboarding

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.type
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.idealplayer.app.core.common.Resource
import com.idealplayer.app.core.common.rethrowIfCancellation
import com.idealplayer.app.R
import com.idealplayer.app.core.model.CatalogSyncProgress
import com.idealplayer.app.core.model.CatalogSyncStage
import com.idealplayer.app.core.model.Playlist
import com.idealplayer.app.core.model.PlaylistSummary
import com.idealplayer.app.core.model.PlaylistType
import com.idealplayer.app.core.model.catalogSyncFailure
import com.idealplayer.app.core.model.classifyCatalogSyncFailure
import com.idealplayer.app.core.model.toSummary
import com.idealplayer.app.ui.catalog.catalogSyncErrorRes
import com.idealplayer.app.data.repository.ConnectedSetupRepository
import com.idealplayer.app.data.repository.ConnectedSetupRepository.Companion.PAIRING_POLL_INTERVAL_MS
import com.idealplayer.app.data.repository.ConnectedSetupRepository.Companion.PAIRING_STATUS_COMPLETED
import com.idealplayer.app.data.repository.ConnectedSetupRepository.Companion.PAIRING_STATUS_ERROR
import com.idealplayer.app.data.repository.ConnectedSetupRepository.Companion.PAIRING_STATUS_EXPIRED
import com.idealplayer.app.data.repository.ConnectedSetupRepository.Companion.PAIRING_STATUS_PENDING
import com.idealplayer.app.data.repository.PlaylistRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val playlistRepository: PlaylistRepository,
    private val connectedSetupRepository: ConnectedSetupRepository
) : ViewModel() {
    private val _state = MutableStateFlow(
        OnboardingState(isRemoteSetupAvailable = connectedSetupRepository.isEnabled)
    )
    val state: StateFlow<OnboardingState> = _state.asStateFlow()

    private var pairingJob: Job? = null
    private var syncJob: Job? = null

    init {
        viewModelScope.launch {
            try {
                Timber.d("Starting playlist collection")
                playlistRepository.getPlaylistSummaries().collect { playlists ->
                    Timber.d("Collected playlists: count=%d", playlists.size)
                    _state.update {
                        it.copy(
                            playlists = playlists,
                            isLoading = false,
                            showWelcome = it.showWelcome && playlists.isEmpty()
                        )
                    }
                }
            } catch(e: Exception) {
                Timber.e("Error collecting playlists: %s", e.javaClass.simpleName)
                _state.update { it.copy(isLoading = false) }
            }
        }
    }

    fun startQrPairing(onPlaylistSelected: () -> Unit) {
        if (!connectedSetupRepository.isEnabled) {
            _state.update {
                it.copy(pairingErrorMessage = "Connected IdealPlayer bu build için yapılandırılmamış.")
            }
            return
        }
        pairingJob?.cancel()

        val session = runCatching { connectedSetupRepository.createPairingSession() }
            .getOrElse { error ->
                error.rethrowIfCancellation()
                Timber.w("Connected IdealPlayer pairing session could not be created: %s", error.javaClass.simpleName)
                _state.update {
                    it.copy(
                        pairingStatus = PAIRING_STATUS_ERROR,
                        pairingErrorMessage = "Connected IdealPlayer bağlantı adresleri doğrulanamadı."
                    )
                }
                return
            }

        _state.update {
            it.copy(
                pairingCode = session.code,
                pairingUrl = session.url,
                pairingWebBaseUrl = session.webBaseUrl,
                pairingExpiresAtMs = session.expiresAtMs,
                pairingStatus = PAIRING_STATUS_PENDING,
                pairingErrorMessage = null
            )
        }

        pairingJob = viewModelScope.launch {
            if (!connectedSetupRepository.openPairing(session.code)) {
                _state.update {
                    it.copy(
                        pairingStatus = PAIRING_STATUS_ERROR,
                        pairingErrorMessage = "Connected IdealPlayer sunucusuna bağlanılamadı."
                    )
                }
                return@launch
            }

            var isCompleted = false
            while (System.currentTimeMillis() < session.expiresAtMs) {
                delay(PAIRING_POLL_INTERVAL_MS)
                val response = connectedSetupRepository.pollPairing(session.code) ?: continue

                when (response.status) {
                    PAIRING_STATUS_COMPLETED -> {
                        isCompleted = true
                        val payload = response.payload
                        if (payload == null) {
                            _state.update {
                                it.copy(
                                    pairingStatus = PAIRING_STATUS_ERROR,
                                    pairingErrorMessage = "Sunucudan boş Connected IdealPlayer paketi döndü."
                                )
                            }
                            break
                        }

                        _state.update { it.copy(pairingStatus = PAIRING_STATUS_COMPLETED) }
                        try {
                            val playlist = connectedSetupRepository.saveConnectedPlaylist(session.code, payload)
                            _state.update {
                                it.copy(
                                    pairingCode = null,
                                    pairingUrl = null,
                                    pairingWebBaseUrl = null,
                                    pairingExpiresAtMs = 0L,
                                    pairingStatus = PAIRING_STATUS_COMPLETED,
                                    pairingErrorMessage = null
                                )
                            }
                            selectPlaylist(playlist.toSummary(), onPlaylistSelected)
                        } catch (error: Exception) {
                            error.rethrowIfCancellation()
                            Timber.e("Failed to save Connected IdealPlayer playlist: %s", error.javaClass.simpleName)
                            _state.update {
                                it.copy(
                                    pairingStatus = PAIRING_STATUS_ERROR,
                                    pairingErrorMessage = "Playlist kaydedilemedi: Geçersiz paket."
                                )
                            }
                        }
                        break
                    }

                    PAIRING_STATUS_ERROR, PAIRING_STATUS_EXPIRED -> {
                        isCompleted = true
                        _state.update {
                            it.copy(
                                pairingStatus = PAIRING_STATUS_ERROR,
                                pairingErrorMessage = if (response.status == PAIRING_STATUS_EXPIRED) {
                                    "Eşleşme süresi doldu."
                                } else {
                                    "Connected IdealPlayer oturumu hata döndürdü."
                                }
                            )
                        }
                        break
                    }
                }
            }

            if (!isCompleted && _state.value.pairingStatus == PAIRING_STATUS_PENDING) {
                _state.update {
                    it.copy(
                        pairingStatus = PAIRING_STATUS_ERROR,
                        pairingErrorMessage = "Eşleşme süresi doldu."
                    )
                }
            }
        }
    }

    fun cancelPairing() {
        pairingJob?.cancel()
        pairingJob = null
        _state.update {
            it.copy(
                pairingCode = null,
                pairingUrl = null,
                pairingWebBaseUrl = null,
                pairingExpiresAtMs = 0L,
                pairingStatus = "idle",
                pairingErrorMessage = null
            )
        }
    }

    fun showAddDialog() = _state.update { it.copy(showAddDialog = true, syncError = null) }
    fun hideAddDialog() = _state.update { it.copy(showAddDialog = false) }

    fun addPlaylist(
        name: String,
        type: PlaylistType,
        url: String,
        server: String,
        username: String,
        password: String,
        epgUrl: String,
        onSuccess: () -> Unit
    ) {
        Timber.d("Adding playlist")
        viewModelScope.launch {
            try {
                val playlist = Playlist(
                    name = name,
                    type = type,
                    url = if (type == PlaylistType.M3U_URL) url else "",
                    filePath = if (type == PlaylistType.M3U_FILE) url else "",
                    epgUrl = epgUrl,
                    serverUrl = if (type == PlaylistType.XTREAM_CODES) server else "",
                    username = if (type == PlaylistType.XTREAM_CODES) username else "",
                    password = if (type == PlaylistType.XTREAM_CODES) password else ""
                )
                val id = playlistRepository.savePlaylist(playlist)
                val savedPlaylist = playlist.copy(id = id).toSummary()
                _state.update { it.copy(showAddDialog = false) }
                selectPlaylist(savedPlaylist, onSuccess)
            } catch (e: Exception) {
                Timber.e("Failed to add playlist: %s", e.javaClass.simpleName)
                _state.update { it.copy(syncError = R.string.error_playlist_add) }
            }
        }
    }

    fun selectPlaylist(playlist: PlaylistSummary, onSelected: () -> Unit) {
        if (syncJob?.isActive == true) return
        syncJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isSyncing = true,
                    syncProgress = CatalogSyncProgress(
                        playlistId = playlist.id,
                        stage = CatalogSyncStage.PREPARING
                    ),
                    syncError = null
                )
            }
            val progressCollector = launch {
                playlistRepository.observeCatalogSyncProgress(playlist.id).collect { progress ->
                    if (progress != null) {
                        _state.update { current ->
                            current.copy(syncProgress = progress)
                        }
                    }
                }
            }
            try {
                if (playlist.requiresCredentialReentry) {
                    _state.update {
                        it.copy(
                            syncError = R.string.error_source_unreadable
                        )
                    }
                    return@launch
                }
                val source = playlistRepository.getPlaylistById(playlist.id)
                    ?: error("Playlist is unavailable")
                when (val syncResult = playlistRepository.syncPlaylist(source)) {
                    is Resource.Success -> {
                        playlistRepository.activatePlaylist(playlist.id)
                        onSelected()
                    }

                    is Resource.Error -> {
                        val failure = syncResult.catalogSyncFailure()
                        Timber.w(
                            "Playlist sync failed (%s, %s), checking existing content",
                            failure.name,
                            syncResult.throwable?.javaClass?.simpleName ?: "Unknown"
                        )
                        if (playlistRepository.hasSyncedContent(playlist.id)) {
                            playlistRepository.activatePlaylist(playlist.id)
                            onSelected()
                        } else {
                            _state.update {
                                it.copy(
                                    syncError = catalogSyncErrorRes(
                                        failure = failure,
                                        hasExistingContent = false
                                    )
                                )
                            }
                        }
                    }

                    Resource.Loading -> Unit
                }
            } catch (e: CancellationException) {
                Timber.i("Playlist sync cancelled")
                throw e
            } catch (e: Exception) {
                Timber.e("Failed to sync selected playlist: %s", e.javaClass.simpleName)
                val hasExistingContent = runCatching {
                    playlistRepository.hasSyncedContent(playlist.id)
                }.getOrDefault(false)
                _state.update {
                    it.copy(
                        syncError = catalogSyncErrorRes(
                            failure = classifyCatalogSyncFailure(e),
                            hasExistingContent = hasExistingContent
                        )
                    )
                }
            } finally {
                progressCollector.cancel()
                _state.update {
                    it.copy(
                        isSyncing = false,
                        syncProgress = null
                    )
                }
                syncJob = null
            }
        }
    }

    fun cancelSync() {
        syncJob?.cancel(CancellationException("Playlist sync cancelled by user"))
    }

    fun deletePlaylist(playlist: PlaylistSummary) {
        viewModelScope.launch {
            playlistRepository.getPlaylistById(playlist.id)?.let { source ->
                playlistRepository.deletePlaylist(source)
            }
        }
    }

    fun loadPlaylistForEditing(playlist: PlaylistSummary, onLoaded: (Playlist) -> Unit) {
        viewModelScope.launch {
            val source = playlistRepository.getPlaylistById(playlist.id)
            if (source == null) {
                _state.update { it.copy(syncError = R.string.error_playlist_unavailable) }
            } else {
                onLoaded(source)
            }
        }
    }

    fun dismissWelcome() {
        _state.update { it.copy(showWelcome = false) }
    }

    fun editPlaylist(
        playlist: Playlist,
        name: String,
        type: PlaylistType,
        url: String,
        server: String,
        username: String,
        password: String,
        epgUrl: String,
        onSuccess: () -> Unit
    ) {
        viewModelScope.launch {
            try {
                playlistRepository.updatePlaylist(
                    playlist.copy(
                        name = name,
                        type = type,
                        url = if (type == PlaylistType.M3U_URL) url else "",
                        filePath = if (type == PlaylistType.M3U_FILE) url else "",
                        epgUrl = epgUrl,
                        serverUrl = if (type == PlaylistType.XTREAM_CODES) server else "",
                        username = if (type == PlaylistType.XTREAM_CODES) username else "",
                        password = if (type == PlaylistType.XTREAM_CODES) password else "",
                        lastUpdated = System.currentTimeMillis()
                    )
                )
                onSuccess()
            } catch (e: Exception) {
                Timber.e("Failed to edit playlist: %s", e.javaClass.simpleName)
                _state.update { it.copy(syncError = R.string.error_playlist_edit) }
            }
        }
    }

    fun testDraftConnection(
        name: String,
        type: PlaylistType,
        url: String,
        server: String,
        username: String,
        password: String,
        onResult: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val draft = Playlist(
                name = name.ifBlank { "Test Playlist" },
                type = type,
                url = url,
                serverUrl = server,
                username = username,
                password = password
            )
            val result = playlistRepository.testConnection(draft)
            onResult(result.isSuccess)
        }
    }
}
