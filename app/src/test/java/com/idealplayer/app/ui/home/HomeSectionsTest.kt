package com.idealplayer.app.ui.home

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.model.Channel
import com.idealplayer.app.core.model.ContentType
import com.idealplayer.app.core.model.Movie
import com.idealplayer.app.core.model.PlaylistSummary
import com.idealplayer.app.core.model.PlaylistType
import com.idealplayer.app.core.model.Series
import com.idealplayer.app.core.model.WatchHistoryItem
import com.idealplayer.app.data.parser.EpgProgram
import org.junit.Test

class HomeSectionsTest {

    @Test
    fun `empty playlist or missing summary resolves to EMPTY layout`() {
        val noPlaylist = buildHomeLayout(HomeSectionsInput())
        assertThat(noPlaylist.contentMix).isEqualTo(HomeContentMix.EMPTY)
        assertThat(noPlaylist.hero).isNull()
        assertThat(noPlaylist.sections).isEmpty()
        assertThat(noPlaylist.isEmpty).isTrue()
        assertThat(resolveInitialTvFocusKey(noPlaylist)).isEqualTo(HomeFocusKeys.EMPTY_ACTION)

        val zeroCounts = buildHomeLayout(
            HomeSectionsInput(playlist = summary(channels = 0, movies = 0, series = 0))
        )
        assertThat(zeroCounts.contentMix).isEqualTo(HomeContentMix.EMPTY)
        assertThat(zeroCounts.isEmpty).isTrue()
        assertThat(resolveInitialTvFocusKey(zeroCounts)).isEqualTo(HomeFocusKeys.EMPTY_ACTION)
    }

    @Test
    fun `live only first open shows live entry and channel groups without hero and focuses live entry on TV`() {
        val layout = buildHomeLayout(
            HomeSectionsInput(
                playlist = summary(name = "Live List", channels = 240, movies = 0, series = 0),
                channelGroups = listOf(
                    ChannelGroupEntry("News", 40),
                    ChannelGroupEntry("Sports", 32),
                    ChannelGroupEntry("", 5),
                    ChannelGroupEntry("Empty", 0)
                )
            )
        )

        assertThat(layout.contentMix).isEqualTo(HomeContentMix.LIVE_ONLY)
        assertThat(layout.hero).isNull()
        assertThat(layout.isEmpty).isFalse()
        assertThat(layout.sections.map { it::class }).containsExactly(
            HomeSection.LiveEntry::class,
            HomeSection.ChannelGroups::class
        ).inOrder()
        val liveEntry = layout.sections.first() as HomeSection.LiveEntry
        assertThat(liveEntry.channelCount).isEqualTo(240)
        assertThat(liveEntry.playlistName).isEqualTo("Live List")
        val groups = (layout.sections[1] as HomeSection.ChannelGroups).groups
        assertThat(groups).containsExactly(
            ChannelGroupEntry("News", 40),
            ChannelGroupEntry("Sports", 32)
        ).inOrder()
        assertThat(resolveInitialTvFocusKey(layout)).isEqualTo(HomeFocusKeys.LIVE_ENTRY_PRIMARY)
    }

    @Test
    fun `live only first open with preview channels renders LiveChannels rail before ChannelGroups`() {
        val ch1 = channel(id = 1L, name = "News One")
        val ch2 = channel(id = 2L, name = "Sports Two")
        val layout = buildHomeLayout(
            HomeSectionsInput(
                playlist = summary(name = "Live List", channels = 9, movies = 0, series = 0),
                previewChannels = listOf(ch1, ch2),
                channelGroups = listOf(ChannelGroupEntry("News", 4), ChannelGroupEntry("Sports", 5))
            )
        )

        assertThat(layout.contentMix).isEqualTo(HomeContentMix.LIVE_ONLY)
        assertThat(layout.sections.map { it::class }).containsExactly(
            HomeSection.LiveEntry::class,
            HomeSection.LiveChannels::class,
            HomeSection.ChannelGroups::class
        ).inOrder()
        assertThat((layout.sections[1] as HomeSection.LiveChannels).channels)
            .containsExactly(ch1, ch2)
            .inOrder()
        assertThat(resolveInitialTvFocusKey(layout)).isEqualTo(HomeFocusKeys.LIVE_ENTRY_PRIMARY)
    }

