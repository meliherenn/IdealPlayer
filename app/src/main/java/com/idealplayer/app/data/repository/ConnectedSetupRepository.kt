package com.idealplayer.app.data.repository

import com.idealplayer.app.BuildConfig
import com.idealplayer.app.core.common.rethrowIfCancellation
import com.idealplayer.app.core.connected.CONNECTED_IDEALPLAYER_PAYLOAD_SOURCE
import com.idealplayer.app.core.connected.CONNECTED_IDEALPLAYER_PAYLOAD_VERSION
import com.idealplayer.app.core.connected.CONNECTED_PAIRING_ALPHABET
import com.idealplayer.app.core.connected.CONNECTED_PAIRING_CODE_LENGTH
import com.idealplayer.app.core.connected.CONNECTED_SETUP_MAX_PLAYLIST_BYTES
import com.idealplayer.app.core.connected.ConnectedPairingEnvelope
import com.idealplayer.app.core.connected.ConnectedPairingOpenRequest
import com.idealplayer.app.core.connected.ConnectedPairingPollResponse
import com.idealplayer.app.core.connected.ConnectedPlaylistConfirmation
import com.idealplayer.app.core.connected.ConnectedSetupCrypto
import com.idealplayer.app.core.connected.ConnectedSetupPayload
import com.idealplayer.app.core.datastore.SettingsDataStore
import com.idealplayer.app.core.model.Playlist
import com.idealplayer.app.core.model.PlaylistType
import java.net.URLEncoder
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import timber.log.Timber

/**
 * In-memory pairing session holding the ephemeral P-256 private key and 32-byte claim secret.
 * Never serialize, persist, or log this object.
 */
class ConnectedPairingSession(
    val code: String,
    val url: String,
    val webBaseUrl: String,
    val fingerprint: String,
    val expiresAtMs: Long,
    internal val publicKeyBase64Url: String,
    internal val claimSecretBase64Url: String,
    internal val claimHashBase64Url: String,
    internal val privateKey: ECPrivateKey
) {
    override fun toString(): String =
        "ConnectedPairingSession(fingerprint=$fingerprint, expiresAtMs=$expiresAtMs)"
}

data class ConnectedPlaylistDraft(
    val playlist: Playlist,
    val rememberOnStart: Boolean,
    val epgAutoSync: Boolean,
    val fileName: String = "",
    val fileContent: String = ""
) {
    fun toConfirmation(): ConnectedPlaylistConfirmation {
        val host = when (playlist.type) {
            PlaylistType.XTREAM_CODES -> playlist.serverUrl.trim().toHttpUrlOrNull()?.host
            PlaylistType.M3U_URL -> playlist.url.trim().toHttpUrlOrNull()?.host
            PlaylistType.M3U_FILE -> null
        }
        return ConnectedPlaylistConfirmation(
            name = playlist.name,
            type = playlist.type,
            sourceHost = host?.takeIf { it.isNotBlank() }
        )
    }
}

sealed interface ConnectedPairingOpenResult {
    data object Opened : ConnectedPairingOpenResult
    data object CodeConflict : ConnectedPairingOpenResult
    data object Error : ConnectedPairingOpenResult
}

sealed interface ConnectedPairingPollResult {
    data object Pending : ConnectedPairingPollResult
    data class Ready(val envelope: ConnectedPairingEnvelope) : ConnectedPairingPollResult
    data object NotFoundOrExpired : ConnectedPairingPollResult
    data object TransientError : ConnectedPairingPollResult
}

