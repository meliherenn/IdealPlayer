package com.idealplayer.app.ui.settings

import androidx.annotation.StringRes
import com.idealplayer.app.R
import com.idealplayer.app.core.player.AspectRatioMode
import com.idealplayer.app.core.player.LiveLatencyMode
import com.idealplayer.app.core.player.LiveStreamFormat
import com.idealplayer.app.core.player.VideoQualityMode
import java.util.Locale
import kotlin.math.abs

internal enum class TvSettingsGroup {
    PLAYER,
    AUDIO_SUBTITLES,
    VIDEO_QUALITY,
    LIVE_TV,
    CATEGORIES,
    PARENTAL,
    PLAYLIST_ACCOUNT,
    GENERAL
}

internal val SUBTITLE_SIZE_OPTIONS: List<Int> = listOf(14, 18, 24, 30)

internal val SEEK_STEP_OPTIONS_MS: List<Long> = listOf(
    5_000L,
    10_000L,
    15_000L,
    30_000L,
    60_000L
)

internal fun nearestSubtitleSize(value: Int): Int =
    SUBTITLE_SIZE_OPTIONS.minByOrNull { abs(it - value) } ?: 18

internal fun nearestSeekStepMs(valueMs: Long): Long =
    SEEK_STEP_OPTIONS_MS.minByOrNull { abs(it - valueMs) } ?: 10_000L

@StringRes
internal fun aspectRatioModeLabelRes(mode: AspectRatioMode): Int = when (mode) {
    AspectRatioMode.AUTO -> R.string.player_aspect_auto
    AspectRatioMode.FIT -> R.string.player_aspect_fit
    AspectRatioMode.FILL -> R.string.player_aspect_fill
    AspectRatioMode.ZOOM -> R.string.player_aspect_zoom
    AspectRatioMode.STRETCH -> R.string.player_aspect_stretch
    AspectRatioMode.ORIGINAL -> R.string.player_aspect_original
    AspectRatioMode.FORCE_16_9 -> R.string.player_aspect_16_9
    AspectRatioMode.FORCE_4_3 -> R.string.player_aspect_4_3
}

@StringRes
internal fun displayModeLabelRes(storedValue: String): Int {
    val mode = AspectRatioMode.entries.firstOrNull {
        it.name.equals(storedValue.trim(), ignoreCase = true)
    } ?: AspectRatioMode.FIT
    return aspectRatioModeLabelRes(mode)
}

@StringRes
internal fun videoQualityModeLabelRes(mode: VideoQualityMode): Int = when (mode) {
    VideoQualityMode.AUTO -> R.string.player_quality_auto
    VideoQualityMode.BEST -> R.string.player_quality_best
    VideoQualityMode.BALANCED -> R.string.player_quality_balanced
    VideoQualityMode.DATA_SAVER -> R.string.player_quality_data_saver
}

@StringRes
internal fun videoQualityLabelRes(storedValue: String): Int {
    val mode = VideoQualityMode.entries.firstOrNull {
        it.name.equals(storedValue.trim(), ignoreCase = true)
    } ?: VideoQualityMode.AUTO
    return videoQualityModeLabelRes(mode)
}

@StringRes
internal fun liveLatencyModeLabelRes(mode: LiveLatencyMode): Int = when (mode) {
    LiveLatencyMode.LOW_LATENCY -> R.string.live_latency_low
    LiveLatencyMode.BALANCED -> R.string.live_latency_balanced
    LiveLatencyMode.STABLE -> R.string.live_latency_stable
}

@StringRes
internal fun liveLatencyLabelRes(storedValue: String): Int {
    val mode = LiveLatencyMode.entries.firstOrNull {
        it.name.equals(storedValue.trim(), ignoreCase = true)
    } ?: LiveLatencyMode.BALANCED
    return liveLatencyModeLabelRes(mode)
}

@StringRes
internal fun liveStreamFormatLabelRes(format: LiveStreamFormat): Int = when (format) {
    LiveStreamFormat.AUTO -> R.string.live_stream_format_auto
    LiveStreamFormat.HLS -> R.string.live_stream_format_hls
    LiveStreamFormat.TS -> R.string.live_stream_format_ts
}

@StringRes
internal fun liveStreamFormatLabelRes(storedValue: String): Int =
    liveStreamFormatLabelRes(LiveStreamFormat.fromStoredValue(storedValue))

@StringRes
internal fun trackLanguageLabelRes(code: String): Int? = when (code.trim().lowercase(Locale.ROOT)) {
    "off" -> R.string.player_subtitles_off
    "system" -> R.string.language_system
    "tr" -> R.string.language_turkish
    "en" -> R.string.language_english
    "de" -> R.string.language_german
    "fr" -> R.string.language_french
    "ar" -> R.string.language_arabic
    else -> null
}