    @Test
    fun `live only omits starter LiveChannels rail once favorites or recent channels exist`() {
        val preview = channel(id = 1L, name = "Starter")
        val favorite = channel(id = 2L, name = "Favorite", favorite = true)
        val layout = buildHomeLayout(
            HomeSectionsInput(
                playlist = summary(channels = 9, movies = 0, series = 0),
                favoriteChannels = listOf(favorite),
                previewChannels = listOf(preview),
                channelGroups = listOf(ChannelGroupEntry("News", 9))
            )
        )

        assertThat(layout.sections.map { it::class }).containsExactly(
            HomeSection.LiveEntry::class,
            HomeSection.FavoriteChannels::class,
            HomeSection.ChannelGroups::class
        ).inOrder()
    }

    @Test
    fun `live only with favorites and recent channels orders live sections cleanly and focuses recent channel hero on TV`() {
        val recent = channel(id = 10L, name = "Channel 10")
        val favorite = channel(id = 20L, name = "Channel 20", favorite = true)
        val program = EpgProgram(
            channelId = "ch-10",
            title = "Evening News",
            startTime = 1_000L,
            endTime = 5_000L
        )
        val layout = buildHomeLayout(
            HomeSectionsInput(
                playlist = summary(channels = 120, movies = 0, series = 0),
                favoriteChannels = listOf(favorite),
                recentChannels = listOf(recent),
                channelGroups = listOf(ChannelGroupEntry("General", 120)),
                nowPlaying = mapOf(10L to program)
            )
        )

        assertThat(layout.contentMix).isEqualTo(HomeContentMix.LIVE_ONLY)
        assertThat(layout.hero).isEqualTo(HomeHero.RecentChannel(recent, program))
        assertThat(layout.sections.map { it::class }).containsExactly(
            HomeSection.LiveEntry::class,
            HomeSection.FavoriteChannels::class,
            HomeSection.RecentChannels::class,
            HomeSection.ChannelGroups::class
        ).inOrder()
        assertThat(resolveInitialTvFocusKey(layout)).isEqualTo(HomeFocusKeys.HERO)
    }

    @Test
    fun `vod only hides live sections and skips hero when movies and series lack backdrops`() {
        val posterOnlyMovie = movie(id = 1L, poster = "https://example.test/p1.jpg", backdrop = "")
        val posterOnlySeries = series(id = 2L, poster = "https://example.test/s1.jpg", backdrop = "")

        val layout = buildHomeLayout(
            HomeSectionsInput(
                playlist = summary(channels = 0, movies = 50, series = 20),
                latestMovies = listOf(posterOnlyMovie),
                latestSeries = listOf(posterOnlySeries),
                favoriteSeries = listOf(posterOnlySeries)
            )
        )

        assertThat(layout.contentMix).isEqualTo(HomeContentMix.VOD_ONLY)
        assertThat(layout.hero).isNull()
        assertThat(layout.sections.map { it::class }).containsExactly(
            HomeSection.LatestMovies::class,
            HomeSection.LatestSeries::class,
            HomeSection.FavoriteVod::class
        ).inOrder()
        assertThat(resolveInitialTvFocusKey(layout)).isEqualTo(HomeFocusKeys.movie(posterOnlyMovie))
    }

