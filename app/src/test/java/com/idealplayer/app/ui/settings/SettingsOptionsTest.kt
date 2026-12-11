package com.idealplayer.app.ui.settings

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SettingsOptionsTest {

    @Test
    fun `nearestSubtitleSize snaps arbitrary values to supported choices`() {
        assertThat(nearestSubtitleSize(10)).isEqualTo(14)
        assertThat(nearestSubtitleSize(14)).isEqualTo(14)
        assertThat(nearestSubtitleSize(18)).isEqualTo(18)
        assertThat(nearestSubtitleSize(22)).isEqualTo(24)
        assertThat(nearestSubtitleSize(40)).isEqualTo(30)
    }

    @Test
    fun `nearestSeekStepMs snaps arbitrary durations to supported choices`() {
        assertThat(nearestSeekStepMs(1_000L)).isEqualTo(5_000L)
        assertThat(nearestSeekStepMs(10_000L)).isEqualTo(10_000L)
        assertThat(nearestSeekStepMs(14_000L)).isEqualTo(15_000L)
        assertThat(nearestSeekStepMs(25_000L)).isEqualTo(30_000L)
        assertThat(nearestSeekStepMs(90_000L)).isEqualTo(60_000L)
    }

    @Test
    fun `tv settings groups cover all sections in expected order`() {
        assertThat(TvSettingsGroup.entries).containsExactly(
            TvSettingsGroup.PLAYER,
            TvSettingsGroup.AUDIO_SUBTITLES,
            TvSettingsGroup.VIDEO_QUALITY,
            TvSettingsGroup.LIVE_TV,
            TvSettingsGroup.CATEGORIES,
            TvSettingsGroup.PARENTAL,
            TvSettingsGroup.PLAYLIST_ACCOUNT,
            TvSettingsGroup.GENERAL
        ).inOrder()
    }
}
