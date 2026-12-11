package com.idealplayer.app.data.repository

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.BuildConfig
import com.idealplayer.app.core.connected.CONNECTED_IDEALPLAYER_PAYLOAD_SOURCE
import com.idealplayer.app.core.connected.CONNECTED_IDEALPLAYER_PAYLOAD_VERSION
import com.idealplayer.app.core.connected.CONNECTED_SETUP_MAX_PLAYLIST_BYTES
import com.idealplayer.app.core.connected.ConnectedPairingEnvelope
import com.idealplayer.app.core.connected.ConnectedPairingOpenRequest
import com.idealplayer.app.core.connected.ConnectedPlaylistInfo
import com.idealplayer.app.core.connected.ConnectedSetupCrypto
import com.idealplayer.app.core.connected.ConnectedSetupPayload
import com.idealplayer.app.core.datastore.SettingsDataStore
import com.idealplayer.app.core.model.Playlist
import com.idealplayer.app.core.model.PlaylistType
import com.idealplayer.app.data.parser.M3uParser
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Test

class ConnectedSetupRepositoryTest {

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    @Test
    fun `valid m3u payload maps to playlist draft and preserves settings`() {
        val draft = validateConnectedSetupPayload(
            expectedPairingCode = "A7K9Q2BC",
            payload = ConnectedSetupPayload(
                version = CONNECTED_IDEALPLAYER_PAYLOAD_VERSION,
                source = CONNECTED_IDEALPLAYER_PAYLOAD_SOURCE,
                pairingCode = "a7k9q2bc",
                playlist = ConnectedPlaylistInfo(
                    name = "  Ev Listem  ",
                    type = "m3u",
                    url = "https://provider.example.test/list.m3u?token=secret",
                    epgUrl = "https://provider.example.test/epg.xml",
                    rememberOnStart = true,
                    epgAutoSync = false
                )
            )
        )

        assertThat(draft.playlist.name).isEqualTo("Ev Listem")
        assertThat(draft.playlist.type).isEqualTo(PlaylistType.M3U_URL)
        assertThat(draft.playlist.url).isEqualTo("https://provider.example.test/list.m3u?token=secret")
        assertThat(draft.playlist.epgUrl).isEqualTo("https://provider.example.test/epg.xml")
        assertThat(draft.rememberOnStart).isTrue()
        assertThat(draft.epgAutoSync).isFalse()

        val confirmation = draft.toConfirmation()
        assertThat(confirmation.name).isEqualTo("Ev Listem")
        assertThat(confirmation.type).isEqualTo(PlaylistType.M3U_URL)
        assertThat(confirmation.sourceHost).isEqualTo("provider.example.test")
    }

    @Test
    fun `xtream payload keeps password, trims username and server, and confirmation exposes only host`() {
        val draft = validateConnectedSetupPayload(
            expectedPairingCode = "A7K9Q2BC",
            payload = ConnectedSetupPayload(
                version = CONNECTED_IDEALPLAYER_PAYLOAD_VERSION,
                source = CONNECTED_IDEALPLAYER_PAYLOAD_SOURCE,
                pairingCode = "A7K9Q2BC",
                playlist = ConnectedPlaylistInfo(
                    name = "Portal",
                    type = "xtream",
                    serverUrl = " https://portal.example.test:8443/player_api.php ",
                    username = " user1 ",
                    password = " pass with spaces "
                )
            )
        )

        assertThat(draft.playlist.type).isEqualTo(PlaylistType.XTREAM_CODES)
        assertThat(draft.playlist.serverUrl).isEqualTo("https://portal.example.test:8443/player_api.php")
        assertThat(draft.playlist.username).isEqualTo("user1")
        assertThat(draft.playlist.password).isEqualTo(" pass with spaces ")

        val confirmation = draft.toConfirmation()
        assertThat(confirmation.name).isEqualTo("Portal")
        assertThat(confirmation.type).isEqualTo(PlaylistType.XTREAM_CODES)
        assertThat(confirmation.sourceHost).isEqualTo("portal.example.test")
    }

