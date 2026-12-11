package com.idealplayer.app.ui.tv

import android.view.KeyEvent as AndroidKeyEvent
import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.model.Movie
import org.junit.Test

class TvPlayerFocusSafetyTest {

    @Test
    fun `blocking playback indicator is hidden while a modal panel is open`() {
        assertThat(
            shouldShowTvBlockingPlaybackOverlay(
                blocking = true,
                activePanel = TvPlayerPanel.NONE
            )
        ).isTrue()
        assertThat(
            shouldShowTvBlockingPlaybackOverlay(
                blocking = true,
                activePanel = TvPlayerPanel.CHANNELS
            )
        ).isFalse()
        assertThat(
            shouldShowTvBlockingPlaybackOverlay(
                blocking = true,
                activePanel = TvPlayerPanel.EPG
            )
        ).isFalse()
    }

    @Test
    fun `channel number never overlaps a panel or playback error`() {
        assertThat(
            shouldShowTvChannelNumberOverlay(
                channelNumberInput = "12",
                activePanel = TvPlayerPanel.NONE,
                showPlaybackError = false
            )
        ).isTrue()
        assertThat(
            shouldShowTvChannelNumberOverlay(
                channelNumberInput = "12",
                activePanel = TvPlayerPanel.EPG,
                showPlaybackError = false
            )
        ).isFalse()
        assertThat(
            shouldShowTvChannelNumberOverlay(
                channelNumberInput = "12",
                activePanel = TvPlayerPanel.NONE,
                showPlaybackError = true
            )
        ).isFalse()
    }

    @Test
    fun `playback kind is case insensitive and session context wins`() {
        assertThat(resolveTvPlaybackKind("live", hasLiveChannel = false, hasEpisode = false))
            .isEqualTo(TvPlaybackKind.LIVE)
        assertThat(resolveTvPlaybackKind("movie", hasLiveChannel = false, hasEpisode = true))
            .isEqualTo(TvPlaybackKind.SERIES)
        assertThat(resolveTvPlaybackKind("unknown", hasLiveChannel = true, hasEpisode = false))
            .isEqualTo(TvPlaybackKind.LIVE)
    }

    @Test
    fun `utility actions adapt to movie series and live capabilities`() {
        assertThat(
            tvPlayerUtilityActions(
                playbackKind = TvPlaybackKind.MOVIE,
                hasChannels = false,
                hasPreviousEpisode = false,
                hasNextEpisode = false,
                hasAudioTracks = false,
                hasSubtitleTracks = false
            )
        ).containsExactly(TvOverlayAction.SCREEN_MODE, TvOverlayAction.SETTINGS).inOrder()

        assertThat(
            tvPlayerUtilityActions(
                playbackKind = TvPlaybackKind.SERIES,
                hasChannels = false,
                hasPreviousEpisode = true,
                hasNextEpisode = true,
                hasAudioTracks = true,
                hasSubtitleTracks = true,
                hasSeasonEpisodes = true
            )
        ).containsExactly(
            TvOverlayAction.EPISODES,
            TvOverlayAction.PREVIOUS_EPISODE,
            TvOverlayAction.NEXT_EPISODE,
            TvOverlayAction.AUDIO,
            TvOverlayAction.SUBTITLE,
            TvOverlayAction.SCREEN_MODE,
            TvOverlayAction.SETTINGS
        ).inOrder()

        assertThat(
            tvPlayerUtilityActions(
                playbackKind = TvPlaybackKind.LIVE,
                hasChannels = true,
                hasPreviousEpisode = false,
                hasNextEpisode = false,
                hasAudioTracks = true,
                hasSubtitleTracks = true
            )
        ).containsExactly(
            TvOverlayAction.CHANNELS,
            TvOverlayAction.EPG,
            TvOverlayAction.SCREEN_MODE,
            TvOverlayAction.SETTINGS
        ).inOrder()
    }

    @Test
    fun `focused seek target follows engine after pending window`() {
        assertThat(
            tvResolvedScrubPosition(
                enginePosition = 35_000L,
                localPosition = 30_000L,
                duration = 120_000L,
                pendingAgeMs = 2_000L
            )
        ).isEqualTo(35_000L)
        assertThat(
            tvResolvedScrubPosition(
                enginePosition = 30_000L,
                localPosition = 45_000L,
                duration = 120_000L,
                pendingAgeMs = 250L
            )
        ).isEqualTo(45_000L)
    }

    @Test
    fun `panel back returns through category and settings hierarchy`() {
        assertThat(
            tvPlayerPanelBackTarget(TvPlayerPanel.CATEGORIES, TvPlayerPanel.NONE)
        ).isEqualTo(TvPlayerPanel.CHANNELS)
        assertThat(
            tvPlayerPanelBackTarget(TvPlayerPanel.QUALITY, TvPlayerPanel.SETTINGS)
        ).isEqualTo(TvPlayerPanel.SETTINGS)
        assertThat(
            tvPlayerPanelBackTarget(TvPlayerPanel.SETTINGS, TvPlayerPanel.NONE)
        ).isEqualTo(TvPlayerPanel.NONE)
    }

