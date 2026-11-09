package com.idealplayer.app.core.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ForeignAudioSubtitlesTest {

    @Test
    fun `original language audio gets subtitles in the viewer language`() {
        assertThat(shouldShowForeignAudioSubtitles("spa", "tur", hasTargetSubtitle = true)).isTrue()
        assertThat(shouldShowForeignAudioSubtitles("eng", "tur", hasTargetSubtitle = true)).isTrue()
    }

    @Test
    fun `a dub in the viewer language stays without subtitles`() {
        assertThat(shouldShowForeignAudioSubtitles("tur", "tur", hasTargetSubtitle = true)).isFalse()
    }

    @Test
    fun `unknown audio language or missing subtitle shows nothing`() {
        assertThat(shouldShowForeignAudioSubtitles(null, "tur", hasTargetSubtitle = true)).isFalse()
        assertThat(shouldShowForeignAudioSubtitles("und", "tur", hasTargetSubtitle = true)).isFalse()
        assertThat(shouldShowForeignAudioSubtitles("eng", "tur", hasTargetSubtitle = false)).isFalse()
    }
}