    @Test
    fun `mismatched pairing code is rejected`() {
        val error = runCatching {
            validateConnectedSetupPayload(
                expectedPairingCode = "A7K9Q2BC",
                payload = validM3uPayload(pairingCode = "B7K9Q2BC")
            )
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasMessageThat().contains("Eşleştirme kodu")
    }

    @Test
    fun `unknown playlist type is rejected instead of falling back to url`() {
        val error = runCatching {
            validateConnectedSetupPayload(
                expectedPairingCode = "A7K9Q2BC",
                payload = validM3uPayload(type = "unknown")
            )
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasMessageThat().contains("Desteklenmeyen playlist tipi")
    }

    @Test
    fun `file payload larger than limit is rejected before save`() {
        val error = runCatching {
            validateConnectedSetupPayload(
                expectedPairingCode = "A7K9Q2BC",
                payload = ConnectedSetupPayload(
                    version = CONNECTED_IDEALPLAYER_PAYLOAD_VERSION,
                    source = CONNECTED_IDEALPLAYER_PAYLOAD_SOURCE,
                    pairingCode = "A7K9Q2BC",
                    playlist = ConnectedPlaylistInfo(
                        name = "Dosya",
                        type = "file",
                        fileName = "list.m3u",
                        fileSize = CONNECTED_SETUP_MAX_PLAYLIST_BYTES + 1,
                        fileContent = "#EXTM3U\n"
                    )
                )
            )
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasMessageThat().contains("5 MB")
    }

    @Test
    fun `pairing url places tv public key only in fragment and never controls API destination`() {
        val keyPair = ConnectedSetupCrypto.generateP256KeyPair()
        val encodedKey = ConnectedSetupCrypto.base64UrlEncode(
            ConnectedSetupCrypto.encodeUncompressedPoint(keyPair.public as ECPublicKey)
        )
        val url = buildConnectedPairingUrl(
            webBaseUrl = "https://idealplayer.netlify.app/",
            apiBaseUrl = "https://idealplayer.netlify.app/",
            pairingCode = "a7k9q2bc",
            publicKeyBase64Url = encodedKey
        )

        assertThat(url).isEqualTo("https://idealplayer.netlify.app/?code=A7K9Q2BC#k=$encodedKey")
    }

    @Test
    fun `debug build enables v2 remote setup and defaults to netlify origin`() {
        assertThat(BuildConfig.REMOTE_SETUP_ENABLED).isTrue()
        assertThat(BuildConfig.REMOTE_SETUP_API_BASE_URL).isEqualTo("https://idealplayer.netlify.app")
        assertThat(BuildConfig.REMOTE_SETUP_WEB_BASE_URL).isEqualTo("https://idealplayer.netlify.app")
    }

    @Test
    fun `non https connected base url is rejected`() {
        val keyPair = ConnectedSetupCrypto.generateP256KeyPair()
        val encodedKey = ConnectedSetupCrypto.base64UrlEncode(
            ConnectedSetupCrypto.encodeUncompressedPoint(keyPair.public as ECPublicKey)
        )
        val error = runCatching {
            buildConnectedPairingUrl(
                webBaseUrl = "http://setup.example.test",
                apiBaseUrl = "https://setup-api.example.test",
                pairingCode = "A7K9Q2BC",
                publicKeyBase64Url = encodedKey
            )
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalStateException::class.java)
        assertThat(error).hasMessageThat().contains("HTTPS")
    }

    @Test
    fun `v1 payload version is rejected`() {
        val error = runCatching {
            validateConnectedSetupPayload(
                expectedPairingCode = "A7K9Q2BC",
                payload = validM3uPayload().copy(version = 1)
            )
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasMessageThat().contains("sürüm")
    }

    @Test
    fun `unknown source is rejected`() {
        val error = runCatching {
            validateConnectedSetupPayload(
                expectedPairingCode = "A7K9Q2BC",
                payload = validM3uPayload().copy(source = "evil-source")
            )
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasMessageThat().contains("kaynak")
    }

    @Test
    fun `non http epg url is rejected`() {
        val error = runCatching {
            validateConnectedSetupPayload(
                expectedPairingCode = "A7K9Q2BC",
                payload = validM3uPayload().let {
                    it.copy(playlist = it.playlist.copy(epgUrl = "ftp://provider.example.test/epg.xml"))
                }
            )
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasMessageThat().contains("EPG URL")
    }

    @Test
    fun `xtream payload without password is rejected`() {
        val error = runCatching {
            validateConnectedSetupPayload(
                expectedPairingCode = "A7K9Q2BC",
                payload = ConnectedSetupPayload(
                    version = CONNECTED_IDEALPLAYER_PAYLOAD_VERSION,
                    source = CONNECTED_IDEALPLAYER_PAYLOAD_SOURCE,
                    pairingCode = "A7K9Q2BC",
                    playlist = ConnectedPlaylistInfo(
                        name = "Portal",
                        type = "xtream",
                        serverUrl = "https://portal.example.test/player_api.php",
                        username = "user1",
                        password = ""
                    )
                )
            )
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasMessageThat().contains("şifre")
    }

    @Test
    fun `m3u payload with non http url is rejected`() {
        val error = runCatching {
            validateConnectedSetupPayload(
                expectedPairingCode = "A7K9Q2BC",
                payload = validM3uPayload().let {
                    it.copy(playlist = it.playlist.copy(url = "file:///etc/passwd"))
                }
            )
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasMessageThat().contains("M3U URL")
    }

    @Test
    fun `short expected pairing code is rejected`() {
        val error = runCatching {
            validateConnectedSetupPayload(
                expectedPairingCode = "A7K9",
                payload = validM3uPayload()
            )
        }.exceptionOrNull()

        assertThat(error).isInstanceOf(IllegalArgumentException::class.java)
        assertThat(error).hasMessageThat().contains("Eşleştirme kodu")
    }

    @Test
    fun `v2 repository flow handles 409 open retry, bearer poll, decrypt, save, and DELETE ACK`() = runTest {
        val recordedRequests = mutableListOf<RecordedHttpRequest>()
        var openAttempts = 0
        var activeEnvelope: ConnectedPairingEnvelope? = null
        var openedRequest: ConnectedPairingOpenRequest? = null

        val fakeClient = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val bodyText = request.bodyText()
            recordedRequests += RecordedHttpRequest(
                method = request.method,
                url = request.url.toString(),
                authorization = request.header("Authorization"),
                body = bodyText
            )

            when {
                request.method == "POST" && request.url.encodedPath == "/api/v2/pairings" -> {
                    openAttempts += 1
                    if (openAttempts == 1) {
                        jsonResponse(request, 409, """{"error":"pairing_already_exists"}""")
                    } else {
                        openedRequest = json.decodeFromString(ConnectedPairingOpenRequest.serializer(), bodyText)
                        jsonResponse(request, 201, """{"status":"pending"}""")
                    }
                }

                request.method == "GET" && request.url.encodedPath == "/api/v2/pairings/${openedRequest?.code}" -> {
                    val env = activeEnvelope
                    if (env == null) {
                        jsonResponse(request, 200, """{"status":"pending"}""")
                    } else {
                        val envJson = json.encodeToString(ConnectedPairingEnvelope.serializer(), env)
                        jsonResponse(request, 200, """{"status":"ready","envelope":$envJson}""")
                    }
                }

                request.method == "DELETE" && request.url.encodedPath == "/api/v2/pairings/${openedRequest?.code}" -> {
                    Response.Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(204)
                        .message("No Content")
                        .body("".toResponseBody(null))
                        .build()
                }

                else -> jsonResponse(request, 404, """{"error":"not_found"}""")
            }
        }.build()

        val playlistRepo = mockk<PlaylistRepository>()
        val settings = mockk<SettingsDataStore>(relaxed = true)
        val ownedFiles = mockk<OwnedPlaylistFileStore>(relaxed = true)
        coEvery { playlistRepo.savePlaylist(any()) } returns 42L

        val repo = ConnectedSetupRepository(
            okHttpClient = fakeClient,
            playlistRepository = playlistRepo,
            settingsDataStore = settings,
            ownedFiles = ownedFiles,
            m3uParser = M3uParser(),
            remoteSetupEnabled = true,
            configuredApiBaseUrl = "https://idealplayer.netlify.app",
            configuredWebBaseUrl = "https://idealplayer.netlify.app",
            secureRandom = SecureRandom(),
            clockMs = { 1_700_000_000_000L }
        )

        // 1. Open retries on 409 and succeeds on 2nd attempt with regenerated code
        val session = repo.openNewPairingSession()
        assertThat(session).isNotNull()
        assertThat(openAttempts).isEqualTo(2)
        assertThat(session!!.code).isEqualTo(openedRequest!!.code)
        assertThat(session.fingerprint).hasLength(6)
        assertThat(session.url).isEqualTo(
            "https://idealplayer.netlify.app/?code=${session.code}#k=${session.publicKeyBase64Url}"
        )
        // Session toString() must never leak secret material
        assertThat(session.toString()).doesNotContain(session.claimSecretBase64Url)

        // Verify claimHash matches SHA-256(claimSecret)
        val claimBytes = ConnectedSetupCrypto.base64UrlDecodeStrict(session.claimSecretBase64Url)
        assertThat(ConnectedSetupCrypto.hashClaimSecret(claimBytes)).isEqualTo(openedRequest!!.claimHash)

        // 2. Poll pending carries Bearer claim
        assertThat(repo.pollPairing(session)).isEqualTo(ConnectedPairingPollResult.Pending)
        val pollReq = recordedRequests.last()
        assertThat(pollReq.authorization).isEqualTo("Bearer ${session.claimSecretBase64Url}")

        // 3. Phone encrypts payload for TV public key -> TV polls Ready -> decrypts -> confirms -> saves -> ACKs
        val tvPubKey = ConnectedSetupCrypto.decodeUncompressedPoint(
            ConnectedSetupCrypto.base64UrlDecodeStrict(openedRequest!!.publicKey)
        )
        val payload = ConnectedSetupPayload(
            version = CONNECTED_IDEALPLAYER_PAYLOAD_VERSION,
            source = CONNECTED_IDEALPLAYER_PAYLOAD_SOURCE,
            pairingCode = session.code,
            playlist = ConnectedPlaylistInfo(
                name = "Salon TV",
                type = "xtream",
                serverUrl = "https://portal.example.test:8443",
                username = "synthetic_user",
                password = "synthetic-password",
                epgUrl = "https://epg.example.test/guide.xml",
                rememberOnStart = true,
                epgAutoSync = false
            )
        )
        activeEnvelope = ConnectedSetupCrypto.encryptEnvelope(
            tvPublicKey = tvPubKey,
            pairingCode = session.code,
            plainJsonBytes = json.encodeToString(ConnectedSetupPayload.serializer(), payload)
                .toByteArray(Charsets.UTF_8)
        )

        val readyResult = repo.pollPairing(session)
        assertThat(readyResult).isInstanceOf(ConnectedPairingPollResult.Ready::class.java)
        val envelope = (readyResult as ConnectedPairingPollResult.Ready).envelope

        val draft = repo.decryptAndPrepareDraft(session, envelope)
        assertThat(draft.playlist.name).isEqualTo("Salon TV")
        assertThat(draft.toConfirmation().sourceHost).isEqualTo("portal.example.test")

        val saved = repo.saveConnectedPlaylist(draft)
        assertThat(saved.id).isEqualTo(42L)
        coVerify(exactly = 1) { playlistRepo.savePlaylist(match { it.name == "Salon TV" }) }
        coVerify(exactly = 1) { settings.updateOpenLastPlaylist(true) }
        coVerify(exactly = 1) { settings.updateEpgAutoSync(false) }

        // 4. DELETE ACK carries Bearer claim and succeeds
        assertThat(repo.deletePairing(session)).isTrue()
        val deleteReq = recordedRequests.last()
        assertThat(deleteReq.method).isEqualTo("DELETE")
        assertThat(deleteReq.url).isEqualTo("https://idealplayer.netlify.app/api/v2/pairings/${session.code}")
        assertThat(deleteReq.authorization).isEqualTo("Bearer ${session.claimSecretBase64Url}")
    }

    @Test
    fun `disabled repository makes zero HTTP calls`() = runTest {
        val mockClient = mockk<OkHttpClient>()
        val repo = ConnectedSetupRepository(
            okHttpClient = mockClient,
            playlistRepository = mockk(relaxed = true),
            settingsDataStore = mockk(relaxed = true),
            ownedFiles = mockk(relaxed = true),
            m3uParser = M3uParser(),
            remoteSetupEnabled = false,
            configuredApiBaseUrl = "https://idealplayer.netlify.app",
            configuredWebBaseUrl = "https://idealplayer.netlify.app",
            secureRandom = SecureRandom(),
            clockMs = { 1_700_000_000_000L }
        )

        assertThat(repo.isEnabled).isFalse()
        assertThat(runCatching { repo.createPairingSession() }.isFailure).isTrue()
        assertThat(repo.openNewPairingSession()).isNull()
        verify(exactly = 0) { mockClient.newCall(any()) }
    }

    @Test
    fun `poll maps 404 to NotFoundOrExpired and 500 to TransientError`() = runTest {
        var nextStatus = 404
        val fakeClient = OkHttpClient.Builder().addInterceptor { chain ->
            jsonResponse(chain.request(), nextStatus, """{"error":"status"}""")
        }.build()
        val repo = ConnectedSetupRepository(
            okHttpClient = fakeClient,
            playlistRepository = mockk(relaxed = true),
            settingsDataStore = mockk(relaxed = true),
            ownedFiles = mockk(relaxed = true),
            m3uParser = M3uParser(),
            remoteSetupEnabled = true,
            configuredApiBaseUrl = "https://idealplayer.netlify.app",
            configuredWebBaseUrl = "https://idealplayer.netlify.app",
            secureRandom = SecureRandom(),
            clockMs = { 1_700_000_000_000L }
        )
        val session = repo.createPairingSession()

        nextStatus = 404
        assertThat(repo.pollPairing(session)).isEqualTo(ConnectedPairingPollResult.NotFoundOrExpired)

        nextStatus = 500
        assertThat(repo.pollPairing(session)).isEqualTo(ConnectedPairingPollResult.TransientError)
    }

    private fun validM3uPayload(
        pairingCode: String = "A7K9Q2BC",
        type: String = "m3u"
    ): ConnectedSetupPayload = ConnectedSetupPayload(
        version = CONNECTED_IDEALPLAYER_PAYLOAD_VERSION,
        source = CONNECTED_IDEALPLAYER_PAYLOAD_SOURCE,
        pairingCode = pairingCode,
        playlist = ConnectedPlaylistInfo(
            name = "Liste",
            type = type,
            url = "https://provider.example.test/list.m3u"
        )
    )

    private fun Request.bodyText(): String {
        val buffer = Buffer()
        body?.writeTo(buffer)
        return buffer.readUtf8()
    }

    private fun jsonResponse(request: Request, code: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(code.toString())
            .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
            .build()

    private data class RecordedHttpRequest(
        val method: String,
        val url: String,
        val authorization: String?,
        val body: String
    )
}
