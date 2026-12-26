package com.idealplayer.app.data.repository

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.database.ChannelEntity
import com.idealplayer.app.core.database.PlaylistEntity
import com.idealplayer.app.core.datastore.EPG_DISCOVERY_NEGATIVE_CACHE_TTL_MS
import com.idealplayer.app.core.datastore.findEpgDiscoveryNegativeAttemptAt
import com.idealplayer.app.core.datastore.isEpgDiscoveryCoolingDown
import com.idealplayer.app.core.datastore.removeEpgDiscoveryNegativeAttempt
import com.idealplayer.app.core.datastore.upsertEpgDiscoveryNegativeAttempt
import io.mockk.coEvery
import java.util.concurrent.atomic.AtomicInteger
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
class EpgDiscoveryNegativeCacheTest {
    private lateinit var f: RepositorySecurityFixture

    @Before
    fun before() {
        f = RepositorySecurityFixture(recordSecrets = false)
    }

    @After
    fun after() {
        f.close()
    }

    @Test
    fun `negative cache cooldown enforces TTL boundaries and ignores clock rollback`() {
        val t0 = 1_700_000_000_000L
        assertThat(isEpgDiscoveryCoolingDown(0L, t0)).isFalse()
        assertThat(isEpgDiscoveryCoolingDown(t0, t0)).isTrue()
        assertThat(isEpgDiscoveryCoolingDown(t0, t0 + EPG_DISCOVERY_NEGATIVE_CACHE_TTL_MS - 1L)).isTrue()
        assertThat(isEpgDiscoveryCoolingDown(t0, t0 + EPG_DISCOVERY_NEGATIVE_CACHE_TTL_MS)).isFalse()
        assertThat(isEpgDiscoveryCoolingDown(t0, t0 - 1_000L)).isFalse()
    }

    @Test
    fun `negative cache store isolates playlist revisions and removes cleanly`() {
        var entries = emptySet<String>()
        entries = upsertEpgDiscoveryNegativeAttempt(entries, playlistId = 1L, sourceRevision = 0L, attemptedAtMs = 100L)
        entries = upsertEpgDiscoveryNegativeAttempt(entries, playlistId = 2L, sourceRevision = 3L, attemptedAtMs = 200L)

        assertThat(findEpgDiscoveryNegativeAttemptAt(entries, 1L, 0L)).isEqualTo(100L)
        assertThat(findEpgDiscoveryNegativeAttemptAt(entries, 1L, 1L)).isEqualTo(0L)
        assertThat(findEpgDiscoveryNegativeAttemptAt(entries, 2L, 3L)).isEqualTo(200L)

        entries = upsertEpgDiscoveryNegativeAttempt(entries, playlistId = 1L, sourceRevision = 1L, attemptedAtMs = 300L)
        assertThat(findEpgDiscoveryNegativeAttemptAt(entries, 1L, 0L)).isEqualTo(0L)
        assertThat(findEpgDiscoveryNegativeAttemptAt(entries, 1L, 1L)).isEqualTo(300L)

        entries = removeEpgDiscoveryNegativeAttempt(entries, playlistId = 1L)
        assertThat(findEpgDiscoveryNegativeAttemptAt(entries, 1L, 1L)).isEqualTo(0L)
        assertThat(findEpgDiscoveryNegativeAttemptAt(entries, 2L, 3L)).isEqualTo(200L)
    }

    @Test
    fun `ensureEpgSynced skips repeated M3U downloads during cooldown unless forced or edited`() = runBlocking<Unit> {
        var cache = emptySet<String>()
        coEvery { f.settings.getEpgDiscoveryNegativeAttemptAt(any(), any()) } answers {
            findEpgDiscoveryNegativeAttemptAt(cache, firstArg(), secondArg())
        }
        coEvery { f.settings.recordEpgDiscoveryNegativeAttempt(any(), any(), any()) } answers {
            cache = upsertEpgDiscoveryNegativeAttempt(cache, firstArg(), secondArg(), thirdArg())
        }
        coEvery { f.settings.clearEpgDiscoveryNegativeAttempt(any()) } answers {
            cache = removeEpgDiscoveryNegativeAttempt(cache, firstArg())
        }

        val m3uBody = """
            #EXTM3U
            #EXTINF:-1 group-title="News",Channel One
            https://streams.example.test/live/1.ts
        """.trimIndent()
        val m3uDownloads = AtomicInteger(0)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            m3uDownloads.incrementAndGet()
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(m3uBody.toResponseBody())
                .build()
        }.build()

        val playlistId = f.database.playlistDao().insert(
            PlaylistEntity(
                name = "No EPG",
                type = "M3U_URL",
                url = "https://playlist.example.test/list.m3u",
                isActive = true
            )
        )
        f.database.channelDao().insertAll(
            listOf(
                ChannelEntity(
                    playlistId = playlistId,
                    name = "Channel One",
                    streamUrl = "https://streams.example.test/live/1.ts"
                )
            )
        )

