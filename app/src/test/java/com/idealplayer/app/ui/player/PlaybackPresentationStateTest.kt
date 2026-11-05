package com.idealplayer.app.ui.player

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.player.AspectRatioMode
import com.idealplayer.app.core.player.PlaybackState
import com.idealplayer.app.core.player.PlayerState
import com.idealplayer.app.core.player.QualityOption
import com.idealplayer.app.core.player.TrackInfo
import com.idealplayer.app.core.player.VideoQualityMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackPresentationStateTest {
    @Test fun `timeline updates do not invalidate chrome or change the raw source`() = runTest {
        val initial = PlayerState(playbackState = PlaybackState.PLAYING, isPlaying = true, duration = 90_000)
        val source = MutableStateFlow(initial)
        val chrome = mutableListOf<PlayerState>()
        val raw = mutableListOf<PlayerState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            source.playbackPresentationStates().collect { chrome += it }
        }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            source.collect { raw += it }
        }
        repeat(40) { index ->
            source.value = initial.copy(currentPosition = (index + 1) * 500L, bufferedPosition = 60_000L + index)
        }
        assertThat(chrome).containsExactly(initial)
        assertThat(raw).hasSize(41)
        assertThat(source.value.currentPosition).isEqualTo(20_000L)
        assertThat(source.value.bufferedPosition).isEqualTo(60_039L)
    }

    @Test fun `every non timeline field still reaches chrome`() = runTest {
        val base = PlayerState(currentPosition = 12_000, bufferedPosition = 30_000)
        val changes = listOf(
            base.copy(requestId = 2),
            base.copy(playbackState = PlaybackState.ERROR),
            base.copy(isPlaying = true),
            base.copy(duration = 90_000),
            base.copy(isSeekable = true),
            base.copy(playbackSpeed = 1.5f),
            base.copy(audioTracks = listOf(TrackInfo(0, "Synthetic audio"))),
            base.copy(subtitleTracks = listOf(TrackInfo(1, "Synthetic subtitle"))),
            base.copy(selectedAudioTrack = 0),
            base.copy(selectedSubtitleTrack = 1),
            base.copy(videoWidth = 1920),
            base.copy(videoHeight = 1080),
            base.copy(errorMessage = "Synthetic failure"),
            base.copy(aspectRatioMode = AspectRatioMode.FILL),
            base.copy(availableQualities = listOf(QualityOption(0, "Synthetic quality"))),
            base.copy(videoQualityMode = VideoQualityMode.BEST),
            base.copy(currentVideoResolution = "1920x1080"),
            base.copy(currentVideoBitrate = "1000"),
            base.copy(currentVideoCodec = "synthetic"),
            base.copy(currentVideoFps = "24"),
            base.copy(networkSpeedKbps = 100),
            base.copy(isAdaptiveStream = true),
            base.copy(hasVideoTrack = true),
            base.copy(hasAudioTrack = true),
            base.copy(isSurfaceReady = true),
            base.copy(hasRenderedFirstFrame = true),
            base.copy(isPlaybackConfirmed = true),
            base.copy(audioSessionId = 7)
        )
        for (changed in changes) {
            assertThat(flowOf(base, changed).playbackPresentationStates().toList())
                .containsExactly(base.withoutPlaybackProgress(), changed.withoutPlaybackProgress()).inOrder()
        }
    }

    @Test fun `new collector sees the current playback metadata after hidden progress`() = runTest {
        val current = PlayerState(
            requestId = 7, playbackState = PlaybackState.PAUSED, currentPosition = 45_000,
            bufferedPosition = 60_000, duration = 90_000, isSeekable = true,
            hasRenderedFirstFrame = true, isPlaybackConfirmed = true
        )
        assertThat(flowOf(current).playbackPresentationStates().toList())
            .containsExactly(current.copy(currentPosition = 0, bufferedPosition = 0))
        assertThat(current.currentPosition).isEqualTo(45_000L)
    }

    @Test fun `confirmation pause error and request transitions are never deduplicated as progress`() = runTest {
        val pending = PlayerState(requestId = 1, playbackState = PlaybackState.BUFFERING)
        val rendered = pending.copy(hasRenderedFirstFrame = true)
        val playing = rendered.copy(playbackState = PlaybackState.PLAYING, isPlaying = true, isPlaybackConfirmed = true)
        val paused = playing.copy(playbackState = PlaybackState.PAUSED, isPlaying = false, currentPosition = 5000)
        val error = paused.copy(playbackState = PlaybackState.ERROR, isPlaybackConfirmed = false, errorMessage = "Synthetic failure")
        val next = pending.copy(requestId = 2)
        val states = listOf(pending, rendered, playing, paused, error, next)
        assertThat(flowOf(*states.toTypedArray()).playbackPresentationStates().toList())
            .containsExactlyElementsIn(states.map { it.withoutPlaybackProgress() }).inOrder()
    }
}
