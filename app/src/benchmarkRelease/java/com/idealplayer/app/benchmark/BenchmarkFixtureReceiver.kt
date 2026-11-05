package com.idealplayer.app.benchmark

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.room.withTransaction
import com.idealplayer.app.core.database.ChannelEntity
import com.idealplayer.app.core.database.EpgProgramEntity
import com.idealplayer.app.core.database.IdealPlayerDatabase
import com.idealplayer.app.core.database.PlaylistEntity
import com.idealplayer.app.core.database.MovieEntity
import com.idealplayer.app.core.database.SeriesEntity
import com.idealplayer.app.core.datastore.SettingsDataStore
import com.idealplayer.app.core.model.PlaylistType
import com.idealplayer.app.core.player.PlayerManager
import com.idealplayer.app.core.player.VlcPlayerEngine
import com.idealplayer.app.core.security.SecretEnvelopeCodec
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Installs deterministic, localhost-only data into the benchmark target application. */
@AndroidEntryPoint
class BenchmarkFixtureReceiver : BroadcastReceiver() {
    @Inject lateinit var contentRepository: com.idealplayer.app.data.repository.ContentRepository
    @Inject lateinit var database: IdealPlayerDatabase
    @Inject lateinit var secretCodec: SecretEnvelopeCodec
    @Inject lateinit var playerManager: PlayerManager
    @Inject lateinit var settingsDataStore: SettingsDataStore
    @Inject lateinit var epgRepository: com.idealplayer.app.data.repository.EpgRepository

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in setOf("com.idealplayer.app.benchmark.NAV_PROBE_START",
                "com.idealplayer.app.benchmark.NAV_PROBE_STATUS", "com.idealplayer.app.benchmark.NAV_PROBE_RECREATE")) {
            check(context.packageName == "com.idealplayer.app.r5benchmark")
            check(com.idealplayer.app.BuildConfig.COMPOSITION_METRICS_ENABLED)
            val probe = com.idealplayer.app.core.common.LiveNavigationProbe
            when (intent.action) {
                "com.idealplayer.app.benchmark.NAV_PROBE_START" -> {
                    probe.start(); resultData = "nav_started"
                }
                "com.idealplayer.app.benchmark.NAV_PROBE_RECREATE" -> {
                    check(probe.recreate()); resultData = "nav_recreate_requested"
                }
                else -> {
                    val state = playerManager.state.value
                    val engine = playerManager.getEngine()
                    val uri = (engine as? com.idealplayer.app.core.player.ExoPlayerEngine)
                        ?.getExoPlayer()?.currentMediaItem?.localConfiguration?.uri
                    // Read only the numeric identity of our loopback fixture; never emit a URI.
                    val fixtureNumber = uri?.takeIf { it.host == "127.0.0.1" && it.query == null && it.userInfo == null }
                        ?.path?.let { Regex("^/channel-(\\d+)\\.mp4$").matchEntire(it) }
                        ?.groupValues?.get(1)?.toLongOrNull()
                    val data = probe.snapshot().put("request_id", playerManager.metrics.value.requestId)
                        .put("confirmed", state.isPlaybackConfirmed).put("playing", state.isPlaying)
                        .put("first_frame", state.hasRenderedFirstFrame).put("surface_ready", state.isSurfaceReady)
                        .put("engine", engine?.engineName ?: org.json.JSONObject.NULL)
                        .put("engine_media_id", fixtureNumber?.plus(10_000L) ?: org.json.JSONObject.NULL)
                    java.io.File(context.getExternalFilesDir(null), "live-navigation.json").writeText(data.toString(2))
                    resultData = "nav_saved"
                }
            }
            resultCode = Activity.RESULT_OK
            return
        }
        if (intent.action in setOf("com.idealplayer.app.benchmark.LIVE_METRICS_START",
                "com.idealplayer.app.benchmark.LIVE_METRICS_SAMPLE", "com.idealplayer.app.benchmark.LIVE_METRICS_STOP")) {
            check(context.packageName == "com.idealplayer.app.r5benchmark")
            check(com.idealplayer.app.BuildConfig.COMPOSITION_METRICS_ENABLED)
            val live = com.idealplayer.app.core.common.LiveFocusMetrics
            val composition = com.idealplayer.app.core.common.CompositionMetrics
            if (intent.action == "com.idealplayer.app.benchmark.LIVE_METRICS_START") {
                composition.reset()
                live.start(intent.getStringExtra("phase").orEmpty())
                resultData = "live_started"
            } else {
                java.io.File(context.getExternalFilesDir(null), "live-focus-metrics.json")
                    .writeText(live.snapshot().toString(2))
                if (intent.action == "com.idealplayer.app.benchmark.LIVE_METRICS_STOP") {
                    live.stop(); composition.stop()
                }
                resultData = "live_saved"
            }
            resultCode = Activity.RESULT_OK
            return
        }
        if (intent.action == "com.idealplayer.app.benchmark.HOME_METRICS_START" ||
            intent.action == "com.idealplayer.app.benchmark.HOME_METRICS_SNAPSHOT") {
            check(context.packageName == "com.idealplayer.app.r5benchmark")
            check(com.idealplayer.app.BuildConfig.COMPOSITION_METRICS_ENABLED)
            val metrics = com.idealplayer.app.core.common.HomeFocusMetrics
            if (intent.action == "com.idealplayer.app.benchmark.HOME_METRICS_START") {
                metrics.start(intent.getStringExtra("phase").orEmpty())
                resultData = "home_started"
            } else {
                java.io.File(context.getExternalFilesDir(null), "home-focus-metrics.json")
                    .writeText(metrics.snapshot().toString(2))
                metrics.stop()
                resultData = "home_saved"
            }
            resultCode = Activity.RESULT_OK
            return
        }
        if (intent.action == "com.idealplayer.app.benchmark.ARTWORK_METRICS_START" ||
            intent.action == "com.idealplayer.app.benchmark.ARTWORK_METRICS_SNAPSHOT") {
            check(context.packageName == "com.idealplayer.app.r5benchmark")
            check(com.idealplayer.app.BuildConfig.COMPOSITION_METRICS_ENABLED)
            val metrics = com.idealplayer.app.core.common.ArtworkMetrics
            if (intent.action == "com.idealplayer.app.benchmark.ARTWORK_METRICS_START") {
                coil.Coil.imageLoader(context).memoryCache?.clear()
                metrics.reset()
                resultData = "artwork_started"
            } else {
                java.io.File(context.getExternalFilesDir(null), "artwork-metrics.json")
                    .writeText(metrics.snapshot(context).toString(2))
                resultData = "artwork_saved"
            }
            resultCode = Activity.RESULT_OK
            return
        }
        if (intent.action == "com.idealplayer.app.benchmark.GRID_METRICS_START" ||
            intent.action == "com.idealplayer.app.benchmark.GRID_METRICS_SNAPSHOT") {
            check(context.packageName == "com.idealplayer.app.r5benchmark")
            check(com.idealplayer.app.BuildConfig.COMPOSITION_METRICS_ENABLED)
            val metrics = com.idealplayer.app.core.common.CompositionMetrics
            if (intent.action == "com.idealplayer.app.benchmark.GRID_METRICS_START") {
                metrics.reset()
                resultData = "grid_started"
            } else {
                val values = metrics.snapshot()
                resultData = "grid:" + listOf("movies", "series").flatMap { screen ->
                    listOf("loaded", "total", "columns").map { values["$screen.grid.$it"] ?: 0L }
                }.joinToString(":")
            }
            resultCode = Activity.RESULT_OK
            return
        }
        if (intent.action == "com.idealplayer.app.benchmark.COMPOSITION_RESET" ||
            intent.action == "com.idealplayer.app.benchmark.COMPOSITION_SNAPSHOT"
        ) {
            check(context.packageName == "com.idealplayer.app.r5benchmark")
            check(com.idealplayer.app.BuildConfig.COMPOSITION_METRICS_ENABLED)
            if (intent.action == "com.idealplayer.app.benchmark.COMPOSITION_RESET") {
                CompositionMeasurement.start(playerManager)
                resultData = "composition_reset"
            } else {
                val report = org.json.JSONObject(com.idealplayer.app.core.common.CompositionMetrics.snapshot())
                    .put("confirmed", playerManager.state.value.isPlaybackConfirmed)
                    .put("playing", playerManager.state.value.isPlaying)
                    .put("engine", playerManager.getEngine()?.engineName.orEmpty())
                java.io.File(context.getExternalFilesDir(null), "composition-metrics.json")
                    .writeText(report.toString(2))
                CompositionMeasurement.stop()
                resultData = "composition_saved"
            }
            resultCode = Activity.RESULT_OK
            return
        }
        if (intent.action == "com.idealplayer.app.benchmark.R5_PLAYBACK") {
            val metrics = playerManager.metrics.value
            resultCode = Activity.RESULT_OK
            resultData = "r5:${metrics.requestId}:${metrics.firstFrameAfterMs ?: -1}:${metrics.confirmedAfterMs ?: -1}"
            return
        }
        if (intent.action == "com.idealplayer.app.benchmark.R5_CATALOG") {
            check(context.packageName == "com.idealplayer.app.r5benchmark")
            val pending = goAsync()
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                try {
                    val report = measureR5Catalog(database, contentRepository, secretCodec)
                    java.io.File(context.getExternalFilesDir(null), "r5-catalog.json").writeText(report.toString(2))
                    pending.resultCode = Activity.RESULT_OK
                    pending.resultData = "r5_complete"
                } catch (error: Exception) {
                    pending.resultData = "r5_failed:${error.javaClass.simpleName}"
                } finally { pending.finish() }
            }
            return
        }
        if (intent.action == ACTION_PLAYBACK_STATUS) {
            reportPlaybackStatus()
            return
        }
        if (intent.action != ACTION_SETUP && intent.action != ACTION_GRID_SETUP && intent.action != ACTION_ARTWORK_SETUP && intent.action != ACTION_HOME_SETUP && intent.action != ACTION_PROFILE_SETUP && intent.action != ACTION_FIXTURE_STATUS && intent.action != ACTION_EPG_ADVANCE) return

        val pendingResult = goAsync()
        val mediaPort = intent.getIntExtra(EXTRA_MEDIA_PORT, 0)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            var stage = "validate_port"
            try {
                if (intent.action == ACTION_EPG_ADVANCE) {
                    stage = "synthetic_epg_refresh"
                    check(context.packageName == "com.idealplayer.app.r5benchmark")
                    val active = database.playlistDao().getActive()
                    check(active?.id == PLAYLIST_ID && active.name == "Synthetic TV Benchmark")
                    val owner = epgRepository.captureOwner(PLAYLIST_ID) ?: error("Fixture owner missing")
                    val ids = (1..CHANNEL_COUNT).map { "benchmark-channel-$it" }
                    val current = database.epgDao().getCurrentProgramsForIds(PLAYLIST_ID, ids)
                    check(current.size == CHANNEL_COUNT)
                    val saved = epgRepository.savePrograms(current.map {
                        it.copy(id = 0, title = "Refreshed · ${it.channelId}")
                    }, owner)
                    check(saved is com.idealplayer.app.core.model.EpgSyncResult.Success)
                    pendingResult.resultData = "epg_refreshed"
                } else if (intent.action == ACTION_FIXTURE_STATUS) {
                    stage = "fixture_status"
                    pendingResult.resultData = fixtureStatus()
                } else {
                    if (intent.action == ACTION_HOME_SETUP) {
                        check(context.packageName == "com.idealplayer.app.r5benchmark")
                        check(com.idealplayer.app.BuildConfig.COMPOSITION_METRICS_ENABLED)
                    }
                    val artworkPort = if (intent.action == ACTION_ARTWORK_SETUP) {
                        check(context.packageName == "com.idealplayer.app.r5benchmark")
                        check(com.idealplayer.app.BuildConfig.COMPOSITION_METRICS_ENABLED)
                        intent.getIntExtra("artworkPort", 0).also { require(it in 1..65_535) }
                    } else null
                    if (intent.action == ACTION_GRID_SETUP || intent.action == ACTION_PROFILE_SETUP) check(context.packageName == "com.idealplayer.app.r5benchmark")
                    require(mediaPort in 1..65_535)
                    intent.getStringExtra("engine")?.let { engine ->
                        require(engine == "EXOPLAYER" || engine == "VLC")
                        settingsDataStore.updatePlayerEngine(engine)
                        settingsDataStore.updateAutoPlayerFallback(false)
                    }
                    seedFixture(mediaPort) { stage = it }
                    if (intent.action == ACTION_GRID_SETUP || intent.action == ACTION_ARTWORK_SETUP || intent.action == ACTION_HOME_SETUP || intent.action == ACTION_PROFILE_SETUP) {
                        stage = "synthetic_grid"
                        check(context.packageName == "com.idealplayer.app.r5benchmark")
                        seedGridFixture(mediaPort, artworkPort)
                    }
                    if (intent.action == ACTION_HOME_SETUP || intent.action == ACTION_PROFILE_SETUP) {
                        stage = "synthetic_home_history"
                        seedHomeHistory(mediaPort)
                    }
                    if (intent.action == ACTION_PROFILE_SETUP) seedProfileDetails(mediaPort)
                    pendingResult.resultData = RESULT_SEEDED
                }
                pendingResult.resultCode = Activity.RESULT_OK
            } catch (error: Exception) {
                // Only fixed stage names and exception types: never messages, paths or secrets.
                val causeTypes = generateSequence<Throwable>(error) { it.cause }
                    .take(4).joinToString(",") { it.javaClass.simpleName }
                pendingResult.resultCode = Activity.RESULT_CANCELED
                pendingResult.resultData = "$RESULT_FAILED:$stage:$causeTypes"
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun reportPlaybackStatus() {
        val state = playerManager.state.value
        val metrics = playerManager.metrics.value
        resultCode = if (state.isPlaybackConfirmed) Activity.RESULT_OK else Activity.RESULT_CANCELED
        resultData = if (state.isPlaybackConfirmed) {
            "$RESULT_CONFIRMED:${metrics.requestId}:${state.currentPosition.coerceAtLeast(0L)}:" +
                "${state.duration.coerceAtLeast(0L)}:${state.isSeekable}:${state.isPlaying}"
        } else {
            "$RESULT_PENDING:${metrics.requestId}:${state.currentPosition.coerceAtLeast(0L)}:" +
                "${state.duration.coerceAtLeast(0L)}:${state.isSeekable}:${state.isPlaying}"
        }
        val engine = playerManager.getEngine()
        resultData += ":${engine?.engineName.orEmpty()}:${(engine as? VlcPlayerEngine)?.surfaceAttachmentCount ?: 0}"
    }

    private fun fixtureStatus(): String {
        val counts = listOf("playlists", "channels", "epg_programs").map { table ->
            database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use { cursor ->
                check(cursor.moveToFirst())
                cursor.getLong(0)
            }
        }
        return "fixture:${counts.joinToString(":")}"
    }

    private suspend fun seedFixture(mediaPort: Int, onStage: (String) -> Unit) {
        // Keep device journeys deterministic without changing production defaults. The fixture is
        // compiled only into benchmarkRelease, never the Play release artifact.
        onStage("settings")
        settingsDataStore.updateStartFullscreenLive(false)
        settingsDataStore.updateControllerAutoHide(BENCHMARK_CONTROLLER_AUTO_HIDE_MS)
        val now = System.currentTimeMillis()
        val guideStart = (now / GUIDE_SLOT_MS) * GUIDE_SLOT_MS - GUIDE_SLOT_MS
        onStage("encrypt_channels")
        val channels = (0 until CHANNEL_COUNT).map { index ->
            val channelNumber = index + 1
            ChannelEntity(
                id = FIRST_CHANNEL_ID + index,
                playlistId = PLAYLIST_ID,
                streamId = channelNumber,
                name = "Benchmark Channel ${channelNumber.toString().padStart(2, '0')}",
                // Keep the measured zap path inside one realistically sized channel group.
                // Production navigation intentionally stops at a group boundary.
                groupTitle = "Benchmark Group ${index / CHANNELS_PER_GROUP + 1}",
                streamUrl = secretCodec.encrypt(
                    "http://127.0.0.1:$mediaPort/channel-$channelNumber.mp4"
                ),
                epgChannelId = "benchmark-channel-$channelNumber",
                lastWatched = now - index * 1_000L,
                sortOrder = index
            )
        }
        val programs = channels.flatMap { channel ->
            (0 until PROGRAM_SLOTS).map { slot ->
                val start = guideStart + slot * GUIDE_SLOT_MS
                EpgProgramEntity(
                    playlistId = PLAYLIST_ID,
                    channelId = channel.epgChannelId,
                    title = "Program ${slot + 1} · ${channel.name}",
                    description = "Synthetic benchmark schedule",
                    startTime = start,
                    endTime = start + GUIDE_SLOT_MS,
                    genre = "Benchmark"
                )
            }
        }

        // Clear first so a prior manual provider never becomes part of benchmark results.
        onStage("clear_database")
        database.clearAllTables()
        onStage("insert_database")
        database.withTransaction {
            database.playlistDao().insert(
                PlaylistEntity(
                    id = PLAYLIST_ID,
                    name = "Synthetic TV Benchmark",
                    type = PlaylistType.M3U_URL.name,
                    lastUpdated = now,
                    lastUsed = now,
                    isActive = true,
                    channelCount = channels.size
                )
            )
            database.channelDao().insertAll(channels)
            database.epgDao().insertAll(programs)
        }
    }

    private suspend fun seedHomeHistory(mediaPort: Int) {
        settingsDataStore.updateContinueWatching(true)
        settingsDataStore.updateRememberLastChannel(true)
        val media = secretCodec.encrypt("http://127.0.0.1:$mediaPort/synthetic-home.mp4")
        val poster = "android.resource://com.idealplayer.app.r5benchmark/${com.idealplayer.app.R.drawable.a2_artwork_city}"
        val now = System.currentTimeMillis()
        database.withTransaction {
            (1..16).forEach { index ->
                database.watchHistoryDao().insert(com.idealplayer.app.core.database.WatchHistoryEntity(
                    id = 50_000L + index, contentId = 30_000L + index, contentType = "MOVIE",
                    title = "Home Resume ${index.toString().padStart(2, '0')}", posterUrl = poster,
                    streamUrl = media, position = 30_000L, totalDuration = 300_000L, progress = 0.1f,
                    timestamp = now - index * 1_000L
                ))
            }
        }
    }

    private suspend fun seedGridFixture(mediaPort: Int, artworkPort: Int? = null) {
        // Local app artwork avoids metadata/backfill/network dependencies in focus measurements.
        val poster = "android.resource://com.idealplayer.app.r5benchmark/${com.idealplayer.app.R.drawable.a2_artwork_city}"
        fun artwork(kind: String, index: Int): String = if (artworkPort == null) poster else
            "http://127.0.0.1:$artworkPort/artwork/$kind/$index"
        val media = secretCodec.encrypt("http://127.0.0.1:$mediaPort/synthetic-grid.mp4")
        val movies = (1..1_020).map { index ->
            val short = index > 1_003
            val number = if (short) index - 1_003 else index
            MovieEntity(id = 30_000L + index, playlistId = PLAYLIST_ID, streamId = index,
                name = "Grid ${if (short) "Short " else ""}Movie ${number.toString().padStart(4, '0')}",
                posterUrl = artwork("movie", index), streamUrl = media, categoryName = if (short) "Grid Short" else "Grid Alpha",
                year = 2026, addedAt = index.toLong(), sourceOrder = index)
        }
        val series = (1..1_020).map { index ->
            val short = index > 1_003
            val number = if (short) index - 1_003 else index
            SeriesEntity(id = 40_000L + index, playlistId = PLAYLIST_ID, seriesId = index,
                name = "Grid ${if (short) "Short " else ""}Series ${number.toString().padStart(4, '0')}",
                posterUrl = artwork("series", index), categoryName = if (short) "Grid Short" else "Grid Alpha",
                year = 2026, addedAt = index.toLong(), sourceOrder = index)
        }
        database.withTransaction {
            movies.chunked(500).forEach { database.movieDao().insertAll(it) }
            series.chunked(500).forEach { database.seriesDao().insertAll(it) }
        }
    }

    /** Complete local metadata prevents external lookups during deterministic detail journeys. */
    private suspend fun seedProfileDetails(mediaPort: Int) {
        val poster = "android.resource://com.idealplayer.app.r5benchmark/${com.idealplayer.app.R.drawable.a2_artwork_city}"
        val movie = requireNotNull(database.movieDao().getById(30_001L)).copy(
            backdropUrl = poster, genre = "Synthetic, Fixture", plot = "Synthetic fixture plot",
            cast = "Synthetic cast", duration = 300, tmdbId = 1
        )
        val series = requireNotNull(database.seriesDao().getById(40_001L)).copy(
            backdropUrl = poster, genre = "Synthetic, Fixture", plot = "Synthetic fixture plot",
            cast = "Synthetic cast", tmdbId = 2, seasonCount = 2, episodeCount = 4,
            episodesRefreshedAt = System.currentTimeMillis()
        )
        database.withTransaction {
            database.movieDao().insertAll(listOf(movie))
            database.seriesDao().insertAll(listOf(series))
            database.episodeDao().insertAll((1..4).map { index ->
                com.idealplayer.app.core.database.EpisodeEntity(
                    id = 60_000L + index, seriesId = series.id, sourceEpisodeId = "synthetic-$index",
                    seasonNumber = (index - 1) / 2 + 1, episodeNumber = (index - 1) % 2 + 1,
                    name = "Synthetic episode $index", posterUrl = poster, duration = 300,
                    streamUrl = secretCodec.encrypt("http://127.0.0.1:$mediaPort/synthetic-episode-$index.mp4")
                )
            })
            for (language in listOf("tr-TR", "en-US")) {
                for ((title, type, id) in listOf(Triple(movie.name, "MOVIE:v2", 1), Triple(series.name, "SERIES:v2", 2))) {
                    database.metadataCacheDao().insert(com.idealplayer.app.core.database.MetadataCacheEntity(
                        title = com.idealplayer.app.core.common.StringUtils.normalizeTitle(title), year = 2026,
                        language = language, contentType = type, tmdbId = id, posterUrl = poster,
                        backdropUrl = poster, overview = "Synthetic fixture plot", genre = "Synthetic, Fixture",
                        cast = "Synthetic cast", runtime = 300, cachedAt = System.currentTimeMillis()
                    ))
                }
            }
        }
    }

    private companion object {
        const val ACTION_SETUP = "com.idealplayer.app.benchmark.SETUP"
        const val ACTION_FIXTURE_STATUS = "com.idealplayer.app.benchmark.FIXTURE_STATUS"
        const val ACTION_PLAYBACK_STATUS = "com.idealplayer.app.benchmark.PLAYBACK_STATUS"
        const val ACTION_EPG_ADVANCE = "com.idealplayer.app.benchmark.EPG_ADVANCE"
        const val ACTION_GRID_SETUP = "com.idealplayer.app.benchmark.GRID_SETUP"
        const val ACTION_ARTWORK_SETUP = "com.idealplayer.app.benchmark.ARTWORK_SETUP"
        const val ACTION_HOME_SETUP = "com.idealplayer.app.benchmark.HOME_SETUP"
        const val ACTION_PROFILE_SETUP = "com.idealplayer.app.benchmark.PROFILE_SETUP"
        const val EXTRA_MEDIA_PORT = "mediaPort"
        const val RESULT_SEEDED = "seeded"
        const val RESULT_FAILED = "failed"
        const val RESULT_CONFIRMED = "confirmed"
        const val RESULT_PENDING = "pending"
        const val PLAYLIST_ID = 9_001L
        const val FIRST_CHANNEL_ID = 10_001L
        const val CHANNEL_COUNT = 180
        const val CHANNELS_PER_GROUP = 90
        const val PROGRAM_SLOTS = 16
        const val GUIDE_SLOT_MS = 30L * 60L * 1_000L
        const val BENCHMARK_CONTROLLER_AUTO_HIDE_MS = 60_000L
    }
}
