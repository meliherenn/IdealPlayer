package com.idealplayer.app.core.tv

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import com.idealplayer.app.core.common.rethrowIfCancellation
import com.idealplayer.app.core.model.ContentType
import com.idealplayer.app.core.model.Episode
import com.idealplayer.app.core.model.Movie
import com.idealplayer.app.core.model.Series
import com.idealplayer.app.ui.navigation.Routes
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

/** What a progress checkpoint means for the Watch Next row (Android TV app developer rules). */
internal enum class WatchNextAction { SKIP, CONTINUE, FINISHED }

private const val TWO_MINUTES_MS = 2 * 60_000L
private const val THREE_MINUTES_MS = 3 * 60_000L

/** Movies: started after 2 min or 3 % (earlier wins); finished in the last 3 min / 5 %. */
internal fun movieWatchNextAction(positionMs: Long, durationMs: Long): WatchNextAction {
    if (durationMs <= 0L || positionMs <= 0L) return WatchNextAction.SKIP
    val remaining = durationMs - positionMs
    if (remaining <= maxOf(THREE_MINUTES_MS, durationMs / 20)) return WatchNextAction.FINISHED
    val started = positionMs >= minOf(TWO_MINUTES_MS, durationMs * 3 / 100)
    return if (started) WatchNextAction.CONTINUE else WatchNextAction.SKIP
}

/** Episodes: started after 2 min; finished when less than 3 min remain. */
internal fun episodeWatchNextAction(positionMs: Long, durationMs: Long): WatchNextAction {
    if (durationMs <= 0L || positionMs <= 0L) return WatchNextAction.SKIP
    if (durationMs - positionMs < THREE_MINUTES_MS) return WatchNextAction.FINISHED
    return if (positionMs >= TWO_MINUTES_MS) WatchNextAction.CONTINUE else WatchNextAction.SKIP
}

/** Poster URLs reach the system launcher; never hand it one that carries provider credentials. */
internal fun launcherSafeArtwork(url: String): Uri? {
    val trimmed = url.trim()
    if (!trimmed.startsWith("https://", ignoreCase = true) && !trimmed.startsWith("http://", ignoreCase = true)) return null
    val lower = trimmed.lowercase(java.util.Locale.ROOT)
    if (SENSITIVE_URL_MARKERS.any(lower::contains)) return null
    return runCatching { Uri.parse(trimmed) }.getOrNull()?.takeIf { it.userInfo.isNullOrEmpty() }
}

private val SENSITIVE_URL_MARKERS = listOf("password=", "username=", "token=", "/live/", "/movie/", "/series/")

/** One Watch Next row entry per movie and per series (the rules forbid two episodes of a series). */
internal fun watchNextKey(type: ContentType, id: Long): String = "idealplayer:${type.name.lowercase(java.util.Locale.ROOT)}:$id"

/**
 * Publishes unfinished movies/episodes to the Android TV home screen "Watch Next" row and removes
 * finished ones. Every operation is best effort: devices without TvProvider (phones, some
 * launchers) simply do nothing. Google TV shows the row ("Continue watching") only for apps Google
 * has approved; classic Android TV launchers show it for every app.
 */
