package com.idealplayer.app.data.repository

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.database.ChannelEntity
import com.idealplayer.app.core.database.EpgProgramEntity
import com.idealplayer.app.core.database.PlaylistEntity
import com.idealplayer.app.core.model.CatalogSyncFailure
import com.idealplayer.app.core.model.Playlist
import com.idealplayer.app.core.model.PlaylistType
import com.idealplayer.app.core.model.classifyCatalogSyncFailure
import java.io.File
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PlaylistEditTest {
    private lateinit var fixture: RepositorySecurityFixture
    private val db get() = fixture.database
    private val now = System.currentTimeMillis()

    @Before
    fun setUp() = runBlocking<Unit> {
        fixture = RepositorySecurityFixture()
        db.playlistDao().insert(
            PlaylistEntity(
                id = 1, name = "Salon", type = "M3U_URL", url = "https://example.test/a.m3u",
                isActive = true, lastUpdated = 500, channelCount = 1
            )
        )
        db.channelDao().insertAll(
            listOf(ChannelEntity(id = 1, playlistId = 1, name = "One", epgChannelId = "one", streamUrl = "https://example.test/1"))
        )
        val epg = fixture.epg()
        epg.savePrograms(
            listOf(EpgProgramEntity(channelId = "one", title = "Now", startTime = now - 60_000, endTime = now + 60_000)),
            epg.captureOwner(1)!!
        )
    }

    @After
    fun tearDown() = fixture.close()

    private suspend fun programmes() = db.epgDao().getCurrentProgramsForIds(1, listOf("one"), now)

    @Test
    fun `renaming keeps the guide the catalog age and the source revision`() = runBlocking<Unit> {
        val repository = fixture.playlists()
        val before = db.playlistDao().getById(1)!!

        val change = repository.updatePlaylist(repository.getPlaylistById(1)!!.copy(name = "Living room", lastUpdated = 9_999))

        assertThat(change).isEqualTo(PlaylistChange.NONE)
        assertThat(db.playlistDao().getById(1)).isEqualTo(before.copy(name = "Living room"))
        assertThat(programmes()).hasSize(1)
        assertThat(repository.canOpenWithoutSync(1)).isTrue()
    }

    @Test
    fun `a new address keeps the old rows but asks for a download before opening`() = runBlocking<Unit> {
        val repository = fixture.playlists()

        val change = repository.updatePlaylist(repository.getPlaylistById(1)!!.copy(url = "https://example.test/b.m3u"))

        assertThat(change).isEqualTo(PlaylistChange.CATALOG)
        val stored = db.playlistDao().getById(1)!!
        assertThat(stored.isActive).isTrue()
        assertThat(stored.channelCount).isEqualTo(1)
        assertThat(repository.hasSyncedContent(1)).isTrue()
        assertThat(repository.canOpenWithoutSync(1)).isFalse()
        assertThat(programmes()).isEmpty()
    }

    @Test
    fun `a new guide address does not touch the catalog`() = runBlocking<Unit> {
        val repository = fixture.playlists()

        val change = repository.updatePlaylist(repository.getPlaylistById(1)!!.copy(epgUrl = "https://example.test/guide.xml"))

        assertThat(change).isEqualTo(PlaylistChange.GUIDE)
        assertThat(repository.canOpenWithoutSync(1)).isTrue()
        assertThat(programmes()).isEmpty()
    }

    private fun answering(code: Int, body: String) = OkHttpClient.Builder().addInterceptor { chain ->
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("synthetic")
            .body(body.toResponseBody()).build()
    }.build()

    private suspend fun testUrl(code: Int, body: String): CatalogSyncFailure? =
        fixture.playlists(answering(code, body))
            .testConnection(Playlist(name = "Test", type = PlaylistType.M3U_URL, url = "https://example.test/list"))
            .exceptionOrNull()?.let(::classifyCatalogSyncFailure)

    @Test
    fun `the connection test looks at what the address returns`() = runBlocking<Unit> {
        val list = "#EXTM3U\n#EXTINF:-1,One\nhttps://example.test/1\n"
        assertThat(testUrl(200, list)).isNull()
        // Longer than the sample: the cut-off last line must not count as an error.
        assertThat(testUrl(206, "#EXTM3U\n" + "#EXTINF:-1,Name\nhttps://example.test/stream\n".repeat(5_000))).isNull()
        assertThat(testUrl(200, "<html><body>Login</body></html>")).isEqualTo(CatalogSyncFailure.INVALID_SOURCE)
        assertThat(testUrl(200, "")).isEqualTo(CatalogSyncFailure.INVALID_SOURCE)
        assertThat(testUrl(403, "")).isEqualTo(CatalogSyncFailure.ACCESS_DENIED)
        assertThat(testUrl(502, "")).isEqualTo(CatalogSyncFailure.UNREACHABLE)
    }

    @Test
    fun `the connection test reads the picked file`() = runBlocking<Unit> {
        val repository = fixture.playlists()
        suspend fun test(path: String) = repository
            .testConnection(Playlist(name = "Test", type = PlaylistType.M3U_FILE, filePath = path))
            .exceptionOrNull()?.let(::classifyCatalogSyncFailure)
        val list = File(fixture.directory, "list.m3u").apply { writeText("#EXTM3U\n#EXTINF:-1,One\nhttps://example.test/1\n") }
        val other = File(fixture.directory, "notes.txt").apply { writeText("<note/>") }

        assertThat(test(list.path)).isNull()
        assertThat(test(other.path)).isEqualTo(CatalogSyncFailure.INVALID_SOURCE)
        assertThat(test(File(fixture.directory, "missing.m3u").path)).isEqualTo(CatalogSyncFailure.INVALID_SOURCE)
    }
}
