package com.idealplayer.app.ui.live

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LiveBrowseMemoryTest {
    @Test
    fun `remembered row is scoped to its playlist source`() {
        val memory = LiveBrowseMemory()
        memory.rememberChannel(playlistId = 1, sourceRevision = 3, group = "News", channelId = 42, index = 17)

        assertThat(memory.positionFor(1, 3)?.channelId).isEqualTo(42)
        assertThat(memory.positionFor(1, 3)?.channelIndex).isEqualTo(17)
        // Another playlist or a re-activated source must not restore stale ids.
        assertThat(memory.positionFor(2, 3)).isNull()
        assertThat(memory.positionFor(1, 4)).isNull()
    }

    @Test
    fun `changing category forgets the row but keeps the category`() {
        val memory = LiveBrowseMemory()
        memory.rememberChannel(1, 0, group = "News", channelId = 42, index = 17)

        memory.rememberGroup(1, 0, "Sports")

        val position = memory.positionFor(1, 0)
        assertThat(position?.group).isEqualTo("Sports")
        assertThat(position?.channelId).isNull()
        assertThat(position?.channelIndex).isEqualTo(-1)
    }

    @Test
    fun `re-selecting the same category keeps the remembered row`() {
        val memory = LiveBrowseMemory()
        memory.rememberChannel(1, 0, group = null, channelId = 7, index = 2)

        memory.rememberGroup(1, 0, null)

        assertThat(memory.positionFor(1, 0)?.channelId).isEqualTo(7)
    }

    @Test
    fun `resetting to all channels clears remembered named group and row`() {
        val memory = LiveBrowseMemory()
        memory.rememberChannel(1, 0, group = "Haber", channelId = 11, index = 3)

        memory.rememberGroup(1, 0, null)

        val position = memory.positionFor(1, 0)
        assertThat(position?.group).isNull()
        assertThat(position?.channelId).isNull()
        assertThat(position?.channelIndex).isEqualTo(-1)
    }
}
