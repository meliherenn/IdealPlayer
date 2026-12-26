package com.idealplayer.app.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.database.*
import com.idealplayer.app.core.security.SecretEnvelopeCodec
import com.idealplayer.app.data.parser.XtreamContentSection
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CatalogPublisherTest {
    private lateinit var f: RepositorySecurityFixture
    private val db get() = f.database
    @Before fun before() { f = RepositorySecurityFixture() }
    @After fun after() { f.close() }

    private fun live(id: Int, name: String = "Live $id", logo: String = "", epgId: String = "") = ChannelEntity(playlistId = 1, streamId = id,
        name = name, logoUrl = logo, epgChannelId = epgId, streamUrl = "https://example.test/live/$id")
    private fun movie(id: Int, name: String = "Film $id", poster: String = "", backdrop: String = "") = MovieEntity(playlistId = 1,
        streamId = id, name = name, posterUrl = poster, backdropUrl = backdrop, streamUrl = "https://example.test/movie/$id")
    private fun show(id: Int, name: String = "Show $id") = SeriesEntity(playlistId = 1, seriesId = id, name = name)

    /** Refreshes the way [PlaylistRepository] does; [meanwhile] runs between preparing and writing. */
    private suspend fun refresh(
        channels: List<ChannelEntity> = emptyList(), movies: List<MovieEntity> = emptyList(), series: List<SeriesEntity> = emptyList(),
        meanwhile: suspend () -> Unit = {}
    ): Int {
        val staging = CatalogStagingStore(mockk<Context> { every { cacheDir } returns f.directory }, 1)
        try {
            staging.insertChannels(channels); staging.insertMovies(movies); staging.insertSeries(series)
            val publisher = CatalogPublisher(db.channelDao(), db.movieDao(), db.seriesDao(), db.episodeDao(), db.categoryDao(),
                f.codec, staging, XtreamContentSection.entries.toSet(), listHasEpisodes = false, syncTime = 1_000)
            publisher.prepare {}
            meanwhile()
            return db.withTransaction { publisher.publish() }
        } finally {
            staging.discard()
        }
    }

    private suspend fun movies() = db.movieDao().getByPlaylistSnapshot(1).associateBy { it.streamId }

    @Test fun `an unchanged catalog writes no row`() = runBlocking<Unit> {
        // Movie 2 has no artwork anywhere, which must not count as a change either.
        val channels = List(3) { live(it + 1) }; val films = listOf(movie(1, poster = "https://example.test/1.jpg"), movie(2)); val shows = listOf(show(1))
        assertThat(refresh(channels, films, shows)).isEqualTo(6)
        assertThat(refresh(channels, films, shows)).isEqualTo(0)
    }

    @Test fun `only new changed and removed rows are touched`() = runBlocking<Unit> {
        refresh(movies = listOf(movie(1), movie(2), movie(3)))
        val before = movies()
        val written = refresh(movies = listOf(movie(1), movie(2, "Renamed").copy(streamUrl = "https://example.test/moved/2"), movie(4)))
        val after = movies()
        assertThat(written).isEqualTo(2)
        assertThat(after.keys).containsExactly(1, 2, 4)
        assertThat(after[1]).isEqualTo(before[1])
        assertThat(after.getValue(2).id).isEqualTo(before.getValue(2).id)
        assertThat(after.getValue(2).name).isEqualTo("Renamed")
        assertThat(after.getValue(2).searchKey).isEqualTo("renamed")
        assertThat(f.codec.decryptOrEmpty(after.getValue(2).streamUrl)).isEqualTo("https://example.test/moved/2")
    }

    @Test fun `an address in a single envelope moves to a batch envelope once`() = runBlocking<Unit> {
        db.movieDao().insertAll(listOf(movie(1).let { it.copy(id = 5, addedAt = 1, streamUrl = f.codec.encrypt(it.streamUrl)) }))
        assertThat(refresh(movies = listOf(movie(1)))).isEqualTo(1)
        assertThat(movies().getValue(1).streamUrl).startsWith(SecretEnvelopeCodec.BATCH_PREFIX)
        assertThat(refresh(movies = listOf(movie(1)))).isEqualTo(0)
    }

    @Test fun `what the user does while the refresh prepares is kept`() = runBlocking<Unit> {
        refresh(listOf(live(1)), listOf(movie(1), movie(2)), listOf(show(1), show(2)))
        val stored = movies(); val series = db.seriesDao().getByPlaylistSnapshot(1).associateBy { it.seriesId }
        refresh(listOf(live(1, "Live one")), listOf(movie(1, "Film one"), movie(2)), listOf(show(1, "Show one"), show(2))) {
            db.channelDao().setFavorite(db.channelDao().getByPlaylistSnapshot(1).single().id, true)
            db.movieDao().updateProgress(stored.getValue(1).id, 500, 1000)
            db.movieDao().setFavorite(stored.getValue(2).id, true)
            db.episodeDao().insertAll(listOf(EpisodeEntity(seriesId = series.getValue(1).id, seasonNumber = 1, episodeNumber = 1, name = "Pilot", streamUrl = "")))
            db.seriesDao().update(series.getValue(1).copy(lastWatchedEpisodeId = 9, episodesRefreshedAt = 77))
        }
        assertThat(db.channelDao().getByPlaylistSnapshot(1).single().let { it.name to it.isFavorite }).isEqualTo("Live one" to true)
        assertThat(movies().getValue(1).let { it.name to it.lastPosition }).isEqualTo("Film one" to 500L)
        assertThat(movies().getValue(2).isFavorite).isTrue()
        val changed = db.seriesDao().getById(series.getValue(1).id)!!
        assertThat(changed.name).isEqualTo("Show one")
        assertThat(changed.lastWatchedEpisodeId).isEqualTo(9)
        assertThat(changed.episodesRefreshedAt).isEqualTo(77)
        assertThat(db.episodeDao().getBySeriesSnapshot(changed.id)).hasSize(1)
    }

    @Test fun `a removed series takes its episodes along`() = runBlocking<Unit> {
        refresh(series = listOf(show(1), show(2)))
        val ids = db.seriesDao().getByPlaylistSnapshot(1).associate { it.seriesId to it.id }
        db.episodeDao().insertAll(ids.values.map { EpisodeEntity(seriesId = it, seasonNumber = 1, episodeNumber = 1, name = "Pilot", streamUrl = "") })
        refresh(series = listOf(show(2)))
        assertThat(db.seriesDao().getByPlaylistSnapshot(1).map { it.seriesId }).containsExactly(2)
        assertThat(db.episodeDao().getBySeriesSnapshot(ids.getValue(1))).isEmpty()
        assertThat(db.episodeDao().getBySeriesSnapshot(ids.getValue(2))).hasSize(1)
    }

    @Test fun `artwork comes from the same title in the new list or in the stored one`() = runBlocking<Unit> {
        val poster = "https://example.test/poster.jpg"; val backdrop = "https://example.test/back.jpg"; val old = "https://example.test/old.jpg"
        refresh(listOf(live(1, "News HD", logo = old)), listOf(movie(1, "Gone (2020)", poster = old)))
        refresh(
            channels = listOf(live(2, "News FHD"), live(3, "Sports")),
            movies = listOf(movie(2, "Gone 1080p (2020)"), movie(3, "Same (2021)"), movie(4, "Same 4K (2021)", poster, backdrop), movie(5, "Other"))
        )
        assertThat(movies().mapValues { it.value.posterUrl to it.value.backdropUrl }).containsExactly(
            2, old to "", 3, poster to backdrop, 4, poster to backdrop, 5, "" to ""
        )
        assertThat(db.channelDao().getByPlaylistSnapshot(1).associate { it.streamId to it.logoUrl }).containsExactly(2, old, 3, "")
    }
}
