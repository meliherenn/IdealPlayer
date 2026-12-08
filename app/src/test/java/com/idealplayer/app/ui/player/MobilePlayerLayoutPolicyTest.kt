package com.idealplayer.app.ui.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MobilePlayerLayoutPolicyTest {
    @Test
    fun `compact landscape phone keeps controls in stacked layout`() {
        assertThat(MobilePlayerLayoutPolicy.usesExpandedTransport(widthDp = 731f)).isFalse()
    }

    @Test
    fun `expanded transport starts at safe width`() {
        assertThat(MobilePlayerLayoutPolicy.usesExpandedTransport(widthDp = 839.9f)).isFalse()
        assertThat(MobilePlayerLayoutPolicy.usesExpandedTransport(widthDp = 840f)).isTrue()
    }

    @Test
    fun `top bar options button appears only when expanded transport omits bottom options`() {
        assertThat(MobilePlayerLayoutPolicy.showsTopBarOptionsAction(widthDp = 411f)).isFalse()
        assertThat(MobilePlayerLayoutPolicy.showsTopBarOptionsAction(widthDp = 731f)).isFalse()
        assertThat(MobilePlayerLayoutPolicy.showsTopBarOptionsAction(widthDp = 840f)).isTrue()
        assertThat(MobilePlayerLayoutPolicy.showsTopBarOptionsAction(widthDp = 914f)).isTrue()
    }

    @Test
    fun `top bar channel list appears in landscape live playback when channels exist`() {
        assertThat(
            MobilePlayerLayoutPolicy.showsTopBarChannelListAction(
                widthDp = 914f,
                isLandscape = true,
                isLivePlayback = true,
                hasAvailableChannels = true
            )
        ).isTrue()
        assertThat(
            MobilePlayerLayoutPolicy.showsTopBarChannelListAction(
                widthDp = 731f,
                isLandscape = true,
                isLivePlayback = true,
                hasAvailableChannels = true
            )
        ).isTrue()
        assertThat(
            MobilePlayerLayoutPolicy.showsTopBarChannelListAction(
                widthDp = 411f,
                isLandscape = false,
                isLivePlayback = true,
                hasAvailableChannels = true
            )
        ).isFalse()
        assertThat(
            MobilePlayerLayoutPolicy.showsTopBarChannelListAction(
                widthDp = 914f,
                isLandscape = true,
                isLivePlayback = false,
                hasAvailableChannels = true
            )
        ).isFalse()
        assertThat(
            MobilePlayerLayoutPolicy.showsTopBarChannelListAction(
                widthDp = 914f,
                isLandscape = true,
                isLivePlayback = true,
                hasAvailableChannels = false
            )
        ).isFalse()
    }
}
