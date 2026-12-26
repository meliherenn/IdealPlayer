package com.idealplayer.app.core.worker

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.idealplayer.app.core.common.Resource
import com.idealplayer.app.core.common.DeviceUtils
import com.idealplayer.app.core.common.rethrowIfCancellation
import com.idealplayer.app.core.database.MetadataCacheDao
import com.idealplayer.app.core.database.PlaylistDao
import com.idealplayer.app.core.database.toModel
import com.idealplayer.app.data.repository.ContentRepository
import com.idealplayer.app.data.repository.PlaylistRepository
import com.idealplayer.app.core.security.SecretEnvelopeCodec
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import timber.log.Timber
import java.util.concurrent.TimeUnit

/**
 * Refreshes a stale active catalog when the app returns to the foreground, then
 * enriches a rotating metadata batch. The cursor is persisted separately from catalog rows so
 * an unmatchable title never prevents later movies or series from being processed.
 */
@HiltWorker
class CatalogRefreshWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val playlistDao: PlaylistDao,
    private val playlistRepository: PlaylistRepository,
    private val contentRepository: ContentRepository,
    private val metadataCacheDao: MetadataCacheDao,
    private val secretCodec: SecretEnvelopeCodec
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val source = playlistDao.getActive() ?: return Result.success()
        val hadContent = playlistRepository.hasSyncedContent(source.id)
        val failures = CatalogRefreshFailures(applicationContext, source.id, source.sourceRevision)
        val now = System.currentTimeMillis()
        if (!catalogNeedsForegroundRefresh(source.lastUpdated, hadContent, now) ||
            (hadContent && failures.isCoolingDown(now))
        ) {
            return Result.success()
        }
        val active = source.toModel(secretCodec)
        return try {
            val syncResult = playlistRepository.syncPlaylist(active)
            if (syncResult is Resource.Error) failures.record(now) else failures.clear()
            val hasContent = playlistRepository.hasSyncedContent(active.id)
            if (syncResult is Resource.Error && !hasContent) {
                Timber.w(
                    "Catalog refresh failed with no cached content for playlist %d: %s",
                    active.id,
                    syncResult.throwable?.javaClass?.simpleName ?: "Unknown"
                )
                return if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
            }

            val preferences = applicationContext.getSharedPreferences(
                CURSOR_PREFERENCES,
                Context.MODE_PRIVATE
            )
            val movieKey = "$MOVIE_CURSOR_PREFIX${active.id}"
            val seriesKey = "$SERIES_CURSOR_PREFIX${active.id}"
            val refresh = contentRepository.enrichIncompleteCatalogMetadata(
                playlistId = active.id,
                movieOffset = preferences.getInt(movieKey, 0),
                seriesOffset = preferences.getInt(seriesKey, 0)
            )
            preferences.edit()
                .putInt(movieKey, refresh.nextMovieOffset)
                .putInt(seriesKey, refresh.nextSeriesOffset)
                .apply()

            pruneExpiredMetadataCache(metadataCacheDao, System.currentTimeMillis())

            Timber.i(
                "Catalog refreshed: movies=%d series=%d metadataUpdated=%d",
                refresh.movieProcessed,
                refresh.seriesProcessed,
                refresh.updated
            )
            Result.success()
        } catch (error: Exception) {
            error.rethrowIfCancellation()
            Timber.w(
                "Catalog foreground refresh failed for playlist %d: %s",
                active.id,
                error.javaClass.simpleName
            )
            if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val WORK_NAME = "active_catalog_foreground_refresh"
        private const val CURSOR_PREFERENCES = "catalog_metadata_refresh"
        private const val MOVIE_CURSOR_PREFIX = "movie_cursor_"
        private const val SERIES_CURSOR_PREFIX = "series_cursor_"
        private const val MAX_RETRIES = 2

        fun enqueueOnAppEntry(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<CatalogRefreshWorker>()
                .setConstraints(constraints)
                .setInitialDelay(
                    catalogRefreshInitialDelaySeconds(
                        isTv = DeviceUtils.resolveUiMode(context).isTv
                    ),
                    TimeUnit.SECONDS
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}

/**
 * Remembers failed automatic refreshes. Without this a list that keeps failing is downloaded from
 * the start every time the user returns to the app.
 */
internal class CatalogRefreshFailures(context: Context, playlistId: Long, sourceRevision: Long) {
    private val preferences = context.getSharedPreferences("catalog_refresh_failures", Context.MODE_PRIVATE)
    private val key = playlistId.toString()
    private val prefix = "$sourceRevision:"

    private fun read(): Pair<Int, Long>? = preferences.getString(key, null)
        ?.takeIf { it.startsWith(prefix) }
        ?.removePrefix(prefix)?.split(':')
        ?.let { (it.getOrNull(0)?.toIntOrNull() ?: return null) to (it.getOrNull(1)?.toLongOrNull() ?: return null) }

    fun isCoolingDown(now: Long): Boolean {
        val (count, failedAt) = read() ?: return false
        return now - failedAt in 0 until catalogRefreshBackoffMs(count)
    }

    fun record(now: Long) = preferences.edit()
        .putString(key, "$prefix${(read()?.first ?: 0) + 1}:$now").apply()

    fun clear() = preferences.edit().remove(key).apply()
}

internal fun catalogRefreshBackoffMs(failureCount: Int): Long = when {
    failureCount <= 1 -> 15L
    failureCount == 2 -> 60L
    else -> 6L * 60L
} * 60_000L

internal fun catalogRefreshInitialDelaySeconds(isTv: Boolean): Long =
    if (isTv) 5L else 3L

/**
 * A full refresh re-stages and re-publishes the whole catalog and then re-imports the guide; on a
 * TV stick that is minutes of CPU, GC and DB work that lands exactly while the user browses or
 * watches right after opening the app. Reuse a catalog for a few hours; the Settings "Refresh
 * list" action bypasses this.
 */
internal const val CATALOG_FOREGROUND_REFRESH_INTERVAL_MS = 6 * 60 * 60 * 1_000L

internal fun catalogNeedsForegroundRefresh(lastUpdated: Long, hasContent: Boolean, now: Long): Boolean =
    !hasContent || lastUpdated <= 0L || now < lastUpdated ||
        now - lastUpdated >= CATALOG_FOREGROUND_REFRESH_INTERVAL_MS

internal const val METADATA_CACHE_RETENTION_MS = 30L * 24L * 60L * 60L * 1_000L

internal fun metadataCacheEvictionCutoff(nowMs: Long): Long =
    (nowMs - METADATA_CACHE_RETENTION_MS).coerceAtLeast(0L)

internal suspend fun pruneExpiredMetadataCache(
    metadataCacheDao: MetadataCacheDao,
    nowMs: Long
) {
    runCatching {
        metadataCacheDao.deleteOld(metadataCacheEvictionCutoff(nowMs))
    }.onFailure { error ->
        error.rethrowIfCancellation()
        Timber.w("Metadata cache pruning failed: %s", error.javaClass.simpleName)
    }
}
