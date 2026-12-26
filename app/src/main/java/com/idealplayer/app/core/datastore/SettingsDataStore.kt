package com.idealplayer.app.core.datastore

import com.idealplayer.app.core.common.retryOnStorageError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.idealplayer.app.core.common.Constants
import com.idealplayer.app.core.security.SecretEnvelopeCodec

import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "idealplayer_settings")

data class AppSettings(
    // App General
    val appLanguage: String = "system",
    val playerEngine: String = "EXOPLAYER",


    val seekForwardMs: Long = Constants.DEFAULT_SEEK_FORWARD_MS,
    val seekBackwardMs: Long = Constants.DEFAULT_SEEK_BACKWARD_MS,
    val aspectRatio: String = "FIT",
    val defaultPlaybackSpeed: Float = 1f,
    val autoResumePlayback: Boolean = true,
    val continueWatching: Boolean = true,
    val autoPlayNextEpisode: Boolean = true,
    val controllerAutoHideMs: Long = Constants.CONTROLLER_AUTO_HIDE_MS,

    // Audio & Subtitle
    val defaultSubtitleLanguage: String = "system",
    val defaultAudioLanguage: String = "system",
    val autoEnableSubtitles: Boolean = false,
    val subtitleSize: Int = 18,
    val subtitleColor: Long = 0xFFFFFFFF,
    val subtitleBackground: Long = 0x80000000,
    val rememberTrackPerContent: Boolean = false,

    // Video Quality
    val videoQualityMode: String = "AUTO",
    val defaultDisplayMode: String = "FIT",
    val preferHwDecoding: Boolean = true,
    val allowQualityFallback: Boolean = true,
    val autoPlayerFallback: Boolean = true,
    val frameRateMatchingMode: String = "AUTO",
    val hardwareAcceleration: Int = 1,
    val bufferDurationMs: Int = Constants.DEFAULT_BUFFER_MS,

    // Live TV
    val liveLatencyMode: String = "BALANCED",
    val preferredLiveStreamFormat: String = "AUTO",
    /** How catch-up start times are written into provider URLs (see CatchupTimeMode). */
    val catchupTimeMode: String = "UTC",
    /** Manual offset from UTC in minutes, used when [catchupTimeMode] is MANUAL. */
    val catchupOffsetMinutes: Int = 0,
    /** Publish unfinished movies/episodes to the Android TV home screen "Watch Next" row. */
    val watchNextEnabled: Boolean = true,
    val liveReconnectOnFailure: Boolean = true,
    val rememberLastChannel: Boolean = true,
    val startFullscreenLive: Boolean = true,

    // Playlist
    val openLastPlaylist: Boolean = false,
    val lastPlaylistId: Long = -1,

    // Quality per channel (legacy)
    val rememberQualityPerChannel: Boolean = false,

    // EPG
    val epgUrl: String = "",
    val epgOwnerPlaylistId: Long = 0,
    val epgLastSync: Long = 0L,
    val epgAutoSync: Boolean = true
)