    @Test
    fun `hero priority picks continue watching first, then backdrop content, then recent channel`() {
        val resume = history(id = 99L, title = "Resume Film")
        val backdropMovie = movie(id = 1L, backdrop = "https://example.test/mb.jpg", addedAt = 100L)
        val newerBackdropSeries = series(id = 2L, backdrop = "https://example.test/sb.jpg", addedAt = 200L)
        val recent = channel(id = 3L, name = "News 1")
        val program = EpgProgram("ch-3", "Live Bulletin", startTime = 0L, endTime = 100L)

        // 1. Continue watching wins over backdrop content and recent channels
        assertThat(
            selectHomeHero(
                continueWatching = listOf(resume),
                latestMovies = listOf(backdropMovie),
                latestSeries = listOf(newerBackdropSeries),
                recentChannels = listOf(recent),
                nowPlaying = mapOf(3L to program)
            )
        ).isEqualTo(HomeHero.ContinueWatching(resume))

        // 1b. With nothing to resume, an Up Next episode wins over new content
        val next = upNextItem(id = 98L, series = "Next Show")
        assertThat(
            selectHomeHero(
                continueWatching = emptyList(),
                latestMovies = listOf(backdropMovie),
                latestSeries = listOf(newerBackdropSeries),
                recentChannels = listOf(recent),
                nowPlaying = mapOf(3L to program),
                upNext = listOf(next)
            )
        ).isEqualTo(HomeHero.ContinueWatching(next, isUpNext = true))
        assertThat(
            selectHomeHero(
                continueWatching = listOf(resume),
                latestMovies = emptyList(),
                latestSeries = emptyList(),
                recentChannels = emptyList(),
                nowPlaying = emptyMap(),
                upNext = listOf(next)
            )
        ).isEqualTo(HomeHero.ContinueWatching(resume))

        // 2. Newer backdrop series wins over older backdrop movie when no continue watching
        assertThat(
            selectHomeHero(
                continueWatching = emptyList(),
                latestMovies = listOf(backdropMovie),
                latestSeries = listOf(newerBackdropSeries),
                recentChannels = listOf(recent),
                nowPlaying = mapOf(3L to program)
            )
        ).isEqualTo(HomeHero.FeaturedSeries(newerBackdropSeries))

        // 2b. Movie wins ties on addedAt
        assertThat(
            selectHomeHero(
                continueWatching = emptyList(),
                latestMovies = listOf(backdropMovie.copy(addedAt = 200L)),
                latestSeries = listOf(newerBackdropSeries),
                recentChannels = listOf(recent),
                nowPlaying = mapOf(3L to program)
            )
        ).isEqualTo(HomeHero.FeaturedMovie(backdropMovie.copy(addedAt = 200L)))

        // 3. Poster-only VOD falls back to recent channel + current program
        assertThat(
            selectHomeHero(
                continueWatching = emptyList(),
                latestMovies = listOf(movie(id = 4L, poster = "https://example.test/p.jpg", backdrop = "")),
                latestSeries = listOf(series(id = 5L, poster = "https://example.test/s.jpg", backdrop = "")),
                recentChannels = listOf(recent),
                nowPlaying = mapOf(3L to program)
            )
        ).isEqualTo(HomeHero.RecentChannel(recent, program))

        // 4. None of the three -> null hero
        assertThat(
            selectHomeHero(
                continueWatching = emptyList(),
                latestMovies = listOf(movie(id = 4L, poster = "https://example.test/p.jpg", backdrop = "")),
                latestSeries = emptyList(),
                recentChannels = emptyList(),
                nowPlaying = emptyMap()
            )
        ).isNull()
    }

