package com.idealplayer.app.core.catchup

import com.idealplayer.app.core.model.Channel
import com.idealplayer.app.core.model.PlaylistType
import com.idealplayer.app.core.common.buildXtreamPathUrl
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resolves a Catch-up TV stream URL for a given channel and time range.
 *
 * Xtream Codes catch-up URL format:
 *   {serverUrl}/timeshift/{username}/{password}/{duration}/{start}/{stream_id}.{ext}
 *
 * where:
 *   duration = minutes (e.g. 60)
 *   start    = yyyy-MM-dd:HH-mm  (UTC)
 *
 * If [Channel.catchupSource] is a direct template (e.g. contains {utc} or {duration}),
 * the template is interpolated instead.
 */
@Singleton
class CatchupUrlResolver @Inject constructor() {

    companion object {
        private const val CATCHUP_EXT = "ts"
        private val DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd:HH-mm")
    }

    /**
     * Build a time-shifted stream URL.
     *
     * @param channel       The live channel with catchupSource / streamUrl info
     * @param startTimeMs   Epoch ms of the desired start
     * @param durationMins  How many minutes to play back
     * @param serverUrl     Xtream Codes server base URL (e.g. http://host:port)
     * @param username      Xtream Codes username
     * @param password      Xtream Codes password
     * @param zone          Zone used for wall-clock start values ({start}, Xtream timeshift);
     *                      epoch placeholders ({utc}, {utcend}) are zone independent
     *
     * @return Resolved URL string, or null if channel has no catchup support
     */
    fun resolve(
        channel: Channel,
        startTimeMs: Long,
        durationMins: Int,
        serverUrl: String = "",
        username: String = "",
        password: String = "",
        zone: ZoneId = ZoneOffset.UTC
    ): String? {
        if (startTimeMs <= 0 || durationMins <= 0) return null
        val source = channel.catchupSource.trim()

        return when {
            // Direct template (Xtream-style or custom)
            source.isNotEmpty() && (source.contains("{utc}") || source.contains("{duration}")) -> {
                interpolateTemplate(source, startTimeMs, durationMins, zone)
            }

            // Xtream Codes standard timeshift
            serverUrl.isNotEmpty() && username.isNotEmpty() && channel.streamId > 0 -> {
                buildXtreamTimeshiftUrl(
                    serverUrl = serverUrl,
                    username = username,
                    password = password,
                    streamId = channel.streamId,
                    startMs = startTimeMs,
                    durationMins = durationMins,
                    zone = zone
                )
            }

            // No catchup info available
            else -> null
        }
    }

    private fun interpolateTemplate(template: String, startMs: Long, durationMins: Int, zone: ZoneId): String {
        val utcSecs = startMs / 1000
        val utcEnd = utcSecs + durationMins * 60
        return template
            .replace("{utc}", utcSecs.toString())
            .replace("{utcend}", utcEnd.toString())
            .replace("{duration}", durationMins.toString())
            .replace("{start}", formatCatchupStart(startMs, zone))
    }

    private fun buildXtreamTimeshiftUrl(
        serverUrl: String,
        username: String,
        password: String,
        streamId: Int,
        startMs: Long,
        durationMins: Int,
        zone: ZoneId
    ): String {
        val start = formatCatchupStart(startMs, zone)
        return buildXtreamPathUrl(serverUrl, "timeshift", username, password,
            durationMins.toString(), start, "$streamId.$CATCHUP_EXT")
    }

    private fun formatCatchupStart(startMs: Long, zone: ZoneId): String =
        DATE_FMT.withZone(zone).format(Instant.ofEpochMilli(startMs))
}

/** How catch-up wall-clock start times are expressed in provider URLs. */
enum class CatchupTimeMode {
    /** Current behaviour and default: start times in UTC. */
    UTC,
    /** The zone the Xtream server reports in server_info.timezone (UTC when unknown). */
    SERVER,
    /** A fixed offset chosen by the user. */
    MANUAL;

    companion object {
        fun from(value: String?): CatchupTimeMode =
            entries.firstOrNull { it.name.equals(value?.trim(), ignoreCase = true) } ?: UTC
    }
}

fun catchupZone(mode: CatchupTimeMode, manualOffsetMinutes: Int, serverTimezone: String): ZoneId = when (mode) {
    CatchupTimeMode.UTC -> ZoneOffset.UTC
    CatchupTimeMode.SERVER -> serverTimezone.trim().takeIf(String::isNotEmpty)
        ?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneOffset.UTC
    CatchupTimeMode.MANUAL -> ZoneOffset.ofTotalSeconds(manualOffsetMinutes.coerceIn(-12 * 60, 14 * 60) * 60)
}

/** Returns true when [Channel] supports catch-up playback for [playlistType]. */
fun Channel.supportsCatchupFor(playlistType: PlaylistType?): Boolean =
    supportsCatchup || (playlistType == PlaylistType.XTREAM_CODES && streamId > 0)
