package com.idealplayer.app.ui.tv

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.key
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.idealplayer.app.R
import com.idealplayer.app.core.model.ContentType
import com.idealplayer.app.core.model.Movie
import com.idealplayer.app.core.player.AspectRatioMode
import com.idealplayer.app.core.player.PlaybackState
import com.idealplayer.app.core.player.VideoQualityMode
import kotlin.math.roundToInt

internal enum class TvPlayerPanel {
    NONE,
    CHANNELS,
    CATEGORIES,
    EPISODES,
    EPG,
    AUDIO,
    SUBTITLE,
    SCREEN_MODE,
    QUALITY,
    SPEED,
    SLEEP_TIMER,
    SETTINGS,
    STREAM_INFO
}

internal enum class TvPanelSide {
    START,
    END,
    BOTTOM
}

internal enum class TvOverlayAction {
    BACK,
    MAIN_PREVIOUS,
    SEEK_BACKWARD,
    PLAY_PAUSE,
    SEEK,
    GO_LIVE,
    SEEK_FORWARD,
    MAIN_NEXT,
    CHANNELS,
    LAST_CHANNEL,
    EPISODES,
    EPG,
    PREVIOUS_EPISODE,
    NEXT_EPISODE,
    AUDIO,
    SUBTITLE,
    SCREEN_MODE,
    SETTINGS
}

internal enum class TvPlaybackKind {
    MOVIE,
    SERIES,
    LIVE
}

internal const val TV_PLAYER_LOG_TAG = "TvPlayerScreen"
internal const val TV_PLAYER_SEEK_BAR_TEST_TAG = "tv_player_seek_bar"

internal fun resolveTvPlaybackKind(
    contentType: String,
    hasLiveChannel: Boolean,
    hasEpisode: Boolean
): TvPlaybackKind = when {
    hasLiveChannel || contentType.equals(ContentType.LIVE.name, ignoreCase = true) ->
        TvPlaybackKind.LIVE

    hasEpisode || contentType.equals(ContentType.SERIES.name, ignoreCase = true) ->
        TvPlaybackKind.SERIES

    else -> TvPlaybackKind.MOVIE
}

internal fun tvPlayerUtilityActions(
    playbackKind: TvPlaybackKind,
    hasChannels: Boolean,
    hasPreviousEpisode: Boolean,
    hasNextEpisode: Boolean,
    hasAudioTracks: Boolean,
    hasSubtitleTracks: Boolean,
    hasSeasonEpisodes: Boolean = false,
    hasLastChannel: Boolean = false,
    isCatchup: Boolean = false
): List<TvOverlayAction> = buildList {
    if (isCatchup) {
        add(TvOverlayAction.GO_LIVE)
        add(TvOverlayAction.EPG)
    }
    if (playbackKind == TvPlaybackKind.LIVE) {
        if (hasChannels) add(TvOverlayAction.CHANNELS)
        if (hasLastChannel) add(TvOverlayAction.LAST_CHANNEL)
        add(TvOverlayAction.EPG)
    }
    if (playbackKind == TvPlaybackKind.SERIES && hasSeasonEpisodes) {
        add(TvOverlayAction.EPISODES)
    }
    if (playbackKind == TvPlaybackKind.SERIES && hasPreviousEpisode) {
        add(TvOverlayAction.PREVIOUS_EPISODE)
    }
    if (playbackKind == TvPlaybackKind.SERIES && hasNextEpisode) {
        add(TvOverlayAction.NEXT_EPISODE)
    }
    if (playbackKind != TvPlaybackKind.LIVE) {
        if (hasAudioTracks) add(TvOverlayAction.AUDIO)
        if (hasSubtitleTracks) add(TvOverlayAction.SUBTITLE)
    }
    add(TvOverlayAction.SCREEN_MODE)
    add(TvOverlayAction.SETTINGS)
}

/**
 * The player owns only these horizontal panel transitions. The action stays explicit even
 * when its destination is empty, so an edge key cannot fall through to a disappearing Lazy
 * item or the player root while a panel is refreshing.
 */
internal enum class TvPlayerPanelDirectionalAction {
    NONE,
    OPEN_CATEGORIES,
    OPEN_CHANNELS
}

internal enum class TvPlayerPanelDirection {
    LEFT,
    RIGHT
}

internal enum class TvPlayerHiddenDirectionalAction {
    NONE,
    SEEK_BACKWARD,
    SEEK_FORWARD,
    OPEN_CHANNELS,
    OPEN_EPG
}