    @Test
    fun `movie subtitle uses only available metadata`() {
        assertThat(
            tvMoviePlaybackSubtitle(
                Movie(
                    playlistId = 1L,
                    name = "Synthetic Movie",
                    streamUrl = "https://example.test/movie.mp4",
                    year = 2026,
                    genre = "Drama"
                )
            )
        ).isEqualTo("2026 • Drama")
        assertThat(tvMoviePlaybackSubtitle(null)).isEmpty()
    }

    @Test
    fun `quality controls require an adaptive exoplayer source`() {
        assertThat(tvSupportsQualitySelection("VLC", true, 4)).isFalse()
        assertThat(tvSupportsQualitySelection("EXOPLAYER", false, 1)).isFalse()
        assertThat(tvSupportsQualitySelection("ExoPlayer", true, 1)).isTrue()
        assertThat(tvSupportsQualitySelection("EXOPLAYER", false, 3)).isTrue()
    }

    @Test
    fun `hidden vod direction is owned by seek without opening overlay navigation`() {
        assertThat(
            tvPlayerHiddenDirectionalAction(
                isLivePlayback = false,
                isSeekable = true,
                direction = TvPlayerPanelDirection.LEFT
            )
        ).isEqualTo(TvPlayerHiddenDirectionalAction.SEEK_BACKWARD)
        assertThat(
            tvPlayerHiddenDirectionalAction(
                isLivePlayback = false,
                isSeekable = true,
                direction = TvPlayerPanelDirection.RIGHT
            )
        ).isEqualTo(TvPlayerHiddenDirectionalAction.SEEK_FORWARD)
    }

    @Test
    fun `hidden live directions preserve channel and epg navigation`() {
        assertThat(
            tvPlayerHiddenDirectionalAction(
                isLivePlayback = true,
                isSeekable = false,
                direction = TvPlayerPanelDirection.LEFT
            )
        ).isEqualTo(TvPlayerHiddenDirectionalAction.OPEN_CHANNELS)
        assertThat(
            tvPlayerHiddenDirectionalAction(
                isLivePlayback = true,
                isSeekable = false,
                direction = TvPlayerPanelDirection.RIGHT
            )
        ).isEqualTo(TvPlayerHiddenDirectionalAction.OPEN_EPG)
    }

    @Test
    fun `hidden non seekable vod consumes direction without a seek action`() {
        assertThat(
            tvPlayerHiddenDirectionalAction(
                isLivePlayback = false,
                isSeekable = false,
                direction = TvPlayerPanelDirection.RIGHT
            )
        ).isEqualTo(TvPlayerHiddenDirectionalAction.NONE)
    }

    @Test
    fun `tv seek step label rounds partial seconds up`() {
        assertThat(tvSeekStepSeconds(10_000L)).isEqualTo(10L)
        assertThat(tvSeekStepSeconds(10_001L)).isEqualTo(11L)
        assertThat(tvSeekStepSeconds(0L)).isEqualTo(1L)
    }

    @Test
    fun `seek bar scrub accelerates to minute scale jumps on long content`() {
        val twoHours = 2 * 60 * 60_000L
        assertThat(tvScrubStepMs(10_000L, repeatCount = 0, durationMs = twoHours)).isEqualTo(10_000L)
        assertThat(tvScrubStepMs(10_000L, repeatCount = 5, durationMs = twoHours)).isEqualTo(30_000L)
        assertThat(tvScrubStepMs(10_000L, repeatCount = 12, durationMs = twoHours)).isEqualTo(120_000L)
        assertThat(tvScrubStepMs(10_000L, repeatCount = 30, durationMs = twoHours)).isEqualTo(240_000L)
        assertThat(tvScrubStepMs(10_000L, repeatCount = 30, durationMs = 20 * 60_000L)).isEqualTo(120_000L)
    }

    @Test
    fun `held seek accelerates without changing rapid individual press size`() {
        assertThat(tvSeekStepForRepeat(10_000L, repeatCount = 0)).isEqualTo(10_000L)
        assertThat(tvSeekStepForRepeat(10_000L, repeatCount = 4)).isEqualTo(10_000L)
        assertThat(tvSeekStepForRepeat(10_000L, repeatCount = 5)).isEqualTo(20_000L)
        assertThat(tvSeekStepForRepeat(10_000L, repeatCount = 12)).isEqualTo(40_000L)
    }