// The public WatchNextProgram.Builder inherits its setters from tvprovider's @RestrictTo base
// builders, which lint reports as RestrictedApi although this is the documented usage.
@SuppressLint("RestrictedApi")
@Singleton
class WatchNextPublisher @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val mutex = Mutex()
    private val lastPublished = ConcurrentHashMap<String, Pair<Long, WatchNextAction>>()

    private val supported: Boolean by lazy {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }

    suspend fun onMovieProgress(movie: Movie, positionMs: Long, durationMs: Long) {
        val key = watchNextKey(ContentType.MOVIE, movie.id)
        when (movieWatchNextAction(positionMs, durationMs)) {
            WatchNextAction.SKIP -> Unit
            WatchNextAction.FINISHED -> remove(key)
            WatchNextAction.CONTINUE -> if (shouldWrite(key, positionMs, WatchNextAction.CONTINUE)) {
                upsert(key) {
                    setType(TvContractCompat.WatchNextPrograms.TYPE_MOVIE)
                        .setWatchNextType(TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
                        .setTitle(movie.name)
                        .setDescription(movie.plot.take(MAX_DESCRIPTION))
                        .setLastPlaybackPositionMillis(positionMs.toIntClamped())
                        .setDurationMillis(durationMs.toIntClamped())
                        .setPosterArt(movie.posterUrl.ifBlank { movie.backdropUrl })
                        .setIntent(detailIntent(movie.id, ContentType.MOVIE))
                }
            }
        }
    }

    /**
     * [nextEpisode] is the following episode when one is available; a finished episode then
     * becomes a "next episode" card instead of disappearing.
     */
    suspend fun onEpisodeProgress(
        series: Series,
        episode: Episode,
        positionMs: Long,
        durationMs: Long,
        nextEpisode: Episode?
    ) {
        val key = watchNextKey(ContentType.SERIES, series.id)
        when (episodeWatchNextAction(positionMs, durationMs)) {
            WatchNextAction.SKIP -> Unit
            WatchNextAction.CONTINUE -> if (shouldWrite(key, positionMs, WatchNextAction.CONTINUE)) {
                upsert(key) {
                    episodeCard(series, episode)
                        .setWatchNextType(TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
                        .setLastPlaybackPositionMillis(positionMs.toIntClamped())
                        .setDurationMillis(durationMs.toIntClamped())
                }
            }
            WatchNextAction.FINISHED -> if (nextEpisode == null) {
                remove(key)
            } else if (shouldWrite(key, nextEpisode.id, WatchNextAction.FINISHED)) {
                upsert(key) {
                    episodeCard(series, nextEpisode)
                        .setWatchNextType(TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT)
                        .setLastPlaybackPositionMillis(0)
                        .apply { nextEpisode.duration.takeIf { it > 0 }?.let { setDurationMillis(it * 1000) } }
                }
            }
        }
    }

    /** Removes every entry this app published (parental lock enabled, feature turned off, ...). */
    suspend fun removeAll() {
        if (!supported) return
        mutex.withLock {
            lastPublished.clear()
            withProvider { ownPrograms().forEach { (id, _) -> delete(id) } }
        }
    }

    /** Drops entries whose content no longer exists (playlist removed or catalog changed). */
    suspend fun retainOnly(isAvailable: suspend (ContentType, Long) -> Boolean) {
        if (!supported) return
        mutex.withLock {
            withProvider {
                ownPrograms().forEach { (programId, key) ->
                    val (type, id) = parseKey(key) ?: return@forEach
                    if (!isAvailable(type, id)) {
                        delete(programId)
                        lastPublished.remove(key)
                    }
                }
            }
        }
    }

    // ── internals ──

    /** Periodic checkpoints arrive every few seconds; rewrite a card only when it really moved. */
    private fun shouldWrite(key: String, marker: Long, action: WatchNextAction): Boolean {
        val previous = lastPublished[key]
        val changed = previous == null || previous.second != action ||
            (action == WatchNextAction.CONTINUE && kotlin.math.abs(previous.first - marker) >= MIN_POSITION_DELTA_MS) ||
            (action == WatchNextAction.FINISHED && previous.first != marker)
        if (changed) lastPublished[key] = marker to action
        return changed
    }

    private fun WatchNextProgram.Builder.episodeCard(series: Series, episode: Episode): WatchNextProgram.Builder =
        setType(TvContractCompat.WatchNextPrograms.TYPE_TV_EPISODE)
            .setTitle(series.name)
            .setEpisodeTitle(episode.name)
            .setSeasonNumber(episode.seasonNumber)
            .setEpisodeNumber(episode.episodeNumber)
            .setDescription(episode.plot.ifBlank { series.plot }.take(MAX_DESCRIPTION))
            .setPosterArt(series.posterUrl.ifBlank { episode.posterUrl })
            .setIntent(detailIntent(series.id, ContentType.SERIES))

    private fun WatchNextProgram.Builder.setPosterArt(url: String): WatchNextProgram.Builder = apply {
        launcherSafeArtwork(url)?.let {
            setPosterArtUri(it)
            setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_MOVIE_POSTER)
        }
    }

    private fun detailIntent(id: Long, type: ContentType): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(Routes.detailDeepLink(id, type.name)))
            .setPackage(context.packageName)

    private suspend fun upsert(key: String, configure: WatchNextProgram.Builder.() -> WatchNextProgram.Builder) {
        if (!supported) return
        mutex.withLock {
            withProvider {
                val builder = WatchNextProgram.Builder()
                    .configure()
                    .setInternalProviderId(key)
                    .setContentId(key)
                    .setLastEngagementTimeUtcMillis(System.currentTimeMillis())
                val existing = ownPrograms().filter { it.second == key }
                val browsable = existing.firstOrNull { (id, _) -> isBrowsable(id) }
                // A card the user removed from the row is not resurrected in place; this is a new
                // interaction, so it is inserted again as a fresh entry.
                existing.filter { it != browsable }.forEach { (id, _) -> delete(id) }
                val values = builder.build().toContentValues()
                if (browsable != null) {
                    context.contentResolver.update(TvContractCompat.buildWatchNextProgramUri(browsable.first), values, null, null)
                } else {
                    context.contentResolver.insert(TvContractCompat.WatchNextPrograms.CONTENT_URI, values)
                }
            }
        }
    }

    private suspend fun remove(key: String) {
        if (!supported) return
        mutex.withLock {
            lastPublished.remove(key)
            withProvider { ownPrograms().filter { it.second == key }.forEach { (id, _) -> delete(id) } }
        }
    }

    /** (watch next program id, internal provider id) for every row this app owns. */
    private fun ownPrograms(): List<Pair<Long, String>> {
        val result = mutableListOf<Pair<Long, String>>()
        context.contentResolver.query(
            TvContractCompat.WatchNextPrograms.CONTENT_URI,
            arrayOf(TvContractCompat.WatchNextPrograms._ID, TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID),
            null, null, null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val key = cursor.getString(1) ?: continue
                if (key.startsWith(KEY_PREFIX)) result += cursor.getLong(0) to key
            }
        }
        return result
    }

    private fun isBrowsable(programId: Long): Boolean =
        context.contentResolver.query(
            TvContractCompat.buildWatchNextProgramUri(programId),
            arrayOf(TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE),
            null, null, null
        )?.use { cursor -> cursor.moveToFirst() && cursor.getInt(0) == 1 } ?: false

    private fun delete(programId: Long) {
        context.contentResolver.delete(TvContractCompat.buildWatchNextProgramUri(programId), null, null)
    }

    private suspend fun withProvider(block: suspend () -> Unit) = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: Exception) {
            e.rethrowIfCancellation()
            // Missing TvProvider, launcher without Watch Next support or a revoked permission.
            Timber.w("Watch Next update skipped: %s", e.javaClass.simpleName)
        }
    }

    private fun parseKey(key: String): Pair<ContentType, Long>? {
        val parts = key.removePrefix(KEY_PREFIX).split(':')
        if (parts.size != 2) return null
        val type = ContentType.entries.firstOrNull { it.name.equals(parts[0], ignoreCase = true) } ?: return null
        return parts[1].toLongOrNull()?.let { type to it }
    }

    private fun Long.toIntClamped(): Int = coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

    private companion object {
        const val KEY_PREFIX = "idealplayer:"
        const val MAX_DESCRIPTION = 500
        const val MIN_POSITION_DELTA_MS = 60_000L
    }
}
