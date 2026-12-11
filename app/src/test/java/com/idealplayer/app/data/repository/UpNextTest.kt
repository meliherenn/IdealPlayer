package com.idealplayer.app.data.repository

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.model.ContentType
import com.idealplayer.app.core.model.WatchHistoryItem
import org.junit.Test

class UpNextTest {

    // episode id -> series id
    private val seriesOf = mapOf(1L to 100L, 2L to 100L, 3L to 200L, 4L to 300L)

    @Test
    fun `latest finished episode per series is kept in recency order`() {
        val showAEarlier = episode(id = 1L, progress = 1f, at = 10L)
        val showALatest = episode(id = 2L, progress = 0.97f, at = 30L)
        val showB = episode(id = 3L, progress = 0.99f, at = 20L)

        val result = selectFinishedSeriesEpisodes(listOf(showAEarlier, showB, showALatest)) { seriesOf[it] }

        assertThat(result).containsExactly(showALatest, showB).inOrder()
    }

    @Test
    fun `series whose latest episode is still playing is left to continue watching`() {
        val finishedEarlier = episode(id = 1L, progress = 1f, at = 10L)
        val inProgressLater = episode(id = 2L, progress = 0.4f, at = 20L)

        val result = selectFinishedSeriesEpisodes(listOf(finishedEarlier, inProgressLater)) { seriesOf[it] }

        assertThat(result).isEmpty()
    }

    @Test
    fun `movies and episodes without a known series are ignored`() {
        val movie = episode(id = 4L, progress = 1f, at = 10L).copy(contentType = ContentType.MOVIE)
        val orphan = episode(id = 99L, progress = 1f, at = 20L)

        val result = selectFinishedSeriesEpisodes(listOf(movie, orphan)) { seriesOf[it] }

        assertThat(result).isEmpty()
    }

    private fun episode(id: Long, progress: Float, at: Long) = WatchHistoryItem(
        id = id,
        contentId = id,
        contentType = ContentType.SERIES,
        title = "Synthetic episode $id",
        streamUrl = "",
        progress = progress,
        timestamp = at
    )
}
