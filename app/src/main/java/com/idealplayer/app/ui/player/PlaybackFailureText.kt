package com.idealplayer.app.ui.player

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.idealplayer.app.R
import com.idealplayer.app.core.player.PlaybackFailure
import com.idealplayer.app.core.player.PlayerState
import com.idealplayer.app.core.player.classifyPlaybackFailure

/** Localized, user-facing text for a playback failure. Engine messages are diagnostics only. */
@StringRes
internal fun playbackFailureMessageRes(failure: PlaybackFailure?): Int = when (failure) {
    PlaybackFailure.ConnectionLimit -> R.string.playback_failure_connection_limit
    PlaybackFailure.Authorization -> R.string.playback_failure_authorization
    PlaybackFailure.NotFound -> R.string.playback_failure_not_found
    PlaybackFailure.ServerError -> R.string.playback_failure_server
    PlaybackFailure.Network -> R.string.playback_failure_network
    PlaybackFailure.Timeout -> R.string.playback_failure_timeout
    PlaybackFailure.UnsupportedFormat -> R.string.playback_failure_unsupported_format
    PlaybackFailure.Decoder -> R.string.playback_failure_decoder
    PlaybackFailure.UnsupportedSource -> R.string.playback_failure_source
    PlaybackFailure.SurfaceLost,
    PlaybackFailure.Unknown,
    null -> R.string.playback_failure_generic
}

internal fun PlayerState.displayFailure(): PlaybackFailure? =
    failure ?: errorMessage?.let { classifyPlaybackFailure(it, this) }

@Composable
internal fun playbackFailureText(failure: PlaybackFailure?, title: String? = null): String {
    val message = stringResource(playbackFailureMessageRes(failure))
    return if (title.isNullOrBlank()) message else stringResource(R.string.playback_failure_with_title, title, message)
}