internal fun tvPlayerHiddenDirectionalAction(
    isLivePlayback: Boolean,
    isSeekable: Boolean,
    direction: TvPlayerPanelDirection
): TvPlayerHiddenDirectionalAction = when {
    isLivePlayback && direction == TvPlayerPanelDirection.LEFT ->
        TvPlayerHiddenDirectionalAction.OPEN_CHANNELS

    isLivePlayback && direction == TvPlayerPanelDirection.RIGHT ->
        TvPlayerHiddenDirectionalAction.OPEN_EPG

    !isLivePlayback && isSeekable && direction == TvPlayerPanelDirection.LEFT ->
        TvPlayerHiddenDirectionalAction.SEEK_BACKWARD

    !isLivePlayback && isSeekable && direction == TvPlayerPanelDirection.RIGHT ->
        TvPlayerHiddenDirectionalAction.SEEK_FORWARD

    else -> TvPlayerHiddenDirectionalAction.NONE
}

internal fun tvSeekStepSeconds(stepMs: Long): Long =
    (((stepMs.coerceAtLeast(1L) - 1L) / 1_000L) + 1L).coerceAtLeast(1L)

internal fun tvSeekStepForRepeat(baseStepMs: Long, repeatCount: Int): Long {
    val multiplier = when {
        repeatCount >= 12 -> 4L
        repeatCount >= 5 -> 2L
        else -> 1L
    }
    val safeBase = baseStepMs.coerceAtLeast(0L)
    return if (safeBase > Long.MAX_VALUE / multiplier) Long.MAX_VALUE else safeBase * multiplier
}

/** Idle time after the last Left/Right press before the seek bar actually seeks. */
internal const val TV_SCRUB_COMMIT_DELAY_MS = 700L

/** How long the bar keeps showing the chosen position while a slow IPTV seek completes. */
internal const val TV_SCRUB_SEEK_SETTLE_TIMEOUT_MS = 8_000L

/**
 * Scrub step for the visible seek bar. Holding a direction accelerates from the configured step
 * to minute-scale jumps, so a two-hour film can be crossed in seconds without a seek per press.
 */
internal fun tvScrubStepMs(baseStepMs: Long, repeatCount: Int, durationMs: Long): Long {
    val base = baseStepMs.coerceAtLeast(1_000L)
    val length = durationMs.coerceAtLeast(0L)
    return when {
        repeatCount < 4 -> base
        repeatCount < 10 -> base * 3
        repeatCount < 20 -> maxOf(base * 6, length / 60)
        else -> maxOf(base * 12, length / 30)
    }
}

internal fun tvResolvedScrubPosition(
    enginePosition: Long,
    localPosition: Long,
    duration: Long,
    pendingAgeMs: Long,
    pendingTimeoutMs: Long = 1_500L,
    catchUpToleranceMs: Long = 1_500L
): Long {
    val boundedEngine = enginePosition.coerceIn(0L, duration.coerceAtLeast(0L))
    val boundedLocal = localPosition.coerceIn(0L, duration.coerceAtLeast(0L))
    val shouldKeepPendingTarget = pendingAgeMs in 0L..pendingTimeoutMs &&
        kotlin.math.abs(boundedEngine - boundedLocal) > catchUpToleranceMs
    return if (shouldKeepPendingTarget) boundedLocal else boundedEngine
}

internal fun tvMoviePlaybackSubtitle(movie: Movie?): String = movie
    ?.let { metadata ->
        listOfNotNull(
            metadata.year.takeIf { it > 0 }?.toString(),
            metadata.genre.takeIf { it.isNotBlank() }
        ).joinToString(" • ")
    }
    .orEmpty()

internal fun tvSupportsQualitySelection(
    engineName: String,
    isAdaptiveStream: Boolean,
    availableQualityCount: Int
): Boolean = engineName.equals("EXOPLAYER", ignoreCase = true) &&
    (isAdaptiveStream || availableQualityCount > 1)

internal fun tvPlayerPanelDirectionalAction(
    isLivePlayback: Boolean,
    activePanel: TvPlayerPanel,
    direction: TvPlayerPanelDirection
): TvPlayerPanelDirectionalAction = when {
    isLivePlayback && activePanel == TvPlayerPanel.CHANNELS &&
        direction == TvPlayerPanelDirection.LEFT -> TvPlayerPanelDirectionalAction.OPEN_CATEGORIES

    isLivePlayback && activePanel == TvPlayerPanel.CATEGORIES &&
        direction == TvPlayerPanelDirection.RIGHT -> TvPlayerPanelDirectionalAction.OPEN_CHANNELS

    else -> TvPlayerPanelDirectionalAction.NONE
}

