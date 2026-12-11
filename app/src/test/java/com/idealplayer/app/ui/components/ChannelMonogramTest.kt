package com.idealplayer.app.ui.components

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ChannelMonogramTest {

    @Test
    fun `channelMonogram produces word initials matching Home and Live TV avatars`() {
        assertThat(channelMonogram("Sentetik Haber")).isEqualTo("SH")
        assertThat(channelMonogram("Sentetik Belgesel")).isEqualTo("SB")
        assertThat(channelMonogram("Sentetik Film TV")).isEqualTo("SF")
        assertThat(channelMonogram("Test 404")).isEqualTo("T4")
        assertThat(channelMonogram("TR Spor HD")).isEqualTo("S")
        assertThat(channelMonogram("   ")).isEqualTo("TV")
    }
}
