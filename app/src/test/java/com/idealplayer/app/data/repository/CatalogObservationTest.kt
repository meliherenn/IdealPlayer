package com.idealplayer.app.data.repository

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.common.Resource
import com.idealplayer.app.core.database.*
import com.idealplayer.app.core.model.Playlist
import com.idealplayer.app.core.model.PlaylistType
import com.idealplayer.app.metadata.MetadataResult
import com.idealplayer.app.ui.catalog.CatalogSortOption
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CatalogObservationTest {
    private lateinit var f: RepositorySecurityFixture
    private val db get() = f.database
    @Before fun before() = runBlocking<Unit> {
        f = RepositorySecurityFixture(false)
        db.playlistDao().insert(PlaylistEntity(id = 1, name = "Synthetic", type = "M3U_FILE", lastUpdated = 100, sourceRevision = 7))
    }
    @After fun after() { f.close() }

    @Test fun `publication marker advances with equal timestamps and clock rollback but not favorite writes`() = runBlocking<Unit> {
        db.channelDao().insertAll(listOf(ChannelEntity(id = 1, playlistId = 1, name = "Synthetic", groupTitle = "Alpha", streamUrl = "")))
        f.content.observeCatalogRevision(1).test {
            assertThat(awaitItem()).isEqualTo(100)
            db.channelDao().setFavorite(1, true)
            db.channelDao().updateLastWatched(1, 123)
            db.playlistDao().updateCounts(1, 1, 0, 0, time = 100)
            assertThat(awaitItem()).isEqualTo(101)
            db.playlistDao().updateCounts(1, 1, 0, 0, time = 1)
            assertThat(awaitItem()).isEqualTo(102)
            assertThat(db.playlistDao().getById(1)!!.sourceRevision).isEqualTo(7)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `count observer suppresses user-state invalidations but preserves category order changes`() = runBlocking<Unit> {
        val first = ChannelEntity(id = 1, playlistId = 1, name = "A", groupTitle = "Alpha", streamUrl = "", sortOrder = 0)
        val second = ChannelEntity(id = 2, playlistId = 1, name = "B", groupTitle = "Beta", streamUrl = "", sortOrder = 1)
        db.channelDao().insertAll(listOf(first, second))
        f.content.getChannelGroupCounts(1).test {
            assertThat(awaitItem().keys.toList()).containsExactly("Alpha", "Beta").inOrder()
            db.channelDao().setFavorite(1, true)
            db.channelDao().updateLastWatched(1, 12)
            db.channelDao().insertAll(listOf(second.copy(sortOrder = -1)))
            assertThat(awaitItem().keys.toList()).containsExactly("Beta", "Alpha").inOrder()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `loaded window includes more than 500 rows and excludes playback secrets`() = runBlocking<Unit> {
        db.channelDao().insertAll((1L..600).map {
            ChannelEntity(id = it, playlistId = 1, name = "Synthetic $it", groupTitle = "Alpha", streamUrl = "enc:v2:synthetic", sortOrder = it.toInt())
        })
        f.content.observeChannelsWindow(1, "Alpha", "", 600).test {
            val initial = awaitItem()
            assertThat(initial).hasSize(600)
            assertThat(initial.all { it.streamUrl.isEmpty() && it.catchupSource.isEmpty() }).isTrue()
            db.channelDao().setFavorite(570, true)
            val changed = awaitItem()
            assertThat(changed).hasSize(600)
            assertThat(changed.single { it.id == 570L }.isFavorite).isTrue()
            cancelAndIgnoreRemainingEvents()
        }
        // The normal single-page API retains its existing bound.
        assertThat(f.content.getChannelsPage(1, null, 600, 0).items).hasSize(500)
    }

    @Test fun `movie and series observers retain metadata refresh and SQL sort behavior`() = runBlocking<Unit> {
        db.movieDao().insertAll(listOf(
            MovieEntity(id = 1, playlistId = 1, name = "Alpha", categoryName = "Group", streamUrl = "enc:v2:synthetic", rating = 0.0),
            MovieEntity(id = 2, playlistId = 1, name = "Beta", categoryName = "Group", streamUrl = "", rating = 5.0)
        ))
        f.content.observeMoviesWindow(1, "Group", CatalogSortOption.RATING, 1).test {
            assertThat(awaitItem().single().id).isEqualTo(2)
            f.content.updateMovieWithMetadata(1, MetadataResult(rating = 9.0, posterUrl = "https://example.invalid/poster.jpg"))
            val item = awaitItem().single()
            assertThat(item.id).isEqualTo(1)
            assertThat(item.posterUrl).isEqualTo("https://example.invalid/poster.jpg")
            assertThat(item.streamUrl).isEmpty()
            cancelAndIgnoreRemainingEvents()
        }
        db.seriesDao().insertAll(listOf(SeriesEntity(id = 1, playlistId = 1, name = "Alpha", categoryName = "Group")))
        f.content.observeSeriesWindow(1, "Group", CatalogSortOption.TITLE, 1).test {
            assertThat(awaitItem().single().isFavorite).isFalse()
            db.seriesDao().setFavorite(1, true)
            assertThat(awaitItem().single().isFavorite).isTrue()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `observed windows enforce parental policy before the requested limit`() = runBlocking<Unit> {
        db.movieDao().insertAll(listOf(
            MovieEntity(id = 1, playlistId = 1, name = "A blocked", categoryName = "Restricted", streamUrl = ""),
            MovieEntity(id = 2, playlistId = 1, name = "B allowed", categoryName = "Kids", streamUrl = "")
        ))
        f.parental.setPin("1234")
        val grant = f.parental.authorize("1234")
        f.parental.setCategoryAllowed("Kids", true, grant)
        f.parental.setChildLock(true, grant)
        assertThat(f.content.observeMoviesWindow(1, null, CatalogSortOption.TITLE, 1).first().map { it.id })
            .containsExactly(2L)
    }

    @Test fun `real equal-count M3U publication advances revision and failed import does not`() = runBlocking<Unit> {
        val file = File(f.directory, "synthetic.m3u")
        fun write(name: String) = file.writeText("#EXTM3U\n#EXTINF:-1 group-title=\"Alpha\",$name\nhttps://example.invalid/synthetic/1.ts\n")
        write("Before")
        val playlist = Playlist(id = 1, name = "Synthetic", type = PlaylistType.M3U_FILE, filePath = file.path, lastUpdated = 100, sourceRevision = 7)
        db.playlistDao().update(playlist.toSecureEntity(f.codec))
        val repository = f.playlists()
        assertThat(repository.syncPlaylist(playlist)).isInstanceOf(Resource.Success::class.java)
        val first = db.playlistDao().getById(1)!!
        write("After")
        assertThat(repository.syncPlaylist(playlist)).isInstanceOf(Resource.Success::class.java)
        val second = db.playlistDao().getById(1)!!
        assertThat(second.channelCount).isEqualTo(first.channelCount)
        assertThat(second.lastUpdated).isGreaterThan(first.lastUpdated)
        assertThat(second.sourceRevision).isEqualTo(7)
        assertThat(f.content.getChannelsPage(1, "Alpha", 60, 0).items.single().name).isEqualTo("After")
        file.writeText("#EXTM3U\n")
        assertThat(repository.syncPlaylist(playlist)).isInstanceOf(Resource.Error::class.java)
        assertThat(db.playlistDao().getById(1)!!.lastUpdated).isEqualTo(second.lastUpdated)
    }
}
