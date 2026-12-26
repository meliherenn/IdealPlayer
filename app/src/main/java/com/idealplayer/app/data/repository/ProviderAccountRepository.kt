package com.idealplayer.app.data.repository

import com.idealplayer.app.core.common.retryOnStorageError
import com.idealplayer.app.core.common.rethrowIfCancellation
import com.idealplayer.app.core.database.PlaylistDao
import com.idealplayer.app.core.database.ProviderAccountDao
import com.idealplayer.app.core.database.ProviderAccountEntity
import com.idealplayer.app.core.database.toModel
import com.idealplayer.app.core.model.PlaylistType
import com.idealplayer.app.core.network.dto.XtreamAuthResponse
import com.idealplayer.app.core.security.SecretEnvelopeCodec
import com.idealplayer.app.data.parser.XtreamClient
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import timber.log.Timber

/** Account state a provider reports for an Xtream playlist (status, expiry, connections, zone). */
@Singleton
class ProviderAccountRepository @Inject constructor(
    private val dao: ProviderAccountDao,
    private val playlistDao: PlaylistDao,
    private val xtreamClient: XtreamClient,
    private val secretCodec: SecretEnvelopeCodec
) {
    fun observe(playlistId: Long): Flow<ProviderAccountEntity?> =
        dao.observe(playlistId).distinctUntilChanged().flowOn(Dispatchers.IO).retryOnStorageError()

    suspend fun get(playlistId: Long): ProviderAccountEntity? = withContext(Dispatchers.IO) { dao.get(playlistId) }

    /**
     * Refreshes the stored account state. `player_api.php` without an action does not open a
     * stream, so it never counts against the provider's connection limit.
     */
    suspend fun refresh(playlistId: Long, maxAgeMs: Long = 0L, now: Long = System.currentTimeMillis()): Boolean =
        withContext(Dispatchers.IO) {
            val existing = dao.get(playlistId)
            if (existing != null && maxAgeMs > 0 && now - existing.checkedAt < maxAgeMs) return@withContext true
            val playlist = playlistDao.getById(playlistId)?.toModel(secretCodec) ?: return@withContext false
            if (playlist.type != PlaylistType.XTREAM_CODES ||
                playlist.serverUrl.isBlank() || playlist.username.isBlank() || playlist.password.isBlank()
            ) {
                return@withContext false
            }
            try {
                val response = xtreamClient.accountInfo(playlist.serverUrl, playlist.username, playlist.password)
                    .getOrElse { return@withContext false }
                val account = response.toAccountEntity(playlistId, now) ?: return@withContext false
                // The playlist may have been deleted while the request was in flight.
                if (playlistDao.getById(playlistId) == null) return@withContext false
                dao.upsert(account)
                true
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                Timber.w("Provider account refresh failed: %s", e.javaClass.simpleName)
                false
            }
        }
}

internal fun XtreamAuthResponse.toAccountEntity(playlistId: Long, now: Long): ProviderAccountEntity? {
    val info = userInfo ?: return null
    return ProviderAccountEntity(
        playlistId = playlistId,
        status = info.status.trim(),
        expiresAt = parseXtreamExpiry(info.expDate),
        isTrial = info.isTrial.trim() == "1",
        activeConnections = info.activeCons.trim().toIntOrNull() ?: -1,
        maxConnections = info.maxConnections.trim().toIntOrNull() ?: -1,
        serverTimezone = serverInfo?.timezone?.trim()?.takeIf(::isValidZoneId).orEmpty(),
        checkedAt = now
    )
}

/** Xtream reports `exp_date` as Unix seconds; null/blank/"null" means the account never expires. */
internal fun parseXtreamExpiry(raw: String?): Long {
    val value = raw?.trim().orEmpty()
    if (value.isEmpty() || value.equals("null", ignoreCase = true)) return ProviderAccountEntity.EXPIRY_NEVER
    val seconds = value.toLongOrNull() ?: return ProviderAccountEntity.EXPIRY_UNKNOWN
    return if (seconds <= 0L) ProviderAccountEntity.EXPIRY_NEVER else TimeUnit.SECONDS.toMillis(seconds)
}

internal fun isValidZoneId(zone: String): Boolean =
    zone.isNotBlank() && runCatching { ZoneId.of(zone) }.isSuccess
