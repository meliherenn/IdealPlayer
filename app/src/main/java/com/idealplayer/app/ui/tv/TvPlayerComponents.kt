package com.idealplayer.app.ui.tv

import android.os.SystemClock
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.focused
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.idealplayer.app.R
import com.idealplayer.app.core.common.StringUtils
import com.idealplayer.app.core.designsystem.theme.A2Shape
import com.idealplayer.app.core.designsystem.theme.IdealPlayerColors
import com.idealplayer.app.core.model.Channel
import com.idealplayer.app.core.model.VirtualLiveGroups
import com.idealplayer.app.core.model.Episode
import com.idealplayer.app.core.player.RetryState
import com.idealplayer.app.core.player.resolveRelativeSeekPosition
import com.idealplayer.app.ui.components.rememberTvFocusVisualState
import timber.log.Timber

@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun TvErrorState(
    message: String,
    retryState: RetryState = RetryState(),
    onRetry: () -> Unit,
    onOpenChannels: (() -> Unit)? = null,
    onExit: () -> Unit
) {
    val retryRequester = remember { FocusRequester() }
    val channelsRequester = remember { FocusRequester() }
    val exitRequester = remember { FocusRequester() }
    val displayMessage = retryState.userMessage.ifBlank { message }

    LaunchedEffect(Unit) {
        retryRequester.requestFocusWhenReady("player error retry action")
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusGroup(),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 740.dp),
            shape = RoundedCornerShape(28.dp),
            color = IdealPlayerColors.Surface.copy(alpha = 0.96f),
            border = BorderStroke(
                1.dp,
                if (retryState.isRetrying) {
                    IdealPlayerColors.Primary.copy(alpha = 0.45f)
                } else {
                    IdealPlayerColors.Error.copy(alpha = 0.4f)
                }
            )
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 32.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                if (retryState.isRetrying) {
                    CircularProgressIndicator(
                        color = IdealPlayerColors.Primary,
                        modifier = Modifier.size(48.dp),
                        strokeWidth = 4.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.ErrorOutline,
                        contentDescription = null,
                        tint = IdealPlayerColors.Error,
                        modifier = Modifier.size(56.dp)
                    )
                }
                Text(
                    text = displayMessage,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                if (retryState.isRetrying && retryState.nextRetryInSeconds > 0) {
                    Text(
                        text = "${retryState.nextRetryInSeconds}s",
                        style = MaterialTheme.typography.headlineMedium,
                        color = IdealPlayerColors.Primary
                    )
                }
                Row(
                    modifier = Modifier.focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvActionChip(
                        icon = Icons.Filled.PlayArrow,
                        label = stringResource(
                            if (retryState.isRetrying) R.string.player_retry_now else R.string.retry
                        ),
                        focusRequester = retryRequester,
                        leftFocusRequester = FocusRequester.Cancel,
                        rightFocusRequester = if (onOpenChannels != null) channelsRequester else exitRequester,
                        upFocusRequester = FocusRequester.Cancel,
                        downFocusRequester = FocusRequester.Cancel,
                        onFocused = {},
                        onClick = onRetry
                    )
                    if (onOpenChannels != null) {
                        TvActionChip(
                            icon = Icons.AutoMirrored.Filled.List,
                            label = stringResource(R.string.player_open_channel_list),
                            focusRequester = channelsRequester,
                            leftFocusRequester = retryRequester,
                            rightFocusRequester = exitRequester,
                            upFocusRequester = FocusRequester.Cancel,
                            downFocusRequester = FocusRequester.Cancel,
                            onFocused = {},
                            onClick = onOpenChannels
                        )
                    }
                    TvActionChip(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        label = stringResource(R.string.player_exit),
                        focusRequester = exitRequester,
                        leftFocusRequester = if (onOpenChannels != null) channelsRequester else retryRequester,
                        rightFocusRequester = FocusRequester.Cancel,
                        upFocusRequester = FocusRequester.Cancel,
                        downFocusRequester = FocusRequester.Cancel,
                        onFocused = {},
                        onClick = onExit
                    )
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun TvActionButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    leftFocusRequester: FocusRequester? = null,
    rightFocusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    primary: Boolean = false,
    compact: Boolean = false
) {
    // Focus belongs to this stable control node; changing Play/Pause text must not erase the
    // visual state while the actual Compose focus remains on the same node.
    var isFocused by remember { mutableStateOf(false) }
    val focusState = rememberTvFocusVisualState(
        isFocused = isFocused,
        isSelected = false,
        defaultSurface = IdealPlayerColors.CardBackground,
        selectedSurface = IdealPlayerColors.SurfaceSelected,
        focusedSurface = IdealPlayerColors.SurfaceFocus,
        selectedFocusedSurface = IdealPlayerColors.SurfaceFocus,
        defaultContentColor = IdealPlayerColors.TextPrimary,
        defaultSecondaryContentColor = IdealPlayerColors.TextSecondary,
        selectedContentColor = IdealPlayerColors.TextPrimary,
        focusedContentColor = IdealPlayerColors.TextPrimary,
        selectedFocusedContentColor = IdealPlayerColors.TextPrimary,
        selectedBorderColor = IdealPlayerColors.SelectedBorder,
        focusedBorderColor = IdealPlayerColors.FocusBorder,
        selectedFocusedBorderColor = IdealPlayerColors.FocusBorder,
        selectedAccentColor = Color.Transparent,
        focusedAccentColor = Color.Transparent,
        selectedFocusedAccentColor = Color.Transparent
    )

    Surface(
        modifier = Modifier
            .alpha(if (enabled) 1f else 0.42f)
            .zIndex(if (isFocused) 1f else 0f)
            .graphicsLayer {
                scaleX = focusState.scale
                scaleY = focusState.scale
                shadowElevation = focusState.shadowElevation.toPx()
            }
            .focusRequester(focusRequester)
            .focusProperties {
                canFocus = enabled
                leftFocusRequester?.let { left = it }
                rightFocusRequester?.let { right = it }
                upFocusRequester?.let { up = it }
                downFocusRequester?.let { down = it }
            }
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .semantics(mergeDescendants = true) {
                this.contentDescription = label
                role = Role.Button
                if (!enabled) disabled()
            }
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(if (compact) 22.dp else 28.dp),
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
        Row(
            modifier = Modifier
                .padding(
                    horizontal = if (compact) 18.dp else 24.dp,
                    vertical = if (compact) 12.dp else 18.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 9.dp else 12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = focusState.contentColor,
                modifier = Modifier.size(
                    when {
                        compact && primary -> 34.dp
                        compact -> 28.dp
                        primary -> 42.dp
                        else -> 34.dp
                    }
                )
            )
            Text(
                text = label,
                style = when {
                    compact && primary -> MaterialTheme.typography.titleMedium
                    compact -> MaterialTheme.typography.titleSmall
                    primary -> MaterialTheme.typography.titleLarge
                    else -> MaterialTheme.typography.titleMedium
                },
                color = focusState.contentColor,
                fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Medium
            )
        }
    }
}

@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun TvActionChip(
    icon: ImageVector,
    label: String,
    focusRequester: FocusRequester? = null,
    leftFocusRequester: FocusRequester? = null,
    rightFocusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    trapDirectionalFocus: Boolean = false,
    compact: Boolean = false,
    onFocused: () -> Unit,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val focusState = rememberTvFocusVisualState(
        isFocused = isFocused,
        defaultSurface = IdealPlayerColors.SurfaceElevated,
        selectedSurface = IdealPlayerColors.SurfaceSelected,
        focusedSurface = IdealPlayerColors.SurfaceFocus,
        selectedFocusedSurface = IdealPlayerColors.SurfaceFocus,
        defaultContentColor = IdealPlayerColors.TextPrimary,
        defaultSecondaryContentColor = IdealPlayerColors.TextSecondary,
        selectedContentColor = IdealPlayerColors.TextPrimary,
        focusedContentColor = IdealPlayerColors.TextPrimary,
        selectedFocusedContentColor = IdealPlayerColors.TextPrimary,
        selectedBorderColor = IdealPlayerColors.SelectedBorder,
        focusedBorderColor = IdealPlayerColors.FocusBorder,
        selectedFocusedBorderColor = IdealPlayerColors.FocusBorder,
        selectedAccentColor = Color.Transparent,
        focusedAccentColor = Color.Transparent,
        selectedFocusedAccentColor = Color.Transparent
    )

    Surface(
        modifier = Modifier
            .defaultMinSize(minHeight = 56.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .then(
                if (
                    trapDirectionalFocus || leftFocusRequester != null ||
                    rightFocusRequester != null || upFocusRequester != null ||
                    downFocusRequester != null
                ) {
                    Modifier.focusProperties {
                        if (leftFocusRequester != null) left = leftFocusRequester
                        else if (trapDirectionalFocus) left = FocusRequester.Cancel
                        if (rightFocusRequester != null) right = rightFocusRequester
                        else if (trapDirectionalFocus) right = FocusRequester.Cancel
                        if (upFocusRequester != null) up = upFocusRequester
                        else if (trapDirectionalFocus) up = FocusRequester.Cancel
                        if (downFocusRequester != null) down = downFocusRequester
                        else if (trapDirectionalFocus) down = FocusRequester.Cancel
                    }
                } else {
                    Modifier
                }
            )
            .graphicsLayer {
                scaleX = focusState.scale
                scaleY = focusState.scale
                shadowElevation = focusState.shadowElevation.toPx()
            }
            .zIndex(if (isFocused) 1f else 0f)
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .semantics(mergeDescendants = true) {
                this.contentDescription = label
                role = Role.Button
            }
            .clickable(onClick = onClick),
        shape = A2Shape.large,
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
        Row(
            modifier = Modifier
                .padding(
                    horizontal = 16.dp,
                    vertical = 12.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = focusState.contentColor,
                modifier = Modifier.size(28.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                color = focusState.contentColor
            )
        }
    }
}

internal fun FocusRequester.requestFocusOnce(reason: String): Boolean {
    return runCatching {
        requestFocus()
    }
        .getOrElse { error ->
            Timber.tag(TV_PLAYER_LOG_TAG).w(
                "Unable to request focus for %s: %s",
                reason,
                error.javaClass.simpleName
            )
            false
        }
}

internal suspend fun FocusRequester.requestFocusWhenReady(
    reason: String,
    maximumFrames: Int = 3
): Boolean {
    repeat(maximumFrames.coerceAtLeast(1)) {
        withFrameNanos { }
        if (requestFocusOnce(reason)) return true
    }
    Timber.tag(TV_PLAYER_LOG_TAG).w("Focus target was not attached after composition: %s", reason)
    return false
}

@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun TvPanelOptionRow(
    title: String,
    subtitle: String?,
    progressFraction: Float?,
    selected: Boolean,
    enabled: Boolean,
    visuallyFocused: Boolean,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    isFirstFocusable: Boolean,
    isLastFocusable: Boolean,
    closeRequester: FocusRequester,
    onFocused: () -> Unit = {}
) {
    // The Lazy item key identifies this control. Async track/EPG selection updates must not
    // erase its visual focus while Compose focus remains on the same node.
    var hasRealFocus by remember { mutableStateOf(false) }

    val isVisuallyFocused = hasRealFocus || visuallyFocused

    val focusState = rememberTvFocusVisualState(
        isFocused = isVisuallyFocused,
        isSelected = selected,
        defaultSurface = Color.Transparent,
        selectedSurface = IdealPlayerColors.SurfaceSelected,
        focusedSurface = IdealPlayerColors.SurfaceFocus,
        selectedFocusedSurface = IdealPlayerColors.SurfaceFocus,
        defaultContentColor = IdealPlayerColors.TextPrimary,
        defaultSecondaryContentColor = IdealPlayerColors.TextSecondary,
        selectedContentColor = IdealPlayerColors.TextPrimary,
        focusedContentColor = IdealPlayerColors.TextPrimary,
        selectedFocusedContentColor = IdealPlayerColors.TextPrimary,
        selectedBorderColor = IdealPlayerColors.SelectedBorder,
        focusedBorderColor = IdealPlayerColors.FocusBorder,
        selectedFocusedBorderColor = IdealPlayerColors.FocusBorder
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .alpha(if (enabled) 1f else 0.52f)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties {
                // The panel header exposes an explicit close affordance. At list boundaries
                // keep focus inside the panel instead of letting a D-pad event reach the player
                // root or a removed Lazy item.
                if (isFirstFocusable) up = closeRequester
                if (isLastFocusable) down = FocusRequester.Cancel
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
            }
            .graphicsLayer {
                scaleX = focusState.scale
                scaleY = focusState.scale
                shadowElevation = focusState.shadowElevation.toPx()
            }
            .onFocusChanged {
                hasRealFocus = it.isFocused
                if (it.isFocused) {
                    onFocused()
                }
            }
            // One node per row: with any accessibility service enabled, Compose walks the
            // semantics tree after each D-pad step; merged children are still walked.
            .clearAndSetSemantics {
                contentDescription = listOfNotNull(title, subtitle?.takeIf(String::isNotBlank)).joinToString(", ")
                this.selected = selected
                focused = hasRealFocus
                role = Role.Button
                if (!enabled) disabled() else this.onClick(label = null) { onClick(); true }
                progressFraction?.let { progress ->
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        current = progress.coerceIn(0f, 1f),
                        range = 0f..1f
                    )
                }
            }
            // Focus is drawn by the row's own colors/border/scale/bar; the default ripple only
            // added a second focus state layer drawn on every focus change.
            .clickable(
                interactionSource = null,
                indication = null,
                enabled = enabled,
                onClick = onClick
            ),
        shape = RoundedCornerShape(18.dp),
        color = focusState.backgroundColor,
        border = BorderStroke(
            width = focusState.borderWidth,
            color = focusState.borderColor
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(if (isVisuallyFocused) 8.dp else if (selected) 4.dp else 0.dp)
                    .height(42.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(
                        when {
                            isVisuallyFocused -> IdealPlayerColors.Primary
                            selected -> IdealPlayerColors.Secondary
                            else -> Color.Transparent
                        }
                    )
            )

            if (isVisuallyFocused || selected) {
                Spacer(modifier = Modifier.width(12.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = focusState.contentColor
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = focusState.secondaryContentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                progressFraction?.let { progress ->
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth(0.76f)
                            .height(2.dp)
                            .clip(RoundedCornerShape(1.dp)),
                        color = IdealPlayerColors.Primary,
                        trackColor = Color.White.copy(alpha = 0.14f)
                    )
                }
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = IdealPlayerColors.Secondary
                )
            }
        }
    }
}

@Composable
internal fun TvContentBadge(playbackKind: TvPlaybackKind) {
    val label = stringResource(
        when (playbackKind) {
            TvPlaybackKind.LIVE -> R.string.player_content_live
            TvPlaybackKind.MOVIE -> R.string.player_content_movie
            TvPlaybackKind.SERIES -> R.string.player_content_series
        }
    )
    val accent = when (playbackKind) {
        TvPlaybackKind.LIVE -> IdealPlayerColors.Error
        TvPlaybackKind.MOVIE -> IdealPlayerColors.Primary
        TvPlaybackKind.SERIES -> IdealPlayerColors.Secondary
    }
    TvStatusBadge(
        label = label,
        background = accent.copy(alpha = 0.2f),
        contentColor = accent
    )
}

@Composable
internal fun TvStatusBadge(
    label: String,
    background: Color = Color.White.copy(alpha = 0.08f),
    contentColor: Color = Color.White,
    compact: Boolean = false
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = background,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f))
    ) {
        Text(
            text = label,
            style = if (compact) MaterialTheme.typography.labelMedium else
                MaterialTheme.typography.labelLarge,
            color = contentColor,
            modifier = Modifier.padding(
                horizontal = if (compact) 10.dp else 14.dp,
                vertical = if (compact) 5.dp else 8.dp
            )
        )
    }
}

