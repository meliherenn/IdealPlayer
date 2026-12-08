package com.idealplayer.app.ui.settings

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