    @Test
    fun `mixed playlist orders personal shelves first, discovery next, channel groups last`() {
        val resume = history(id = 7L, title = "Active Show")
        val favChannel = channel(id = 1L, name = "Fav Channel", favorite = true)
        val recentChannel = channel(id = 2L, name = "Recent Channel")
        val mov = movie(id = 10L, backdrop = "https://example.test/b.jpg")
        val ser = series(id = 20L, backdrop = "")

        val layout = buildHomeLayout(
            HomeSectionsInput(
                playlist = summary(channels = 500, movies = 200, series = 80),
                continueWatching = listOf(resume),
                favoriteChannels = listOf(favChannel),
                recentChannels = listOf(recentChannel),
                channelGroups = listOf(ChannelGroupEntry("Sports", 50)),
                latestMovies = listOf(mov),
                latestSeries = listOf(ser),
                favoriteMovies = listOf(mov),
                favoriteSeries = listOf(ser)
            )
        )

        assertThat(layout.contentMix).isEqualTo(HomeContentMix.MIXED)
        assertThat(layout.hero).isEqualTo(HomeHero.ContinueWatching(resume))
        assertThat(layout.sections.map { it::class }).containsExactly(
            HomeSection.ContinueWatching::class,
            HomeSection.LiveEntry::class,
            HomeSection.FavoriteChannels::class,
            HomeSection.FavoriteVod::class,
            HomeSection.RecentChannels::class,
            HomeSection.LatestMovies::class,
            HomeSection.LatestSeries::class,
            HomeSection.ChannelGroups::class
        ).inOrder()
        val favVod = layout.sections.filterIsInstance<HomeSection.FavoriteVod>().single().items
        assertThat(favVod).containsExactly(
            HomeVodFavorite.FavoriteMovie(mov),
            HomeVodFavorite.FavoriteSeries(ser)
        ).inOrder()
        assertThat(resolveInitialTvFocusKey(layout)).isEqualTo(HomeFocusKeys.HERO)
    }

    @Test
    fun `mixed playlist with hidden VOD categories still renders empty state if no live or vod sections exist`() {
        val layout = buildHomeLayout(
            HomeSectionsInput(
                playlist = summary(channels = 0, movies = 100, series = 0)
            )
        )

        assertThat(layout.contentMix).isEqualTo(HomeContentMix.VOD_ONLY)
        assertThat(layout.isEmpty).isTrue()
        assertThat(resolveInitialTvFocusKey(layout)).isEqualTo(HomeFocusKeys.EMPTY_ACTION)
    }

    @Test
    fun `epgProgramProgress returns real fraction only while airing and null without valid EPG`() {
        val program = EpgProgram(
            channelId = "ch-1",
            title = "Match",
            startTime = 1_000L,
            endTime = 5_000L
        )
        assertThat(epgProgramProgress(null, nowMs = 3_000L)).isNull()
        assertThat(epgProgramProgress(program, nowMs = 999L)).isNull()
        assertThat(epgProgramProgress(program, nowMs = 5_000L)).isNull()
        assertThat(epgProgramProgress(program.copy(endTime = 1_000L), nowMs = 1_000L)).isNull()
        assertThat(epgProgramProgress(program, nowMs = 3_000L)).isWithin(0.001f).of(0.5f)
        assertThat(epgProgramProgress(program, nowMs = 1_000L)).isWithin(0.001f).of(0f)
    }

    @Test
    fun `remainingMinutes computes rounded up minutes or null when complete`() {
        assertThat(remainingMinutes(positionMs = 0L, totalDurationMs = 0L)).isNull()
        assertThat(remainingMinutes(positionMs = 60_000L, totalDurationMs = 60_000L)).isNull()
        assertThat(remainingMinutes(positionMs = 30_000L, totalDurationMs = 60_000L)).isEqualTo(1)
        assertThat(remainingMinutes(positionMs = 0L, totalDurationMs = 32 * 60_000L)).isEqualTo(32)
    }

    private fun summary(
        name: String = "Test Playlist",
        channels: Int,
        movies: Int,
        series: Int
    ) = PlaylistSummary(
        id = 1L,
        name = name,
        type = PlaylistType.XTREAM_CODES,
        isActive = true,
        channelCount = channels,
        movieCount = movies,
        seriesCount = series
    )

    private fun channel(id: Long, name: String, favorite: Boolean = false) = Channel(
        id = id,
        playlistId = 1L,
        name = name,
        streamUrl = "https://example.test/live/$id.ts",
        isFavorite = favorite
    )

    private fun movie(
        id: Long,
        poster: String = "",
        backdrop: String = "",
        addedAt: Long = 0L
    ) = Movie(
        id = id,
        playlistId = 1L,
        name = "Movie $id",
        posterUrl = poster,
        backdropUrl = backdrop,
        streamUrl = "https://example.test/movie/$id.mp4",
        addedAt = addedAt
    )