    @Test
    fun `right from the live categories panel is always owned by the panel transition`() {
        assertThat(
            tvPlayerPanelDirectionalAction(
                isLivePlayback = true,
                activePanel = TvPlayerPanel.CATEGORIES,
                direction = TvPlayerPanelDirection.RIGHT
            )
        ).isEqualTo(TvPlayerPanelDirectionalAction.OPEN_CHANNELS)
    }

    @Test
    fun `panel direction only switches between live channel and category panels`() {
        assertThat(
            tvPlayerPanelDirectionalAction(
                isLivePlayback = true,
                activePanel = TvPlayerPanel.CHANNELS,
                direction = TvPlayerPanelDirection.LEFT
            )
        ).isEqualTo(TvPlayerPanelDirectionalAction.OPEN_CATEGORIES)

        assertThat(
            tvPlayerPanelDirectionalAction(
                isLivePlayback = false,
                activePanel = TvPlayerPanel.CATEGORIES,
                direction = TvPlayerPanelDirection.RIGHT
            )
        ).isEqualTo(TvPlayerPanelDirectionalAction.NONE)
    }

    @Test
    fun `panel keys remain unique when provider metadata repeats labels`() {
        assertThat(tvStablePlayerPanelKeys(listOf("audio:1", "audio:1", "", "")))
            .containsExactly("audio:1#0", "audio:1#1", "option:2#0", "option:3#0")
            .inOrder()
    }

    @Test
    fun `track panel initially focuses selected enabled option`() {
        assertThat(
            tvInitialPlayerPanelFocusIndex(
                selected = listOf(false, true, false),
                enabled = listOf(true, true, true)
            )
        ).isEqualTo(1)
    }

    @Test
    fun `track panel focuses first enabled option when selection is absent`() {
        assertThat(
            tvInitialPlayerPanelFocusIndex(
                selected = listOf(false, false, false),
                enabled = listOf(false, true, true)
            )
        ).isEqualTo(1)
    }

    @Test
    fun `track panel can recover focus after async list replaces empty state`() {
        val beforeTracks = tvInitialPlayerPanelFocusIndex(
            selected = listOf(false),
            enabled = listOf(false)
        )
        val afterTracks = tvInitialPlayerPanelFocusIndex(
            selected = listOf(false, true),
            enabled = listOf(true, true)
        )

        assertThat(beforeTracks).isNull()
        assertThat(afterTracks).isEqualTo(1)
    }

    @Test
    fun `live utility actions include last channel only when a recall target exists`() {
        assertThat(
            tvPlayerUtilityActions(
                playbackKind = TvPlaybackKind.LIVE,
                hasChannels = true,
                hasPreviousEpisode = false,
                hasNextEpisode = false,
                hasAudioTracks = false,
                hasSubtitleTracks = false,
                hasLastChannel = true
            )
        ).containsExactly(
            TvOverlayAction.CHANNELS,
            TvOverlayAction.LAST_CHANNEL,
            TvOverlayAction.EPG,
            TvOverlayAction.SCREEN_MODE,
            TvOverlayAction.SETTINGS
        ).inOrder()
    }

    @Test
    fun `remote shortcut keycodes match last channel, guide and search keys`() {
        assertThat(isTvLastChannelKeyCode(AndroidKeyEvent.KEYCODE_LAST_CHANNEL)).isTrue()
        assertThat(isTvLastChannelKeyCode(AndroidKeyEvent.KEYCODE_GUIDE)).isFalse()
        assertThat(isTvGuideKeyCode(AndroidKeyEvent.KEYCODE_GUIDE)).isTrue()
        assertThat(isTvGuideKeyCode(AndroidKeyEvent.KEYCODE_SEARCH)).isFalse()
        assertThat(isTvSearchKeyCode(AndroidKeyEvent.KEYCODE_SEARCH)).isTrue()
        assertThat(isTvSearchKeyCode(AndroidKeyEvent.KEYCODE_LAST_CHANNEL)).isFalse()
    }