        val repository = PlaylistRepository(
            playlistDao = f.database.playlistDao(),
            channelDao = f.database.channelDao(),
            movieDao = f.database.movieDao(),
            seriesDao = f.database.seriesDao(),
            episodeDao = f.database.episodeDao(),
            categoryDao = f.database.categoryDao(),
            database = f.database,
            m3uParser = f.parser,
            xtreamClient = f.xtream,
            epgRepository = f.epg(client),
            okHttpClient = client,
            settingsDataStore = f.settings,
            secretCodec = f.codec,
            ownedFiles = f.files,
            context = f.context
        )

        // First call discovers no EPG and populates negative cache.
        assertThat(repository.ensureEpgSynced(playlistId)).isFalse()
        assertThat(m3uDownloads.get()).isEqualTo(1)

        // Subsequent non-forced entries (Live TV / Guide / Player) hit negative cache with zero downloads.
        assertThat(repository.ensureEpgSynced(playlistId)).isFalse()
        assertThat(repository.ensureEpgSynced(playlistId)).isFalse()
        assertThat(m3uDownloads.get()).isEqualTo(1)

        // Manual refresh bypasses negative cache.
        assertThat(repository.ensureEpgSynced(playlistId, forceRefresh = true)).isFalse()
        assertThat(m3uDownloads.get()).isEqualTo(2)

        // Editing the playlist clears negative cache and increments sourceRevision.
        val current = repository.getPlaylistById(playlistId)!!
        repository.updatePlaylist(current.copy(url = "https://playlist.example.test/list-v2.m3u"))
        assertThat(repository.ensureEpgSynced(playlistId)).isFalse()
        assertThat(m3uDownloads.get()).isEqualTo(3)
    }

    private fun discover(epgUrl: String, answer: (String) -> Response.Builder): Pair<List<String>, Long> = runBlocking {
        val requested = mutableListOf<String>()
        var attemptedAt = 0L
        coEvery { f.settings.getEpgDiscoveryNegativeAttemptAt(any(), any()) } returns 0L
        coEvery { f.settings.recordEpgDiscoveryNegativeAttempt(any(), any(), any()) } answers { attemptedAt = thirdArg() }
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url.toString()
            if (!url.endsWith("list.m3u")) requested += url
            answer(url).request(chain.request()).protocol(Protocol.HTTP_1_1).message("Synthetic").build()
        }.build()
        val id = f.database.playlistDao().insert(PlaylistEntity(name = "P", type = "M3U_URL",
            url = "https://playlist.example.test/list.m3u", epgUrl = epgUrl, isActive = true))
        f.database.channelDao().insertAll(listOf(ChannelEntity(playlistId = id, name = "Channel One", streamUrl = "https://streams.example.test/1.ts")))
        PlaylistRepository(
            f.database.playlistDao(), f.database.channelDao(), f.database.movieDao(), f.database.seriesDao(),
            f.database.episodeDao(), f.database.categoryDao(), f.database, f.parser, f.xtream, f.epg(client),
            client, f.settings, f.codec, f.files, f.context
        ).ensureEpgSynced(id)
        requested to attemptedAt
    }

    private val list = "#EXTM3U x-tvg-url=\"https://weak.example.test/guide.xml\"\n#EXTINF:-1,Channel One\nhttps://streams.example.test/1.ts\n"

    @Test
    fun `the guide address the user typed is tried before the one in the list`() {
        val (requested, _) = discover("https://mine.example.test/guide.xml") {
            Response.Builder().code(200).body((if (it.endsWith("list.m3u")) list else "<tv/>").toResponseBody())
        }
        assertThat(requested).containsExactly("https://mine.example.test/guide.xml", "https://weak.example.test/guide.xml").inOrder()
    }

    @Test
    fun `a passing guide outage is retried within minutes but a missing guide is not`() {
        fun coolingDownAfterTenMinutes(code: Int): Boolean {
            val (_, attemptedAt) = discover("") {
                if (it.endsWith("list.m3u")) Response.Builder().code(200).body(list.toResponseBody())
                else Response.Builder().code(code).body("".toResponseBody())
            }
            assertThat(isEpgDiscoveryCoolingDown(attemptedAt, System.currentTimeMillis())).isTrue()
            return isEpgDiscoveryCoolingDown(attemptedAt, System.currentTimeMillis() + 10 * 60_000L)
        }
        assertThat(coolingDownAfterTenMinutes(503)).isFalse()
        f.database.clearAllTables()
        assertThat(coolingDownAfterTenMinutes(404)).isTrue()
    }

    @Test
    fun `staged guide compaction keeps only the window`() = runBlocking<Unit> {
        EpgStagingStore(f.context).use { staging ->
            fun program(hour: Int) = com.idealplayer.app.core.database.EpgProgramEntity(
                channelId = "c", title = "p$hour", startTime = hour * 10L, endTime = hour * 10L + 9)
            (0 until 40).map(::program).chunked(7).forEach(staging::append)
            val window = com.idealplayer.app.data.parser.XmltvTimeWindow(100, 199)
            assertThat(staging.retain(window)).isEqualTo(10)
            staging.append(listOf(program(15).copy(title = "late")))
            val titles = mutableListOf<String>()
            staging.forEachBatch { batch -> titles += batch.map { it.title } }
            assertThat(titles).isEqualTo((10..19).map { "p$it" } + "late")
            assertThat(staging.count).isEqualTo(11)
        }
    }
}