@Singleton
class SettingsDataStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val secretCodec: SecretEnvelopeCodec
) {
    private val store = context.dataStore

    private object Keys {
        // App General
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val PLAYER_ENGINE = stringPreferencesKey("player_engine")


        val SEEK_FORWARD = longPreferencesKey("seek_forward_ms")
        val SEEK_BACKWARD = longPreferencesKey("seek_backward_ms")
        val ASPECT_RATIO = stringPreferencesKey("aspect_ratio")
        val DEFAULT_PLAYBACK_SPEED = floatPreferencesKey("default_playback_speed")
        val AUTO_RESUME = booleanPreferencesKey("auto_resume_playback")
        val CONTINUE_WATCHING = booleanPreferencesKey("continue_watching")
        val AUTO_PLAY_NEXT = booleanPreferencesKey("auto_play_next")
        val CONTROLLER_AUTO_HIDE = longPreferencesKey("controller_auto_hide_ms")

        // Audio & Subtitle
        val SUBTITLE_LANG = stringPreferencesKey("subtitle_language")
        val AUDIO_LANG = stringPreferencesKey("audio_language")
        val AUTO_ENABLE_SUBTITLES = booleanPreferencesKey("auto_enable_subtitles")
        val SUBTITLE_SIZE = intPreferencesKey("subtitle_size")
        val SUBTITLE_COLOR = longPreferencesKey("subtitle_color")
        val SUBTITLE_BG = longPreferencesKey("subtitle_background")
        val REMEMBER_TRACK_PER_CONTENT = booleanPreferencesKey("remember_track_per_content")

        // Video Quality
        val VIDEO_QUALITY_MODE = stringPreferencesKey("video_quality_mode")
        val DEFAULT_DISPLAY_MODE = stringPreferencesKey("default_display_mode")
        val PREFER_HW_DECODING = booleanPreferencesKey("prefer_hw_decoding")
        val ALLOW_QUALITY_FALLBACK = booleanPreferencesKey("allow_quality_fallback")
        val AUTO_PLAYER_FALLBACK = booleanPreferencesKey("auto_player_fallback")
        val FRAME_RATE_MATCHING_MODE = stringPreferencesKey("frame_rate_matching_mode")
        val PLAYBACK_ENGINE_PROFILES = stringSetPreferencesKey("playback_engine_profiles")
        val HW_ACCEL = intPreferencesKey("hw_acceleration")
        val BUFFER_DURATION = intPreferencesKey("buffer_duration_ms")

        // Live TV
        val LIVE_LATENCY_MODE = stringPreferencesKey("live_latency_mode")
        val PREFERRED_LIVE_STREAM_FORMAT = stringPreferencesKey("preferred_live_stream_format")
        val CATCHUP_TIME_MODE = stringPreferencesKey("catchup_time_mode")
        val CATCHUP_OFFSET_MINUTES = intPreferencesKey("catchup_offset_minutes")
        val WATCH_NEXT_ENABLED = booleanPreferencesKey("watch_next_enabled")
        val LIVE_RECONNECT = booleanPreferencesKey("live_reconnect_on_failure")
        val REMEMBER_LAST_CHANNEL = booleanPreferencesKey("remember_last_channel")
        val START_FULLSCREEN_LIVE = booleanPreferencesKey("start_fullscreen_live")

        // Playlist
        val OPEN_LAST_PLAYLIST = booleanPreferencesKey("open_last_playlist")
        val LAST_PLAYLIST_ID = longPreferencesKey("last_playlist_id")
        val REMEMBER_QUALITY = booleanPreferencesKey("remember_quality_per_channel")

        // EPG
        val EPG_URL = stringPreferencesKey("epg_url")
        val EPG_OWNER_PLAYLIST_ID = longPreferencesKey("epg_owner_playlist_id")
        val SECRET_MIGRATION_VERSION = intPreferencesKey("secret_migration_version")
        val EPG_LAST_SYNC = longPreferencesKey("epg_last_sync")
        val EPG_AUTO_SYNC = booleanPreferencesKey("epg_auto_sync")
        val EPG_DISCOVERY_NEGATIVE_CACHE = stringSetPreferencesKey("epg_discovery_negative_cache")
    }

    val secretMigrationVersion: Flow<Int> = store.data.map { it[Keys.SECRET_MIGRATION_VERSION] ?: 0 }

    suspend fun migrateLegacySecrets(version: Int) {
        store.edit { prefs ->
            val old = prefs[Keys.EPG_URL].orEmpty()
            val secured = secretCodec.encrypt(old)
            if (secured != old) prefs[Keys.EPG_URL] = secured
            prefs[Keys.SECRET_MIGRATION_VERSION] = version
        }
    }

    val settings: Flow<AppSettings> = store.data.retryOnStorageError().map { prefs ->
        AppSettings(
            appLanguage = prefs[Keys.APP_LANGUAGE] ?: "system",
            playerEngine = prefs[Keys.PLAYER_ENGINE] ?: "EXOPLAYER",

            seekForwardMs = prefs[Keys.SEEK_FORWARD] ?: Constants.DEFAULT_SEEK_FORWARD_MS,
            seekBackwardMs = prefs[Keys.SEEK_BACKWARD] ?: Constants.DEFAULT_SEEK_BACKWARD_MS,
            aspectRatio = prefs[Keys.ASPECT_RATIO] ?: prefs[Keys.DEFAULT_DISPLAY_MODE] ?: "FIT",
            defaultPlaybackSpeed = prefs[Keys.DEFAULT_PLAYBACK_SPEED] ?: 1f,
            autoResumePlayback = prefs[Keys.AUTO_RESUME] ?: true,
            continueWatching = prefs[Keys.CONTINUE_WATCHING] ?: true,
            autoPlayNextEpisode = prefs[Keys.AUTO_PLAY_NEXT] ?: true,
            controllerAutoHideMs = prefs[Keys.CONTROLLER_AUTO_HIDE] ?: Constants.CONTROLLER_AUTO_HIDE_MS,

            defaultSubtitleLanguage = prefs[Keys.SUBTITLE_LANG] ?: "system",
            defaultAudioLanguage = prefs[Keys.AUDIO_LANG] ?: "system",
            autoEnableSubtitles = prefs[Keys.AUTO_ENABLE_SUBTITLES] ?: false,
            subtitleSize = prefs[Keys.SUBTITLE_SIZE] ?: 18,
            subtitleColor = prefs[Keys.SUBTITLE_COLOR] ?: 0xFFFFFFFF,
            subtitleBackground = prefs[Keys.SUBTITLE_BG] ?: 0x80000000,
            rememberTrackPerContent = prefs[Keys.REMEMBER_TRACK_PER_CONTENT] ?: false,

            videoQualityMode = prefs[Keys.VIDEO_QUALITY_MODE] ?: "AUTO",
            defaultDisplayMode = prefs[Keys.DEFAULT_DISPLAY_MODE] ?: prefs[Keys.ASPECT_RATIO] ?: "FIT",
            preferHwDecoding = prefs[Keys.PREFER_HW_DECODING] ?: true,
            allowQualityFallback = prefs[Keys.ALLOW_QUALITY_FALLBACK] ?: true,
            autoPlayerFallback = prefs[Keys.AUTO_PLAYER_FALLBACK] ?: true,
            frameRateMatchingMode = prefs[Keys.FRAME_RATE_MATCHING_MODE] ?: "AUTO",
            hardwareAcceleration = prefs[Keys.HW_ACCEL] ?: 1,
            bufferDurationMs = prefs[Keys.BUFFER_DURATION] ?: Constants.DEFAULT_BUFFER_MS,

            liveLatencyMode = prefs[Keys.LIVE_LATENCY_MODE] ?: "BALANCED",
            preferredLiveStreamFormat = prefs[Keys.PREFERRED_LIVE_STREAM_FORMAT] ?: "AUTO",
            catchupTimeMode = prefs[Keys.CATCHUP_TIME_MODE] ?: "UTC",
            catchupOffsetMinutes = prefs[Keys.CATCHUP_OFFSET_MINUTES] ?: 0,
            watchNextEnabled = prefs[Keys.WATCH_NEXT_ENABLED] ?: true,
            liveReconnectOnFailure = prefs[Keys.LIVE_RECONNECT] ?: true,
            rememberLastChannel = prefs[Keys.REMEMBER_LAST_CHANNEL] ?: true,
            startFullscreenLive = prefs[Keys.START_FULLSCREEN_LIVE] ?: true,

            openLastPlaylist = prefs[Keys.OPEN_LAST_PLAYLIST] ?: false,
            lastPlaylistId = prefs[Keys.LAST_PLAYLIST_ID] ?: -1,
            rememberQualityPerChannel = prefs[Keys.REMEMBER_QUALITY] ?: false,

            epgUrl = secretCodec.decryptOrEmpty(prefs[Keys.EPG_URL].orEmpty()),
            epgOwnerPlaylistId = prefs[Keys.EPG_OWNER_PLAYLIST_ID] ?: 0,
            epgLastSync = prefs[Keys.EPG_LAST_SYNC] ?: 0L,
            epgAutoSync = prefs[Keys.EPG_AUTO_SYNC] ?: true
        )
    }

        .flowOn(Dispatchers.IO)

    // ━━━━━━ App General ━━━━━━
    /**
     * New installs follow the device language. Earlier versions showed Turkish until a language was
     * picked, so an install that already used a list keeps what its owner has been seeing.
     */
    suspend fun initializeAppLanguage() {
        store.edit { prefs ->
            if (Keys.APP_LANGUAGE !in prefs) {
                prefs[Keys.APP_LANGUAGE] = if (Keys.LAST_PLAYLIST_ID in prefs) "tr" else "system"
            }
        }
    }

    suspend fun updateAppLanguage(language: String) { store.edit { it[Keys.APP_LANGUAGE] = language } }
    suspend fun updatePlayerEngine(engine: String) { store.edit { it[Keys.PLAYER_ENGINE] = engine } }


    suspend fun updateSeekForward(ms: Long) { store.edit { it[Keys.SEEK_FORWARD] = ms } }
    suspend fun updateSeekBackward(ms: Long) { store.edit { it[Keys.SEEK_BACKWARD] = ms } }
    suspend fun updateAspectRatio(ratio: String) {
        store.edit {
            it[Keys.ASPECT_RATIO] = ratio
            it[Keys.DEFAULT_DISPLAY_MODE] = ratio.uppercase()
        }
    }
    suspend fun updateDefaultPlaybackSpeed(speed: Float) { store.edit { it[Keys.DEFAULT_PLAYBACK_SPEED] = speed } }
    suspend fun updateAutoResume(enabled: Boolean) { store.edit { it[Keys.AUTO_RESUME] = enabled } }
    suspend fun updateContinueWatching(enabled: Boolean) { store.edit { it[Keys.CONTINUE_WATCHING] = enabled } }
    suspend fun updateAutoPlayNext(enabled: Boolean) { store.edit { it[Keys.AUTO_PLAY_NEXT] = enabled } }
    suspend fun updateControllerAutoHide(ms: Long) { store.edit { it[Keys.CONTROLLER_AUTO_HIDE] = ms } }

    // ━━━━━━ Audio & Subtitle ━━━━━━
    suspend fun updateSubtitleLanguage(lang: String) { store.edit { it[Keys.SUBTITLE_LANG] = lang } }
    suspend fun updateAudioLanguage(lang: String) { store.edit { it[Keys.AUDIO_LANG] = lang } }
    suspend fun updateAutoEnableSubtitles(enabled: Boolean) { store.edit { it[Keys.AUTO_ENABLE_SUBTITLES] = enabled } }
    suspend fun updateSubtitleSize(size: Int) { store.edit { it[Keys.SUBTITLE_SIZE] = size } }
    suspend fun updateRememberTrackPerContent(enabled: Boolean) { store.edit { it[Keys.REMEMBER_TRACK_PER_CONTENT] = enabled } }

    // ━━━━━━ Video Quality ━━━━━━
    suspend fun updateVideoQualityMode(mode: String) { store.edit { it[Keys.VIDEO_QUALITY_MODE] = mode } }
    suspend fun updateDefaultDisplayMode(mode: String) {
        store.edit {
            it[Keys.DEFAULT_DISPLAY_MODE] = mode
            it[Keys.ASPECT_RATIO] = mode
        }
    }
    suspend fun updatePreferHwDecoding(enabled: Boolean) { store.edit { it[Keys.PREFER_HW_DECODING] = enabled } }
    suspend fun updateAllowQualityFallback(enabled: Boolean) { store.edit { it[Keys.ALLOW_QUALITY_FALLBACK] = enabled } }
    suspend fun updateAutoPlayerFallback(enabled: Boolean) { store.edit { it[Keys.AUTO_PLAYER_FALLBACK] = enabled } }
    suspend fun updateFrameRateMatchingMode(mode: String) {
        store.edit { it[Keys.FRAME_RATE_MATCHING_MODE] = mode }
    }
    suspend fun updateBufferDuration(ms: Int) { store.edit { it[Keys.BUFFER_DURATION] = ms } }

    // ━━━━━━ Live TV ━━━━━━
    suspend fun updateLiveLatencyMode(mode: String) { store.edit { it[Keys.LIVE_LATENCY_MODE] = mode } }
    suspend fun updatePreferredLiveStreamFormat(format: String) { store.edit { it[Keys.PREFERRED_LIVE_STREAM_FORMAT] = format } }
    suspend fun updateCatchupTimeMode(mode: String) { store.edit { it[Keys.CATCHUP_TIME_MODE] = mode } }
    suspend fun updateWatchNextEnabled(enabled: Boolean) { store.edit { it[Keys.WATCH_NEXT_ENABLED] = enabled } }
    suspend fun updateCatchupOffsetMinutes(minutes: Int) {
        store.edit { it[Keys.CATCHUP_OFFSET_MINUTES] = minutes.coerceIn(-12 * 60, 14 * 60) }
    }
    suspend fun updateLiveReconnect(enabled: Boolean) { store.edit { it[Keys.LIVE_RECONNECT] = enabled } }
    suspend fun updateRememberLastChannel(enabled: Boolean) { store.edit { it[Keys.REMEMBER_LAST_CHANNEL] = enabled } }
    suspend fun updateStartFullscreenLive(enabled: Boolean) { store.edit { it[Keys.START_FULLSCREEN_LIVE] = enabled } }

    // ━━━━━━ Playlist ━━━━━━
    suspend fun updateOpenLastPlaylist(enabled: Boolean) { store.edit { it[Keys.OPEN_LAST_PLAYLIST] = enabled } }
    suspend fun updateLastPlaylistId(id: Long) { store.edit { it[Keys.LAST_PLAYLIST_ID] = id } }
    suspend fun updateRememberQuality(enabled: Boolean) { store.edit { it[Keys.REMEMBER_QUALITY] = enabled } }

    suspend fun getPlaybackEngineProfile(profileKey: String): String? {
        return resolveActivePlaybackEngineProfile(
            entries = store.data.first()[Keys.PLAYBACK_ENGINE_PROFILES].orEmpty(),
            profileKey = profileKey,
            nowMs = System.currentTimeMillis()
        )
    }

    suspend fun updatePlaybackEngineProfile(profileKey: String, engine: String) {
        updatePlaybackEngineProfile(profileKey = profileKey, engine = engine, reason = null)
    }

    suspend fun updatePlaybackEngineProfile(profileKey: String, engine: String, reason: String?) {
        if (profileKey.isBlank()) return
        val nowMs = System.currentTimeMillis()
        store.edit { preferences ->
            val retained = preferences[Keys.PLAYBACK_ENGINE_PROFILES]
                .orEmpty()
                .asSequence()
                .mapNotNull(::parsePlaybackEngineProfile)
                .filterNot { it.profileKey == profileKey || it.isExpired(nowMs) }
                .sortedByDescending(StoredPlaybackEngineProfile::updatedAt)
                .take(MAX_STORED_PLAYBACK_ENGINE_PROFILES - 1)
                .map(StoredPlaybackEngineProfile::encoded)
                .toMutableSet()
            retained += StoredPlaybackEngineProfile(
                updatedAt = nowMs,
                profileKey = profileKey,
                engine = engine,
                reason = reason?.takeIf(String::isNotBlank)
            ).encoded()
            preferences[Keys.PLAYBACK_ENGINE_PROFILES] = retained
        }
    }

    suspend fun removePlaybackEngineProfile(profileKey: String) {
        store.edit { preferences ->
            preferences[Keys.PLAYBACK_ENGINE_PROFILES] = preferences[Keys.PLAYBACK_ENGINE_PROFILES]
                .orEmpty()
                .mapNotNull(::parsePlaybackEngineProfile)
                .filterNot { it.profileKey == profileKey }
                .map(StoredPlaybackEngineProfile::encoded)
                .toSet()
        }
    }

    suspend fun clearPlaybackEngineProfiles() {
        store.edit { preferences ->
            preferences.remove(Keys.PLAYBACK_ENGINE_PROFILES)
        }
    }

    // ━━━━━━ EPG ━━━━━━
    suspend fun updateEpgUrl(url: String) {
        store.edit { it[Keys.EPG_URL] = secretCodec.encrypt(url) }
    }
    suspend fun updateEpgSource(url: String, playlistId: Long) {
        store.edit {
            it[Keys.EPG_URL] = secretCodec.encrypt(url)
            it[Keys.EPG_OWNER_PLAYLIST_ID] = playlistId
        }
    }
    suspend fun updateEpgLastSync(time: Long) { store.edit { it[Keys.EPG_LAST_SYNC] = time } }
    suspend fun updateEpgAutoSync(enabled: Boolean) { store.edit { it[Keys.EPG_AUTO_SYNC] = enabled } }

    suspend fun getEpgDiscoveryNegativeAttemptAt(playlistId: Long, sourceRevision: Long): Long {
        val entries = store.data.first()[Keys.EPG_DISCOVERY_NEGATIVE_CACHE].orEmpty()
        return findEpgDiscoveryNegativeAttemptAt(entries, playlistId, sourceRevision)
    }

    suspend fun recordEpgDiscoveryNegativeAttempt(
        playlistId: Long,
        sourceRevision: Long,
        attemptedAtMs: Long = System.currentTimeMillis()
    ) {
        if (playlistId <= 0L || attemptedAtMs <= 0L) return
        store.edit { preferences ->
            preferences[Keys.EPG_DISCOVERY_NEGATIVE_CACHE] = upsertEpgDiscoveryNegativeAttempt(
                existing = preferences[Keys.EPG_DISCOVERY_NEGATIVE_CACHE].orEmpty(),
                playlistId = playlistId,
                sourceRevision = sourceRevision,
                attemptedAtMs = attemptedAtMs
            )
        }
    }

    suspend fun clearEpgDiscoveryNegativeAttempt(playlistId: Long) {
        if (playlistId <= 0L) return
        store.edit { preferences ->
            preferences[Keys.EPG_DISCOVERY_NEGATIVE_CACHE] = removeEpgDiscoveryNegativeAttempt(
                existing = preferences[Keys.EPG_DISCOVERY_NEGATIVE_CACHE].orEmpty(),
                playlistId = playlistId
            )
        }
    }

    // ━━━━━━ Bulk clear ━━━━━━
    suspend fun clearWatchHistory() {
        // This is a signal — actual clearing is done in ContentRepository
    }

    suspend fun clearImageCache() {
        // This is a signal — actual clearing is done in the image loader
    }

    private companion object {
        const val MAX_STORED_PLAYBACK_ENGINE_PROFILES = 100
    }
}

