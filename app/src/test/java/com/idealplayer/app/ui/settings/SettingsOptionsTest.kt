package com.idealplayer.app.ui.settings

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.R
import com.idealplayer.app.core.player.AspectRatioMode
import com.idealplayer.app.core.player.LiveLatencyMode
import com.idealplayer.app.core.player.LiveStreamFormat
import com.idealplayer.app.core.player.VideoQualityMode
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

    @Test
    fun `displayModeLabelRes maps stored aspect ratio modes and falls back to fit`() {
        assertThat(displayModeLabelRes("FIT")).isEqualTo(R.string.player_aspect_fit)
        assertThat(displayModeLabelRes("fill")).isEqualTo(R.string.player_aspect_fill)
        assertThat(displayModeLabelRes("AUTO")).isEqualTo(R.string.player_aspect_auto)
        assertThat(displayModeLabelRes("unknown")).isEqualTo(R.string.player_aspect_fit)
        AspectRatioMode.entries.forEach { mode ->
            assertThat(displayModeLabelRes(mode.name)).isEqualTo(aspectRatioModeLabelRes(mode))
        }
    }

    @Test
    fun `videoQualityLabelRes maps stored quality modes and falls back to auto`() {
        assertThat(videoQualityLabelRes("AUTO")).isEqualTo(R.string.player_quality_auto)
        assertThat(videoQualityLabelRes("best")).isEqualTo(R.string.player_quality_best)
        assertThat(videoQualityLabelRes("BALANCED")).isEqualTo(R.string.player_quality_balanced)
        assertThat(videoQualityLabelRes("DATA_SAVER")).isEqualTo(R.string.player_quality_data_saver)
        assertThat(videoQualityLabelRes("unknown")).isEqualTo(R.string.player_quality_auto)
        VideoQualityMode.entries.forEach { mode ->
            assertThat(videoQualityLabelRes(mode.name)).isEqualTo(videoQualityModeLabelRes(mode))
        }
    }

    @Test
    fun `liveLatencyLabelRes maps stored latency modes and falls back to balanced`() {
        assertThat(liveLatencyLabelRes("LOW_LATENCY")).isEqualTo(R.string.live_latency_low)
        assertThat(liveLatencyLabelRes("balanced")).isEqualTo(R.string.live_latency_balanced)
        assertThat(liveLatencyLabelRes("STABLE")).isEqualTo(R.string.live_latency_stable)
        assertThat(liveLatencyLabelRes("invalid")).isEqualTo(R.string.live_latency_balanced)
        LiveLatencyMode.entries.forEach { mode ->
            assertThat(liveLatencyLabelRes(mode.name)).isEqualTo(liveLatencyModeLabelRes(mode))
        }
    }

    @Test
    fun `liveStreamFormatLabelRes maps stored stream formats and falls back to auto`() {
        assertThat(liveStreamFormatLabelRes("AUTO")).isEqualTo(R.string.live_stream_format_auto)
        assertThat(liveStreamFormatLabelRes("hls")).isEqualTo(R.string.live_stream_format_hls)
        assertThat(liveStreamFormatLabelRes("TS")).isEqualTo(R.string.live_stream_format_ts)
        assertThat(liveStreamFormatLabelRes("unknown")).isEqualTo(R.string.live_stream_format_auto)
        LiveStreamFormat.entries.forEach { format ->
            assertThat(liveStreamFormatLabelRes(format.name)).isEqualTo(liveStreamFormatLabelRes(format))
        }
    }

    @Test
    fun `trackLanguageLabelRes maps known subtitle and audio language codes`() {
        assertThat(trackLanguageLabelRes("off")).isEqualTo(R.string.player_subtitles_off)
        assertThat(trackLanguageLabelRes("system")).isEqualTo(R.string.language_system)
        assertThat(trackLanguageLabelRes("TR")).isEqualTo(R.string.language_turkish)
        assertThat(trackLanguageLabelRes("en")).isEqualTo(R.string.language_english)
        assertThat(trackLanguageLabelRes("de")).isEqualTo(R.string.language_german)
        assertThat(trackLanguageLabelRes("fr")).isEqualTo(R.string.language_french)
        assertThat(trackLanguageLabelRes("ar")).isEqualTo(R.string.language_arabic)
        assertThat(trackLanguageLabelRes("es")).isNull()
    }
}
