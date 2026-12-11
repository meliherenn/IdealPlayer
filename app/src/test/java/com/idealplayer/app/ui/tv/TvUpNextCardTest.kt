package com.idealplayer.app.ui.tv

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.player.PlaybackState
import org.junit.Test

class TvUpNextCardTest {

    @Test
    fun `card counts down only inside the last twenty seconds`() {
        val duration = 45 * 60_000L
        assertThat(tvUpNextSecondsLeft(PlaybackState.PLAYING, duration - 25_000L, duration)).isNull()
        assertThat(tvUpNextSecondsLeft(PlaybackState.PLAYING, duration - 20_000L, duration)).isEqualTo(20)
        assertThat(tvUpNextSecondsLeft(PlaybackState.PAUSED, duration - 4_200L, duration)).isEqualTo(5)
    }

    @Test
    fun `ended playback shows the card at zero`() {
        assertThat(tvUpNextSecondsLeft(PlaybackState.ENDED, 0L, 0L)).isEqualTo(0)
    }

    @Test
    fun `unknown durations and short clips never show the card`() {
        assertThat(tvUpNextSecondsLeft(PlaybackState.PLAYING, 10_000L, 0L)).isNull()
        assertThat(tvUpNextSecondsLeft(PlaybackState.PLAYING, 40_000L, 50_000L)).isNull()
        assertThat(tvUpNextSecondsLeft(PlaybackState.BUFFERING, 0L, 45 * 60_000L)).isNull()
    }
}