internal const val EPG_DISCOVERY_NEGATIVE_CACHE_TTL_MS = 6L * 60L * 60L * 1000L
private const val MAX_EPG_DISCOVERY_NEGATIVE_CACHE_ENTRIES = 32

internal fun isEpgDiscoveryCoolingDown(
    lastNegativeAttemptAtMs: Long,
    nowMs: Long,
    ttlMs: Long = EPG_DISCOVERY_NEGATIVE_CACHE_TTL_MS
): Boolean {
    if (lastNegativeAttemptAtMs <= 0L) return false
    val elapsed = nowMs - lastNegativeAttemptAtMs
    return elapsed in 0L until ttlMs
}

private data class StoredEpgNegativeAttempt(
    val playlistId: Long,
    val sourceRevision: Long,
    val attemptedAtMs: Long
) {
    fun encoded(): String = "$playlistId:$sourceRevision:$attemptedAtMs"
}

private fun parseEpgNegativeAttempt(value: String): StoredEpgNegativeAttempt? {
    val parts = value.split(':')
    if (parts.size != 3) return null
    val playlistId = parts[0].toLongOrNull()?.takeIf { it > 0L } ?: return null
    val sourceRevision = parts[1].toLongOrNull()?.takeIf { it >= 0L } ?: return null
    val attemptedAtMs = parts[2].toLongOrNull()?.takeIf { it > 0L } ?: return null
    return StoredEpgNegativeAttempt(playlistId, sourceRevision, attemptedAtMs)
}

