package com.idealplayer.app.ui.live

import android.view.KeyEvent as AndroidKeyEvent
import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.model.Channel
import com.idealplayer.app.core.model.PlaylistType
import com.idealplayer.app.data.parser.EpgProgram
import org.junit.Test

class ChannelContextMenuTest {

    private val baseChannel = Channel(
        id = 1L,
        playlistId = 1L,
        streamId = 0,
        name = "Synthetic News",
        streamUrl = "https://stream.example.test/live/1.ts"
    )

    @Test
    fun `channelContextActions excludes catchup when channel does not support it`() {
        val actions = channelContextActions(baseChannel, PlaylistType.M3U_URL)

        assertThat(actions).containsExactly(
            ChannelContextAction.TOGGLE_FAVORITE,
            ChannelContextAction.OPEN_GUIDE
        ).inOrder()
    }

    @Test
    fun `channelContextActions includes catchup when catchupSource is present`() {
        // supportsCatchup is a constructor default, so copy() must set it with the source (as the
        // catalog mappers do) instead of relying on recomputation.
        val channel = baseChannel.copy(
            catchupSource = "https://stream.example.test/c/{utc}",
            supportsCatchup = true
        )

        val actions = channelContextActions(channel, PlaylistType.M3U_URL)

        assertThat(actions).containsExactly(
            ChannelContextAction.TOGGLE_FAVORITE,
            ChannelContextAction.OPEN_GUIDE,
            ChannelContextAction.OPEN_CATCHUP
        ).inOrder()
    }

    @Test
    fun `channelContextActions includes catchup for Xtream channels with streamId`() {
        val channel = baseChannel.copy(streamId = 99)

        val actions = channelContextActions(channel, PlaylistType.XTREAM_CODES)

        assertThat(actions).containsExactly(
            ChannelContextAction.TOGGLE_FAVORITE,
            ChannelContextAction.OPEN_GUIDE,
            ChannelContextAction.OPEN_CATCHUP
        ).inOrder()
    }

    @Test
    fun `filterPastCatchupPrograms keeps ended valid programs sorted newest first`() {
        val now = 10_000L
        val programs = listOf(
            EpgProgram("ch", "Oldest", startTime = 1_000L, endTime = 2_000L),
            EpgProgram("ch", "Recent", startTime = 5_000L, endTime = 9_000L),
            EpgProgram("ch", "Current", startTime = 9_000L, endTime = 12_000L),
            EpgProgram("ch", "Future", startTime = 12_000L, endTime = 15_000L),
            EpgProgram("ch", "Invalid", startTime = 4_000L, endTime = 4_000L)
        )

        val result = filterPastCatchupPrograms(programs, nowMs = now)

        assertThat(result.map { it.title }).containsExactly("Recent", "Oldest").inOrder()
    }

    @Test
    fun `short OK press triggers click on release`() {
        val tracker = TvRowConfirmKeyTracker()

        assertThat(
            tracker.onKeyEvent(AndroidKeyEvent.KEYCODE_DPAD_CENTER, isKeyDown = true, repeatCount = 0, isLongPress = false)
        ).isEqualTo(TvConfirmKeyResult.CONSUMED)
        assertThat(
            tracker.onKeyEvent(AndroidKeyEvent.KEYCODE_DPAD_CENTER, isKeyDown = false, repeatCount = 0, isLongPress = false)
        ).isEqualTo(TvConfirmKeyResult.CLICK)
    }

