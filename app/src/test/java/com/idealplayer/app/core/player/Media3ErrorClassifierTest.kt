package com.idealplayer.app.core.player

import android.net.Uri
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.google.common.truth.Truth.assertThat
import java.util.Locale
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Media3ErrorClassifierTest {
    private fun httpError(status: Int): PlaybackException {
        val cause = HttpDataSource.InvalidResponseCodeException(
            status,
            "status",
            null,
            emptyMap(),
            DataSpec(Uri.parse("https://provider.example/live/user/pass/14031.ts")),
            ByteArray(0)
        )
        return PlaybackException("Response code: $status", cause, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
    }

    @Test fun `http status from the typed cause decides the failure`() {
        assertThat(classifyMedia3Error(httpError(406))).isEqualTo(EngineFailure(PlaybackFailure.ConnectionLimit, 406))
        assertThat(classifyMedia3Error(httpError(429)).failure).isEqualTo(PlaybackFailure.ConnectionLimit)
        assertThat(classifyMedia3Error(httpError(403)).failure).isEqualTo(PlaybackFailure.Authorization)
        assertThat(classifyMedia3Error(httpError(404)).failure).isEqualTo(PlaybackFailure.NotFound)
        assertThat(classifyMedia3Error(httpError(503))).isEqualTo(EngineFailure(PlaybackFailure.ServerError, 503))
    }

    @Test fun `capability errors are permanent even under a Turkish default locale`() {
        val previous = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("tr-TR"))
        try {
            val error = PlaybackException(
                "Decoder failed, format_supported=NO_EXCEEDS_CAPABILITIES",
                null,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES
            )
            val failure = classifyMedia3Error(error).failure
            assertThat(failure).isEqualTo(PlaybackFailure.UnsupportedFormat)
            assertThat(failure.isPermanentForDevice).isTrue()
            // The text fallback must not depend on the default locale either.
            assertThat(classifyPlaybackFailure("format_supported=NO_EXCEEDS_CAPABILITIES"))
                .isEqualTo(PlaybackFailure.UnsupportedFormat)
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test fun `decoder init failures stay retryable unless the profile is known unsupported`() {
        val generic = PlaybackException("init failed", null, PlaybackException.ERROR_CODE_DECODER_INIT_FAILED)
        assertThat(classifyMedia3Error(generic).failure).isEqualTo(PlaybackFailure.Decoder)
        val hevc = PlaybackException(
            "Decoder init failed: c2.android.hevc.decoder, Format(video/hevc)",
            null,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
        )
        assertThat(classifyMedia3Error(hevc).failure).isEqualTo(PlaybackFailure.UnsupportedFormat)
    }

    @Test fun `network and timeout codes map without message parsing`() {
        assertThat(
            classifyMedia3Error(
                PlaybackException(null, null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
            ).failure
        ).isEqualTo(PlaybackFailure.Timeout)
        assertThat(
            classifyMedia3Error(
                PlaybackException(null, null, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
            ).failure
        ).isEqualTo(PlaybackFailure.Network)
        assertThat(
            classifyMedia3Error(
                PlaybackException(null, null, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED)
            ).failure
        ).isEqualTo(PlaybackFailure.UnsupportedSource)
    }

    @Test fun `text fallback ignores status-like digits inside stream ids`() {
        assertThat(classifyPlaybackFailure("Unable to connect to http://host/live/u/p/14031.ts"))
            .isEqualTo(PlaybackFailure.Network)
        assertThat(classifyPlaybackFailure("HTTP 406 Not Acceptable"))
            .isEqualTo(PlaybackFailure.ConnectionLimit)
    }

    @Test fun `typed state failure wins over message heuristics`() {
        val state = PlayerState(errorMessage = "decoder init failed", failure = PlaybackFailure.ConnectionLimit)
        assertThat(classifyPlaybackFailure(state.errorMessage, state)).isEqualTo(PlaybackFailure.ConnectionLimit)
        val statusOnly = PlayerState(errorMessage = "whatever", httpStatus = 410)
        assertThat(classifyPlaybackFailure(statusOnly.errorMessage, statusOnly)).isEqualTo(PlaybackFailure.NotFound)
    }

    @Test fun `stream retry types follow the typed failure`() {
        assertThat(streamErrorTypeFor(PlaybackFailure.ConnectionLimit)).isEqualTo(StreamErrorType.CONNECTION_LIMIT)
        assertThat(streamErrorTypeFor(PlaybackFailure.ServerError)).isEqualTo(StreamErrorType.STREAM_OFFLINE)
        assertThat(streamErrorTypeFor(PlaybackFailure.UnsupportedFormat)).isEqualTo(StreamErrorType.PLAYBACK_ERROR)
    }
}
