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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import com.idealplayer.app.ui.components.tvLazyItemFocus
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.focused
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.idealplayer.app.R
import com.idealplayer.app.ui.components.rememberClockTimeFormat
import kotlinx.coroutines.flow.StateFlow
import com.idealplayer.app.core.common.StringUtils
import com.idealplayer.app.core.designsystem.theme.IdealPlayerColors
import com.idealplayer.app.core.model.Channel
import com.idealplayer.app.core.model.Episode
import com.idealplayer.app.core.player.AspectRatioMode
import com.idealplayer.app.core.player.PlaybackDiagnostics
import com.idealplayer.app.core.player.PlayerState
import com.idealplayer.app.core.player.TrackKind
import com.idealplayer.app.core.player.VideoQualityMode
import com.idealplayer.app.core.player.formatNetworkSpeed
import com.idealplayer.app.core.player.videoResolutionBadge
import com.idealplayer.app.ui.components.TvFocusContract
import com.idealplayer.app.ui.components.rememberTvFocusVisualState
import com.idealplayer.app.ui.components.resolveTvFocusTarget
import com.idealplayer.app.ui.player.rememberFormattedTracks

@Composable
internal fun TvPlayerPanelHost(
    modifier: Modifier,
    activePanel: TvPlayerPanel,
    playbackKind: TvPlaybackKind,
    hasParentPanel: Boolean,
    preferredSettingsKey: String?,
    playerStates: StateFlow<PlayerState>,
    diagnostics: PlaybackDiagnostics,
    supportsQualitySelection: Boolean,
    channels: List<Channel>,
    channelGroups: List<String>,
    selectedChannelGroup: String?,
    currentChannelId: Long,
    epgPrograms: Map<Long, com.idealplayer.app.data.parser.EpgProgram>,
    currentChannelTitle: String,
    currentChannelEpgPrograms: List<com.idealplayer.app.data.parser.EpgProgram>,
    channelSupportsCatchup: Boolean = false,
    isCatchupPlayback: Boolean = false,
    seasonEpisodes: List<Episode>,
    currentEpisodeId: Long,
    seriesTitle: String,
    sleepTimerActive: Boolean,
    sleepTimerSelectedMinutes: Int,
    sleepTimerRemainingMs: Long,
    sleepTimerOptions: List<Int>,
    onDismiss: () -> Unit,
    onSelectChannel: (Channel) -> Unit,
    onSelectEpisode: (Episode) -> Unit,
    onSelectChannelGroup: (String?) -> Unit,
    onSelectAudio: (Int) -> Unit,
    onSelectSubtitle: (Int) -> Unit,
    onDisableSubtitles: () -> Unit,
    onSelectAspectRatio: (AspectRatioMode) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onSelectQualityMode: (VideoQualityMode) -> Unit,
    onSelectVideoTrack: (Int) -> Unit,
    onSelectSleepTimer: (Int?) -> Unit,
    onOpenScreenModePanel: () -> Unit,
    onOpenQualityPanel: () -> Unit,
    onOpenAudioPanel: () -> Unit,
    onOpenSubtitlePanel: () -> Unit,
    onOpenSpeedPanel: () -> Unit,
    onOpenSleepTimerPanel: () -> Unit,
    onOpenStreamInfoPanel: () -> Unit,
    onRetry: () -> Unit,
    onCopyDiagnostics: () -> Unit,
    onPlayCatchupProgram: (com.idealplayer.app.data.parser.EpgProgram) -> Unit = {},
    onReturnToLive: () -> Unit = {}
) {
    val panelClockFormat = rememberClockTimeFormat()
    val playerState by playerStates.collectAsStateWithLifecycle()
    val formattedAudioTracks = rememberFormattedTracks(
        tracks = playerState.audioTracks,
        kind = TrackKind.AUDIO
    )
    val formattedSubtitleTracks = rememberFormattedTracks(
        tracks = playerState.subtitleTracks,
        kind = TrackKind.SUBTITLE
    )
    val panelDismissLabel = stringResource(
        if (hasParentPanel || activePanel == TvPlayerPanel.CATEGORIES) {
            R.string.player_back
        } else {
            R.string.player_close
        }
    )
    Box(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.62f))
            .focusGroup(),
        contentAlignment = when (activePanel) {
            TvPlayerPanel.CHANNELS,
            TvPlayerPanel.CATEGORIES -> Alignment.CenterStart
            TvPlayerPanel.EPISODES -> Alignment.BottomCenter
            else -> Alignment.CenterEnd
        }
    ) {
        when (activePanel) {
            TvPlayerPanel.NONE -> Unit

            TvPlayerPanel.EPISODES -> {
                TvEpisodeCarouselPanel(
                    seriesTitle = seriesTitle,
                    episodes = seasonEpisodes,
                    currentEpisodeId = currentEpisodeId,
                    dismissLabel = panelDismissLabel,
                    onDismiss = onDismiss,
                    onSelectEpisode = { episode ->
                        if (episode.id == currentEpisodeId) onDismiss() else onSelectEpisode(episode)
                    }
                )
            }

            TvPlayerPanel.CHANNELS -> {
                val favoritesLabel = stringResource(R.string.live_group_favorites)
                val recentLabel = stringResource(R.string.live_group_recent)
                val groupTitleLabel = when (selectedChannelGroup) {
                    com.idealplayer.app.core.model.VirtualLiveGroups.FAVORITES -> favoritesLabel
                    com.idealplayer.app.core.model.VirtualLiveGroups.RECENT -> recentLabel
                    else -> selectedChannelGroup?.takeIf { it.isNotBlank() }
                }
                val panelTitle = groupTitleLabel
                    ?.let { group -> "${stringResource(R.string.channels)} • $group" }
                    ?: stringResource(R.string.channel_list)
                val latestOnDismiss by rememberUpdatedState(onDismiss)
                val latestOnSelectChannel by rememberUpdatedState(onSelectChannel)
                // A group can hold 1000+ channels. Rebuild the options only when their inputs
                // change, not on every recomposition of the panel host.
                val channelOptions = remember(channels, epgPrograms, currentChannelId, panelClockFormat) {
                    channels.map { channel ->
                        val epgProgram = epgPrograms[channel.id]
                        val isCurrentChannel = channel.id == currentChannelId
                        TvPanelOption(
                            key = "channel:${channel.id}",
                            title = formatChannelLabelWithNumber(channel),
                            subtitle = tvChannelPanelSubtitle(epgProgram, panelClockFormat),
                            progressFraction = epgProgram?.progressFraction,
                            selected = isCurrentChannel,
                            onClick = {
                                if (isCurrentChannel) latestOnDismiss() else latestOnSelectChannel(channel)
                            }
                        )
                    }
                }
                TvOptionPanel(
                    title = panelTitle,
                    onDismiss = onDismiss,
                    dismissLabel = panelDismissLabel,
                    edgeToEdge = true,
                    panelSide = TvPanelSide.START,
                    width = 420.dp,
                    items = channelOptions
                )
            }

            TvPlayerPanel.CATEGORIES -> {
                val favoritesLabel = stringResource(R.string.live_group_favorites)
                val recentLabel = stringResource(R.string.live_group_recent)
                val virtualGroups = channelGroups.filter(com.idealplayer.app.core.model.VirtualLiveGroups::isVirtual)
                val providerGroups = channelGroups.filterNot(com.idealplayer.app.core.model.VirtualLiveGroups::isVirtual)
                val categoryItems = buildList {
                    virtualGroups.forEach { group ->
                        val title = when (group) {
                            com.idealplayer.app.core.model.VirtualLiveGroups.FAVORITES -> favoritesLabel
                            com.idealplayer.app.core.model.VirtualLiveGroups.RECENT -> recentLabel
                            else -> group
                        }
                        add(
                            TvPanelOption(
                                key = "channel-group:$group",
                                title = title,
                                selected = group == selectedChannelGroup,
                                onClick = { onSelectChannelGroup(group) }
                            )
                        )
                    }
                    add(
                        TvPanelOption(
                            key = "channel-group:all",
                            title = stringResource(R.string.category_all),
                            selected = selectedChannelGroup.isNullOrBlank(),
                            onClick = { onSelectChannelGroup(null) }
                        )
                    )
                    addAll(
                        providerGroups.map { group ->
                            TvPanelOption(
                                key = "channel-group:$group",
                                title = group,
                                selected = group == selectedChannelGroup,
                                onClick = { onSelectChannelGroup(group) }
                            )
                        }
                    )
                }

                TvOptionPanel(
                    title = stringResource(R.string.categories),
                    onDismiss = onDismiss,
                    dismissLabel = panelDismissLabel,
                    edgeToEdge = true,
                    panelSide = TvPanelSide.START,
                    width = 380.dp,
                    items = if (categoryItems.isNotEmpty()) {
                        categoryItems
                    } else {
                        listOf(
                            TvPanelOption(
                                key = "channel-group:empty",
                                title = stringResource(R.string.no_content),
                                enabled = false,
                                onClick = {}
                            )
                        )
                    }
                )
            }

            TvPlayerPanel.EPG -> {
                val nowMs = remember(currentChannelEpgPrograms) { System.currentTimeMillis() }
                var focusedProgramIndex by remember(currentChannelEpgPrograms) { mutableStateOf<Int?>(null) }
                var expandedProgram by remember(currentChannelEpgPrograms) {
                    mutableStateOf<com.idealplayer.app.data.parser.EpgProgram?>(null)
                }
                val catchupBadge = stringResource(R.string.guide_catchup)
                val focusedProgram = focusedProgramIndex?.let(currentChannelEpgPrograms::getOrNull)
                    ?: currentChannelEpgPrograms.firstOrNull { it.startTime <= nowMs && it.endTime > nowMs }
                    ?: currentChannelEpgPrograms.firstOrNull()
                val displayedProgram = expandedProgram?.takeIf { it == focusedProgram } ?: focusedProgram
                val isExpanded = displayedProgram != null && expandedProgram == displayedProgram

                TvOptionPanel(
                    title = "${stringResource(R.string.epg)} • $currentChannelTitle",
                    onDismiss = onDismiss,
                    dismissLabel = panelDismissLabel,
                    edgeToEdge = true,
                    panelSide = TvPanelSide.END,
                    width = 560.dp,
                    onFocusedIndexChanged = { index ->
                        focusedProgramIndex = index
                        val newlyFocused = index?.let(currentChannelEpgPrograms::getOrNull)
                        if (expandedProgram != null && expandedProgram != newlyFocused) {
                            expandedProgram = null
                        }
                    },
                    headerContent = displayedProgram?.let { program ->
                        {
                            val action = resolveTvEpgProgramAction(
                                program = program,
                                nowMs = nowMs,
                                supportsCatchup = channelSupportsCatchup,
                                isCurrentlyInCatchup = isCatchupPlayback
                            )
                            val hintText = when (action) {
                                TvEpgProgramAction.PLAY_CATCHUP -> stringResource(R.string.epg_action_catchup_hint)
                                TvEpgProgramAction.RETURN_LIVE -> stringResource(R.string.player_go_live)
                                TvEpgProgramAction.SHOW_DETAILS -> when {
                                    program.startTime > nowMs -> stringResource(R.string.epg_program_upcoming)
                                    program.startTime <= nowMs && program.endTime > nowMs ->
                                        stringResource(R.string.player_content_live)
                                    else -> null
                                }
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(IdealPlayerColors.SurfaceElevated.copy(alpha = 0.7f))
                                    .padding(horizontal = 24.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = program.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = IdealPlayerColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (!hintText.isNullOrBlank()) {
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            text = hintText,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = IdealPlayerColors.Primary,
                                            maxLines = 1
                                        )
                                    }
                                }
                                Text(
                                    text = tvEpgPanelSubtitle(program, panelClockFormat),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = IdealPlayerColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = program.description.trim()
                                        .ifBlank { stringResource(R.string.epg_no_description) },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = IdealPlayerColors.TextSecondary,
                                    maxLines = if (isExpanded) 8 else 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            HorizontalDivider(color = IdealPlayerColors.DividerColor)
                        }
                    },
                    items = if (currentChannelEpgPrograms.isNotEmpty()) {
                        currentChannelEpgPrograms.map { program ->
                            val isCurrent = program.startTime <= nowMs && program.endTime > nowMs
                            val action = resolveTvEpgProgramAction(
                                program = program,
                                nowMs = nowMs,
                                supportsCatchup = channelSupportsCatchup,
                                isCurrentlyInCatchup = isCatchupPlayback
                            )
                            val baseSubtitle = tvEpgPanelSubtitle(program, panelClockFormat)
                            val subtitle = if (action == TvEpgProgramAction.PLAY_CATCHUP) {
                                "$baseSubtitle • $catchupBadge"
                            } else {
                                baseSubtitle
                            }
                            TvPanelOption(
                                key = "epg:${program.startTime}:${program.endTime}:${program.title}",
                                title = if (isCurrent) {
                                    stringResource(R.string.player_now_program, program.title)
                                } else {
                                    program.title
                                },
                                subtitle = subtitle,
                                progressFraction = program.progressFraction.takeIf { isCurrent },
                                selected = isCurrent,
                                onClick = {
                                    when (action) {
                                        TvEpgProgramAction.PLAY_CATCHUP -> {
                                            onPlayCatchupProgram(program)
                                            onDismiss()
                                        }
                                        TvEpgProgramAction.RETURN_LIVE -> {
                                            onReturnToLive()
                                            onDismiss()
                                        }
                                        TvEpgProgramAction.SHOW_DETAILS -> {
                                            expandedProgram = if (expandedProgram == program) null else program
                                        }
                                    }
                                }
                            )
                        }
                    } else {
                        listOf(
                            TvPanelOption(
                                key = "epg:empty",
                                title = stringResource(R.string.epg_no_data),
                                enabled = false,
                                onClick = {}
                            )
                        )
                    }
                )
            }

            TvPlayerPanel.AUDIO -> {
                val options = if (formattedAudioTracks.isNotEmpty()) {
                    formattedAudioTracks.map { item ->
                        TvPanelOption(
                            key = "audio:${item.track.index}",
                            title = item.title,
                            subtitle = item.subtitle,
                            selected = item.track.isSelected,
                            onClick = { onSelectAudio(item.track.index) }
                        )
                    }
                } else {
                    listOf(
                        TvPanelOption(
                            key = "audio:empty",
                            title = stringResource(R.string.no_content),
                            enabled = false,
                            onClick = {}
                        )
                    )
                }

                TvOptionPanel(
                    title = stringResource(R.string.setting_audio_track),
                    onDismiss = onDismiss,
                    dismissLabel = panelDismissLabel,
                    items = options
                )
            }

            TvPlayerPanel.SUBTITLE -> {
                val options = buildList {
                    add(
                        TvPanelOption(
                            key = "subtitle:disabled",
                            title = stringResource(R.string.language_off),
                            selected = playerState.selectedSubtitleTrack == -1,
                            onClick = onDisableSubtitles
                        )
                    )
                    addAll(
                        formattedSubtitleTracks.map { item ->
                            TvPanelOption(
                                key = "subtitle:${item.track.index}",
                                title = item.title,
                                subtitle = item.subtitle,
                                selected = item.track.isSelected,
                                onClick = { onSelectSubtitle(item.track.index) }
                            )
                        }
                    )
                }

                TvOptionPanel(
                    title = stringResource(R.string.setting_subtitles),
                    onDismiss = onDismiss,
                    dismissLabel = panelDismissLabel,
                    items = options
                )
            }

            TvPlayerPanel.SCREEN_MODE -> {
                TvOptionPanel(
                    title = stringResource(R.string.setting_display_mode),
                    onDismiss = onDismiss,
                    dismissLabel = panelDismissLabel,
                    items = AspectRatioMode.entries.map { mode ->
                        TvPanelOption(
                            key = "aspect-ratio:${mode.name}",
                            title = tvAspectRatioLabel(mode),
                            selected = playerState.aspectRatioMode == mode,
                            onClick = { onSelectAspectRatio(mode) }
                        )
                    }
                )
            }

            TvPlayerPanel.QUALITY -> {
                val qualityItems = buildList {
                    addAll(
                        VideoQualityMode.entries.map { mode ->
                            TvPanelOption(
                                key = "quality-mode:${mode.name}",
                                title = tvQualityModeLabel(mode),
                                subtitle = stringResource(R.string.player_quality_policy),
                                selected = playerState.videoQualityMode == mode,
                                enabled = supportsQualitySelection,
                                onClick = { onSelectQualityMode(mode) }
                            )
                        }
                    )
                    addAll(
                        playerState.availableQualities
                            .filter { it.index >= 0 }
                            .map { quality ->
                                TvPanelOption(
                                    key = "quality-track:${quality.index}",
                                    title = quality.label,
                                    subtitle = quality.bitrate.takeIf { it > 0 }
                                        ?.let { bitrate -> "${bitrate / 1_000} kbps" },
                                    selected = quality.isSelected,
                                    enabled = supportsQualitySelection,
                                    onClick = { onSelectVideoTrack(quality.index) }
                                )
                            }
                    )
                }
                TvOptionPanel(
                    title = stringResource(R.string.setting_video_quality),
                    onDismiss = onDismiss,
                    dismissLabel = panelDismissLabel,
                    items = qualityItems
                )
            }

            TvPlayerPanel.SPEED -> {
                TvOptionPanel(
                    title = stringResource(R.string.setting_playback_speed),
                    onDismiss = onDismiss,
                    dismissLabel = panelDismissLabel,
                    items = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).map { speed ->
                        TvPanelOption(
                            key = "speed:$speed",
                            title = "${speed}x",
                            selected = playerState.playbackSpeed == speed,
                            onClick = { onSelectSpeed(speed) }
                        )
                    }
                )
            }

            TvPlayerPanel.SLEEP_TIMER -> {
                TvOptionPanel(
                    title = stringResource(R.string.player_sleep_timer),
                    onDismiss = onDismiss,
                    dismissLabel = panelDismissLabel,
                    items = buildList {
                        add(
                            TvPanelOption(
                                key = "sleep-timer:off",
                                title = stringResource(R.string.language_off),
                                selected = !sleepTimerActive,
                                onClick = { onSelectSleepTimer(null) }
                            )
                        )
                        addAll(
                            sleepTimerOptions.map { minutes ->
                                TvPanelOption(
                                    key = "sleep-timer:$minutes",
                                    title = pluralStringResource(R.plurals.player_minutes, minutes, minutes),
                                    subtitle = if (
                                        sleepTimerActive && sleepTimerSelectedMinutes == minutes
                                    ) {
                                        stringResource(
                                            R.string.player_sleep_timer_remaining,
                                            StringUtils.formatDuration(sleepTimerRemainingMs)
                                        )
                                    } else {
                                        null
                                    },
                                    selected = sleepTimerActive && sleepTimerSelectedMinutes == minutes,
                                    onClick = { onSelectSleepTimer(minutes) }
                                )
                            }
                        )
                    }
                )
            }

            TvPlayerPanel.SETTINGS -> {
                TvOptionPanel(
                    title = stringResource(R.string.nav_settings),
                    onDismiss = onDismiss,
                    dismissLabel = panelDismissLabel,
                    preferredFocusKey = preferredSettingsKey,
                    items = buildList {
                        add(
                            TvPanelOption(
                                key = "settings:aspect-ratio",
                                title = stringResource(R.string.setting_display_mode),
                                subtitle = tvAspectRatioLabel(playerState.aspectRatioMode),
                                onClick = onOpenScreenModePanel
                            )
                        )
                        add(
                            TvPanelOption(
                                key = "settings:quality",
                                title = stringResource(R.string.setting_video_quality),
                                subtitle = if (supportsQualitySelection) {
                                    tvQualityModeLabel(playerState.videoQualityMode)
                                } else {
                                    stringResource(R.string.player_not_available)
                                },
                                enabled = supportsQualitySelection,
                                onClick = onOpenQualityPanel
                            )
                        )
                        if (playbackKind != TvPlaybackKind.LIVE) {
                            add(
                                TvPanelOption(
                                    key = "settings:speed",
                                    title = stringResource(R.string.setting_playback_speed),
                                    subtitle = "${playerState.playbackSpeed}x",
                                    onClick = onOpenSpeedPanel
                                )
                            )
                        }
                        add(
                            TvPanelOption(
                                key = "settings:audio",
                                title = stringResource(R.string.setting_audio_track),
                                subtitle = formattedAudioTracks.firstOrNull { it.track.isSelected }?.title
                                    ?: stringResource(R.string.player_not_available),
                                enabled = formattedAudioTracks.isNotEmpty(),
                                onClick = onOpenAudioPanel
                            )
                        )
                        add(
                            TvPanelOption(
                                key = "settings:subtitle",
                                title = stringResource(R.string.setting_subtitles),
                                subtitle = formattedSubtitleTracks.firstOrNull { it.track.isSelected }?.title
                                    ?: stringResource(R.string.language_off),
                                onClick = onOpenSubtitlePanel
                            )
                        )
                        add(
                            TvPanelOption(
                                key = "settings:sleep-timer",
                                title = stringResource(R.string.player_sleep_timer),
                                subtitle = if (sleepTimerActive) {
                                    stringResource(
                                        R.string.player_sleep_timer_remaining,
                                        StringUtils.formatDuration(sleepTimerRemainingMs)
                                    )
                                } else {
                                    stringResource(R.string.language_off)
                                },
                                onClick = onOpenSleepTimerPanel
                            )
                        )
                        add(
                            TvPanelOption(
                                key = "settings:stream-info",
                                title = stringResource(R.string.setting_stream_info),
                                subtitle = videoResolutionBadge(
                                    playerState.videoWidth,
                                    playerState.videoHeight
                                ).ifBlank { playerState.currentVideoResolution.ifBlank { "—" } },
                                onClick = onOpenStreamInfoPanel
                            )
                        )
                        add(
                            TvPanelOption(
                                key = "settings:retry",
                                title = stringResource(R.string.retry),
                                subtitle = stringResource(R.string.player_retry_description),
                                onClick = onRetry
                            )
                        )
                    }
                )
            }

            TvPlayerPanel.STREAM_INFO -> {
                TvInfoPanel(
                    title = stringResource(R.string.setting_stream_info),
                    closeLabel = panelDismissLabel,
                    rows = listOf(
                        stringResource(R.string.player_info_engine) to diagnostics.engineName,
                        stringResource(R.string.player_info_playback) to
                            tvPlaybackStateLabel(playerState.playbackState),
                        stringResource(R.string.player_info_confirmed) to stringResource(
                            if (playerState.isPlaybackConfirmed) R.string.yes else R.string.no
                        ),
                        stringResource(R.string.player_info_resolution) to
                            videoResolutionBadge(
                                playerState.videoWidth,
                                playerState.videoHeight
                            ).ifBlank { playerState.currentVideoResolution.ifBlank { "—" } },
                        stringResource(R.string.player_info_bitrate) to
                            playerState.currentVideoBitrate.ifBlank { "—" },
                        stringResource(R.string.player_info_codec) to
                            playerState.currentVideoCodec.ifBlank { "—" },
                        stringResource(R.string.player_info_fps) to
                            playerState.currentVideoFps.ifBlank { "—" },
                        stringResource(R.string.player_info_network_speed) to
                            formatNetworkSpeed(playerState.networkSpeedKbps).ifBlank { "—" },
                        stringResource(R.string.player_info_buffer) to stringResource(
                            R.string.player_seconds_value,
                            (playerState.bufferedPosition - playerState.currentPosition)
                                .coerceAtLeast(0L) / 1_000f
                        ),
                        stringResource(R.string.player_info_source) to
                            "${diagnostics.streamProtocol}:${diagnostics.streamHost}",
                        stringResource(R.string.player_info_recovery) to when {
                            diagnostics.recovery.isRecovering ->
                                stringResource(R.string.player_recovery_in_progress)
                            diagnostics.recovery.automaticFallbackUsed ->
                                stringResource(R.string.player_recovery_vlc_used)
                            else -> stringResource(R.string.player_recovery_not_used)
                        }
                    ),
                    onCopy = onCopyDiagnostics,
                    onClose = onDismiss
                )
            }
        }
    }
}

