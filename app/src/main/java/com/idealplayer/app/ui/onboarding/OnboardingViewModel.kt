package com.idealplayer.app.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.idealplayer.app.R
import com.idealplayer.app.core.common.Resource
import com.idealplayer.app.core.common.rethrowIfCancellation
import com.idealplayer.app.core.model.CatalogSyncFailure
import com.idealplayer.app.core.model.CatalogSyncProgress
import com.idealplayer.app.core.model.CatalogSyncStage
import com.idealplayer.app.core.model.Playlist
import com.idealplayer.app.core.model.PlaylistSummary
import com.idealplayer.app.core.model.PlaylistType
import com.idealplayer.app.core.model.catalogSyncFailure
import com.idealplayer.app.core.model.classifyCatalogSyncFailure
import com.idealplayer.app.core.model.toSummary
import com.idealplayer.app.data.repository.ConnectedPairingPollResult
import com.idealplayer.app.data.repository.ConnectedPairingSession
import com.idealplayer.app.data.repository.ConnectedPlaylistDraft
import com.idealplayer.app.data.repository.ConnectedSetupRepository
import com.idealplayer.app.data.repository.ConnectedSetupRepository.Companion.PAIRING_POLL_INTERVAL_MS
import com.idealplayer.app.data.repository.ConnectedSetupRepository.Companion.PAIRING_STATUS_CONFIRMING
import com.idealplayer.app.data.repository.ConnectedSetupRepository.Companion.PAIRING_STATUS_ERROR
import com.idealplayer.app.data.repository.ConnectedSetupRepository.Companion.PAIRING_STATUS_EXPIRED
import com.idealplayer.app.data.repository.ConnectedSetupRepository.Companion.PAIRING_STATUS_IDLE
import com.idealplayer.app.data.repository.ConnectedSetupRepository.Companion.PAIRING_STATUS_OPENING
import com.idealplayer.app.data.repository.ConnectedSetupRepository.Companion.PAIRING_STATUS_PENDING
import com.idealplayer.app.data.repository.ConnectedSetupRepository.Companion.PAIRING_STATUS_SAVING
import com.idealplayer.app.data.repository.PlaylistChange
import com.idealplayer.app.data.repository.PlaylistRepository
import com.idealplayer.app.ui.catalog.catalogSyncErrorRes
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/** [failure] is null when the source answered with something the app can import. */
data class ConnectionTestResult(val failure: CatalogSyncFailure?) {
    val succeeded: Boolean get() = failure == null
}