internal fun tvPlaybackSubtitle(
    isLivePlayback: Boolean,
    isSeriesPlayback: Boolean,
    sessionEpisode: Episode?,
    currentChannel: Channel?,
    liveGroup: String
): String {
    return when {
        isLivePlayback -> {
            listOfNotNull(
                currentChannel?.groupTitle?.takeIf { it.isNotBlank() },
                liveGroup.takeIf { it.isNotBlank() && !VirtualLiveGroups.isVirtual(it) }
            ).distinct().joinToString(" • ")
        }

        isSeriesPlayback && sessionEpisode != null -> {
            buildString {
                append("S")
                append(sessionEpisode.seasonNumber)
                append("E")
                append(sessionEpisode.episodeNumber)
                if (sessionEpisode.name.isNotBlank()) {
                    append(" • ")
                    append(sessionEpisode.name)
                }
            }
        }

        else -> ""
    }
}


// ─── TV D-pad Seek Bar ─────────────────────────────────────────────────────────
// Left / Right move a scrub target (accelerating while held); playback seeks once, after the
// presses stop or on OK. Seeking on every press re-opened the IPTV stream each time, and the
// bar snapped back when a slow seek took longer than its catch-up window.
@Composable
@OptIn(ExperimentalComposeUiApi::class)
internal fun TvSeekBar(
    currentPosition: Long,
    duration: Long,
    bufferedPosition: Long,
    backwardStepMs: Long,
    forwardStepMs: Long,
    focusRequester: FocusRequester,
    upFocusRequester: FocusRequester,
    downFocusRequester: FocusRequester,
    onSeekTo: (Long) -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    var scrubPosition by remember { mutableLongStateOf(currentPosition.coerceIn(0L, duration)) }
    var pendingSeekElapsedMs by remember { mutableLongStateOf(0L) }
    var scrubbing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var commitJob by remember { mutableStateOf<Job?>(null) }
    val latestOnSeekTo by rememberUpdatedState(onSeekTo)

    fun commitScrub() {
        commitJob?.cancel()
        commitJob = null
        if (!scrubbing) return
        scrubbing = false
        pendingSeekElapsedMs = SystemClock.elapsedRealtime()
        latestOnSeekTo(scrubPosition)
    }

    fun scrubBy(deltaMs: Long) {
        scrubPosition = resolveRelativeSeekPosition(
            currentPosition = scrubPosition,
            deltaMs = deltaMs,
            duration = duration,
            isSeekable = true
        ) ?: scrubPosition
        scrubbing = true
        commitJob?.cancel()
        commitJob = scope.launch {
            delay(TV_SCRUB_COMMIT_DELAY_MS)
            commitScrub()
        }
    }

    DisposableEffect(Unit) {
        // Closing the panel mid-scrub still applies the chosen position.
        onDispose { if (scrubbing) latestOnSeekTo(scrubPosition) }
    }

    LaunchedEffect(currentPosition, duration, isFocused) {
        if (scrubbing) return@LaunchedEffect
        if (!isFocused) {
            scrubPosition = currentPosition.coerceIn(0L, duration)
            pendingSeekElapsedMs = 0L
        } else {
            val pendingAgeMs = if (pendingSeekElapsedMs > 0L) {
                SystemClock.elapsedRealtime() - pendingSeekElapsedMs
            } else {
                Long.MAX_VALUE
            }
            val resolvedPosition = tvResolvedScrubPosition(
                enginePosition = currentPosition,
                localPosition = scrubPosition,
                duration = duration,
                pendingAgeMs = pendingAgeMs,
                pendingTimeoutMs = TV_SCRUB_SEEK_SETTLE_TIMEOUT_MS
            )
            if (resolvedPosition == currentPosition.coerceIn(0L, duration)) {
                pendingSeekElapsedMs = 0L
            }
            scrubPosition = resolvedPosition
        }
    }

    val progress = if (duration > 0L) {
        (scrubPosition.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val bufferedProgress = if (duration > 0L) {
        (bufferedPosition.toFloat() / duration.toFloat()).coerceIn(progress, 1f)
    } else 0f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag(TV_PLAYER_SEEK_BAR_TEST_TAG)
            .focusRequester(focusRequester)
            .focusProperties {
                left = FocusRequester.Cancel
                right = FocusRequester.Cancel
                up = upFocusRequester
                down = downFocusRequester
            }
            .onFocusChanged {
                isFocused = it.isFocused
                if (it.isFocused) {
                    onFocused()
                    scrubPosition = currentPosition.coerceIn(0L, duration)
                    pendingSeekElapsedMs = 0L
                } else {
                    // Leaving the bar applies the chosen position instead of dropping it.
                    commitScrub()
                }
            }
            .onPreviewKeyEvent { event ->
                if (!isFocused) return@onPreviewKeyEvent false
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionLeft -> {
                        scrubBy(-tvScrubStepMs(backwardStepMs, event.nativeKeyEvent.repeatCount, duration))
                        true
                    }
                    Key.DirectionRight -> {
                        scrubBy(tvScrubStepMs(forwardStepMs, event.nativeKeyEvent.repeatCount, duration))
                        true
                    }
                    Key.DirectionCenter, Key.Enter -> {
                        if (scrubbing) commitScrub() else latestOnSeekTo(scrubPosition)
                        true
                    }
                    else -> false
                }
            }
            .focusable()
            .padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (isFocused) 16.dp else 10.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            LinearProgressIndicator(
                progress = { bufferedProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (isFocused) 8.dp else 5.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = Color.White.copy(alpha = 0.3f),
                trackColor = Color.White.copy(alpha = 0.14f)
            )
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (isFocused) 8.dp else 5.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = if (isFocused) IdealPlayerColors.Primary else Color.White.copy(alpha = 0.88f),
                trackColor = Color.Transparent
            )
            val thumbSize = if (isFocused) 16.dp else 10.dp
            Box(
                modifier = Modifier
                    .offset(x = (maxWidth - thumbSize) * progress)
                    .size(thumbSize)
                    .clip(CircleShape)
                    .background(if (isFocused) IdealPlayerColors.Primary else Color.White)
                    .border(
                        width = if (isFocused) 2.dp else 1.dp,
                        color = Color.Black.copy(alpha = 0.45f),
                        shape = CircleShape
                    )
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = StringUtils.formatDuration(scrubPosition),
                style = MaterialTheme.typography.labelLarge,
                color = if (isFocused) IdealPlayerColors.Primary else Color.White
            )
            if (isFocused) {
                Text(
                    text = stringResource(
                        R.string.tv_seek_controls_hint,
                        pluralStringResource(
                            R.plurals.seek_backward_short,
                            tvSeekStepSeconds(backwardStepMs).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), tvSeekStepSeconds(backwardStepMs)
                        ),
                        pluralStringResource(
                            R.plurals.seek_forward_short,
                            tvSeekStepSeconds(forwardStepMs).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), tvSeekStepSeconds(forwardStepMs)
                        )
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = IdealPlayerColors.Primary.copy(alpha = 0.8f)
                )
            }
            Text(
                text = stringResource(
                    R.string.player_duration_remaining,
                    StringUtils.formatDuration(duration),
                    StringUtils.formatDuration((duration - scrubPosition).coerceAtLeast(0L))
                ),
                style = MaterialTheme.typography.labelLarge,
                color = Color.White
            )
        }
    }
}
