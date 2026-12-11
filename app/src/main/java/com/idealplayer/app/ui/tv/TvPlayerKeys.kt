package com.idealplayer.app.ui.tv

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.key

internal fun KeyEvent.isTvBackKey(): Boolean {
    return key == Key.Back ||
        key == Key.Escape ||
        nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_BACK
}

internal fun KeyEvent.isTvPlayPauseToggleKey(): Boolean {
    return key == Key.MediaPlayPause ||
        key == Key.Spacebar ||
        nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
}

internal fun KeyEvent.isTvPlayKey(): Boolean {
    return nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_MEDIA_PLAY
}

internal fun KeyEvent.isTvPauseKey(): Boolean {
    return nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_MEDIA_PAUSE ||
        nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_MEDIA_STOP
}

internal fun KeyEvent.isTvPreviousShortcutKey(): Boolean {
    return when (nativeKeyEvent.keyCode) {
        AndroidKeyEvent.KEYCODE_CHANNEL_DOWN,
        AndroidKeyEvent.KEYCODE_PAGE_DOWN,
        AndroidKeyEvent.KEYCODE_MEDIA_PREVIOUS,
        AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> true
        else -> false
    }
}

internal fun KeyEvent.isTvNextShortcutKey(): Boolean {
    return when (nativeKeyEvent.keyCode) {
        AndroidKeyEvent.KEYCODE_CHANNEL_UP,
        AndroidKeyEvent.KEYCODE_PAGE_UP,
        AndroidKeyEvent.KEYCODE_MEDIA_NEXT,
        AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> true
        else -> false
    }
}

internal fun KeyEvent.isTvMenuKey(): Boolean {
    return nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_MENU
}

internal fun KeyEvent.isTvInfoKey(): Boolean {
    return nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_INFO
}

internal fun KeyEvent.isTvCaptionsKey(): Boolean {
    return nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_CAPTIONS
}

internal fun KeyEvent.isTvAudioTrackKey(): Boolean {
    return nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_MEDIA_AUDIO_TRACK
}

internal fun isTvLastChannelKeyCode(keyCode: Int): Boolean =
    keyCode == AndroidKeyEvent.KEYCODE_LAST_CHANNEL

internal fun isTvGuideKeyCode(keyCode: Int): Boolean =
    keyCode == AndroidKeyEvent.KEYCODE_GUIDE

internal fun isTvSearchKeyCode(keyCode: Int): Boolean =
    keyCode == AndroidKeyEvent.KEYCODE_SEARCH

internal fun KeyEvent.isTvLastChannelKey(): Boolean =
    isTvLastChannelKeyCode(nativeKeyEvent.keyCode)

internal fun KeyEvent.isTvGuideKey(): Boolean =
    isTvGuideKeyCode(nativeKeyEvent.keyCode)

internal fun KeyEvent.isTvSearchKey(): Boolean =
    isTvSearchKeyCode(nativeKeyEvent.keyCode)

internal fun KeyEvent.tvRemoteDigit(): String? {
    return when (nativeKeyEvent.keyCode) {
        AndroidKeyEvent.KEYCODE_0,
        AndroidKeyEvent.KEYCODE_NUMPAD_0 -> "0"
        AndroidKeyEvent.KEYCODE_1,
        AndroidKeyEvent.KEYCODE_NUMPAD_1 -> "1"
        AndroidKeyEvent.KEYCODE_2,
        AndroidKeyEvent.KEYCODE_NUMPAD_2 -> "2"
        AndroidKeyEvent.KEYCODE_3,
        AndroidKeyEvent.KEYCODE_NUMPAD_3 -> "3"
        AndroidKeyEvent.KEYCODE_4,
        AndroidKeyEvent.KEYCODE_NUMPAD_4 -> "4"
        AndroidKeyEvent.KEYCODE_5,
        AndroidKeyEvent.KEYCODE_NUMPAD_5 -> "5"
        AndroidKeyEvent.KEYCODE_6,
        AndroidKeyEvent.KEYCODE_NUMPAD_6 -> "6"
        AndroidKeyEvent.KEYCODE_7,
        AndroidKeyEvent.KEYCODE_NUMPAD_7 -> "7"
        AndroidKeyEvent.KEYCODE_8,
        AndroidKeyEvent.KEYCODE_NUMPAD_8 -> "8"
        AndroidKeyEvent.KEYCODE_9,
        AndroidKeyEvent.KEYCODE_NUMPAD_9 -> "9"
        else -> null
    }
}
