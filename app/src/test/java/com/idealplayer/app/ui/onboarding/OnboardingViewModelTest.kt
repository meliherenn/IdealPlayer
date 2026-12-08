package com.idealplayer.app.ui.onboarding

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.R
import com.idealplayer.app.core.common.Resource
import com.idealplayer.app.core.connected.ConnectedPairingEnvelope
import com.idealplayer.app.core.connected.ConnectedSetupCrypto
import com.idealplayer.app.core.model.Playlist
import com.idealplayer.app.core.model.PlaylistType
import com.idealplayer.app.data.repository.ConnectedPairingPollResult
import com.idealplayer.app.data.repository.ConnectedPairingSession
import com.idealplayer.app.data.repository.ConnectedPlaylistDraft
import com.idealplayer.app.data.repository.ConnectedSetupRepository
import com.idealplayer.app.data.repository.PlaylistRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var playlistRepository: PlaylistRepository
    private lateinit var connectedSetupRepository: ConnectedSetupRepository
    private var nowMs = 1_700_000_000_000L

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        playlistRepository = mockk(relaxed = true)
        connectedSetupRepository = mockk(relaxed = true)
        every { playlistRepository.getPlaylistSummaries() } returns flowOf(emptyList())
        every { playlistRepository.observeCatalogSyncProgress(any()) } returns flowOf(null)
        every { connectedSetupRepository.isEnabled } returns true
        coEvery { connectedSetupRepository.deletePairing(any()) } returns true
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `confirm path shows host-only preview, saves on confirm, sends DELETE ACK, and selects playlist`() = runTest(testDispatcher) {
        val session = fakeSession(code = "A7K9Q2BC", expiresAtMs = nowMs + 60_000L)
        val envelope = ConnectedPairingEnvelope("epk", "iv", "ct")
        val draft = ConnectedPlaylistDraft(
            playlist = Playlist(
                name = "Salon",
                type = PlaylistType.XTREAM_CODES,
                serverUrl = "https://portal.example.test:8443/player_api.php",
                username = "synthetic_user",
                password = "synthetic-password"
            ),
            rememberOnStart = true,
            epgAutoSync = true
        )
        val savedPlaylist = draft.playlist.copy(id = 77L)

        coEvery { connectedSetupRepository.openNewPairingSession() } returns session
        coEvery { connectedSetupRepository.pollPairing(session) } returnsMany listOf(
            ConnectedPairingPollResult.Pending,
            ConnectedPairingPollResult.Ready(envelope)
        )
        coEvery { connectedSetupRepository.decryptAndPrepareDraft(session, envelope) } returns draft
        coEvery { connectedSetupRepository.saveConnectedPlaylist(draft) } returns savedPlaylist
        coEvery { playlistRepository.getPlaylistById(77L) } returns savedPlaylist
        coEvery { playlistRepository.syncPlaylist(savedPlaylist) } returns Resource.Success(Unit)

        var selectedCalled = false
        val viewModel = OnboardingViewModel(
            playlistRepository = playlistRepository,
            connectedSetupRepository = connectedSetupRepository,
            pollIntervalMs = 1_000L,
            clockMs = { nowMs }
        )

        viewModel.startQrPairing { selectedCalled = true }
        advanceTimeBy(2_500L)

        // Should now be waiting for user confirmation — NOT saved and NOT deleted yet
        val confirmState = viewModel.state.value
        assertThat(confirmState.pairingStatus).isEqualTo(ConnectedSetupRepository.PAIRING_STATUS_CONFIRMING)
        assertThat(confirmState.pairingFingerprint).isEqualTo(session.fingerprint)
        assertThat(confirmState.pendingConnectedPlaylist).isNotNull()
        assertThat(confirmState.pendingConnectedPlaylist!!.name).isEqualTo("Salon")
        assertThat(confirmState.pendingConnectedPlaylist!!.type).isEqualTo(PlaylistType.XTREAM_CODES)
        assertThat(confirmState.pendingConnectedPlaylist!!.sourceHost).isEqualTo("portal.example.test")
        coVerify(exactly = 0) { connectedSetupRepository.saveConnectedPlaylist(any()) }
        coVerify(exactly = 0) { connectedSetupRepository.deletePairing(session) }

        // User confirms ("Ekle")
        viewModel.confirmConnectedPlaylist()
        advanceUntilIdle()

        assertThat(selectedCalled).isTrue()
        assertThat(viewModel.state.value.pairingStatus).isEqualTo(ConnectedSetupRepository.PAIRING_STATUS_IDLE)
        assertThat(viewModel.state.value.pendingConnectedPlaylist).isNull()
        assertThat(viewModel.state.value.pairingCode).isNull()
        coVerify(exactly = 1) { connectedSetupRepository.saveConnectedPlaylist(draft) }
        coVerify(exactly = 1) { connectedSetupRepository.deletePairing(session) }
        coVerify(exactly = 1) { playlistRepository.activatePlaylist(77L) }
    }

    @Test
    fun `cancel from confirmation dialog does not save playlist and sends DELETE ACK`() = runTest(testDispatcher) {
        val session = fakeSession(code = "B8M3P4CD", expiresAtMs = nowMs + 60_000L)
        val envelope = ConnectedPairingEnvelope("epk", "iv", "ct")
        val draft = ConnectedPlaylistDraft(
            playlist = Playlist(
                name = "Unexpected",
                type = PlaylistType.M3U_URL,
                url = "https://untrusted.example.test/list.m3u"
            ),
            rememberOnStart = true,
            epgAutoSync = true
        )

        coEvery { connectedSetupRepository.openNewPairingSession() } returns session
        coEvery { connectedSetupRepository.pollPairing(session) } returns ConnectedPairingPollResult.Ready(envelope)
        coEvery { connectedSetupRepository.decryptAndPrepareDraft(session, envelope) } returns draft

        val viewModel = OnboardingViewModel(
            playlistRepository = playlistRepository,
            connectedSetupRepository = connectedSetupRepository,
            pollIntervalMs = 1_000L,
            clockMs = { nowMs }
        )

        viewModel.startQrPairing {}
        advanceTimeBy(1_500L)
        assertThat(viewModel.state.value.pendingConnectedPlaylist).isNotNull()

        // User presses Cancel / Back
        viewModel.cancelPairing()
        advanceUntilIdle()

        assertThat(viewModel.state.value.pairingStatus).isEqualTo(ConnectedSetupRepository.PAIRING_STATUS_IDLE)
        assertThat(viewModel.state.value.pendingConnectedPlaylist).isNull()
        coVerify(exactly = 0) { connectedSetupRepository.saveConnectedPlaylist(any()) }
        coVerify(exactly = 1) { connectedSetupRepository.deletePairing(session) }
    }

    @Test
    fun `cancel during polling stops polling and sends DELETE ACK`() = runTest(testDispatcher) {
        val session = fakeSession(code = "C9N4R5EF", expiresAtMs = nowMs + 60_000L)
        coEvery { connectedSetupRepository.openNewPairingSession() } returns session
        coEvery { connectedSetupRepository.pollPairing(session) } returns ConnectedPairingPollResult.Pending

        val viewModel = OnboardingViewModel(
            playlistRepository = playlistRepository,
            connectedSetupRepository = connectedSetupRepository,
            pollIntervalMs = 1_000L,
            clockMs = { nowMs }
        )

        viewModel.startQrPairing {}
        advanceTimeBy(1_500L)
        assertThat(viewModel.state.value.pairingStatus).isEqualTo(ConnectedSetupRepository.PAIRING_STATUS_PENDING)

        viewModel.cancelPairing()
        advanceTimeBy(5_000L)

        assertThat(viewModel.state.value.pairingStatus).isEqualTo(ConnectedSetupRepository.PAIRING_STATUS_IDLE)
        assertThat(viewModel.state.value.pairingCode).isNull()
        coVerify(exactly = 1) { connectedSetupRepository.deletePairing(session) }
        coVerify(exactly = 1) { connectedSetupRepository.pollPairing(session) }
    }

    @Test
    fun `expiry transitions to expired state and regenerate creates a new session`() = runTest(testDispatcher) {
        val session1 = fakeSession(code = "D2P5S6GH", expiresAtMs = nowMs + 60_000L)
        val session2 = fakeSession(code = "E3Q6T7JK", expiresAtMs = nowMs + 120_000L)

        coEvery { connectedSetupRepository.openNewPairingSession() } returnsMany listOf(session1, session2)
        coEvery { connectedSetupRepository.pollPairing(session1) } returns ConnectedPairingPollResult.NotFoundOrExpired
        coEvery { connectedSetupRepository.pollPairing(session2) } returns ConnectedPairingPollResult.Pending

        val viewModel = OnboardingViewModel(
            playlistRepository = playlistRepository,
            connectedSetupRepository = connectedSetupRepository,
            pollIntervalMs = 1_000L,
            clockMs = { nowMs }
        )

        viewModel.startQrPairing {}
        advanceTimeBy(1_500L)

        assertThat(viewModel.state.value.pairingStatus).isEqualTo(ConnectedSetupRepository.PAIRING_STATUS_EXPIRED)
        assertThat(viewModel.state.value.isPairingDialogVisible).isTrue()

        // User requests new code
        viewModel.regeneratePairing {}
        advanceTimeBy(500L)

        assertThat(viewModel.state.value.pairingStatus).isEqualTo(ConnectedSetupRepository.PAIRING_STATUS_PENDING)
        assertThat(viewModel.state.value.pairingCode).isEqualTo("E3Q6T7JK")
        assertThat(viewModel.state.value.pairingFingerprint).isEqualTo(session2.fingerprint)

        // Clean up active polling coroutine so runTest completes
        viewModel.cancelPairing()
        advanceUntilIdle()
    }

    @Test
    fun `tampered envelope is rejected, deleted on server, and enters error state`() = runTest(testDispatcher) {
        val session = fakeSession(code = "F4R7U8LM", expiresAtMs = nowMs + 60_000L)
        val envelope = ConnectedPairingEnvelope("epk", "iv", "bad")

        coEvery { connectedSetupRepository.openNewPairingSession() } returns session
        coEvery { connectedSetupRepository.pollPairing(session) } returns ConnectedPairingPollResult.Ready(envelope)
        coEvery { connectedSetupRepository.decryptAndPrepareDraft(session, envelope) } throws
            IllegalArgumentException("tampered")

        val viewModel = OnboardingViewModel(
            playlistRepository = playlistRepository,
            connectedSetupRepository = connectedSetupRepository,
            pollIntervalMs = 1_000L,
            clockMs = { nowMs }
        )

        viewModel.startQrPairing {}
        advanceTimeBy(1_500L)

        assertThat(viewModel.state.value.pairingStatus).isEqualTo(ConnectedSetupRepository.PAIRING_STATUS_ERROR)
        assertThat(viewModel.state.value.pairingErrorRes).isEqualTo(R.string.a2_pairing_error_invalid_payload)
        assertThat(viewModel.state.value.pendingConnectedPlaylist).isNull()
        coVerify(exactly = 1) { connectedSetupRepository.deletePairing(session) }
        coVerify(exactly = 0) { connectedSetupRepository.saveConnectedPlaylist(any()) }
    }

    private fun fakeSession(code: String, expiresAtMs: Long): ConnectedPairingSession {
        val keyPair = ConnectedSetupCrypto.generateP256KeyPair()
        val rawPub = ConnectedSetupCrypto.encodeUncompressedPoint(keyPair.public as ECPublicKey)
        val pubB64 = ConnectedSetupCrypto.base64UrlEncode(rawPub)
        val fingerprint = ConnectedSetupCrypto.computePublicKeyFingerprint(rawPub)
        val claimBytes = ConnectedSetupCrypto.generateClaimSecret()
        return ConnectedPairingSession(
            code = code,
            url = "https://idealplayer.netlify.app/?code=$code#k=$pubB64",
            webBaseUrl = "https://idealplayer.netlify.app",
            fingerprint = fingerprint,
            expiresAtMs = expiresAtMs,
            publicKeyBase64Url = pubB64,
            claimSecretBase64Url = ConnectedSetupCrypto.base64UrlEncode(claimBytes),
            claimHashBase64Url = ConnectedSetupCrypto.hashClaimSecret(claimBytes),
            privateKey = keyPair.private as ECPrivateKey
        )
    }
}
