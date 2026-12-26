package com.idealplayer.app.ui.mobile

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LiveTvLayoutTest {
    @Test
    fun `only a wide tablet has room for list and player`() {
        assertThat(hasRoomForListAndPlayer(1280f, 800f, isTablet = true)).isTrue()
        assertThat(hasRoomForListAndPlayer(800f, 1280f, isTablet = true)).isFalse()
        assertThat(hasRoomForListAndPlayer(1100f, 1200f, isTablet = true)).isFalse()
        // A large phone in landscape is wide enough, but far too low for two columns.
        assertThat(hasRoomForListAndPlayer(960f, 432f, isTablet = false)).isFalse()
    }

    @Test
    fun `rotating a tablet to portrait keeps the channel playing on the whole screen`() {
        assertThat(resolveLiveTvLayout(hasRoomForBoth = true, isPlayingInline = true, wantsFullscreen = false))
            .isEqualTo(LiveTvLayout.SPLIT)
        assertThat(resolveLiveTvLayout(hasRoomForBoth = false, isPlayingInline = true, wantsFullscreen = false))
            .isEqualTo(LiveTvLayout.FULLSCREEN)
    }

    @Test
    fun `full screen needs a playing channel`() {
        assertThat(resolveLiveTvLayout(hasRoomForBoth = true, isPlayingInline = true, wantsFullscreen = true))
            .isEqualTo(LiveTvLayout.FULLSCREEN)
        assertThat(resolveLiveTvLayout(hasRoomForBoth = true, isPlayingInline = false, wantsFullscreen = true))
            .isEqualTo(LiveTvLayout.SPLIT)
        assertThat(resolveLiveTvLayout(hasRoomForBoth = false, isPlayingInline = false, wantsFullscreen = false))
            .isEqualTo(LiveTvLayout.LIST)
    }
}
