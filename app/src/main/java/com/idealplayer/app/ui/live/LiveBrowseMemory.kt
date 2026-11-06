package com.idealplayer.app.ui.live

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Process-scoped position of the Live TV browser.
 *
 * Back pops the Live TV destination, which clears both its ViewModel and its saved UI state, so
 * re-entering used to start again at "All" with the first channel focused. Top-level drawer
 * navigation already restores through saveState; this covers the Back path. Only the selected
 * category and the last focused row are kept, scoped to the playlist source that produced them.
 */
@Singleton
class LiveBrowseMemory @Inject constructor() {
    data class Position(
        val playlistId: Long,
        val sourceRevision: Long,
        val group: String?,
        val channelId: Long?,
        val channelIndex: Int
    )

    @Volatile
    var position: Position? = null
        private set

    fun positionFor(playlistId: Long, sourceRevision: Long): Position? =
        position?.takeIf { it.playlistId == playlistId && it.sourceRevision == sourceRevision }

    fun rememberGroup(playlistId: Long, sourceRevision: Long, group: String?) {
        val current = positionFor(playlistId, sourceRevision)
        if (current?.group == group && current != null) return
        // A different category invalidates the remembered row.
        position = Position(playlistId, sourceRevision, group, channelId = null, channelIndex = -1)
    }

    fun rememberChannel(playlistId: Long, sourceRevision: Long, group: String?, channelId: Long, index: Int) {
        position = Position(playlistId, sourceRevision, group, channelId, index)
    }
}
