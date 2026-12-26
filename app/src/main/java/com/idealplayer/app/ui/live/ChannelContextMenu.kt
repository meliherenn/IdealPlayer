package com.idealplayer.app.ui.live

import android.view.KeyEvent as AndroidKeyEvent
import com.idealplayer.app.core.catchup.supportsCatchupFor
import com.idealplayer.app.core.model.Channel
import com.idealplayer.app.core.model.PlaylistType
import com.idealplayer.app.data.parser.EpgProgram

enum class ChannelContextAction {
    TOGGLE_FAVORITE,
    OPEN_GUIDE,
    OPEN_CATCHUP
}

internal fun channelContextActions(
    channel: Channel,
    playlistType: PlaylistType?
): List<ChannelContextAction> = buildList {
    add(ChannelContextAction.TOGGLE_FAVORITE)
    add(ChannelContextAction.OPEN_GUIDE)
    if (channel.supportsCatchupFor(playlistType)) {
        add(ChannelContextAction.OPEN_CATCHUP)
    }
}

internal fun filterPastCatchupPrograms(
    programs: List<EpgProgram>,
    nowMs: Long,
    limit: Int = 20
): List<EpgProgram> = programs
    .filter { it.startTime > 0L && it.endTime > it.startTime && it.endTime <= nowMs }
    .sortedByDescending(EpgProgram::startTime)
    .take(limit)

internal enum class TvConfirmKeyResult {
    IGNORED,
    CONSUMED,
    CLICK,
    LONG_PRESS
}

/**
 * Distinguishes short OK/Enter presses from long-presses and MENU key presses on TV channel rows.
 * Owning the full press/release sequence prevents Compose clickable from firing onClick when a
 * long-press opens the channel context menu.
 */
internal class TvRowConfirmKeyTracker {
    private var pressActive = false
    private var longPressTriggered = false

    fun onKeyEvent(
        keyCode: Int,
        isKeyDown: Boolean,
        repeatCount: Int,
        isLongPress: Boolean
    ): TvConfirmKeyResult = when (keyCode) {
        AndroidKeyEvent.KEYCODE_MENU -> when {
            isKeyDown && repeatCount == 0 -> TvConfirmKeyResult.LONG_PRESS
            else -> TvConfirmKeyResult.CONSUMED
        }

        AndroidKeyEvent.KEYCODE_DPAD_CENTER,
        AndroidKeyEvent.KEYCODE_ENTER,
        AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> {
            if (isKeyDown) {
                when {
                    repeatCount == 0 && !isLongPress -> {
                        pressActive = true
                        longPressTriggered = false
                        TvConfirmKeyResult.CONSUMED
                    }
                    !longPressTriggered -> {
                        pressActive = true
                        longPressTriggered = true
                        TvConfirmKeyResult.LONG_PRESS
                    }
                    else -> TvConfirmKeyResult.CONSUMED
                }
            } else {
                if (pressActive) {
                    val wasLongPress = longPressTriggered
                    reset()
                    if (wasLongPress) TvConfirmKeyResult.CONSUMED else TvConfirmKeyResult.CLICK
                } else {
                    TvConfirmKeyResult.IGNORED
                }
            }
        }

        else -> TvConfirmKeyResult.IGNORED
    }

    fun reset() {
        pressActive = false
        longPressTriggered = false
    }
}

/**
 * The long press that opens a menu is still held when the menu takes focus. Its repeats and its
 * release must not press the first menu item; only a press that starts inside the menu counts.
 */
internal class HeldConfirmKeyGuard {
    private var freshPressSeen = false

    fun shouldSwallow(keyCode: Int, isKeyDown: Boolean, repeatCount: Int): Boolean {
        val isConfirmKey = keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
            keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
            keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
        if (!isConfirmKey || freshPressSeen) return false
        freshPressSeen = isKeyDown && repeatCount == 0
        return !freshPressSeen
    }
}
