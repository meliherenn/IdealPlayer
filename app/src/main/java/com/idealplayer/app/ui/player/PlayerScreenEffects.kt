package com.idealplayer.app.ui.player

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.idealplayer.app.R
import com.idealplayer.app.core.model.Channel
import kotlinx.coroutines.delay

private const val LIVE_EPG_REFRESH_MS = 60_000L

/** Loads now/next for [channel] and keeps it current while the same channel stays on screen. */
@Composable
internal fun LiveEpgRefreshEffect(viewModel: PlayerViewModel, channel: Channel?) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, channel?.id, channel?.epgChannelId, channel?.name) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                viewModel.loadEpgForChannel(channel)
                if (channel == null) break
                delay(LIVE_EPG_REFRESH_MS)
            }
        }
    }
}

/** Tells the viewer that a zap failed and the earlier channel is what they are watching. */
@Composable
internal fun FailedSwitchNoticeEffect(viewModel: PlayerViewModel) {
    val context = LocalContext.current
    val resources = LocalResources.current
    LaunchedEffect(viewModel, context, resources) {
        viewModel.failedSwitchNotice.collect { title ->
            Toast.makeText(
                context,
                resources.getString(R.string.player_switch_failed_returned, title),
                Toast.LENGTH_LONG
            ).show()
        }
    }
}

/**
 * How long the controls stay up, or null when they must not hide by themselves: a screen reader
 * user needs longer than any timeout to move through them.
 */
@Composable
internal fun controlsAutoHideMs(configuredMs: Long): Long? {
    if (rememberScreenReaderActive()) return null
    val base = configuredMs.coerceAtLeast(1_000L)
    return LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(
        originalTimeoutMillis = base,
        containsIcons = true,
        containsText = true,
        containsControls = true
    ) ?: base
}

@Composable
private fun rememberScreenReaderActive(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) {
        context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
    }
    var active by remember(manager) { mutableStateOf(manager.hasSpokenFeedback()) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.AccessibilityStateChangeListener {
            active = manager.hasSpokenFeedback()
        }
        manager?.addAccessibilityStateChangeListener(listener)
        onDispose { manager?.removeAccessibilityStateChangeListener(listener) }
    }
    return active
}

private fun AccessibilityManager?.hasSpokenFeedback(): Boolean = this != null && isEnabled &&
    !getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_SPOKEN).isNullOrEmpty()