@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun TvOptionPanel(
    title: String,
    items: List<TvPanelOption>,
    onDismiss: () -> Unit,
    dismissLabel: String,
    modifier: Modifier = Modifier,
    preferredFocusKey: String? = null,
    edgeToEdge: Boolean = false,
    panelSide: TvPanelSide = TvPanelSide.END,
    width: Dp = 460.dp,
    headerContent: (@Composable () -> Unit)? = null,
    onFocusedIndexChanged: ((Int?) -> Unit)? = null
) {
    val optionKeys = tvStablePlayerPanelKeys(items.map(TvPanelOption::key))
    val rememberedRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val optionRequesters = remember(optionKeys) {
        optionKeys.associateWith { key ->
            rememberedRequesters.getOrPut(key) { FocusRequester() }
        }
    }
    val closeRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val preferredFocusIndex = items.indexOfFirst { item ->
        item.enabled && item.key == preferredFocusKey
    }.takeIf { it >= 0 }
    val initialFocusIndex = preferredFocusIndex ?: tvInitialPlayerPanelFocusIndex(
        selected = items.map(TvPanelOption::selected),
        enabled = items.map(TvPanelOption::enabled)
    )
    val firstEnabledIndex = items.indexOfFirst { it.enabled }.takeIf { it >= 0 }
    val lastEnabledIndex = items.indexOfLast { it.enabled }.takeIf { it >= 0 }
    val closeFocusKey = "__panel_close__"
    val enabledFocusKeys = buildSet {
        items.forEachIndexed { index, item ->
            if (item.enabled) add(optionKeys[index])
        }
        add(closeFocusKey)
    }
    val focusContract = TvFocusContract(
        initialFocusKey = initialFocusIndex?.let(optionKeys::get) ?: closeFocusKey,
        restoreFocusKey = preferredFocusIndex?.let(optionKeys::get),
        backTargetKey = closeFocusKey
    )

    var visualFocusIndex by remember(title) {
        mutableStateOf(initialFocusIndex)
    }
    var focusedOptionKey by remember(title) { mutableStateOf<String?>(null) }
    var entryFocusApplied by remember(title) { mutableStateOf(false) }

    LaunchedEffect(visualFocusIndex) {
        onFocusedIndexChanged?.invoke(visualFocusIndex)
    }

    LaunchedEffect(optionKeys, enabledFocusKeys, focusContract) {
        val focusTarget = resolveTvFocusTarget(
            contract = focusContract,
            enabledKeys = enabledFocusKeys,
            // Compose can temporarily focus the first attached control (Close) while the
            // selected lazy row is still offscreen. That is not a user's restore target.
            rememberedKey = focusedOptionKey.takeIf { entryFocusApplied },
            firstEnabledKey = firstEnabledIndex?.let(optionKeys::get)
        )
        when (focusTarget) {
            closeFocusKey, null -> {
                focusedOptionKey = closeFocusKey
                visualFocusIndex = null
                closeRequester.requestFocusWhenReady("player option panel close $title")
                entryFocusApplied = true
            }
            else -> {
                val focusIndex = optionKeys.indexOf(focusTarget)
                if (focusIndex < 0) return@LaunchedEffect
                focusedOptionKey = focusTarget
                // The selected item can be outside the composed LazyColumn viewport. Scroll
                // first, then wait for a frame before targeting an attached requester.
                listState.scrollToItem(focusIndex)
                val focused = optionRequesters
                    .getValue(focusTarget)
                    .requestFocusWhenReady("player option panel $title")
                visualFocusIndex = focusIndex.takeIf { focused }
                entryFocusApplied = focused
            }
        }
    }

    val compactHeight = LocalConfiguration.current.screenHeightDp < 480
    val panelModifier = if (edgeToEdge) {
        modifier
            .fillMaxHeight()
            .width(width)
    } else {
        modifier
            .padding(horizontal = if (compactHeight) 12.dp else 54.dp,
                vertical = if (compactHeight) 8.dp else 44.dp)
            .width(width)
            .fillMaxHeight(if (compactHeight) 1f else 0.78f)
    }

    Surface(
        modifier = panelModifier,
        shape = if (edgeToEdge) panelSide.edgeShape(28.dp) else RoundedCornerShape(26.dp),
        color = IdealPlayerColors.Surface.copy(alpha = 0.98f),
        tonalElevation = 8.dp,
        border = BorderStroke(1.dp, IdealPlayerColors.CardBorder)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = if (edgeToEdge) 32.dp else 24.dp,
                        end = if (edgeToEdge) 24.dp else 18.dp,
                        top = if (edgeToEdge) 20.dp else 14.dp,
                        bottom = if (edgeToEdge) 20.dp else 14.dp
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TvActionChip(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    label = dismissLabel,
                    focusRequester = closeRequester,
                    // The options list is lazy and can be positioned far from the initially
                    // selected item. Keep the fixed header edges trapped but let DOWN choose a
                    // currently composed option through spatial focus search.
                    leftFocusRequester = FocusRequester.Cancel,
                    rightFocusRequester = FocusRequester.Cancel,
                    upFocusRequester = FocusRequester.Cancel,
                    onFocused = {
                        visualFocusIndex = null
                        if (entryFocusApplied) focusedOptionKey = closeFocusKey
                    },
                    onClick = onDismiss
                )
            }
            HorizontalDivider(color = IdealPlayerColors.DividerColor)
            headerContent?.invoke()
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = if (edgeToEdge) 14.dp else 10.dp,
                    bottom = if (edgeToEdge) 30.dp else 10.dp
                )
            ) {
                if (items.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.no_content),
                            style = MaterialTheme.typography.bodyLarge,
                            color = IdealPlayerColors.TextSecondary,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp)
                        )
                    }
                } else {
                    itemsIndexed(
                        items = items,
                        key = { index, item -> optionKeys[index] }
                    ) { index, item ->
                        // Only the rows whose answer changes recompose on a D-pad step; reading
                        // visualFocusIndex directly invalidated every composed row.
                        val rowVisuallyFocused by remember(index) {
                            derivedStateOf { visualFocusIndex == index }
                        }
                        TvPanelOptionRow(
                            title = item.title,
                            subtitle = item.subtitle,
                            progressFraction = item.progressFraction,
                            selected = item.selected,
                            enabled = item.enabled,
                            visuallyFocused = rowVisuallyFocused,
                            onClick = item.onClick,
                            focusRequester = optionRequesters.getValue(optionKeys[index]),
                            isFirstFocusable = index == firstEnabledIndex,
                            isLastFocusable = index == lastEnabledIndex,
                            closeRequester = closeRequester,
                            onFocused = {
                                visualFocusIndex = index
                                focusedOptionKey = optionKeys[index]
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun TvEpisodeCarouselPanel(
    seriesTitle: String,
    episodes: List<Episode>,
    currentEpisodeId: Long,
    dismissLabel: String,
    onDismiss: () -> Unit,
    onSelectEpisode: (Episode) -> Unit
) {
    val closeRequester = remember { FocusRequester() }
    val rowState = rememberLazyListState()
    val episodeKeys = remember(episodes) { episodes.map { it.id } }
    val episodeFocus = com.idealplayer.app.ui.components.rememberTvLazyListFocus(rowState, episodeKeys)
    var focusedEpisodeId by remember(currentEpisodeId) { mutableStateOf<Long?>(null) }
    var initialFocusApplied by remember(currentEpisodeId) { mutableStateOf(false) }

    LaunchedEffect(episodeKeys, currentEpisodeId) {
        // Metadata/progress refreshes and appended episodes must not return focus to the
        // playing episode while the user is browsing a different card or the close action.
        if (initialFocusApplied && focusedEpisodeId in episodeKeys) return@LaunchedEffect
        if (episodes.isEmpty()) {
            closeRequester.requestFocusWhenReady("episode carousel close")
            return@LaunchedEffect
        }
        val targetId = focusedEpisodeId?.takeIf { it in episodeKeys }
            ?: currentEpisodeId.takeIf { it in episodeKeys } ?: episodeKeys.first()
        if (episodeFocus.navigator.focusItem(targetId)) {
            initialFocusApplied = true
        } else {
            closeRequester.requestFocusWhenReady("episode carousel close fallback")
        }
    }

    val seasonNumber = episodes.firstOrNull { it.id == currentEpisodeId }?.seasonNumber
        ?: episodes.firstOrNull()?.seasonNumber
    val headerTitle = buildString {
        append(stringResource(R.string.episodes))
        if (seasonNumber != null && seasonNumber > 0) {
            append(" • S")
            append(seasonNumber.toString().padStart(2, '0'))
        }
        if (seriesTitle.isNotBlank()) {
            append(" • ")
            append(seriesTitle)
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 48.dp, vertical = 28.dp)
            .focusGroup(),
        shape = RoundedCornerShape(24.dp),
        color = IdealPlayerColors.Surface.copy(alpha = 0.96f),
        tonalElevation = 8.dp,
        border = BorderStroke(1.dp, IdealPlayerColors.CardBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = headerTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = IdealPlayerColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(16.dp))
                val closeDownTarget = episodeFocus.requester(focusedEpisodeId)
                    ?: if (episodes.isEmpty()) FocusRequester.Cancel else FocusRequester.Default
                TvActionChip(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    label = dismissLabel,
                    focusRequester = closeRequester,
                    leftFocusRequester = FocusRequester.Cancel,
                    rightFocusRequester = FocusRequester.Cancel,
                    upFocusRequester = FocusRequester.Cancel,
                    downFocusRequester = closeDownTarget,
                    onFocused = {},
                    onClick = onDismiss
                )
            }

            if (episodes.isEmpty()) {
                Text(
                    text = stringResource(R.string.no_episodes_available),
                    style = MaterialTheme.typography.bodyLarge,
                    color = IdealPlayerColors.TextSecondary,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                LazyRow(
                    state = rowState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp)
                ) {
                    itemsIndexed(
                        items = episodes,
                        key = { _, ep -> ep.id }
                    ) { index, episode ->
                        TvEpisodeCarouselCard(
                            episode = episode,
                            isCurrent = episode.id == currentEpisodeId,
                            modifier = Modifier.tvLazyItemFocus(episodeFocus, episode.id),
                            leftFocusRequester = FocusRequester.Cancel.takeIf { index == 0 },
                            rightFocusRequester = FocusRequester.Cancel.takeIf { index == episodes.lastIndex },
                            upFocusRequester = closeRequester,
                            onFocused = { focusedEpisodeId = episode.id },
                            onClick = { onSelectEpisode(episode) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun TvEpisodeCarouselCard(
    episode: Episode,
    isCurrent: Boolean,
    leftFocusRequester: FocusRequester?,
    rightFocusRequester: FocusRequester?,
    upFocusRequester: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val focusState = rememberTvFocusVisualState(
        isFocused = focused,
        isSelected = isCurrent,
        defaultSurface = IdealPlayerColors.CardBackground,
        focusedSurface = IdealPlayerColors.SurfaceFocus,
        selectedSurface = IdealPlayerColors.SurfaceSelected,
        selectedFocusedSurface = IdealPlayerColors.SurfaceFocus
    )
    val badgeCode = remember(episode.seasonNumber, episode.episodeNumber) {
        buildString {
            if (episode.seasonNumber > 0) {
                append("S")
                append(episode.seasonNumber.toString().padStart(2, '0'))
            }
            append("E")
            append(episode.episodeNumber.coerceAtLeast(1).toString().padStart(2, '0'))
        }
    }
    val progressFraction = remember(episode.lastPosition, episode.totalDuration) {
        if (episode.totalDuration > 0L && episode.lastPosition > 0L) {
            (episode.lastPosition.toFloat() / episode.totalDuration.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }
    }

    Surface(
        modifier = modifier
            .testTag("tv-episode-${episode.id}")
            .width(260.dp)
            .height(136.dp)
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer {
                scaleX = focusState.scale
                scaleY = focusState.scale
                shadowElevation = focusState.shadowElevation.toPx()
                ambientShadowColor = IdealPlayerColors.FocusGlow
                spotShadowColor = IdealPlayerColors.FocusGlow
            }
            .focusProperties {
                if (leftFocusRequester != null) left = leftFocusRequester
                if (rightFocusRequester != null) right = rightFocusRequester
                up = upFocusRequester
                down = FocusRequester.Cancel
            }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = focusState.backgroundColor,
        border = BorderStroke(focusState.borderWidth, focusState.borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (isCurrent) IdealPlayerColors.Primary else IdealPlayerColors.SurfaceElevated
                    ) {
                        Text(
                            text = badgeCode,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (isCurrent) IdealPlayerColors.TextOnPrimary else IdealPlayerColors.TextPrimary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    if (episode.duration > 0) {
                        Text(
                            text = androidx.compose.ui.res.pluralStringResource(
                                R.plurals.player_minutes, episode.duration, episode.duration
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = IdealPlayerColors.TextSecondary
                        )
                    }
                }
                Text(
                    text = episode.name.ifBlank { badgeCode },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (isCurrent || focused) FontWeight.SemiBold else FontWeight.Medium,
                    color = focusState.contentColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (progressFraction != null) {
                LinearProgressIndicator(
                    progress = { progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = IdealPlayerColors.Primary,
                    trackColor = Color.White.copy(alpha = 0.2f)
                )
            } else if (isCurrent) {
                Text(
                    text = stringResource(R.string.player_state_playing),
                    style = MaterialTheme.typography.labelSmall,
                    color = IdealPlayerColors.Primary
                )
            }
        }
    }
}

@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun TvInfoPanel(
    title: String,
    closeLabel: String,
    rows: List<Pair<String, String>>,
    onCopy: () -> Unit,
    onClose: () -> Unit
) {
    val closeRequester = remember { FocusRequester() }
    val copyRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        closeRequester.requestFocusWhenReady("player info panel close action")
    }

    Surface(
        modifier = Modifier
            .padding(horizontal = 54.dp, vertical = 44.dp)
            .width(460.dp)
            .fillMaxHeight(0.82f)
            .focusGroup(),
        shape = RoundedCornerShape(26.dp),
        color = IdealPlayerColors.Surface.copy(alpha = 0.98f),
        tonalElevation = 8.dp,
        border = BorderStroke(1.dp, IdealPlayerColors.CardBorder)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp)
            )
            HorizontalDivider(color = IdealPlayerColors.DividerColor)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 16.dp)
                    .focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TvActionChip(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    label = closeLabel,
                    focusRequester = closeRequester,
                    leftFocusRequester = FocusRequester.Cancel,
                    rightFocusRequester = copyRequester,
                    upFocusRequester = FocusRequester.Cancel,
                    downFocusRequester = FocusRequester.Cancel,
                    onFocused = {},
                    onClick = onClose
                )
                TvActionChip(
                    icon = Icons.Filled.ContentCopy,
                    label = stringResource(R.string.copy_playback_diagnostics),
                    focusRequester = copyRequester,
                    leftFocusRequester = closeRequester,
                    rightFocusRequester = FocusRequester.Cancel,
                    upFocusRequester = FocusRequester.Cancel,
                    downFocusRequester = FocusRequester.Cancel,
                    onFocused = {},
                    onClick = onCopy
                )
            }
            HorizontalDivider(color = IdealPlayerColors.DividerColor)
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(rows, key = { it.first }) { (label, value) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = IdealPlayerColors.TextSecondary
                        )
                        Text(
                            text = value,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
