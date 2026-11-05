package com.idealplayer.app.ui.player

import com.idealplayer.app.core.player.PlayerState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** TV chrome and surfaces need playback metadata, but never the moving timeline values. */
internal fun PlayerState.withoutPlaybackProgress(): PlayerState =
    copy(currentPosition = 0L, bufferedPosition = 0L)

/** The engine/ViewModel state remains intact for confirmation, seeking and progress consumers. */
internal fun Flow<PlayerState>.playbackPresentationStates(): Flow<PlayerState> =
    map(PlayerState::withoutPlaybackProgress).distinctUntilChanged()