internal fun findEpgDiscoveryNegativeAttemptAt(
    entries: Set<String>,
    playlistId: Long,
    sourceRevision: Long
): Long = entries
    .asSequence()
    .mapNotNull(::parseEpgNegativeAttempt)
    .firstOrNull { it.playlistId == playlistId && it.sourceRevision == sourceRevision }
    ?.attemptedAtMs
    ?: 0L

internal fun upsertEpgDiscoveryNegativeAttempt(
    existing: Set<String>,
    playlistId: Long,
    sourceRevision: Long,
    attemptedAtMs: Long,
    maxEntries: Int = MAX_EPG_DISCOVERY_NEGATIVE_CACHE_ENTRIES
): Set<String> {
    val retained = existing
        .asSequence()
        .mapNotNull(::parseEpgNegativeAttempt)
        .filterNot { it.playlistId == playlistId }
        .sortedByDescending(StoredEpgNegativeAttempt::attemptedAtMs)
        .take((maxEntries - 1).coerceAtLeast(0))
        .map(StoredEpgNegativeAttempt::encoded)
        .toMutableSet()
    retained += StoredEpgNegativeAttempt(playlistId, sourceRevision, attemptedAtMs).encoded()
    return retained
}

internal fun removeEpgDiscoveryNegativeAttempt(
    existing: Set<String>,
    playlistId: Long
): Set<String> = existing
    .asSequence()
    .mapNotNull(::parseEpgNegativeAttempt)
    .filterNot { it.playlistId == playlistId }
    .map(StoredEpgNegativeAttempt::encoded)
    .toSet()

