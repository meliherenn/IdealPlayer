package com.idealplayer.app.data.parser

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.player.parsePlaybackSource
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class M3uParserTest {

    @Test
    fun `invalid responses and incomplete entries cannot become replacement snapshots`() {
        val parser = M3uParser()
        val validPrefix = "#EXTM3U\n#EXTINF:-1,Existing\nhttps://media.example.test/live/1\n"
        for (body in listOf(
            "<html><body>login required</body></html>", "{\"error\":\"expired\"}",
            "upstream unavailable", "javascript:alert(1)",
            validPrefix + "<html>upstream error</html>",
            validPrefix + "#EXTINF:-1,Incomplete", "#EXT-X-TARGETDURATION:6\nhttps://media.example.test/segment.ts",
            "#EXTINF:-1,Missing\n#EXTINF:-1,Another\nhttps://media.example.test/2",
            "https://media.example.test/<html>",
        )) {
            val error = assertThrows(InvalidPlaylistException::class.java) { parser.parseText(body, 1) }
            assertThat(error.message).doesNotContain(body)
        }
    }

    @Test
    fun `BOM and bare supported stream URLs remain accepted`() {
        val result = M3uParser().parseText(
            "\uFEFF#EXTM3U\nhttps://media.example.test/live/1\nudp://@239.0.0.1:1234\n" +
                "rtsp://media.example.test/live\nsrt://media.example.test:9000", 1
        )
        assertThat(result.channels).hasSize(4)
    }

    private lateinit var parser: M3uParser

    @Before
    fun setup() {
        parser = M3uParser()
    }

    @Test
    fun `parse valid M3U with live channels`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="ch1" tvg-logo="http://logo.png" group-title="News",CNN
            http://stream.example.com/live/cnn.m3u8
            #EXTINF:-1 tvg-id="ch2" tvg-logo="http://logo2.png" group-title="Sports",ESPN
            http://stream.example.com/live/espn.m3u8
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)
        assertThat(result.channels).hasSize(2)
        assertThat(result.channels[0].name).isEqualTo("CNN")
        assertThat(result.channels[0].groupTitle).isEqualTo("News")
        assertThat(result.channels[0].logoUrl).isEqualTo("http://logo.png")
        assertThat(result.channels[0].epgChannelId).isEqualTo("ch1")
        assertThat(result.channels[1].name).isEqualTo("ESPN")
    }

    @Test
    fun `parse M3U header epg url`() {
        val m3u = """
            #EXTM3U x-tvg-url="https://epg.example.test/xmltv.xml.gz"
            #EXTINF:-1 tvg-id="show.tv" group-title="TR",TR • Show Tv RAW
            http://stream.example.com/live/show.m3u8
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)

        assertThat(result.epgUrl).isEqualTo("https://epg.example.test/xmltv.xml.gz")
        assertThat(result.channels).hasSize(1)
    }

    @Test
    fun `parse M3U header epg url from url tvg alias with single quotes`() {
        val m3u = """
            #EXTM3U url-tvg='https://epg.example.test/xmltv.xml'
            #EXTINF:-1 tvg-id="show.tv" group-title="TR",TR • Show Tv RAW
            http://stream.example.com/live/show.m3u8
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)

        assertThat(result.epgUrl).isEqualTo("https://epg.example.test/xmltv.xml")
    }

    @Test
    fun `parse multiple M3U header epg urls`() {
        val m3u = """
            #EXTM3U url-tvg="https://epg.example.test/primary.xml.gz, epg/fallback.xml"
            #EXTINF:-1 tvg-id="show.tv" group-title="TR",TR • Show Tv RAW
            http://stream.example.com/live/show.m3u8
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)

        assertThat(result.epgUrls).containsExactly(
            "https://epg.example.test/primary.xml.gz",
            "epg/fallback.xml"
        ).inOrder()
        assertThat(result.epgUrl).isEqualTo("https://epg.example.test/primary.xml.gz")
    }

    @Test
    fun `parse xtream stream id from m3u live url`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-name="TRT 1" group-title="TR",TR • TRT 1 FHD
            https://provider.example/live/user1/pass1/12345.ts
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)

        assertThat(result.channels).hasSize(1)
        assertThat(result.channels[0].streamId).isEqualTo(12345)
    }

    @Test
    fun `parse xtream stream id from query parameter live url`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-name="TRT 1" group-title="TR",TR • TRT 1 FHD
            https://provider.example/live?username=user1&password=pass1&stream_id=67890
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)

        assertThat(result.channels).hasSize(1)
        assertThat(result.channels[0].streamId).isEqualTo(67890)
    }

    @Test
    fun `parse M3U with movies`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 group-title="Movies",The Matrix
            http://stream.example.com/movie/123.mkv
            #EXTINF:-1 group-title="Film",Inception
            http://stream.example.com/movie/456.mp4
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)
        assertThat(result.movies).hasSize(2)
        assertThat(result.movies[0].name).isEqualTo("The Matrix")
        assertThat(result.movies[0].categoryName).isEqualTo("Movies")
    }

    @Test
    fun `progressive video URLs are VOD while preserving the playlist category`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 group-title="Legal Demo" tvg-name="Open Movie",Open Movie
            https://media.example.test/open-movies/demo.mp4
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)

        assertThat(result.channels).isEmpty()
        assertThat(result.movies).hasSize(1)
        assertThat(result.movies.single().categoryName).isEqualTo("Legal Demo")
    }

    @Test
    fun `parse M3U with mixed content`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 group-title="News",BBC News
            http://stream.example.com/live/bbc.m3u8
            #EXTINF:-1 group-title="Movies",Interstellar
            http://stream.example.com/movie/789.mkv
            #EXTINF:-1 group-title="Series",Breaking Bad S01E01
            http://stream.example.com/series/101.mp4
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)
        assertThat(result.channels).hasSize(1)
        assertThat(result.movies).hasSize(1)
        assertThat(result.series).hasSize(1)
    }

    @Test
    fun `parse empty M3U`() {
        val m3u = "#EXTM3U\n"
        val result = parser.parseText(m3u, 1L)
        assertThat(result.channels).isEmpty()
        assertThat(result.movies).isEmpty()
        assertThat(result.series).isEmpty()
    }

    @Test
    fun `read failure is propagated instead of returning a partial playlist`() {
        val truncatedInput = object : InputStream() {
            private val prefix = "#EXTM3U\n#EXTINF:-1,First\nhttps://stream.example.test/1\n".byteInputStream()

            override fun read(): Int {
                val next = prefix.read()
                if (next >= 0) return next
                throw IOException("Synthetic truncated response")
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                val read = prefix.read(buffer, offset, length)
                if (read >= 0) return read
                throw IOException("Synthetic truncated response")
            }
        }

        assertThrows(IOException::class.java) {
            parser.parse(truncatedInput, 1L)
        }
    }

    @Test
    fun `parse M3U without EXTM3U header`() {
        val m3u = """
            #EXTINF:-1,Test Channel
            http://stream.example.com/test.m3u8
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)
        assertThat(result.channels).hasSize(1)
    }

    @Test
    fun `parse attributes correctly`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="test.id" tvg-name="Test Name" tvg-logo="http://logo.png" group-title="Group" catchup-source="http://catchup",Display Name
            http://stream.example.com/test
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)
        assertThat(result.channels).hasSize(1)
        assertThat(result.channels[0].name).isEqualTo("Display Name")
        assertThat(result.channels[0].epgChannelId).isEqualTo("test.id")
        assertThat(result.channels[0].logoUrl).isEqualTo("http://logo.png")
        assertThat(result.channels[0].catchupSource).isEqualTo("http://catchup")
    }

    @Test
    fun `parse EXTVLCOPT request headers for the next stream`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 group-title="News",Synthetic News
            #EXTVLCOPT:http-user-agent=Example TV Client
            #EXTVLCOPT:http-referrer=https://portal.example.test/
            https://media.example.test/live/1.m3u8
            #EXTINF:-1 group-title="News",Second Channel
            https://media.example.test/live/2.m3u8
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)
        val firstSource = parsePlaybackSource(result.channels[0].streamUrl)
        val secondSource = parsePlaybackSource(result.channels[1].streamUrl)

        assertThat(firstSource.headers).containsExactly(
            "User-Agent", "Example TV Client",
            "Referer", "https://portal.example.test/"
        )
        assertThat(secondSource.headers).isEmpty()
    }

    @Test
    fun `parse request headers from EXTINF attributes and preserve pipe headers`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 http-user-agent="Attribute Agent" http-origin="https://portal.example.test" group-title="Film",Synthetic Film
            https://media.example.test/movie/1.mkv|Referer=https%3A%2F%2Fref.example.test%2F
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)
        val source = parsePlaybackSource(result.movies.single().streamUrl)

        assertThat(source.headers).containsExactly(
            "User-Agent", "Attribute Agent",
            "Origin", "https://portal.example.test",
            "Referer", "https://ref.example.test/"
        )
    }

    @Test
    fun `parse KODIPROP and EXTHTTP request headers`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 group-title="News",Kodi Synthetic
            #KODIPROP:inputstream.adaptive.stream_headers=User-Agent=Kodi%20Agent&Referer=https%3A%2F%2Fportal.example.test%2F
            https://media.example.test/live/1.m3u8
            #EXTINF:-1 group-title="News",JSON Synthetic
            #EXTHTTP:{"User-Agent":"JSON Agent","Origin":"https://portal.example.test"}
            https://media.example.test/live/2.m3u8
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)

        assertThat(parsePlaybackSource(result.channels[0].streamUrl).headers).containsExactly(
            "User-Agent", "Kodi Agent",
            "Referer", "https://portal.example.test/"
        )
        assertThat(parsePlaybackSource(result.channels[1].streamUrl).headers).containsExactly(
            "User-Agent", "JSON Agent",
            "Origin", "https://portal.example.test"
        )
    }

    @Test
    fun `series name extraction`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 group-title="Series",Breaking Bad S01E01
            http://stream.example.com/series/1.mp4
            #EXTINF:-1 group-title="Series",Breaking Bad S01E02
            http://stream.example.com/series/2.mp4
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)
        assertThat(result.series).hasSize(1)
        assertThat(result.series[0].name).isEqualTo("Breaking Bad")
    }

    @Test
    fun `movies keep playlist source order`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 group-title="Movies",Newest Synthetic Movie
            http://stream.example.com/movie/newest.mkv
            #EXTINF:-1 group-title="Movies",Older Synthetic Movie
            http://stream.example.com/movie/older.mkv
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)

        assertThat(result.movies.map { it.sourceOrder }).containsExactly(0, 1).inOrder()
    }

    @Test
    fun `series source order uses first episode position`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 group-title="News",Synthetic News
            http://stream.example.com/live/news.m3u8
            #EXTINF:-1 group-title="Series",Example Show S01E01
            http://stream.example.com/series/example-s01e01.mp4
            #EXTINF:-1 group-title="Series",Example Show S01E02
            http://stream.example.com/series/example-s01e02.mp4
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)

        assertThat(result.series).hasSize(1)
        assertThat(result.series[0].sourceOrder).isEqualTo(1)
    }

    @Test
    fun `parse EPG URL from separate lines`() {
        val m3u = """
            #EXTM3U
            #url-tvg:http://example.com/epg.xml.gz
            #EXTINF:-1 tvg-id="show.tv" group-title="TR",TR • Show Tv RAW
            http://stream.example.com/live/show.m3u8
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)

        assertThat(result.epgUrl).isEqualTo("http://example.com/epg.xml.gz")
    }

    @Test
    fun `parse EPG URL from separate lines with spaces and equals sign`() {
        val m3u = """
            #EXTM3U
            #x-tvg-url = http://example.com/epg2.xml
            #EXTINF:-1 tvg-id="show.tv" group-title="TR",TR • Show Tv RAW
            http://stream.example.com/live/show.m3u8
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)

        assertThat(result.epgUrl).isEqualTo("http://example.com/epg2.xml")
    }

    @Test
    fun `large parse observes caller cancellation checks`() {
        val m3u = buildString {
            appendLine("#EXTM3U")
            repeat(600) { appendLine("# synthetic comment $it") }
        }
        var checks = 0

        assertThrows(CancellationException::class.java) {
            parser.parse(m3u.byteInputStream(), 1L) {
                checks += 1
                if (checks == 2) throw CancellationException("cancel synthetic parse")
            }
        }

        assertThat(checks).isEqualTo(2)
    }

    @Test
    fun `parse external subtitle URLs from EXTINF attributes and EXTVLCOPT`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 subtitles="https://media.example.test/subs/1.tr.srt" group-title="Movies",Synthetic Movie
            #EXTVLCOPT:sub-file=https://media.example.test/subs/1.en.vtt
            https://media.example.test/movie/1.mkv
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)
        val source = parsePlaybackSource(result.movies.single().streamUrl)

        assertThat(source.url).isEqualTo("https://media.example.test/movie/1.mkv")
        assertThat(source.subtitleUrls).containsExactly(
            "https://media.example.test/subs/1.tr.srt",
            "https://media.example.test/subs/1.en.vtt"
        ).inOrder()
    }

    @Test
    fun `subtitle URLs containing commas or semicolons in query parameters are not corrupted`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 subtitles="https://media.example.test/subs/movie.srt?lang=tr,en&fmt=1;2, https://media.example.test/subs/second.vtt" group-title="Movies",Synthetic Movie
            https://media.example.test/movie/1.mkv
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)
        val source = parsePlaybackSource(result.movies.single().streamUrl)

        assertThat(source.subtitleUrls).containsExactly(
            "https://media.example.test/subs/movie.srt?lang=tr,en&fmt=1;2",
            "https://media.example.test/subs/second.vtt"
        ).inOrder()
    }

    @Test
    fun `malformed entries and stray EXT-X directives are skipped and counted without rejecting valid catalog`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 group-title="News",Channel One
            https://media.example.test/live/1.ts
            #EXT-X-DISCONTINUITY
            #EXTINF:-1 http-user-agent="Leaked Agent",Missing URL Entry
            #EXTINF:-1 group-title="News",Channel Two
            https://media.example.test/live/2.ts
            #EXTINF:-1 group-title="News",Whitespace URL Entry
            https://media.example.test/live/bad channel.ts
            #EXTINF:-1 group-title="News",Channel Three
            https://media.example.test/live/3.ts
            #EXTINF:-1 group-title="News",Channel Four
            https://media.example.test/live/4.ts
            #EXTINF:-1 group-title="News",Trailing Incomplete
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)

        assertThat(result.channels.map { it.name })
            .containsExactly("Channel One", "Channel Two", "Channel Three", "Channel Four")
            .inOrder()
        assertThat(result.skippedEntries).isEqualTo(3)
        // Headers from the skipped Missing URL Entry must not bleed into Channel Two.
        assertThat(parsePlaybackSource(result.channels[1].streamUrl).headers).isEmpty()
    }

    @Test
    fun `streaming parse skips isolated malformed entries and reports stats`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 group-title="News",Valid A
            https://media.example.test/live/a.ts
            #EXTINF:-1 group-title="News",Broken URI
            not-a-valid-uri
            #EXTINF:-1 group-title="News",Valid B
            https://media.example.test/live/b.ts
        """.trimIndent()
        val channels = mutableListOf<com.idealplayer.app.core.database.ChannelEntity>()
        val sink = object : M3uStreamingSink {
            override fun onChannels(channelsBatch: List<com.idealplayer.app.core.database.ChannelEntity>) {
                channels.addAll(channelsBatch)
            }
            override fun onMovies(movies: List<com.idealplayer.app.core.database.MovieEntity>) = Unit
            override fun onSeries(series: List<com.idealplayer.app.core.database.SeriesEntity>) = Unit
            override fun onEpisodes(seriesName: String, episodes: List<com.idealplayer.app.core.database.EpisodeEntity>) = Unit
            override fun onEpgUrls(urls: List<String>) = Unit
        }

        val stats = parser.parseStreaming(
            input = m3u.byteInputStream(),
            playlistId = 1L,
            sink = sink,
            nextEpisodeIndex = { 0 }
        )

        assertThat(channels.map { it.name }).containsExactly("Valid A", "Valid B").inOrder()
        assertThat(stats).isEqualTo(M3uStreamParseStats(validEntries = 2, skippedEntries = 1))
    }

    @Test
    fun `playlist is rejected when malformed ratio reaches threshold`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1,Valid 1
            https://media.example.test/live/1.ts
            #EXTINF:-1,Bad 1
            https://media.example.test/has space.ts
            #EXTINF:-1,Valid 2
            https://media.example.test/live/2.ts
            #EXTINF:-1,Bad 2
            javascript:alert(1)
            #EXTINF:-1,Bad 3
        """.trimIndent()

        assertThrows(InvalidPlaylistException::class.java) {
            parser.parseText(m3u, 1L)
        }
    }

    @Test
    fun `live stream URLs stay live even when group title contains film or dizi`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 group-title="Film Kanalları",Sinema TV HD
            https://media.example.test/live/u/p/101.ts
            #EXTINF:-1 group-title="TR • YERLİ DİZİ KANALLARI",DiziMax
            https://media.example.test/u/p/102
            #EXTINF:-1 group-title="FİLM",Sinema Aksiyon
            https://media.example.test/hls/aksiyon.m3u8
            #EXTINF:-1 group-title="DİZİ",Retro Dizi TV
            https://media.example.test/v1.0/104
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)

        assertThat(result.channels.map { it.name })
            .containsExactly("Sinema TV HD", "DiziMax", "Sinema Aksiyon", "Retro Dizi TV")
            .inOrder()
        assertThat(result.movies).isEmpty()
        assertThat(result.series).isEmpty()
    }

    @Test
    fun `Turkish uppercase group names classify VOD and ambiguous URLs safely`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 group-title="TR • DİZİLER",Example Show S01E01
            https://media.example.test/files/example-s01e01.mkv
            #EXTINF:-1 group-title="TR • FİLMLER",Example Film
            https://media.example.test/files/example-film.mp4
            #EXTINF:-1 group-title="DİZİ ARŞİVİ",Archive Show S01E01
            https://media.example.test/play.php?id=10
            #EXTINF:-1 group-title="FİLM ARŞİVİ",Archive Movie
            https://media.example.test/play.php?id=11
            #EXTINF:-1 group-title="TR • DİZİ",Explicit Movie Path
            https://media.example.test/movie/u/p/99.mp4
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)

        assertThat(result.channels).isEmpty()
        assertThat(result.series.map { it.name }).containsExactly("Example Show", "Archive Show").inOrder()
        assertThat(result.movies.map { it.name })
            .containsExactly("Example Film", "Archive Movie", "Explicit Movie Path")
            .inOrder()
    }

    @Test
    fun `parse channel numbers from tvg-chno, channel-number and tvg-num`() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-chno="101" channel-number="999" group-title="News",Primary Chno
            https://media.example.test/live/1.ts
            #EXTINF:-1 channel-number="202" tvg-num="888" group-title="News",Fallback Channel Number
            https://media.example.test/live/2.ts
            #EXTINF:-1 tvg-num="303" group-title="News",Fallback Tvg Num
            https://media.example.test/live/3.ts
            #EXTINF:-1 tvg-chno="0" channel-number="-5" tvg-num="abc" group-title="News",Invalid Numbers
            https://media.example.test/live/4.ts
            #EXTINF:-1 group-title="News",No Number
            https://media.example.test/live/5.ts
        """.trimIndent()

        val result = parser.parseText(m3u, 1L)
        assertThat(result.channels.map { it.channelNumber })
            .containsExactly(101, 202, 303, null, null)
            .inOrder()

        val streamed = mutableListOf<com.idealplayer.app.core.database.ChannelEntity>()
        parser.parseStreaming(
            input = m3u.byteInputStream(),
            playlistId = 1L,
            sink = object : M3uStreamingSink {
                override fun onChannels(channels: List<com.idealplayer.app.core.database.ChannelEntity>) {
                    streamed.addAll(channels)
                }
                override fun onMovies(movies: List<com.idealplayer.app.core.database.MovieEntity>) = Unit
                override fun onSeries(series: List<com.idealplayer.app.core.database.SeriesEntity>) = Unit
                override fun onEpisodes(seriesName: String, episodes: List<com.idealplayer.app.core.database.EpisodeEntity>) = Unit
                override fun onEpgUrls(urls: List<String>) = Unit
            },
            nextEpisodeIndex = { 0 }
        )
        assertThat(streamed.map { it.channelNumber })
            .containsExactly(101, 202, 303, null, null)
            .inOrder()
    }
}
