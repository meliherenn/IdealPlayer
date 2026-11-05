package com.idealplayer.app.benchmark

import com.idealplayer.app.core.common.CompositionMetrics
import com.idealplayer.app.core.player.PlayerManager
import com.idealplayer.app.core.player.PlayerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/** Only counts changed property names; never records state values, stream URLs or titles. */
internal object CompositionMeasurement {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateJob: Job? = null
    private var diagnosticsJob: Job? = null

    fun start(manager: PlayerManager) {
        stateJob?.cancel()
        diagnosticsJob?.cancel()
        CompositionMetrics.reset()
        stateJob = scope.launch {
            var previous: PlayerState? = null
            manager.state.collect { next ->
                CompositionMetrics.count("player.emissions")
                previous?.let { old ->
                    fun changed(name: String, before: Any?, after: Any?) {
                        if (before != after) CompositionMetrics.count("player.changed.$name")
                    }
                    changed("requestId", old.requestId, next.requestId)
                    changed("playbackState", old.playbackState, next.playbackState)
                    changed("isPlaying", old.isPlaying, next.isPlaying)
                    changed("currentPosition", old.currentPosition, next.currentPosition)
                    changed("duration", old.duration, next.duration)
                    changed("bufferedPosition", old.bufferedPosition, next.bufferedPosition)
                    changed("networkSpeedKbps", old.networkSpeedKbps, next.networkSpeedKbps)
                    changed("isPlaybackConfirmed", old.isPlaybackConfirmed, next.isPlaybackConfirmed)
                    changed("audioTracks", old.audioTracks, next.audioTracks)
                    changed("subtitleTracks", old.subtitleTracks, next.subtitleTracks)
                }
                previous = next
            }
        }
        diagnosticsJob = scope.launch {
            manager.diagnostics.collect { CompositionMetrics.count("diagnostics.emissions") }
        }
    }

    fun stop() {
        stateJob?.cancel()
        diagnosticsJob?.cancel()
        CompositionMetrics.stop()
    }
}