    @Test
    fun `holding OK opens menu on first repeat and swallows release click`() {
        val tracker = TvRowConfirmKeyTracker()

        assertThat(
            tracker.onKeyEvent(AndroidKeyEvent.KEYCODE_ENTER, isKeyDown = true, repeatCount = 0, isLongPress = false)
        ).isEqualTo(TvConfirmKeyResult.CONSUMED)
        assertThat(
            tracker.onKeyEvent(AndroidKeyEvent.KEYCODE_ENTER, isKeyDown = true, repeatCount = 1, isLongPress = false)
        ).isEqualTo(TvConfirmKeyResult.LONG_PRESS)
        assertThat(
            tracker.onKeyEvent(AndroidKeyEvent.KEYCODE_ENTER, isKeyDown = true, repeatCount = 2, isLongPress = false)
        ).isEqualTo(TvConfirmKeyResult.CONSUMED)
        assertThat(
            tracker.onKeyEvent(AndroidKeyEvent.KEYCODE_ENTER, isKeyDown = false, repeatCount = 0, isLongPress = false)
        ).isEqualTo(TvConfirmKeyResult.CONSUMED)
    }

    @Test
    fun `isLongPress flag triggers long press even without repeat count`() {
        val tracker = TvRowConfirmKeyTracker()

        assertThat(
            tracker.onKeyEvent(AndroidKeyEvent.KEYCODE_DPAD_CENTER, isKeyDown = true, repeatCount = 0, isLongPress = true)
        ).isEqualTo(TvConfirmKeyResult.LONG_PRESS)
        assertThat(
            tracker.onKeyEvent(AndroidKeyEvent.KEYCODE_DPAD_CENTER, isKeyDown = false, repeatCount = 0, isLongPress = false)
        ).isEqualTo(TvConfirmKeyResult.CONSUMED)
    }

    @Test
    fun `menu key opens context menu on initial key down only`() {
        val tracker = TvRowConfirmKeyTracker()

        assertThat(
            tracker.onKeyEvent(AndroidKeyEvent.KEYCODE_MENU, isKeyDown = true, repeatCount = 0, isLongPress = false)
        ).isEqualTo(TvConfirmKeyResult.LONG_PRESS)
        assertThat(
            tracker.onKeyEvent(AndroidKeyEvent.KEYCODE_MENU, isKeyDown = true, repeatCount = 1, isLongPress = false)
        ).isEqualTo(TvConfirmKeyResult.CONSUMED)
        assertThat(
            tracker.onKeyEvent(AndroidKeyEvent.KEYCODE_MENU, isKeyDown = false, repeatCount = 0, isLongPress = false)
        ).isEqualTo(TvConfirmKeyResult.CONSUMED)
    }

    @Test
    fun `reset clears press state after focus moves to dialog`() {
        val tracker = TvRowConfirmKeyTracker()

        tracker.onKeyEvent(AndroidKeyEvent.KEYCODE_DPAD_CENTER, isKeyDown = true, repeatCount = 0, isLongPress = false)
        tracker.onKeyEvent(AndroidKeyEvent.KEYCODE_DPAD_CENTER, isKeyDown = true, repeatCount = 1, isLongPress = false)
        tracker.reset()

        assertThat(
            tracker.onKeyEvent(AndroidKeyEvent.KEYCODE_DPAD_CENTER, isKeyDown = true, repeatCount = 0, isLongPress = false)
        ).isEqualTo(TvConfirmKeyResult.CONSUMED)
        assertThat(
            tracker.onKeyEvent(AndroidKeyEvent.KEYCODE_DPAD_CENTER, isKeyDown = false, repeatCount = 0, isLongPress = false)
        ).isEqualTo(TvConfirmKeyResult.CLICK)
    }

    @Test
    fun `the long press that opened the menu does not press its first item`() {
        val guard = HeldConfirmKeyGuard()
        val ok = android.view.KeyEvent.KEYCODE_DPAD_CENTER
        assertThat(guard.shouldSwallow(ok, isKeyDown = true, repeatCount = 7)).isTrue()
        assertThat(guard.shouldSwallow(ok, isKeyDown = false, repeatCount = 0)).isTrue()
        assertThat(guard.shouldSwallow(android.view.KeyEvent.KEYCODE_DPAD_DOWN, isKeyDown = true, repeatCount = 0)).isFalse()
        assertThat(guard.shouldSwallow(ok, isKeyDown = true, repeatCount = 0)).isFalse()
        assertThat(guard.shouldSwallow(ok, isKeyDown = false, repeatCount = 0)).isFalse()
    }
}