@HiltViewModel
class OnboardingViewModel internal constructor(
    private val playlistRepository: PlaylistRepository,
    private val connectedSetupRepository: ConnectedSetupRepository,
    private val pollIntervalMs: Long,
    private val clockMs: () -> Long
) : ViewModel() {

    @Inject
    constructor(
        playlistRepository: PlaylistRepository,
        connectedSetupRepository: ConnectedSetupRepository
    ) : this(
        playlistRepository = playlistRepository,
        connectedSetupRepository = connectedSetupRepository,
        pollIntervalMs = PAIRING_POLL_INTERVAL_MS,
        clockMs = System::currentTimeMillis
    )

    private val _state = MutableStateFlow(
        OnboardingState(isRemoteSetupAvailable = connectedSetupRepository.isEnabled)
    )
    val state: StateFlow<OnboardingState> = _state.asStateFlow()

    private var pairingJob: Job? = null
    private var syncJob: Job? = null

    // Ephemeral secrets (P-256 private key, claim secret, decrypted playlist draft) live only
    // in ViewModel memory and are never placed into Compose UI state or saved state.
    private var activePairingSession: ConnectedPairingSession? = null
    private var pendingPairingDraft: ConnectedPlaylistDraft? = null
    private var pendingOnPlaylistSelected: (() -> Unit)? = null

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
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Timber.e("Error collecting playlists: %s", e.javaClass.simpleName)
                _state.update { it.copy(isLoading = false) }
            }
        }
    }

    fun startQrPairing(onPlaylistSelected: () -> Unit) {
        if (!connectedSetupRepository.isEnabled) {
            _state.update {
                it.copy(
                    pairingStatus = PAIRING_STATUS_ERROR,
                    pairingErrorRes = R.string.a2_pairing_error_disabled
                )
            }
            return
        }

        pairingJob?.cancel()
        val previousSession = activePairingSession
        activePairingSession = null
        pendingPairingDraft = null
        pendingOnPlaylistSelected = onPlaylistSelected

        if (previousSession != null) {
            viewModelScope.launch {
                withContext(NonCancellable) {
                    connectedSetupRepository.deletePairing(previousSession)
                }
            }
        }

        _state.update {
            it.copy(
                pairingCode = null,
                pairingFingerprint = null,
                pairingUrl = null,
                pairingWebBaseUrl = null,
                pairingExpiresAtMs = 0L,
                pairingStatus = PAIRING_STATUS_OPENING,
                pairingErrorRes = null,
                pendingConnectedPlaylist = null
            )
        }

        pairingJob = viewModelScope.launch {
            val session = runCatching { connectedSetupRepository.openNewPairingSession() }
                .getOrElse { error ->
                    error.rethrowIfCancellation()
                    Timber.w("Connected setup v2 session open failed: %s", error.javaClass.simpleName)
                    null
                }

            if (session == null) {
                _state.update {
                    it.copy(
                        pairingStatus = PAIRING_STATUS_ERROR,
                        pairingErrorRes = R.string.a2_pairing_error_connect
                    )
                }
                return@launch
            }

            activePairingSession = session
            _state.update {
                it.copy(
                    pairingCode = session.code,
                    pairingFingerprint = session.fingerprint,
                    pairingUrl = session.url,
                    pairingWebBaseUrl = session.webBaseUrl,
                    pairingExpiresAtMs = session.expiresAtMs,
                    pairingStatus = PAIRING_STATUS_PENDING,
                    pairingErrorRes = null,
                    pendingConnectedPlaylist = null
                )
            }

            var handledTerminalState = false
            while (clockMs() < session.expiresAtMs) {
                delay(pollIntervalMs)
                when (val pollResult = connectedSetupRepository.pollPairing(session)) {
                    ConnectedPairingPollResult.Pending,
                    ConnectedPairingPollResult.TransientError -> continue

                    ConnectedPairingPollResult.NotFoundOrExpired -> {
                        handledTerminalState = true
                        if (activePairingSession === session) activePairingSession = null
                        _state.update {
                            it.copy(
                                pairingStatus = PAIRING_STATUS_EXPIRED,
                                pairingErrorRes = null,
                                pendingConnectedPlaylist = null
                            )
                        }
                        break
                    }

                    is ConnectedPairingPollResult.Ready -> {
                        handledTerminalState = true
                        val draft = runCatching {
                            connectedSetupRepository.decryptAndPrepareDraft(session, pollResult.envelope)
                        }.getOrElse { error ->
                            error.rethrowIfCancellation()
                            Timber.w("Connected setup v2 decrypt/validate failed: %s", error.javaClass.simpleName)
                            if (activePairingSession === session) activePairingSession = null
                            withContext(NonCancellable) {
                                connectedSetupRepository.deletePairing(session)
                            }
                            _state.update {
                                it.copy(
                                    pairingStatus = PAIRING_STATUS_ERROR,
                                    pairingErrorRes = R.string.a2_pairing_error_invalid_payload,
                                    pendingConnectedPlaylist = null
                                )
                            }
                            break
                        }

                        pendingPairingDraft = draft
                        _state.update {
                            it.copy(
                                pairingStatus = PAIRING_STATUS_CONFIRMING,
                                pairingErrorRes = null,
                                pendingConnectedPlaylist = draft.toConfirmation()
                            )
                        }
                        break
                    }
                }
            }

            if (!handledTerminalState && _state.value.pairingStatus == PAIRING_STATUS_PENDING) {
                if (activePairingSession === session) activePairingSession = null
                withContext(NonCancellable) {
                    connectedSetupRepository.deletePairing(session)
                }
                _state.update {
                    it.copy(
                        pairingStatus = PAIRING_STATUS_EXPIRED,
                        pairingErrorRes = null,
                        pendingConnectedPlaylist = null
                    )
                }
            }
        }
    }

    fun confirmConnectedPlaylist() {
        val session = activePairingSession ?: return
        val draft = pendingPairingDraft ?: return
        val onPlaylistSelected = pendingOnPlaylistSelected

        pairingJob?.cancel()
        pairingJob = null
        activePairingSession = null
        pendingPairingDraft = null
        pendingOnPlaylistSelected = null

        _state.update {
            it.copy(
                pairingStatus = PAIRING_STATUS_SAVING,
                pairingErrorRes = null,
                pendingConnectedPlaylist = null
            )
        }

        viewModelScope.launch {
            try {
                val savedPlaylist = connectedSetupRepository.saveConnectedPlaylist(draft)
                _state.update { it.clearPairingState() }
                if (onPlaylistSelected != null) {
                    selectPlaylist(savedPlaylist.toSummary(), onPlaylistSelected)
                }
            } catch (error: Exception) {
                error.rethrowIfCancellation()
                Timber.e("Failed to save Connected IdealPlayer playlist: %s", error.javaClass.simpleName)
                _state.update {
                    it.copy(
                        pairingStatus = PAIRING_STATUS_ERROR,
                        pairingErrorRes = R.string.a2_pairing_error_save,
                        pendingConnectedPlaylist = null
                    )
                }
            } finally {
                withContext(NonCancellable) {
                    connectedSetupRepository.deletePairing(session)
                }
            }
        }
    }

    fun regeneratePairing(onPlaylistSelected: () -> Unit) {
        startQrPairing(onPlaylistSelected)
    }

    fun cancelPairing() {
        pairingJob?.cancel()
        pairingJob = null
        val session = activePairingSession
        activePairingSession = null
        pendingPairingDraft = null
        pendingOnPlaylistSelected = null

        _state.update { it.clearPairingState() }

        if (session != null) {
            viewModelScope.launch {
                withContext(NonCancellable) {
                    connectedSetupRepository.deletePairing(session)
                }
            }
        }
    }

    override fun onCleared() {
        pairingJob?.cancel()
        pairingJob = null
        // Leaving the screen must not leave the encrypted payload on the server until it expires.
        activePairingSession?.let(connectedSetupRepository::deletePairingInBackground)
        activePairingSession = null
        pendingPairingDraft = null
        pendingOnPlaylistSelected = null
        super.onCleared()
    }

    fun showAddDialog() = _state.update { it.copy(showAddDialog = true, syncError = null, syncErrorPlaylistId = null) }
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
                e.rethrowIfCancellation()
                Timber.e("Failed to add playlist: %s", e.javaClass.simpleName)
                _state.update { it.copy(syncError = R.string.error_playlist_add) }
            }
        }
    }

    /**
     * Opens a list that already has content from its source right away and leaves the refresh to the
     * background; only a list without usable content is downloaded first.
     */
    fun selectPlaylist(playlist: PlaylistSummary, onSelected: () -> Unit) {
        if (syncJob?.isActive == true) return
        syncJob = viewModelScope.launch {
            val ready = !playlist.requiresCredentialReentry && runCatching {
                playlistRepository.canOpenWithoutSync(playlist.id)
            }.getOrElse { it.rethrowIfCancellation(); false }
            if (ready) {
                _state.update { it.copy(syncError = null, syncErrorPlaylistId = null) }
                playlistRepository.activatePlaylist(playlist.id)
                playlistRepository.refreshActiveCatalogInBackground()
                syncJob = null
                onSelected()
            } else {
                syncThenOpen(playlist, onSelected)
            }
        }
    }

    private suspend fun syncThenOpen(playlist: PlaylistSummary, onSelected: () -> Unit) = coroutineScope {
            _state.update {
                it.copy(
                    isSyncing = true,
                    syncProgress = CatalogSyncProgress(
                        playlistId = playlist.id,
                        stage = CatalogSyncStage.PREPARING
                    ),
                    syncError = null,
                    syncErrorPlaylistId = null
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
                            syncError = R.string.error_source_unreadable,
                            syncErrorPlaylistId = playlist.id
                        )
                    }
                    return@coroutineScope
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
                            "Playlist sync failed (%s, %s)",
                            failure.name,
                            syncResult.throwable?.javaClass?.simpleName ?: "Unknown"
                        )
                        _state.update {
                            it.copy(
                                syncError = catalogSyncErrorRes(failure, hasExistingContent = false),
                                syncErrorPlaylistId = playlist.id
                            )
                        }
                    }

                    Resource.Loading -> Unit
                }
            } catch (e: CancellationException) {
                Timber.i("Playlist sync cancelled")
                throw e
            } catch (e: Exception) {
                Timber.e("Failed to sync selected playlist: %s", e.javaClass.simpleName)
                _state.update {
                    it.copy(
                        syncError = catalogSyncErrorRes(classifyCatalogSyncFailure(e), hasExistingContent = false),
                        syncErrorPlaylistId = playlist.id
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

    fun cancelSync() {
        syncJob?.cancel(CancellationException("Playlist sync cancelled by user"))
    }

    fun deletePlaylist(playlist: PlaylistSummary) {
        viewModelScope.launch {
            playlistRepository.getPlaylistById(playlist.id)?.let { source ->
                playlistRepository.deletePlaylist(source)
            }
            if (_state.value.syncErrorPlaylistId == playlist.id) {
                _state.update { it.copy(syncError = null, syncErrorPlaylistId = null) }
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
        onSuccess: () -> Unit,
        onOpen: () -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                val edited = playlist.copy(
                    name = name,
                    type = type,
                    url = if (type == PlaylistType.M3U_URL) url else "",
                    filePath = if (type == PlaylistType.M3U_FILE) url else "",
                    epgUrl = epgUrl,
                    serverUrl = if (type == PlaylistType.XTREAM_CODES) server else "",
                    username = if (type == PlaylistType.XTREAM_CODES) username else "",
                    password = if (type == PlaylistType.XTREAM_CODES) password else ""
                )
                val change = playlistRepository.updatePlaylist(edited)
                onSuccess()
                val active = playlistRepository.getActivePlaylistSummary().first()
                when (change) {
                    PlaylistChange.NONE -> Unit
                    // Activating again looks up the guide with the new address.
                    PlaylistChange.GUIDE -> if (active?.id == playlist.id) {
                        playlistRepository.activatePlaylist(playlist.id)
                    }
                    // The stored catalog still belongs to the old source, so fetch the new one now.
                    // While another list is in use, the edited one is fetched when it is opened.
                    PlaylistChange.CATALOG -> if (active == null || active.id == playlist.id) {
                        selectPlaylist(edited.toSummary(), onOpen)
                    }
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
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
        onResult: (ConnectionTestResult) -> Unit
    ) {
        viewModelScope.launch {
            val draft = Playlist(
                name = name.ifBlank { "Test Playlist" },
                type = type,
                url = if (type == PlaylistType.M3U_URL) url else "",
                filePath = if (type == PlaylistType.M3U_FILE) url else "",
                serverUrl = server,
                username = username,
                password = password
            )
            val result = playlistRepository.testConnection(draft)
            onResult(ConnectionTestResult(result.exceptionOrNull()?.let(::classifyCatalogSyncFailure)))
        }
    }

    private fun OnboardingState.clearPairingState(): OnboardingState = copy(
        pairingCode = null,
        pairingFingerprint = null,
        pairingUrl = null,
        pairingWebBaseUrl = null,
        pairingExpiresAtMs = 0L,
        pairingStatus = PAIRING_STATUS_IDLE,
        pairingErrorRes = null,
        pendingConnectedPlaylist = null
    )
}
