package com.idealplayer.app.ui.tv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.idealplayer.app.R
import com.idealplayer.app.core.player.PlaybackState
import com.idealplayer.app.core.player.PlayerState
import com.idealplayer.app.core.designsystem.theme.IdealPlayerColors
import kotlinx.coroutines.flow.StateFlow

/** How long before the end of an episode the TV "up next" card appears. */
internal const val TV_UP_NEXT_WINDOW_MS = 20_000L
private const val TV_UP_NEXT_MIN_DURATION_MS = 60_000L

/**
 * Seconds until the episode ends while inside the up-next window, 0 once it has ended, or null
 * when the card should not show (too early, unknown duration, or a very short clip).
 */
internal fun tvUpNextSecondsLeft(playbackState: PlaybackState, position: Long, duration: Long): Int? {
    if (playbackState == PlaybackState.ENDED) return 0
    if (duration < TV_UP_NEXT_MIN_DURATION_MS || position <= 0L) return null
    val left = duration - position
    if (left > TV_UP_NEXT_WINDOW_MS) return null
    return ((left.coerceAtLeast(0L) + 999L) / 1000L).toInt()
}

/**
 * Bottom-end card shown near the end of an episode when a next episode exists. It never takes
 * focus: the player root maps OK to "play now" and Back to "cancel" while [onVisibleChange]
 * reports it visible. It collects playback progress itself so the player root does not
 * recompose on every position tick.
 */
@Composable
internal fun TvUpNextCard(
    states: StateFlow<PlayerState>,
    nextEpisodeLabel: String,
    autoPlay: Boolean,
    suppressed: Boolean,
    onVisibleChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by states.collectAsStateWithLifecycle()
    val secondsLeft = tvUpNextSecondsLeft(state.playbackState, state.currentPosition, state.duration)
    val visible = secondsLeft != null && !suppressed
    LaunchedEffect(visible) { onVisibleChange(visible) }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220)) + slideInHorizontally(tween(220)) { it / 3 },
        exit = fadeOut(tween(180)) + slideOutHorizontally(tween(180)) { it / 3 },
        modifier = modifier
    ) {
        val shape = RoundedCornerShape(18.dp)
        Column(
            modifier = Modifier
                .widthIn(min = 320.dp, max = 420.dp)
                .background(Color.Black.copy(alpha = 0.82f), shape)
                .border(1.dp, IdealPlayerColors.Primary.copy(alpha = 0.7f), shape)
                .padding(horizontal = 22.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.up_next),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = IdealPlayerColors.Primary
            )
            Text(
                text = nextEpisodeLabel,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (autoPlay && secondsLeft != null && secondsLeft > 0) {
                Text(
                    text = stringResource(R.string.tv_up_next_countdown, secondsLeft),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.86f)
                )
            }
            Text(
                text = stringResource(R.string.tv_up_next_hint),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.62f)
            )
        }
    }
}