    @Test
    fun `live channel zap banner stays visible for 3_5 seconds and hides behind overlays or panels`() {
        assertThat(isLiveZapFeedbackAction(isLivePlayback = true, TvOverlayAction.MAIN_NEXT)).isTrue()
        assertThat(isLiveZapFeedbackAction(isLivePlayback = true, TvOverlayAction.MAIN_PREVIOUS)).isTrue()
        assertThat(isLiveZapFeedbackAction(isLivePlayback = true, TvOverlayAction.LAST_CHANNEL)).isTrue()
        assertThat(isLiveZapFeedbackAction(isLivePlayback = true, TvOverlayAction.PLAY_PAUSE)).isFalse()
        assertThat(isLiveZapFeedbackAction(isLivePlayback = false, TvOverlayAction.MAIN_NEXT)).isFalse()

        assertThat(tvTransientFeedbackDurationMs(isLiveChannelZap = true, isSeekFeedback = false))
            .isEqualTo(TV_CHANNEL_BANNER_DURATION_MS)
        assertThat(tvTransientFeedbackDurationMs(isLiveChannelZap = false, isSeekFeedback = true))
            .isEqualTo(1_600L)
        assertThat(tvTransientFeedbackDurationMs(isLiveChannelZap = false, isSeekFeedback = false))
            .isEqualTo(900L)

        assertThat(
            shouldShowTvChannelZapBanner(
                isLivePlayback = true,
                hasZapChannel = true,
                overlayVisible = false,
                activePanel = TvPlayerPanel.NONE,
                showPlaybackError = false
            )
        ).isTrue()
        assertThat(
            shouldShowTvChannelZapBanner(
                isLivePlayback = true,
                hasZapChannel = true,
                overlayVisible = true,
                activePanel = TvPlayerPanel.NONE,
                showPlaybackError = false
            )
        ).isFalse()
        assertThat(
            shouldShowTvChannelZapBanner(
                isLivePlayback = true,
                hasZapChannel = true,
                overlayVisible = false,
                activePanel = TvPlayerPanel.CHANNELS,
                showPlaybackError = false
            )
        ).isFalse()
        assertThat(
            shouldShowTvChannelZapBanner(
                isLivePlayback = true,
                hasZapChannel = true,
                overlayVisible = false,
                activePanel = TvPlayerPanel.NONE,
                showPlaybackError = true
            )
        ).isFalse()
    }

    @Test
    fun `remote digit input matches explicit channelNumber before positional fallback`() {
        val numbered = listOf(
            com.idealplayer.app.core.model.Channel(id = 1L, playlistId = 1L, name = "Alpha", streamUrl = "https://s.example.test/1", channelNumber = 10),
            com.idealplayer.app.core.model.Channel(id = 2L, playlistId = 1L, name = "Beta", streamUrl = "https://s.example.test/2", channelNumber = 25),
            com.idealplayer.app.core.model.Channel(id = 3L, playlistId = 1L, name = "Gamma", streamUrl = "https://s.example.test/3", channelNumber = null)
        )
        val unnumbered = listOf(
            com.idealplayer.app.core.model.Channel(id = 11L, playlistId = 1L, name = "One", streamUrl = "https://s.example.test/11"),
            com.idealplayer.app.core.model.Channel(id = 12L, playlistId = 1L, name = "Two", streamUrl = "https://s.example.test/12")
        )

        assertThat(resolveChannelByRemoteNumber(numbered, 25)?.id).isEqualTo(2L)
        assertThat(resolveChannelByRemoteNumber(numbered, 1)).isNull()
        assertThat(resolveChannelByRemoteNumber(numbered, 3)?.id).isEqualTo(3L)
        assertThat(resolveChannelByRemoteNumber(unnumbered, 2)?.id).isEqualTo(12L)
        assertThat(resolveChannelByRemoteNumber(unnumbered, 0)).isNull()
        assertThat(formatChannelLabelWithNumber(numbered[0])).isEqualTo("10 · Alpha")
        assertThat(formatChannelLabelWithNumber(numbered[2])).isEqualTo("Gamma")
    }

    @Test
    fun `epg panel resolves past catchup, live return, and future details actions`() {
        val now = 10_000L
        val past = com.idealplayer.app.data.parser.EpgProgram("ch", "Past", startTime = 2_000L, endTime = 8_000L)
        val current = com.idealplayer.app.data.parser.EpgProgram("ch", "Now", startTime = 8_000L, endTime = 12_000L)
        val future = com.idealplayer.app.data.parser.EpgProgram("ch", "Later", startTime = 12_000L, endTime = 16_000L)

        assertThat(resolveTvEpgProgramAction(past, now, supportsCatchup = true, isCurrentlyInCatchup = false))
            .isEqualTo(TvEpgProgramAction.PLAY_CATCHUP)
        assertThat(resolveTvEpgProgramAction(past, now, supportsCatchup = false, isCurrentlyInCatchup = false))
            .isEqualTo(TvEpgProgramAction.SHOW_DETAILS)
        assertThat(resolveTvEpgProgramAction(current, now, supportsCatchup = true, isCurrentlyInCatchup = true))
            .isEqualTo(TvEpgProgramAction.RETURN_LIVE)
        assertThat(resolveTvEpgProgramAction(current, now, supportsCatchup = true, isCurrentlyInCatchup = false))
            .isEqualTo(TvEpgProgramAction.SHOW_DETAILS)
        assertThat(resolveTvEpgProgramAction(future, now, supportsCatchup = true, isCurrentlyInCatchup = false))
            .isEqualTo(TvEpgProgramAction.SHOW_DETAILS)
    }
}
