package com.idealplayer.app.data.repository

import com.idealplayer.app.core.model.ContentType
import com.idealplayer.app.core.model.WatchHistoryItem

/** Matches the Continue Watching query: at or above this an episode counts as watched to the end. */
internal const val UP_NEXT_FINISHED_PROGRESS = 0.95f

/** Below this an episode was only sampled, so it still counts as unwatched. */
internal const val UP_NEXT_STARTED_PROGRESS = 0.02f

/**
 * Picks, per series, the most recently watched episode, and keeps it only when it was finished.
 * A series whose latest episode is still in progress belongs to Continue Watching instead.
 * Results keep recency order.
 */
internal fun selectFinishedSeriesEpisodes(
    history: List<WatchHistoryItem>,
    seriesIdOf: (episodeId: Long) -> Long?
): List<WatchHistoryItem> {
    val latestPerSeries = LinkedHashMap<Long, WatchHistoryItem>()
    history
        .asSequence()
        .filter { it.contentType == ContentType.SERIES }
        .sortedByDescending { it.timestamp }
        .forEach { item ->
            val seriesId = seriesIdOf(item.contentId) ?: return@forEach
            latestPerSeries.putIfAbsent(seriesId, item)
        }
    return latestPerSeries.values.filter { it.progress >= UP_NEXT_FINISHED_PROGRESS }
}