    private fun series(
        id: Long,
        poster: String = "",
        backdrop: String = "",
        addedAt: Long = 0L
    ) = Series(
        id = id,
        playlistId = 1L,
        name = "Series $id",
        posterUrl = poster,
        backdropUrl = backdrop,
        addedAt = addedAt
    )

    private fun history(id: Long, title: String) = WatchHistoryItem(
        id = id,
        contentId = id,
        contentType = ContentType.MOVIE,
        title = title,
        streamUrl = "https://example.test/vod/$id.mp4",
        position = 120_000L,
        totalDuration = 600_000L,
        progress = 0.2f
    )

    @Test
    fun `up next follows continue watching and skips series that are already resuming`() {
        val resume = history(id = 7L, title = "Episode 3").copy(contentType = ContentType.SERIES, seriesName = "Synthetic Show A")
        val nextA = upNextItem(id = 31L, series = "Synthetic Show A")
        val nextB = upNextItem(id = 41L, series = "Synthetic Show B")

        val layout = buildHomeLayout(
            HomeSectionsInput(
                playlist = summary(channels = 10, movies = 10, series = 10),
                continueWatching = listOf(resume),
                upNext = listOf(nextA, nextB),
                channelGroups = listOf(ChannelGroupEntry("News", 3))
            )
        )

        assertThat(layout.sections.map { it::class }.take(3)).containsExactly(
            HomeSection.ContinueWatching::class,
            HomeSection.UpNext::class,
            HomeSection.LiveEntry::class
        ).inOrder()
        assertThat(layout.sections.filterIsInstance<HomeSection.UpNext>().single().items).containsExactly(nextB)
    }

    @Test
    fun `vod only playlist without resume features the up next episode in the hero`() {
        val next = upNextItem(id = 51L, series = "Synthetic Show C")

        val layout = buildHomeLayout(
            HomeSectionsInput(
                playlist = summary(channels = 0, movies = 0, series = 5),
                upNext = listOf(next)
            )
        )

        assertThat(layout.sections.first()).isEqualTo(HomeSection.UpNext(listOf(next)))
        assertThat(layout.hero).isEqualTo(HomeHero.ContinueWatching(next, isUpNext = true))
        assertThat(resolveInitialTvFocusKey(layout)).isEqualTo(HomeFocusKeys.HERO)
    }

    @Test
    fun `history detail opens the owning series, the movie itself, and nothing for live`() {
        val episode = upNextItem(id = 31L, series = "Synthetic Show").copy(seriesId = 7L)
        assertThat(episode.detailTarget()).isEqualTo(7L to "SERIES")
        assertThat(episode.copy(seriesId = 0L).detailTarget()).isNull()
        val film = history(id = 12L, title = "Film")
        assertThat(film.copy(contentType = ContentType.MOVIE).detailTarget()).isEqualTo(12L to "MOVIE")
        assertThat(film.copy(contentType = ContentType.LIVE).detailTarget()).isNull()
    }

    @Test
    fun `ambient art prefers a backdrop, falls back to a poster, and ignores channels`() {
        assertThat(homeAmbientArt(movie(id = 1L, poster = "https://example.test/p.jpg", backdrop = "https://example.test/b.jpg")))
            .isEqualTo(HomeAmbientArt("https://example.test/b.jpg", isPoster = false))
        assertThat(homeAmbientArt(series(id = 2L, poster = "https://example.test/p.jpg")))
            .isEqualTo(HomeAmbientArt("https://example.test/p.jpg", isPoster = true))
        assertThat(homeAmbientArt(movie(id = 3L))).isNull()
        assertThat(homeAmbientArt(channel(id = 4L, name = "Synthetic"))).isNull()
        assertThat(homeAmbientArt(null)).isNull()
    }

    private fun upNextItem(id: Long, series: String) = WatchHistoryItem(
        contentId = id,
        contentType = ContentType.SERIES,
        title = "Next episode",
        streamUrl = "https://example.test/series/$id.mp4",
        seasonNumber = 1,
        episodeNumber = 2,
        seriesName = series
    )
}