internal fun tvPlayerPanelBackTarget(
    activePanel: TvPlayerPanel,
    parentPanel: TvPlayerPanel
): TvPlayerPanel = when {
    activePanel == TvPlayerPanel.CATEGORIES -> TvPlayerPanel.CHANNELS
    parentPanel != TvPlayerPanel.NONE -> parentPanel
    else -> TvPlayerPanel.NONE
}

internal fun shouldShowTvBlockingPlaybackOverlay(
    blocking: Boolean,
    activePanel: TvPlayerPanel
): Boolean = blocking && activePanel == TvPlayerPanel.NONE

internal fun shouldShowTvChannelNumberOverlay(
    channelNumberInput: String,
    activePanel: TvPlayerPanel
): Boolean = channelNumberInput.isNotBlank() && activePanel == TvPlayerPanel.NONE

internal const val TV_CHANNEL_BANNER_DURATION_MS = 3_500L

internal fun isLiveZapFeedbackAction(
    isLivePlayback: Boolean,
    action: TvOverlayAction?
): Boolean = isLivePlayback && (
    action == TvOverlayAction.MAIN_PREVIOUS ||
        action == TvOverlayAction.MAIN_NEXT ||
        action == TvOverlayAction.LAST_CHANNEL
    )

internal fun tvTransientFeedbackDurationMs(
    isLiveChannelZap: Boolean,
    isSeekFeedback: Boolean
): Long = when {
    isLiveChannelZap -> TV_CHANNEL_BANNER_DURATION_MS
    isSeekFeedback -> 1_600L
    else -> 900L
}

internal fun shouldShowTvChannelZapBanner(
    isLivePlayback: Boolean,
    hasZapChannel: Boolean,
    overlayVisible: Boolean,
    activePanel: TvPlayerPanel,
    showPlaybackError: Boolean
): Boolean = isLivePlayback &&
    hasZapChannel &&
    !overlayVisible &&
    activePanel == TvPlayerPanel.NONE &&
    !showPlaybackError

/**
 * Resolves a remote-entered channel number against [channels].
 * Matches explicit provider [Channel.channelNumber] first; falls back to 1-based list index only
 * when the slot at that position has no explicit channel number.
 */
internal fun resolveChannelByRemoteNumber(
    channels: List<com.idealplayer.app.core.model.Channel>,
    enteredNumber: Int
): com.idealplayer.app.core.model.Channel? {
    if (enteredNumber <= 0 || channels.isEmpty()) return null
    channels.firstOrNull { it.channelNumber == enteredNumber }?.let { return it }
    return channels.getOrNull(enteredNumber - 1)?.takeIf { (it.channelNumber ?: 0) <= 0 }
}

internal fun formatChannelLabelWithNumber(channel: com.idealplayer.app.core.model.Channel): String =
    channel.channelNumber?.takeIf { it > 0 }?.let { "$it · ${channel.name}" } ?: channel.name

internal enum class TvEpgProgramAction {
    PLAY_CATCHUP,
    RETURN_LIVE,
    SHOW_DETAILS
}

internal fun resolveTvEpgProgramAction(
    program: com.idealplayer.app.data.parser.EpgProgram,
    nowMs: Long,
    supportsCatchup: Boolean,
    isCurrentlyInCatchup: Boolean
): TvEpgProgramAction = when {
    program.startTime > 0L && program.endTime > program.startTime && program.endTime <= nowMs && supportsCatchup ->
        TvEpgProgramAction.PLAY_CATCHUP
    program.startTime <= nowMs && program.endTime > nowMs && isCurrentlyInCatchup ->
        TvEpgProgramAction.RETURN_LIVE
    else -> TvEpgProgramAction.SHOW_DETAILS
}

/**
 * Lazy layouts need unique, stable keys. IPTV metadata can contain duplicate labels, so callers
 * provide a semantic id and duplicate ids are disambiguated deterministically.
 */