@Singleton
class ConnectedSetupRepository internal constructor(
    private val okHttpClient: OkHttpClient,
    private val playlistRepository: PlaylistRepository,
    private val settingsDataStore: SettingsDataStore,
    private val ownedFiles: OwnedPlaylistFileStore,
    private val m3uParser: com.idealplayer.app.data.parser.M3uParser,
    private val remoteSetupEnabled: Boolean,
    private val configuredApiBaseUrl: String,
    private val configuredWebBaseUrl: String,
    private val secureRandom: SecureRandom,
    private val clockMs: () -> Long
) {
    @Inject
    constructor(
        okHttpClient: OkHttpClient,
        playlistRepository: PlaylistRepository,
        settingsDataStore: SettingsDataStore,
        ownedFiles: OwnedPlaylistFileStore,
        m3uParser: com.idealplayer.app.data.parser.M3uParser
    ) : this(
        okHttpClient = okHttpClient,
        playlistRepository = playlistRepository,
        settingsDataStore = settingsDataStore,
        ownedFiles = ownedFiles,
        m3uParser = m3uParser,
        remoteSetupEnabled = BuildConfig.REMOTE_SETUP_ENABLED,
        configuredApiBaseUrl = BuildConfig.REMOTE_SETUP_API_BASE_URL,
        configuredWebBaseUrl = BuildConfig.REMOTE_SETUP_WEB_BASE_URL,
        secureRandom = SecureRandom(),
        clockMs = System::currentTimeMillis
    )

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
        explicitNulls = false
    }

    val isEnabled: Boolean
        get() = remoteSetupEnabled &&
            normalizeConnectedSetupBaseUrl(configuredApiBaseUrl, allowLocalhost = false).isNotBlank() &&
            normalizeConnectedSetupBaseUrl(configuredWebBaseUrl, allowLocalhost = false).isNotBlank()

    fun createPairingSession(nowMs: Long = clockMs()): ConnectedPairingSession {
        check(isEnabled) { "Remote setup is currently unavailable" }
        val code = buildConnectedPairingCode(secureRandom)
        val keyPair = ConnectedSetupCrypto.generateP256KeyPair(secureRandom)
        val rawPublicKey = ConnectedSetupCrypto.encodeUncompressedPoint(keyPair.public as ECPublicKey)
        val publicKeyBase64Url = ConnectedSetupCrypto.base64UrlEncode(rawPublicKey)
        val fingerprint = ConnectedSetupCrypto.computePublicKeyFingerprint(rawPublicKey)
        val claimSecretBytes = ConnectedSetupCrypto.generateClaimSecret(secureRandom)
        val claimSecretBase64Url = ConnectedSetupCrypto.base64UrlEncode(claimSecretBytes)
        val claimHashBase64Url = ConnectedSetupCrypto.hashClaimSecret(claimSecretBytes)
        claimSecretBytes.fill(0)

        val webBaseUrl = requireWebBaseUrl()
        val apiBaseUrl = requireApiBaseUrl()
        return ConnectedPairingSession(
            code = code,
            url = buildConnectedPairingUrl(
                webBaseUrl = webBaseUrl,
                apiBaseUrl = apiBaseUrl,
                pairingCode = code,
                publicKeyBase64Url = publicKeyBase64Url
            ),
            webBaseUrl = webBaseUrl,
            fingerprint = fingerprint,
            expiresAtMs = nowMs + PAIRING_TIMEOUT_MS,
            publicKeyBase64Url = publicKeyBase64Url,
            claimSecretBase64Url = claimSecretBase64Url,
            claimHashBase64Url = claimHashBase64Url,
            privateKey = keyPair.private as ECPrivateKey
        )
    }

    suspend fun openPairing(session: ConnectedPairingSession): ConnectedPairingOpenResult =
        withContext(Dispatchers.IO) {
            if (!isEnabled) return@withContext ConnectedPairingOpenResult.Error
            runCatching {
                val normalizedCode = requireConnectedPairingCode(session.code)
                val apiBaseUrl = requireApiBaseUrl()
                val body = json.encodeToString(
                    ConnectedPairingOpenRequest.serializer(),
                    ConnectedPairingOpenRequest(
                        code = normalizedCode,
                        publicKey = session.publicKeyBase64Url,
                        claimHash = session.claimHashBase64Url
                    )
                ).toRequestBody(JSON_MEDIA_TYPE)

                val request = Request.Builder()
                    .url("$apiBaseUrl/api/v2/pairings")
                    .post(body)
                    .header("Content-Type", "application/json")
                    .header("Cache-Control", "no-store")
                    .build()

                okHttpClient.newCall(request).execute().use { response ->
                    when {
                        response.code == 201 || response.isSuccessful -> ConnectedPairingOpenResult.Opened
                        response.code == 409 -> ConnectedPairingOpenResult.CodeConflict
                        else -> ConnectedPairingOpenResult.Error
                    }
                }
            }.getOrElse { error ->
                error.rethrowIfCancellation()
                Timber.w("Connected setup v2 pairing open failed: %s", error.javaClass.simpleName)
                ConnectedPairingOpenResult.Error
            }
        }

    suspend fun openNewPairingSession(
        maxAttempts: Int = MAX_OPEN_COLLISION_RETRIES
    ): ConnectedPairingSession? = withContext(Dispatchers.IO) {
        if (!isEnabled) return@withContext null
        repeat(maxAttempts.coerceAtLeast(1)) {
            val session = createPairingSession()
            when (openPairing(session)) {
                ConnectedPairingOpenResult.Opened -> return@withContext session
                ConnectedPairingOpenResult.CodeConflict -> Unit
                ConnectedPairingOpenResult.Error -> return@withContext null
            }
        }
        null
    }

    suspend fun pollPairing(session: ConnectedPairingSession): ConnectedPairingPollResult =
        withContext(Dispatchers.IO) {
            if (!isEnabled) return@withContext ConnectedPairingPollResult.NotFoundOrExpired
            runCatching {
                val normalizedCode = requireConnectedPairingCode(session.code)
                val apiBaseUrl = requireApiBaseUrl()
                val request = Request.Builder()
                    .url("$apiBaseUrl/api/v2/pairings/$normalizedCode")
                    .get()
                    .header("Authorization", "Bearer ${session.claimSecretBase64Url}")
                    .header("Cache-Control", "no-store")
                    .build()

                okHttpClient.newCall(request).execute().use { response ->
                    when {
                        response.code == 404 || response.code == 410 ->
                            ConnectedPairingPollResult.NotFoundOrExpired
                        !response.isSuccessful ->
                            ConnectedPairingPollResult.TransientError
                        else -> {
                            val body = response.body.string()
                            val parsed = json.decodeFromString(
                                ConnectedPairingPollResponse.serializer(),
                                body
                            )
                            when (parsed.status) {
                                PAIRING_STATUS_READY -> {
                                    val envelope = parsed.envelope
                                        ?: return@use ConnectedPairingPollResult.TransientError
                                    ConnectedPairingPollResult.Ready(envelope)
                                }
                                PAIRING_STATUS_PENDING -> ConnectedPairingPollResult.Pending
                                else -> ConnectedPairingPollResult.TransientError
                            }
                        }
                    }
                }
            }.getOrElse { error ->
                error.rethrowIfCancellation()
                Timber.w("Connected setup v2 pairing poll failed: %s", error.javaClass.simpleName)
                ConnectedPairingPollResult.TransientError
            }
        }

    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** For callers whose own scope is ending; the pairing would otherwise stay until it expires. */
    fun deletePairingInBackground(session: ConnectedPairingSession) {
        cleanupScope.launch { deletePairing(session) }
    }

    suspend fun deletePairing(session: ConnectedPairingSession): Boolean =
        withContext(Dispatchers.IO) {
            if (!isEnabled) return@withContext false
            runCatching {
                val normalizedCode = requireConnectedPairingCode(session.code)
                val apiBaseUrl = requireApiBaseUrl()
                val request = Request.Builder()
                    .url("$apiBaseUrl/api/v2/pairings/$normalizedCode")
                    .delete()
                    .header("Authorization", "Bearer ${session.claimSecretBase64Url}")
                    .header("Cache-Control", "no-store")
                    .build()

                okHttpClient.newCall(request).execute().use { response ->
                    response.isSuccessful || response.code == 404
                }
            }.getOrElse { error ->
                error.rethrowIfCancellation()
                Timber.w("Connected setup v2 pairing ACK delete failed: %s", error.javaClass.simpleName)
                false
            }
        }

    suspend fun decryptAndPrepareDraft(
        session: ConnectedPairingSession,
        envelope: ConnectedPairingEnvelope
    ): ConnectedPlaylistDraft = withContext(Dispatchers.IO) {
        check(isEnabled) { "Remote setup is currently unavailable" }
        val decryptedJsonBytes = ConnectedSetupCrypto.decryptEnvelope(
            tvPrivateKey = session.privateKey,
            pairingCode = session.code,
            envelope = envelope
        )
        val payload = json.decodeFromString(
            ConnectedSetupPayload.serializer(),
            decryptedJsonBytes.toString(Charsets.UTF_8)
        )
        val draft = validateConnectedSetupPayload(session.code, payload)
        if (draft.playlist.type == PlaylistType.M3U_FILE) {
            val parsed = m3uParser.parseText(draft.fileContent, 0L)
            require(parsed.channels.isNotEmpty() || parsed.movies.isNotEmpty() || parsed.series.isNotEmpty()) {
                "Playlist contains no playable content"
            }
        }
        draft
    }

    suspend fun saveConnectedPlaylist(draft: ConnectedPlaylistDraft): Playlist =
        withContext(Dispatchers.IO) {
            check(isEnabled) { "Remote setup is currently unavailable" }
            val filePath = if (draft.playlist.type == PlaylistType.M3U_FILE) {
                val parsed = m3uParser.parseText(draft.fileContent, 0L)
                require(parsed.channels.isNotEmpty() || parsed.movies.isNotEmpty() || parsed.series.isNotEmpty()) {
                    "Playlist contains no playable content"
                }
                ownedFiles.create(draft.fileContent)
            } else {
                ""
            }
            val playlist = draft.playlist.copy(filePath = filePath)
            val id = try {
                playlistRepository.savePlaylist(playlist)
            } catch (error: Exception) {
                ownedFiles.delete(filePath)
                throw error
            }
            settingsDataStore.updateOpenLastPlaylist(draft.rememberOnStart)
            settingsDataStore.updateEpgAutoSync(draft.epgAutoSync)
            // EPG source ownership is app-global and follows the active playlist. The onboarding
            // flow saves a connected playlist before activating it, so defer this assignment to
            // PlaylistRepository after activation rather than replacing another playlist's source.
            playlist.copy(id = id)
        }

    private fun requireApiBaseUrl(): String =
        normalizeConnectedSetupBaseUrl(configuredApiBaseUrl, allowLocalhost = false)
            .ifBlank { error("Connected IdealPlayer API URL must be HTTPS.") }

    private fun requireWebBaseUrl(): String =
        normalizeConnectedSetupBaseUrl(configuredWebBaseUrl, allowLocalhost = false)
            .ifBlank { error("Connected IdealPlayer web URL must be HTTPS.") }

    companion object {
        const val PAIRING_STATUS_IDLE = "idle"
        const val PAIRING_STATUS_OPENING = "opening"
        const val PAIRING_STATUS_PENDING = "pending"
        const val PAIRING_STATUS_READY = "ready"
        const val PAIRING_STATUS_CONFIRMING = "confirming"
        const val PAIRING_STATUS_SAVING = "saving"
        const val PAIRING_STATUS_ERROR = "error"
        const val PAIRING_STATUS_EXPIRED = "expired"
        const val PAIRING_TIMEOUT_MS = 10 * 60 * 1000L
        const val PAIRING_POLL_INTERVAL_MS = 2_000L
        const val MAX_OPEN_COLLISION_RETRIES = 5
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

internal fun buildConnectedPairingCode(
    random: SecureRandom,
    length: Int = CONNECTED_PAIRING_CODE_LENGTH
): String = buildString(length) {
    repeat(length) {
        append(CONNECTED_PAIRING_ALPHABET[random.nextInt(CONNECTED_PAIRING_ALPHABET.length)])
    }
}

internal fun buildConnectedPairingUrl(
    webBaseUrl: String,
    apiBaseUrl: String,
    pairingCode: String,
    publicKeyBase64Url: String
): String {
    val web = normalizeConnectedSetupBaseUrl(webBaseUrl, allowLocalhost = false)
        .ifBlank { error("Connected IdealPlayer web URL must be HTTPS.") }
    normalizeConnectedSetupBaseUrl(apiBaseUrl, allowLocalhost = false)
        .ifBlank { error("Connected IdealPlayer API URL must be HTTPS.") }
    val normalizedCode = requireConnectedPairingCode(pairingCode)
    val decodedKey = ConnectedSetupCrypto.base64UrlDecodeStrict(publicKeyBase64Url)
    ConnectedSetupCrypto.decodeUncompressedPoint(decodedKey)
    val encodedCode = URLEncoder.encode(normalizedCode, "UTF-8")
    // Key is carried exclusively in the URL fragment (#k=), so it is never transmitted to any server.
    return "$web/?code=$encodedCode#k=$publicKeyBase64Url"
}

internal fun normalizeConnectedSetupBaseUrl(value: String, allowLocalhost: Boolean): String {
    val url = value.trim().toHttpUrlOrNull() ?: return ""
    if (url.username.isNotBlank() || url.password.isNotBlank()) return ""
    val isLocalhost = url.host.equals("localhost", ignoreCase = true) || url.host == "127.0.0.1"
    if (url.isHttps.not() && !(allowLocalhost && isLocalhost)) return ""
    return url.newBuilder()
        .query(null)
        .fragment(null)
        .encodedPath(url.encodedPath.trimEnd('/').ifBlank { "/" })
        .build()
        .toString()
        .trimEnd('/')
}

internal fun validateConnectedSetupPayload(
    expectedPairingCode: String,
    payload: ConnectedSetupPayload
): ConnectedPlaylistDraft {
    require(payload.version == CONNECTED_IDEALPLAYER_PAYLOAD_VERSION) {
        "Desteklenmeyen Connected IdealPlayer paket sürümü."
    }
    val source = payload.source.trim().lowercase(Locale.ROOT)
    require(source == CONNECTED_IDEALPLAYER_PAYLOAD_SOURCE) {
        "Connected IdealPlayer kaynak bilgisi doğrulanamadı."
    }
    val expectedCode = normalizeConnectedPairingCode(expectedPairingCode)
    val payloadCode = normalizeConnectedPairingCode(payload.pairingCode)
    require(
        expectedCode.length == CONNECTED_PAIRING_CODE_LENGTH &&
            payloadCode.length == CONNECTED_PAIRING_CODE_LENGTH &&
            payloadCode == expectedCode
    ) {
        "Eşleştirme kodu doğrulanamadı."
    }

    val info = payload.playlist
    val playlistName = info.name.trim().take(96)
    require(playlistName.isNotBlank()) { "Liste adı gerekli." }
    val epgUrl = info.epgUrl.trim()
    if (epgUrl.isNotBlank()) require(isHttpOrHttpsUrl(epgUrl)) { "EPG URL geçerli değil." }

    return when (info.type.trim().lowercase(Locale.ROOT)) {
        "xtream", "xc", "portal" -> {
            val serverUrl = info.serverUrl.trim()
            require(isHttpOrHttpsUrl(serverUrl)) { "Xtream sunucu URL geçerli değil." }
            require(info.username.isNotBlank()) { "Xtream kullanıcı adı gerekli." }
            require(info.password.isNotBlank()) { "Xtream şifresi gerekli." }
            ConnectedPlaylistDraft(
                playlist = Playlist(
                    name = playlistName,
                    type = PlaylistType.XTREAM_CODES,
                    epgUrl = epgUrl,
                    serverUrl = serverUrl,
                    username = info.username.trim(),
                    password = info.password
                ),
                rememberOnStart = info.rememberOnStart,
                epgAutoSync = info.epgAutoSync
            )
        }

        "m3u", "m3u_url", "url" -> {
            val playlistUrl = info.url.trim()
            require(isHttpOrHttpsUrl(playlistUrl)) { "M3U URL geçerli değil." }
            ConnectedPlaylistDraft(
                playlist = Playlist(
                    name = playlistName,
                    type = PlaylistType.M3U_URL,
                    url = playlistUrl,
                    epgUrl = epgUrl
                ),
                rememberOnStart = info.rememberOnStart,
                epgAutoSync = info.epgAutoSync
            )
        }

        "file", "m3u_file" -> {
            val content = info.fileContent
            val bytes = content.toByteArray(Charsets.UTF_8)
            require(content.isNotBlank()) { "M3U dosyası boş." }
            require(info.fileSize <= 0 || info.fileSize <= CONNECTED_SETUP_MAX_PLAYLIST_BYTES) {
                "Uzaktan gönderilen playlist dosyası 5 MB sınırını aşıyor."
            }
            require(bytes.size <= CONNECTED_SETUP_MAX_PLAYLIST_BYTES) {
                "Uzaktan gönderilen playlist dosyası 5 MB sınırını aşıyor."
            }
            ConnectedPlaylistDraft(
                playlist = Playlist(
                    name = playlistName,
                    type = PlaylistType.M3U_FILE,
                    epgUrl = epgUrl
                ),
                rememberOnStart = info.rememberOnStart,
                epgAutoSync = info.epgAutoSync,
                fileName = info.fileName,
                fileContent = content
            )
        }

        else -> throw IllegalArgumentException("Desteklenmeyen playlist tipi.")
    }
}

internal fun normalizeConnectedPairingCode(value: String): String =
    value.trim().uppercase(Locale.ROOT).filter { it in CONNECTED_PAIRING_ALPHABET }

private fun requireConnectedPairingCode(value: String): String =
    normalizeConnectedPairingCode(value).also { normalizedCode ->
        require(normalizedCode.length == CONNECTED_PAIRING_CODE_LENGTH) {
            "Connected IdealPlayer pairing code must be $CONNECTED_PAIRING_CODE_LENGTH characters."
        }
    }

private fun isHttpOrHttpsUrl(value: String): Boolean =
    value.trim().toHttpUrlOrNull()?.let { it.isHttps || it.scheme == "http" } == true
