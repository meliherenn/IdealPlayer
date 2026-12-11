package com.idealplayer.app.ui.player

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.model.Channel
import org.junit.Test

class LiveChannelRecallTest {

    private fun channel(id: Long) = Channel(
        id = id,
        playlistId = 1L,
        name = "Synthetic $id",
        streamUrl = "https://stream.example.test/$id.ts"
    )

    @Test
    fun `recall is unavailable until switching to a second distinct channel`() {
        val recall = LiveChannelRecall()

        assertThat(recall.recallTarget()).isNull()
        recall.recordCurrent(channel(1L))
        assertThat(recall.recallTarget()).isNull()
        recall.recordCurrent(channel(1L))
        assertThat(recall.recallTarget()).isNull()
    }

    @Test
    fun `switching channels flips recall between previous and current channels`() {
        val recall = LiveChannelRecall()
        val ch1 = channel(1L)
        val ch2 = channel(2L)

        recall.recordCurrent(ch1)
        recall.recordCurrent(ch2)
        assertThat(recall.recallTarget()?.id).isEqualTo(1L)

        // Recall back to ch1 makes ch2 the next recall target.
        recall.recordCurrent(ch1)
        assertThat(recall.recallTarget()?.id).isEqualTo(2L)

        // Repeated metadata refresh for ch1 preserves ch2 as recall target.
        recall.recordCurrent(ch1.copy(name = "Synthetic 1 HD"))
        assertThat(recall.recallTarget()?.id).isEqualTo(2L)
    }

    @Test
    fun `clear resets current and last channels`() {
        val recall = LiveChannelRecall()
        recall.recordCurrent(channel(1L))
        recall.recordCurrent(channel(2L))

        recall.clear()

        assertThat(recall.current).isNull()
        assertThat(recall.last).isNull()
        assertThat(recall.recallTarget()).isNull()
    }
}
