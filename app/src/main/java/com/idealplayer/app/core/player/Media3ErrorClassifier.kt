package com.idealplayer.app.core.player

import androidx.annotation.OptIn
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import java.util.Locale

internal data class EngineFailure(
    val failure: PlaybackFailure,
    val httpStatus: Int? = null
)

/**
 * Classifies a Media3 error from its error code and typed causes instead of its message text,
 * which is English, may embed request URLs, and was previously matched with locale-sensitive
 * lowercasing (Turkish "I" → "ı" broke `NO_EXCEEDS_CAPABILITIES`).
 */
@OptIn(UnstableApi::class)
internal fun classifyMedia3Error(error: PlaybackException): EngineFailure {
    error.httpResponseCode()?.let { status ->
        return EngineFailure(playbackFailureForHttpStatus(status), status)
    }
    val failure = when (error.errorCode) {
        PlaybackException.ERROR_CODE_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> PlaybackFailure.Timeout

        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> PlaybackFailure.Network

        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> PlaybackFailure.NotFound
        PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> PlaybackFailure.Authorization

        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> PlaybackFailure.UnsupportedFormat

        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED ->
            if (error.mentionsUnsupportedVideoProfile()) PlaybackFailure.UnsupportedFormat
            else PlaybackFailure.Decoder

        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> PlaybackFailure.UnsupportedSource

        else -> classifyPlaybackFailure(error.errorCodeName)
    }
    return EngineFailure(failure)
}

@OptIn(UnstableApi::class)
private fun PlaybackException.httpResponseCode(): Int? {
    var current: Throwable? = this
    var depth = 0
    while (current != null && depth < 8) {
        if (current is HttpDataSource.InvalidResponseCodeException) return current.responseCode
        current = current.cause
        depth++
    }
    return null
}

/** HEVC/10-bit failures on devices without a capable decoder cannot be fixed by retrying. */
private fun PlaybackException.mentionsUnsupportedVideoProfile(): Boolean {
    val text = buildString {
        append(message.orEmpty())
        append(' ')
        append(cause?.message.orEmpty())
    }.lowercase(Locale.ROOT)
    return UNSUPPORTED_PROFILE_TOKENS.any(text::contains)
}

private val UNSUPPORTED_PROFILE_TOKENS = listOf(
    "video/hevc", "hvc1", "hev1", "10bit", "exceeds_capabilities", "c2.android.hevc.decoder"
)
