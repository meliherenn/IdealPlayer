package com.idealplayer.app.ui.tv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.KeyboardDoubleArrowRight
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.focused
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.idealplayer.app.R
import com.idealplayer.app.ui.components.ArtworkFallbackStyle
import com.idealplayer.app.ui.components.PosterImage
import com.idealplayer.app.ui.components.rememberClockTimeFormat
import kotlinx.coroutines.flow.StateFlow
import com.idealplayer.app.core.common.StringUtils
import com.idealplayer.app.core.designsystem.theme.A2Spacing
import com.idealplayer.app.core.designsystem.theme.IdealPlayerColors
import com.idealplayer.app.core.player.PlaybackState
import com.idealplayer.app.core.player.PlayerState
import com.idealplayer.app.core.player.formatNetworkSpeed
import com.idealplayer.app.core.player.videoResolutionBadge
import com.idealplayer.app.ui.components.rememberTvFocusVisualState

/** A2 TV player chrome from Figma node 96:2193. */
@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun TvPlaybackOverlay(
    title: String,
    subtitle: String,
    playbackKind: TvPlaybackKind,
    utilityActions: List<TvOverlayAction>,
    playerStates: StateFlow<PlayerState>,
    isLivePlayback: Boolean,
    isChannelSwitching: Boolean,
    currentEpgProgram: com.idealplayer.app.data.parser.EpgProgram?,
    nextEpgProgram: com.idealplayer.app.data.parser.EpgProgram?,
    hasPreviousContent: Boolean,
    hasNextContent: Boolean,
    sleepTimerRemainingMs: Long?,
    overlayActionRequesters: Map<TvOverlayAction, FocusRequester>,
    onActionFocused: (TvOverlayAction) -> Unit,
    seekBackwardMs: Long,
    seekForwardMs: Long,
    onBack: () -> Unit,
    onPreviousContent: () -> Unit,
    onSeekBackward: () -> Unit,
    onPlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onGoLive: () -> Unit,
    onSeekForward: () -> Unit,
    onNextContent: () -> Unit,
    onOpenChannels: () -> Unit,
    onLastChannel: () -> Unit = {},
    onOpenEpisodes: () -> Unit,
    onOpenEpg: () -> Unit,
    onOpenAudio: () -> Unit,
    onOpenSubtitle: () -> Unit,
    onOpenScreenMode: () -> Unit,
    onOpenQuality: () -> Unit,
    onOpenSettings: () -> Unit,
    onPreviousEpisode: () -> Unit,
    onNextEpisode: () -> Unit
) {
    val playerState by playerStates.collectAsStateWithLifecycle()
    val shouldShowVodTimeline = !isLivePlayback &&
        playerState.duration > 0L && playerState.isSeekable
    val timelineFocusAction = when {
        shouldShowVodTimeline -> TvOverlayAction.SEEK
        isLivePlayback -> TvOverlayAction.GO_LIVE
        else -> TvOverlayAction.BACK
    }
    val timelineFocusRequester = overlayActionRequesters.getValue(timelineFocusAction)
    val utilityRowActions = listOf(
        TvOverlayAction.CHANNELS,
        TvOverlayAction.LAST_CHANNEL,
        TvOverlayAction.AUDIO,
        TvOverlayAction.SUBTITLE,
        TvOverlayAction.EPG,
        TvOverlayAction.SCREEN_MODE,
        TvOverlayAction.SETTINGS
    ).filter(utilityActions::contains)
    val utilityRowFocusRequester = utilityRowActions.firstOrNull()
        ?.let(overlayActionRequesters::getValue)
        ?: FocusRequester.Cancel
    val resolutionBadge = videoResolutionBadge(playerState.videoWidth, playerState.videoHeight)
        .ifBlank { playerState.currentVideoResolution }
    val metadata = listOfNotNull(
        subtitle.takeIf { it.isNotBlank() },
        stringResource(R.string.player_content_live).takeIf { isLivePlayback },
        resolutionBadge.takeIf { it.isNotBlank() }
    ).distinct().joinToString(" • ")

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusGroup()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        IdealPlayerColors.Background.copy(alpha = 0.94f),
                        Color.Transparent,
                        Color.Transparent,
                        IdealPlayerColors.Background.copy(alpha = 0.98f)
                    )
                )
            )
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 48.dp, vertical = 28.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TvPlayerIconAction(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.player_back),
                    focusRequester = overlayActionRequesters.getValue(TvOverlayAction.BACK),
                    downFocusRequester = timelineFocusRequester,
                    onFocused = { onActionFocused(TvOverlayAction.BACK) },
                    onClick = onBack
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.widthIn(max = 840.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.displaySmall,
                        color = IdealPlayerColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (metadata.isNotBlank()) {
                        Text(
                            text = metadata,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (isLivePlayback) IdealPlayerColors.Primary else
                                IdealPlayerColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(A2Spacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                sleepTimerRemainingMs?.let { remainingMs ->
                    TvStatusBadge(
                        label = stringResource(
                            R.string.player_sleep_timer_badge,
                            StringUtils.formatDuration(remainingMs)
                        ),
                        compact = true
                    )
                }
                if (isChannelSwitching || playerState.playbackState == PlaybackState.BUFFERING) {
                    TvStatusBadge(
                        label = stringResource(R.string.buffering),
                        background = IdealPlayerColors.SurfaceElevated,
                        contentColor = IdealPlayerColors.Primary,
                        compact = true
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .defaultMinSize(minHeight = 300.dp)
                .background(IdealPlayerColors.Background.copy(alpha = 0.98f))
                .navigationBarsPadding()
                .padding(horizontal = 64.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (shouldShowVodTimeline) {
                TvSeekBar(
                    currentPosition = playerState.currentPosition,
                    duration = playerState.duration,
                    bufferedPosition = playerState.bufferedPosition,
                    backwardStepMs = seekBackwardMs,
                    forwardStepMs = seekForwardMs,
                    focusRequester = overlayActionRequesters.getValue(TvOverlayAction.SEEK),
                    upFocusRequester = overlayActionRequesters.getValue(TvOverlayAction.BACK),
                    downFocusRequester = overlayActionRequesters.getValue(TvOverlayAction.PLAY_PAUSE),
                    onSeekTo = onSeekTo,
                    onFocused = { onActionFocused(TvOverlayAction.SEEK) },
                    modifier = Modifier.fillMaxWidth()
                )
            } else if (isLivePlayback) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (currentEpgProgram != null) {
                        TvEpgStrip(
                            currentProgram = currentEpgProgram,
                            nextProgram = nextEpgProgram,
                            compact = true,
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    TvActionChip(
                        icon = Icons.Filled.KeyboardDoubleArrowRight,
                        label = stringResource(R.string.player_go_live),
                        focusRequester = overlayActionRequesters.getValue(TvOverlayAction.GO_LIVE),
                        leftFocusRequester = FocusRequester.Cancel,
                        rightFocusRequester = FocusRequester.Cancel,
                        upFocusRequester = overlayActionRequesters.getValue(TvOverlayAction.BACK),
                        downFocusRequester = overlayActionRequesters.getValue(TvOverlayAction.PLAY_PAUSE),
                        onFocused = { onActionFocused(TvOverlayAction.GO_LIVE) },
                        onClick = onGoLive
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(72.dp)
                    .focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(
                    20.dp,
                    Alignment.CenterHorizontally
                ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TvPlayerControlButton(
                    icon = Icons.Filled.SkipPrevious,
                    contentDescription = stringResource(
                        if (isLivePlayback) R.string.previous_channel else
                            R.string.previous_episode
                    ),
                    enabled = hasPreviousContent,
                    focusRequester = overlayActionRequesters.getValue(TvOverlayAction.MAIN_PREVIOUS),
                    leftFocusRequester = FocusRequester.Cancel,
                    rightFocusRequester = if (playerState.isSeekable) {
                        overlayActionRequesters.getValue(TvOverlayAction.SEEK_BACKWARD)
                    } else {
                        overlayActionRequesters.getValue(TvOverlayAction.PLAY_PAUSE)
                    },
                    upFocusRequester = timelineFocusRequester,
                    downFocusRequester = utilityRowFocusRequester,
                    onFocused = { onActionFocused(TvOverlayAction.MAIN_PREVIOUS) },
                    onClick = onPreviousContent
                )
                TvPlayerControlButton(
                    icon = Icons.Filled.Replay10,
                    contentDescription = pluralStringResource(R.plurals.seek_backward_short, tvSeekStepSeconds(seekBackwardMs).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), tvSeekStepSeconds(seekBackwardMs)),
                    enabled = playerState.isSeekable,
                    focusRequester = overlayActionRequesters.getValue(TvOverlayAction.SEEK_BACKWARD),
                    leftFocusRequester = if (hasPreviousContent) {
                        overlayActionRequesters.getValue(TvOverlayAction.MAIN_PREVIOUS)
                    } else {
                        FocusRequester.Cancel
                    },
                    rightFocusRequester = overlayActionRequesters.getValue(TvOverlayAction.PLAY_PAUSE),
                    upFocusRequester = timelineFocusRequester,
                    downFocusRequester = utilityRowFocusRequester,
                    onFocused = { onActionFocused(TvOverlayAction.SEEK_BACKWARD) },
                    onClick = onSeekBackward
                )
                TvPlayerControlButton(
                    icon = if (playerState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = stringResource(
                        if (playerState.isPlaying) R.string.action_pause else R.string.action_play
                    ),
                    enabled = true,
                    focusRequester = overlayActionRequesters.getValue(TvOverlayAction.PLAY_PAUSE),
                    leftFocusRequester = if (playerState.isSeekable) {
                        overlayActionRequesters.getValue(TvOverlayAction.SEEK_BACKWARD)
                    } else if (hasPreviousContent) {
                        overlayActionRequesters.getValue(TvOverlayAction.MAIN_PREVIOUS)
                    } else {
                        FocusRequester.Cancel
                    },
                    rightFocusRequester = if (playerState.isSeekable) {
                        overlayActionRequesters.getValue(TvOverlayAction.SEEK_FORWARD)
                    } else if (hasNextContent) {
                        overlayActionRequesters.getValue(TvOverlayAction.MAIN_NEXT)
                    } else {
                        FocusRequester.Cancel
                    },
                    upFocusRequester = timelineFocusRequester,
                    downFocusRequester = utilityRowFocusRequester,
                    onFocused = { onActionFocused(TvOverlayAction.PLAY_PAUSE) },
                    onClick = onPlayPause
                )
                TvPlayerControlButton(
                    icon = Icons.Filled.Forward10,
                    contentDescription = pluralStringResource(R.plurals.seek_forward_short, tvSeekStepSeconds(seekForwardMs).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), tvSeekStepSeconds(seekForwardMs)),
                    enabled = playerState.isSeekable,
                    focusRequester = overlayActionRequesters.getValue(TvOverlayAction.SEEK_FORWARD),
                    leftFocusRequester = overlayActionRequesters.getValue(TvOverlayAction.PLAY_PAUSE),
                    rightFocusRequester = if (hasNextContent) {
                        overlayActionRequesters.getValue(TvOverlayAction.MAIN_NEXT)
                    } else {
                        FocusRequester.Cancel
                    },
                    upFocusRequester = timelineFocusRequester,
                    downFocusRequester = utilityRowFocusRequester,
                    onFocused = { onActionFocused(TvOverlayAction.SEEK_FORWARD) },
                    onClick = onSeekForward
                )
                TvPlayerControlButton(
                    icon = Icons.Filled.SkipNext,
                    contentDescription = stringResource(
                        if (isLivePlayback) R.string.next_channel else R.string.next_episode
                    ),
                    enabled = hasNextContent,
                    focusRequester = overlayActionRequesters.getValue(TvOverlayAction.MAIN_NEXT),
                    leftFocusRequester = if (playerState.isSeekable) {
                        overlayActionRequesters.getValue(TvOverlayAction.SEEK_FORWARD)
                    } else {
                        overlayActionRequesters.getValue(TvOverlayAction.PLAY_PAUSE)
                    },
                    rightFocusRequester = FocusRequester.Cancel,
                    upFocusRequester = timelineFocusRequester,
                    downFocusRequester = utilityRowFocusRequester,
                    onFocused = { onActionFocused(TvOverlayAction.MAIN_NEXT) },
                    onClick = onNextContent
                )
            }

            TvA2UtilityRow(
                actions = utilityRowActions,
                modifier = Modifier.fillMaxWidth(),
                overlayActionRequesters = overlayActionRequesters,
                leftEdgeRequester = FocusRequester.Cancel,
                rightEdgeRequester = FocusRequester.Cancel,
                upFocusRequester = overlayActionRequesters.getValue(TvOverlayAction.PLAY_PAUSE),
                onActionFocused = onActionFocused,
                onOpenChannels = onOpenChannels,
                onLastChannel = onLastChannel,
                onOpenEpisodes = onOpenEpisodes,
                onOpenEpg = onOpenEpg,
                onOpenAudio = onOpenAudio,
                onOpenSubtitle = onOpenSubtitle,
                onOpenQuality = onOpenQuality,
                onOpenSettings = onOpenSettings,
                onPreviousEpisode = onPreviousEpisode,
                onNextEpisode = onNextEpisode
            )
        }
    }
}

@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun TvA2UtilityRow(
    actions: List<TvOverlayAction>,
    modifier: Modifier = Modifier,
    overlayActionRequesters: Map<TvOverlayAction, FocusRequester>,
    leftEdgeRequester: FocusRequester,
    rightEdgeRequester: FocusRequester,
    upFocusRequester: FocusRequester,
    onActionFocused: (TvOverlayAction) -> Unit,
    onOpenChannels: () -> Unit,
    onLastChannel: () -> Unit,
    onOpenEpisodes: () -> Unit,
    onOpenEpg: () -> Unit,
    onOpenAudio: () -> Unit,
    onOpenSubtitle: () -> Unit,
    onOpenQuality: () -> Unit,
    onOpenSettings: () -> Unit,
    onPreviousEpisode: () -> Unit,
    onNextEpisode: () -> Unit
) {
    LazyRow(
        modifier = modifier.focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(
            12.dp,
            Alignment.CenterHorizontally
        ),
        verticalAlignment = Alignment.CenterVertically,
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
    ) {
        itemsIndexed(
            items = actions,
            key = { _, action -> action.name }
        ) { index, action ->
            val icon = when (action) {
                TvOverlayAction.CHANNELS -> Icons.AutoMirrored.Filled.List
                TvOverlayAction.LAST_CHANNEL -> Icons.Filled.History
                TvOverlayAction.EPISODES -> Icons.AutoMirrored.Filled.List
                TvOverlayAction.EPG -> Icons.Filled.Info
                TvOverlayAction.PREVIOUS_EPISODE -> Icons.Filled.SkipPrevious
                TvOverlayAction.NEXT_EPISODE -> Icons.Filled.SkipNext
                TvOverlayAction.AUDIO -> Icons.Filled.Audiotrack
                TvOverlayAction.SUBTITLE -> Icons.Filled.Subtitles
                TvOverlayAction.SCREEN_MODE -> Icons.Filled.HighQuality
                else -> Icons.Filled.Tune
            }
            val label = when (action) {
                TvOverlayAction.CHANNELS -> stringResource(R.string.channels)
                TvOverlayAction.LAST_CHANNEL -> stringResource(R.string.player_last_channel)
                TvOverlayAction.EPISODES -> stringResource(R.string.episodes)
                TvOverlayAction.EPG -> stringResource(R.string.epg)
                TvOverlayAction.PREVIOUS_EPISODE -> stringResource(R.string.previous_episode)
                TvOverlayAction.NEXT_EPISODE -> stringResource(R.string.next_episode)
                TvOverlayAction.AUDIO -> stringResource(R.string.setting_audio_track)
                TvOverlayAction.SUBTITLE -> stringResource(R.string.setting_subtitles)
                TvOverlayAction.SCREEN_MODE -> stringResource(R.string.setting_video_quality)
                else -> stringResource(R.string.player_options)
            }
            val onClick = when (action) {
                TvOverlayAction.CHANNELS -> onOpenChannels
                TvOverlayAction.LAST_CHANNEL -> onLastChannel
                TvOverlayAction.EPISODES -> onOpenEpisodes
                TvOverlayAction.EPG -> onOpenEpg
                TvOverlayAction.PREVIOUS_EPISODE -> onPreviousEpisode
                TvOverlayAction.NEXT_EPISODE -> onNextEpisode
                TvOverlayAction.AUDIO -> onOpenAudio
                TvOverlayAction.SUBTITLE -> onOpenSubtitle
                TvOverlayAction.SCREEN_MODE -> onOpenQuality
                else -> onOpenSettings
            }
            TvActionChip(
                icon = icon,
                label = label,
                focusRequester = overlayActionRequesters.getValue(action),
                leftFocusRequester = if (index == 0) leftEdgeRequester else null,
                rightFocusRequester = if (index == actions.lastIndex) rightEdgeRequester else null,
                upFocusRequester = upFocusRequester,
                downFocusRequester = FocusRequester.Cancel,
                onFocused = { onActionFocused(action) },
                onClick = onClick
            )
        }
    }
}

@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun TvChannelZapBanner(
    channel: com.idealplayer.app.core.model.Channel,
    channelNumber: Int?,
    currentProgram: com.idealplayer.app.data.parser.EpgProgram?,
    nextProgram: com.idealplayer.app.data.parser.EpgProgram?,
    modifier: Modifier = Modifier
) {
    val clockFormat = rememberClockTimeFormat()
    Surface(
        modifier = modifier
            .widthIn(min = 520.dp, max = 920.dp)
            .focusProperties { canFocus = false },
        color = IdealPlayerColors.Surface.copy(alpha = 0.92f),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, IdealPlayerColors.Primary.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PosterImage(
                url = channel.logoUrl,
                contentDescription = channel.name,
                contentScale = ContentScale.Fit,
                fallbackStyle = ArtworkFallbackStyle.Channel,
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(IdealPlayerColors.SurfaceElevated)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (channelNumber != null && channelNumber > 0) {
                        Surface(
                            color = IdealPlayerColors.Primary,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = channelNumber.toString(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = IdealPlayerColors.TextOnPrimary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = channel.name,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = IdealPlayerColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (channel.groupTitle.isNotBlank()) {
                        Text(
                            text = channel.groupTitle,
                            style = MaterialTheme.typography.labelLarge,
                            color = IdealPlayerColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (currentProgram != null) {
                    val start = clockFormat.format(java.util.Date(currentProgram.startTime))
                    val end = clockFormat.format(java.util.Date(currentProgram.endTime))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = currentProgram.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = IdealPlayerColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "$start - $end",
                            style = MaterialTheme.typography.bodyMedium,
                            color = IdealPlayerColors.TextSecondary
                        )
                    }
                    LinearProgressIndicator(
                        progress = { currentProgram.progressFraction },
                        drawStopIndicator = {},
                        gapSize = 0.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape),
                        color = IdealPlayerColors.Primary,
                        trackColor = IdealPlayerColors.CardBorder
                    )
                }
                if (nextProgram != null) {
                    val nextStart = clockFormat.format(java.util.Date(nextProgram.startTime))
                    Text(
                        text = "${stringResource(R.string.player_next_program, nextProgram.title)} • $nextStart",
                        style = MaterialTheme.typography.bodyMedium,
                        color = IdealPlayerColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun TvPlayerIconAction(
    icon: ImageVector,
    contentDescription: String,
    focusRequester: FocusRequester,
    downFocusRequester: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val focusState = rememberTvFocusVisualState(
        isFocused = focused,
        defaultSurface = Color.Transparent,
        focusedSurface = IdealPlayerColors.SurfaceFocus
    )
    Surface(
        modifier = Modifier
            .size(56.dp)
            .graphicsLayer {
                scaleX = focusState.scale
                scaleY = focusState.scale
                shadowElevation = focusState.shadowElevation.toPx()
            }
            .focusRequester(focusRequester)
            .focusProperties {
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
                up = FocusRequester.Cancel
                down = downFocusRequester
            }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .semantics(mergeDescendants = true) {
                this.contentDescription = contentDescription
                role = Role.Button
            }
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = focusState.backgroundColor,
        border = BorderStroke(focusState.borderWidth, focusState.borderColor)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = focusState.contentColor,
                modifier = Modifier.size(36.dp)
            )
        }
    }
}

@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun TvPlayerControlButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    focusRequester: FocusRequester,
    leftFocusRequester: FocusRequester,
    rightFocusRequester: FocusRequester,
    upFocusRequester: FocusRequester,
    downFocusRequester: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val focusState = rememberTvFocusVisualState(
        isFocused = focused,
        defaultSurface = IdealPlayerColors.CardBackground,
        focusedSurface = IdealPlayerColors.SurfaceFocus,
        defaultContentColor = IdealPlayerColors.TextPrimary,
        focusedContentColor = IdealPlayerColors.TextPrimary
    )
    Surface(
        modifier = Modifier
            .size(72.dp)
            .alpha(if (enabled) 1f else 0.42f)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                scaleX = focusState.scale
                scaleY = focusState.scale
                shadowElevation = focusState.shadowElevation.toPx()
                ambientShadowColor = IdealPlayerColors.FocusGlow
                spotShadowColor = IdealPlayerColors.FocusGlow
            }
            .focusRequester(focusRequester)
            .focusProperties {
                canFocus = enabled
                left = leftFocusRequester
                right = rightFocusRequester
                up = upFocusRequester
                down = downFocusRequester
            }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .semantics(mergeDescendants = true) {
                this.contentDescription = contentDescription
                role = Role.Button
                if (!enabled) disabled()
            }
            .clickable(enabled = enabled, onClick = onClick),
        shape = CircleShape,
        color = focusState.backgroundColor,
        border = BorderStroke(
            width = focusState.borderWidth.coerceAtLeast(1.dp),
            color = if (focusState.borderWidth > 0.dp) {
                focusState.borderColor
            } else {
                IdealPlayerColors.CardBorder
            }
        )
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = focusState.contentColor,
                modifier = Modifier.size(40.dp)
            )
        }
    }
}

@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun LegacyTvPlaybackOverlay(
    title: String,
    subtitle: String,
    playbackKind: TvPlaybackKind,
    utilityActions: List<TvOverlayAction>,
    playerState: PlayerState,
    isLivePlayback: Boolean,
    isChannelSwitching: Boolean,
    currentEpgProgram: com.idealplayer.app.data.parser.EpgProgram?,
    nextEpgProgram: com.idealplayer.app.data.parser.EpgProgram?,
    hasPreviousChannel: Boolean,
    hasNextChannel: Boolean,
    sleepTimerRemainingMs: Long?,
    overlayActionRequesters: Map<TvOverlayAction, FocusRequester>,
    onActionFocused: (TvOverlayAction) -> Unit,
    seekBackwardMs: Long,
    seekForwardMs: Long,
    onBack: () -> Unit,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onNext: () -> Unit,
    onOpenChannels: () -> Unit,
    onOpenEpg: () -> Unit,
    onOpenAudio: () -> Unit,
    onOpenSubtitle: () -> Unit,
    onOpenScreenMode: () -> Unit,
    onOpenSettings: () -> Unit,
    onPreviousEpisode: () -> Unit,
    onNextEpisode: () -> Unit
) {
    val shouldShowProgress = !isLivePlayback && playerState.duration > 0L && playerState.isSeekable
    val primaryUpRequester = overlayActionRequesters.getValue(
        if (shouldShowProgress) TvOverlayAction.SEEK else TvOverlayAction.BACK
    )
    val headerDownRequester = overlayActionRequesters.getValue(
        if (shouldShowProgress) TvOverlayAction.SEEK else TvOverlayAction.PLAY_PAUSE
    )
    val previousEnabled = if (isLivePlayback) hasPreviousChannel else playerState.isSeekable
    val nextEnabled = if (isLivePlayback) hasNextChannel else playerState.isSeekable
    val utilityListState = rememberLazyListState()
    var focusedUtilityAction by remember { mutableStateOf<TvOverlayAction?>(null) }
    val resolutionBadge = remember(
        playerState.videoWidth,
        playerState.videoHeight,
        playerState.currentVideoResolution
    ) {
        videoResolutionBadge(playerState.videoWidth, playerState.videoHeight)
            .ifBlank { playerState.currentVideoResolution }
    }
    val fpsBadge = remember(playerState.currentVideoFps) {
        playerState.currentVideoFps.replace("fps", "FPS", ignoreCase = true)
    }
    val networkSpeedBadge = remember(playerState.networkSpeedKbps) {
        formatNetworkSpeed(playerState.networkSpeedKbps)
    }

    LaunchedEffect(focusedUtilityAction, utilityActions) {
        val focusedIndex = utilityActions.indexOf(focusedUtilityAction)
        if (focusedIndex in utilityActions.indices) {
            utilityListState.animateScrollToItem(focusedIndex)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusGroup()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        IdealPlayerColors.Background.copy(alpha = 0.92f),
                        Color.Transparent,
                        Color.Transparent,
                        IdealPlayerColors.Background.copy(alpha = 0.92f)
                    )
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 54.dp, vertical = 38.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvActionChip(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        label = stringResource(R.string.player_exit),
                        focusRequester = overlayActionRequesters.getValue(TvOverlayAction.BACK),
                        downFocusRequester = headerDownRequester,
                        trapDirectionalFocus = true,
                        onFocused = { onActionFocused(TvOverlayAction.BACK) },
                        onClick = onBack
                    )
                    Spacer(modifier = Modifier.width(18.dp))
                    TvContentBadge(playbackKind)
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.widthIn(max = 760.dp)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.displaySmall,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (subtitle.isNotBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = IdealPlayerColors.TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    sleepTimerRemainingMs?.let { remainingMs ->
                        TvStatusBadge(
                            label = stringResource(
                                R.string.player_sleep_timer_badge,
                                StringUtils.formatDuration(remainingMs)
                            ),
                            compact = true
                        )
                    }
                    if (resolutionBadge.isNotBlank()) {
                        TvStatusBadge(label = resolutionBadge, compact = true)
                    }
                    if (fpsBadge.isNotBlank()) {
                        TvStatusBadge(label = fpsBadge, compact = true)
                    }
                    if (networkSpeedBadge.isNotBlank()) {
                        TvStatusBadge(
                            label = stringResource(
                                R.string.player_network_speed_badge,
                                networkSpeedBadge
                            ),
                            compact = true
                        )
                    }
                    if (isChannelSwitching) {
                        TvStatusBadge(
                            label = stringResource(R.string.buffering),
                            background = IdealPlayerColors.Warning.copy(alpha = 0.22f),
                            contentColor = IdealPlayerColors.Warning
                        )
                    } else if (playerState.playbackState == PlaybackState.BUFFERING) {
                        TvStatusBadge(
                            label = stringResource(R.string.buffering),
                            background = IdealPlayerColors.Secondary.copy(alpha = 0.22f),
                            contentColor = IdealPlayerColors.Secondary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding(),
                shape = RoundedCornerShape(if (isLivePlayback) 22.dp else 28.dp),
                color = Color.Black.copy(alpha = 0.72f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                tonalElevation = 8.dp
            ) {
                Column(
                    modifier = Modifier.padding(
                        horizontal = if (isLivePlayback) 18.dp else 22.dp,
                        vertical = if (isLivePlayback) 12.dp else 18.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(
                        if (isLivePlayback) 10.dp else 18.dp
                    )
                ) {
                    if (isLivePlayback && currentEpgProgram != null) {
                        TvEpgStrip(
                            currentProgram = currentEpgProgram,
                            nextProgram = nextEpgProgram,
                            compact = true
                        )
                    }

                    if (shouldShowProgress) {
                        TvSeekBar(
                            currentPosition = playerState.currentPosition,
                            duration = playerState.duration,
                            bufferedPosition = playerState.bufferedPosition,
                            backwardStepMs = seekBackwardMs,
                            forwardStepMs = seekForwardMs,
                            focusRequester = overlayActionRequesters.getValue(TvOverlayAction.SEEK),
                            upFocusRequester = overlayActionRequesters.getValue(TvOverlayAction.BACK),
                            downFocusRequester = overlayActionRequesters.getValue(TvOverlayAction.PLAY_PAUSE),
                            onSeekTo = onSeekTo,
                            onFocused = { onActionFocused(TvOverlayAction.SEEK) }
                        )
                    }

                    Row(
                        modifier = Modifier.focusGroup(),
                        horizontalArrangement = Arrangement.spacedBy(
                            if (isLivePlayback) 12.dp else 18.dp
                        ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TvActionButton(
                            icon = if (isLivePlayback) Icons.Filled.SkipPrevious else Icons.Filled.Replay10,
                            label = if (isLivePlayback) stringResource(R.string.previous_channel) else
                                pluralStringResource(R.plurals.seek_backward_short, tvSeekStepSeconds(seekBackwardMs).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), tvSeekStepSeconds(seekBackwardMs)),
                            enabled = previousEnabled,
                            focusRequester = overlayActionRequesters.getValue(TvOverlayAction.MAIN_PREVIOUS),
                            leftFocusRequester = FocusRequester.Cancel,
                            rightFocusRequester = overlayActionRequesters.getValue(TvOverlayAction.PLAY_PAUSE),
                            upFocusRequester = primaryUpRequester,
                            onFocused = { onActionFocused(TvOverlayAction.MAIN_PREVIOUS) },
                            compact = isLivePlayback,
                            onClick = onPrevious
                        )
                        TvActionButton(
                            icon = if (playerState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            label = if (playerState.isPlaying) stringResource(R.string.action_pause) else
                                stringResource(R.string.action_play),
                            enabled = true,
                            primary = true,
                            focusRequester = overlayActionRequesters.getValue(TvOverlayAction.PLAY_PAUSE),
                            leftFocusRequester = overlayActionRequesters
                                .getValue(TvOverlayAction.MAIN_PREVIOUS)
                                .takeIf { previousEnabled } ?: FocusRequester.Cancel,
                            rightFocusRequester = overlayActionRequesters
                                .getValue(TvOverlayAction.MAIN_NEXT)
                                .takeIf { nextEnabled } ?: FocusRequester.Cancel,
                            upFocusRequester = primaryUpRequester,
                            onFocused = { onActionFocused(TvOverlayAction.PLAY_PAUSE) },
                            compact = isLivePlayback,
                            onClick = onPlayPause
                        )
                        TvActionButton(
                            icon = if (isLivePlayback) Icons.Filled.SkipNext else Icons.Filled.Forward10,
                            label = if (isLivePlayback) stringResource(R.string.next_channel) else
                                pluralStringResource(R.plurals.seek_forward_short, tvSeekStepSeconds(seekForwardMs).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), tvSeekStepSeconds(seekForwardMs)),
                            enabled = nextEnabled,
                            focusRequester = overlayActionRequesters.getValue(TvOverlayAction.MAIN_NEXT),
                            leftFocusRequester = overlayActionRequesters.getValue(TvOverlayAction.PLAY_PAUSE),
                            rightFocusRequester = FocusRequester.Cancel,
                            upFocusRequester = primaryUpRequester,
                            onFocused = { onActionFocused(TvOverlayAction.MAIN_NEXT) },
                            compact = isLivePlayback,
                            onClick = onNext
                        )
                    }

                    LazyRow(
                        state = utilityListState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusGroup(),
                        horizontalArrangement = Arrangement.spacedBy(
                            if (isLivePlayback) 10.dp else 14.dp
                        ),
                        contentPadding = PaddingValues(
                            horizontal = 2.dp,
                            vertical = if (isLivePlayback) 1.dp else 2.dp
                        )
                    ) {
                        itemsIndexed(
                            items = utilityActions,
                            key = { _, action -> action.name }
                        ) { index, action ->
                            val icon = when (action) {
                                TvOverlayAction.CHANNELS -> Icons.AutoMirrored.Filled.List
                                TvOverlayAction.EPG -> Icons.Filled.Info
                                TvOverlayAction.PREVIOUS_EPISODE -> Icons.Filled.SkipPrevious
                                TvOverlayAction.NEXT_EPISODE -> Icons.Filled.SkipNext
                                TvOverlayAction.AUDIO -> Icons.Filled.Audiotrack
                                TvOverlayAction.SUBTITLE -> Icons.Filled.Subtitles
                                TvOverlayAction.SCREEN_MODE -> Icons.Filled.AspectRatio
                                else -> Icons.Filled.Settings
                            }
                            val label = when (action) {
                                TvOverlayAction.CHANNELS -> stringResource(R.string.channel_list)
                                TvOverlayAction.EPG -> stringResource(R.string.epg)
                                TvOverlayAction.PREVIOUS_EPISODE -> stringResource(R.string.previous_episode)
                                TvOverlayAction.NEXT_EPISODE -> stringResource(R.string.next_episode)
                                TvOverlayAction.AUDIO -> stringResource(R.string.setting_audio_track)
                                TvOverlayAction.SUBTITLE -> stringResource(R.string.setting_subtitles)
                                TvOverlayAction.SCREEN_MODE -> stringResource(R.string.setting_display_mode)
                                else -> stringResource(R.string.nav_settings)
                            }
                            val clickAction = when (action) {
                                TvOverlayAction.CHANNELS -> onOpenChannels
                                TvOverlayAction.EPG -> onOpenEpg
                                TvOverlayAction.PREVIOUS_EPISODE -> onPreviousEpisode
                                TvOverlayAction.NEXT_EPISODE -> onNextEpisode
                                TvOverlayAction.AUDIO -> onOpenAudio
                                TvOverlayAction.SUBTITLE -> onOpenSubtitle
                                TvOverlayAction.SCREEN_MODE -> onOpenScreenMode
                                else -> onOpenSettings
                            }
                            TvActionChip(
                                icon = icon,
                                label = label,
                                focusRequester = overlayActionRequesters.getValue(action),
                                // Interior neighbors are intentionally left to LazyRow's
                                // beyond-bounds focus search so an off-screen item is composed and
                                // scrolled into view before focus moves. Only viewport edges trap.
                                leftFocusRequester = FocusRequester.Cancel.takeIf { index == 0 },
                                rightFocusRequester = FocusRequester.Cancel.takeIf {
                                    index == utilityActions.lastIndex
                                },
                                upFocusRequester = overlayActionRequesters.getValue(TvOverlayAction.PLAY_PAUSE),
                                downFocusRequester = FocusRequester.Cancel,
                                onFocused = {
                                    focusedUtilityAction = action
                                    onActionFocused(action)
                                },
                                compact = isLivePlayback,
                                onClick = clickAction
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TvEpgStrip(
    currentProgram: com.idealplayer.app.data.parser.EpgProgram,
    nextProgram: com.idealplayer.app.data.parser.EpgProgram?,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val nowMs = System.currentTimeMillis()
    val duration = (currentProgram.endTime - currentProgram.startTime).coerceAtLeast(1L)
    val progress = ((nowMs - currentProgram.startTime).toFloat() / duration.toFloat())
        .coerceIn(0f, 1f)
    val timeFormatter = rememberClockTimeFormat()
    val startTime = remember(currentProgram.startTime) {
        timeFormatter.format(java.util.Date(currentProgram.startTime))
    }
    val endTime = remember(currentProgram.endTime) {
        timeFormatter.format(java.util.Date(currentProgram.endTime))
    }

    Surface(
        modifier = modifier,
        color = Color.Black.copy(alpha = 0.48f),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (compact) 14.dp else 18.dp,
                    vertical = if (compact) 9.dp else 14.dp
                ),
            verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = IdealPlayerColors.Primary.copy(alpha = 0.9f)
                ) {
                    Text(
                        text = stringResource(R.string.guide_now),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        modifier = Modifier.padding(
                            horizontal = if (compact) 6.dp else 8.dp,
                            vertical = if (compact) 2.dp else 3.dp
                        )
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = currentProgram.title,
                    style = if (compact) MaterialTheme.typography.titleSmall else
                        MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "$startTime - $endTime",
                    style = if (compact) MaterialTheme.typography.bodySmall else
                        MaterialTheme.typography.bodyMedium,
                    color = IdealPlayerColors.TextSecondary
                )
            }

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) 2.dp else 3.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = IdealPlayerColors.Primary,
                trackColor = Color.White.copy(alpha = 0.2f)
            )

            nextProgram?.let { next ->
                Text(
                    text = stringResource(R.string.player_next_program, next.title),
                    style = if (compact) MaterialTheme.typography.bodySmall else
                        MaterialTheme.typography.bodyMedium,
                    color = IdealPlayerColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