internal const val PLAYBACK_ENGINE_PROFILE_TTL_MS = 7L * 24L * 60L * 60L * 1_000L

internal data class StoredPlaybackEngineProfile(
    val updatedAt: Long,
    val profileKey: String,
    val engine: String,
    val reason: String? = null
) {
    fun encoded(): String = if (reason.isNullOrBlank()) {
        "$updatedAt:$profileKey:$engine"
    } else {
        "$updatedAt:$profileKey:$engine:$reason"
    }

    fun isExpired(nowMs: Long, ttlMs: Long = PLAYBACK_ENGINE_PROFILE_TTL_MS): Boolean {
        if (ttlMs <= 0L) return true
        if (nowMs < updatedAt) return false
        return nowMs - updatedAt > ttlMs
    }
}

/**
 * Parses both legacy 3-part (`updatedAt:profileKey:engine`) and 4-part
 * (`updatedAt:profileKey:engine:reason`) stored channel engine profiles.
 */
internal fun parsePlaybackEngineProfile(value: String): StoredPlaybackEngineProfile? {
    val parts = value.split(':', limit = 4)
    val updatedAt = parts.getOrNull(0)?.toLongOrNull() ?: return null
    val profileKey = parts.getOrNull(1)?.takeIf(String::isNotBlank) ?: return null
    val engine = parts.getOrNull(2)?.takeIf(String::isNotBlank) ?: return null
    val reason = parts.getOrNull(3)?.takeIf(String::isNotBlank)
    return StoredPlaybackEngineProfile(updatedAt, profileKey, engine, reason)
}

internal fun resolveActivePlaybackEngineProfile(
    entries: Set<String>,
    profileKey: String,
    nowMs: Long,
    ttlMs: Long = PLAYBACK_ENGINE_PROFILE_TTL_MS
): String? = entries
    .asSequence()
    .mapNotNull(::parsePlaybackEngineProfile)
    .filterNot { it.isExpired(nowMs, ttlMs) }
    .firstOrNull { it.profileKey == profileKey }
    ?.engine