internal fun tvStablePlayerPanelKeys(rawKeys: List<String>): List<String> {
    val occurrences = mutableMapOf<String, Int>()
    return rawKeys.mapIndexed { index, rawKey ->
        val baseKey = rawKey.ifBlank { "option:$index" }
        val occurrence = occurrences.getOrDefault(baseKey, 0)
        occurrences[baseKey] = occurrence + 1
        "$baseKey#$occurrence"
    }
}

internal fun tvInitialPlayerPanelFocusIndex(
    selected: List<Boolean>,
    enabled: List<Boolean>
): Int? {
    if (selected.size != enabled.size) return null
    return selected.indices.firstOrNull { selected[it] && enabled[it] }
        ?: enabled.indices.firstOrNull { enabled[it] }
}

internal data class TvPanelOption(
    val key: String,
    val title: String,
    val subtitle: String? = null,
    val progressFraction: Float? = null,
    val selected: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit
)

internal fun TvPanelSide.edgeShape(cornerRadius: Dp): RoundedCornerShape {
    return when (this) {
        TvPanelSide.START -> RoundedCornerShape(
            topStart = 0.dp,
            topEnd = cornerRadius,
            bottomEnd = cornerRadius,
            bottomStart = 0.dp
        )

        TvPanelSide.END -> RoundedCornerShape(
            topStart = cornerRadius,
            topEnd = 0.dp,
            bottomEnd = 0.dp,
            bottomStart = cornerRadius
        )

        TvPanelSide.BOTTOM -> RoundedCornerShape(
            topStart = cornerRadius,
            topEnd = cornerRadius,
            bottomEnd = 0.dp,
            bottomStart = 0.dp
        )
    }
}


@Composable
internal fun tvAspectRatioLabel(mode: AspectRatioMode): String = stringResource(
    when (mode) {
        AspectRatioMode.AUTO -> R.string.player_aspect_auto
        AspectRatioMode.FIT -> R.string.player_aspect_fit
        AspectRatioMode.FILL -> R.string.player_aspect_fill
        AspectRatioMode.ZOOM -> R.string.player_aspect_zoom
        AspectRatioMode.STRETCH -> R.string.player_aspect_stretch
        AspectRatioMode.ORIGINAL -> R.string.player_aspect_original
        AspectRatioMode.FORCE_16_9 -> R.string.player_aspect_16_9
        AspectRatioMode.FORCE_4_3 -> R.string.player_aspect_4_3
    }
)

@Composable
internal fun tvQualityModeLabel(mode: VideoQualityMode): String = stringResource(
    when (mode) {
        VideoQualityMode.AUTO -> R.string.player_quality_auto
        VideoQualityMode.BEST -> R.string.player_quality_best
        VideoQualityMode.BALANCED -> R.string.player_quality_balanced
        VideoQualityMode.DATA_SAVER -> R.string.player_quality_data_saver
    }
)

@Composable
internal fun tvPlaybackStateLabel(state: PlaybackState): String = stringResource(
    when (state) {
        PlaybackState.IDLE -> R.string.player_state_idle
        PlaybackState.BUFFERING -> R.string.player_state_buffering
        PlaybackState.PLAYING -> R.string.player_state_playing
        PlaybackState.PAUSED -> R.string.player_state_paused
        PlaybackState.ENDED -> R.string.player_state_ended
        PlaybackState.ERROR -> R.string.player_state_error
        PlaybackState.STOPPED -> R.string.player_state_stopped
    }
)

internal fun tvChannelPanelSubtitle(
    epgProgram: com.idealplayer.app.data.parser.EpgProgram?,
    timeFormatter: java.text.DateFormat
): String? {
    if (epgProgram == null) {
        return null
    }

    val startTime = timeFormatter.format(java.util.Date(epgProgram.startTime))
    val endTime = timeFormatter.format(java.util.Date(epgProgram.endTime))
    val progressPercent = (epgProgram.progressFraction * 100f).roundToInt().coerceIn(0, 100)
    return "${epgProgram.title} • $startTime - $endTime • $progressPercent%"
}

internal fun tvEpgPanelSubtitle(
    epgProgram: com.idealplayer.app.data.parser.EpgProgram,
    timeFormatter: java.text.DateFormat
): String {
    val startTime = timeFormatter.format(java.util.Date(epgProgram.startTime))
    val endTime = timeFormatter.format(java.util.Date(epgProgram.endTime))
    return buildString {
        append(startTime)
        append(" - ")
        append(endTime)
        if (epgProgram.genre.isNotBlank()) {
            append(" • ")
            append(epgProgram.genre)
        }
    }
}
