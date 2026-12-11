package com.idealplayer.app.ui.home

import com.idealplayer.app.core.common.isUsableArtworkUrl
import com.idealplayer.app.core.model.Channel
import com.idealplayer.app.core.model.ContentType
import com.idealplayer.app.core.model.Movie
import com.idealplayer.app.core.model.PlaylistSummary
import com.idealplayer.app.core.model.Series
import com.idealplayer.app.core.model.WatchHistoryItem
import com.idealplayer.app.data.parser.EpgProgram

enum class HomeContentMix {
    LIVE_ONLY,
    VOD_ONLY,
    MIXED,
    EMPTY
}

data class ChannelGroupEntry(
    val name: String,
    val count: Int
)

sealed interface HomeVodFavorite {
    val id: Long
    val key: String

    data class FavoriteMovie(val movie: Movie) : HomeVodFavorite {
        override val id: Long get() = movie.id
        override val key: String get() = "fav-movie-${movie.id}"
    }

    data class FavoriteSeries(val series: Series) : HomeVodFavorite {
        override val id: Long get() = series.id
        override val key: String get() = "fav-series-${series.id}"
    }
}

/**
 * Detail route for a history row: series rows open their series (the row id is an episode),
 * movies open themselves, and live rows or series with an unknown owner have no detail page.
 */
fun WatchHistoryItem.detailTarget(): Pair<Long, String>? = when (contentType) {
    ContentType.LIVE -> null
    ContentType.MOVIE -> contentId to ContentType.MOVIE.name
    ContentType.SERIES -> seriesId.takeIf { it > 0L }?.let { it to ContentType.SERIES.name }
}

sealed interface HomeHero {
    /** [isUpNext]: a not-yet-started next episode from the Up Next rail rather than a resume. */
    data class ContinueWatching(val item: WatchHistoryItem, val isUpNext: Boolean = false) : HomeHero
    data class FeaturedMovie(val movie: Movie) : HomeHero
    data class FeaturedSeries(val series: Series) : HomeHero
    data class RecentChannel(
        val channel: Channel,
        val currentProgram: EpgProgram?
    ) : HomeHero
}

sealed interface HomeSection {
    val key: String

    data class LiveEntry(
        val channelCount: Int,
        val playlistName: String
    ) : HomeSection {
        override val key: String = "home-live-entry"
    }

    data class ContinueWatching(
        val items: List<WatchHistoryItem>
    ) : HomeSection {
        override val key: String = "home-continue-watching"
    }

    /** Next unwatched episode of each series whose latest episode was finished. */
    data class UpNext(
        val items: List<WatchHistoryItem>
    ) : HomeSection {
        override val key: String = "home-up-next"
    }

    data class FavoriteChannels(
        val channels: List<Channel>
    ) : HomeSection {
        override val key: String = "home-favorite-channels"
    }

    data class RecentChannels(
        val channels: List<Channel>
    ) : HomeSection {
        override val key: String = "home-recent-channels"
    }

    data class LiveChannels(
        val channels: List<Channel>
    ) : HomeSection {
        override val key: String = "home-live-channels"
    }

    data class ChannelGroups(
        val groups: List<ChannelGroupEntry>
    ) : HomeSection {
        override val key: String = "home-channel-groups"
    }

    data class LatestMovies(
        val movies: List<Movie>
    ) : HomeSection {
        override val key: String = "home-latest-movies"
    }

    data class LatestSeries(
        val series: List<Series>
    ) : HomeSection {
        override val key: String = "home-latest-series"
    }

    data class FavoriteVod(
        val items: List<HomeVodFavorite>
    ) : HomeSection {
        override val key: String = "home-favorite-vod"
    }
}

data class HomeSectionsInput(
    val playlist: PlaylistSummary? = null,
    val continueWatching: List<WatchHistoryItem> = emptyList(),
    val upNext: List<WatchHistoryItem> = emptyList(),
    val favoriteChannels: List<Channel> = emptyList(),
    val recentChannels: List<Channel> = emptyList(),
    val previewChannels: List<Channel> = emptyList(),
    val channelGroups: List<ChannelGroupEntry> = emptyList(),
    val nowPlaying: Map<Long, EpgProgram> = emptyMap(),
    val latestMovies: List<Movie> = emptyList(),
    val allMovies: List<Movie> = emptyList(),
    val latestSeries: List<Series> = emptyList(),
    val allSeries: List<Series> = emptyList(),
    val favoriteMovies: List<Movie> = emptyList(),
    val favoriteSeries: List<Series> = emptyList()
)

data class HomeLayout(
    val contentMix: HomeContentMix,
    val hero: HomeHero?,
    val sections: List<HomeSection>
) {
    val isEmpty: Boolean get() = hero == null && sections.isEmpty()
}

internal object HomeFocusKeys {
    const val HERO = "hero"
    const val LIVE_ENTRY_PRIMARY = "live-entry-primary"
    const val EMPTY_ACTION = "empty-action"

    fun continueWatching(item: WatchHistoryItem): String = "continue-${item.contentType.name}-${item.id}"
    fun upNext(item: WatchHistoryItem): String = "up-next-${item.contentId}"
    fun favoriteChannel(channel: Channel): String = "fav-channel-${channel.id}"
    fun recentChannel(channel: Channel): String = "channel-${channel.id}"
    fun liveChannel(channel: Channel): String = "live-channel-${channel.id}"
    fun channelGroup(groupName: String): String = "channel-group-$groupName"
    fun movie(movie: Movie): String = "movie-${movie.id}"
    fun series(series: Series): String = "series-${series.id}"
    fun favoriteVod(item: HomeVodFavorite): String = item.key
}

fun resolveHomeContentMix(summary: PlaylistSummary?): HomeContentMix {
    if (summary == null) return HomeContentMix.EMPTY
    val hasLive = summary.channelCount > 0
    val hasVod = summary.movieCount > 0 || summary.seriesCount > 0
    return when {
        hasLive && hasVod -> HomeContentMix.MIXED
        hasLive -> HomeContentMix.LIVE_ONLY
        hasVod -> HomeContentMix.VOD_ONLY
        else -> HomeContentMix.EMPTY
    }
}

fun resolveHomeContentMix(input: HomeSectionsInput): HomeContentMix {
    val hasLive = (input.playlist?.channelCount ?: 0) > 0 ||
        input.favoriteChannels.isNotEmpty() ||
        input.recentChannels.isNotEmpty() ||
        input.previewChannels.isNotEmpty() ||
        input.channelGroups.any { it.name.isNotBlank() && it.count > 0 }
    val hasVod = (input.playlist?.movieCount ?: 0) > 0 ||
        (input.playlist?.seriesCount ?: 0) > 0 ||
        input.continueWatching.isNotEmpty() ||
        input.upNext.isNotEmpty() ||
        input.latestMovies.isNotEmpty() ||
        input.allMovies.isNotEmpty() ||
        input.latestSeries.isNotEmpty() ||
        input.allSeries.isNotEmpty() ||
        input.favoriteMovies.isNotEmpty() ||
        input.favoriteSeries.isNotEmpty()
    return when {
        hasLive && hasVod -> HomeContentMix.MIXED
        hasLive -> HomeContentMix.LIVE_ONLY
        hasVod -> HomeContentMix.VOD_ONLY
        else -> HomeContentMix.EMPTY
    }
}

fun selectHomeHero(
    continueWatching: List<WatchHistoryItem>,
    latestMovies: List<Movie>,
    latestSeries: List<Series>,
    recentChannels: List<Channel>,
    nowPlaying: Map<Long, EpgProgram>,
    upNext: List<WatchHistoryItem> = emptyList()
): HomeHero? {
    continueWatching.firstOrNull()?.let { return HomeHero.ContinueWatching(it) }
    upNext.firstOrNull()?.let { return HomeHero.ContinueWatching(it, isUpNext = true) }

    val backdropMovie = latestMovies.firstOrNull { it.backdropUrl.isNotBlank() }
    val backdropSeries = latestSeries.firstOrNull { it.backdropUrl.isNotBlank() }
    when {
        backdropMovie != null && backdropSeries != null -> {
            return if (backdropSeries.addedAt > backdropMovie.addedAt) {
                HomeHero.FeaturedSeries(backdropSeries)
            } else {
                HomeHero.FeaturedMovie(backdropMovie)
            }
        }
        backdropMovie != null -> return HomeHero.FeaturedMovie(backdropMovie)
        backdropSeries != null -> return HomeHero.FeaturedSeries(backdropSeries)
    }

    recentChannels.firstOrNull()?.let { channel ->
        return HomeHero.RecentChannel(channel, nowPlaying[channel.id])
    }

    return null
}

fun buildHomeLayout(
    input: HomeSectionsInput,
    maxRailItems: Int = 18,
    maxChannelItems: Int = 16,
    maxChannelGroups: Int = 12
): HomeLayout {
    val contentMix = resolveHomeContentMix(input)
    if (contentMix == HomeContentMix.EMPTY) {
        return HomeLayout(
            contentMix = HomeContentMix.EMPTY,
            hero = null,
            sections = emptyList()
        )
    }

    val latestMovies = input.latestMovies
        .ifEmpty { input.allMovies.asReversed() }
        .take(maxRailItems)
    val latestSeries = input.latestSeries
        .ifEmpty { input.allSeries.asReversed() }
        .take(maxRailItems)
    val favoriteChannels = input.favoriteChannels.take(maxChannelItems)
    val recentChannels = input.recentChannels.take(maxChannelItems)
    val previewChannels = input.previewChannels.take(maxChannelItems)
    val channelGroups = input.channelGroups
        .filter { it.name.isNotBlank() && it.count > 0 }
        .take(maxChannelGroups)
    val favoriteVod = buildList {
        input.favoriteMovies.forEach { add(HomeVodFavorite.FavoriteMovie(it)) }
        input.favoriteSeries.forEach { add(HomeVodFavorite.FavoriteSeries(it)) }
    }.take(maxRailItems)
    // A series already resuming in Continue Watching does not also need an Up Next card.
    val resumingSeries = input.continueWatching
        .filter { it.contentType == ContentType.SERIES && it.seriesName.isNotBlank() }
        .mapTo(HashSet()) { it.seriesName }
    val upNext = input.upNext.filterNot { it.seriesName in resumingSeries }.take(maxRailItems)

    val hero = selectHomeHero(
        continueWatching = input.continueWatching,
        latestMovies = latestMovies,
        latestSeries = latestSeries,
        recentChannels = recentChannels,
        nowPlaying = input.nowPlaying,
        upNext = upNext
    )

    val effectiveChannelCount = maxOf(
        input.playlist?.channelCount ?: 0,
        input.channelGroups.sumOf { it.count.coerceAtLeast(0) },
        input.favoriteChannels.size,
        input.recentChannels.size,
        input.previewChannels.size
    )
    val playlistName = input.playlist?.name.orEmpty()

    val sections = buildList {
        when (contentMix) {
            HomeContentMix.LIVE_ONLY -> {
                add(HomeSection.LiveEntry(channelCount = effectiveChannelCount, playlistName = playlistName))
                if (input.continueWatching.isNotEmpty()) {
                    add(HomeSection.ContinueWatching(input.continueWatching))
                }
                if (favoriteChannels.isNotEmpty()) {
                    add(HomeSection.FavoriteChannels(favoriteChannels))
                }
                if (recentChannels.isNotEmpty()) {
                    add(HomeSection.RecentChannels(recentChannels))
                }
                if (favoriteChannels.isEmpty() && recentChannels.isEmpty() && previewChannels.isNotEmpty()) {
                    add(HomeSection.LiveChannels(previewChannels))
                }
                if (channelGroups.isNotEmpty()) {
                    add(HomeSection.ChannelGroups(channelGroups))
                }
            }

            HomeContentMix.MIXED -> {
                // Personal shelves first (resume, up next, favourites), then discovery; the
                // channel-group shortcuts are navigation and close the page.
                if (input.continueWatching.isNotEmpty()) {
                    add(HomeSection.ContinueWatching(input.continueWatching))
                }
                if (upNext.isNotEmpty()) {
                    add(HomeSection.UpNext(upNext))
                }
                add(HomeSection.LiveEntry(channelCount = effectiveChannelCount, playlistName = playlistName))
                if (favoriteChannels.isNotEmpty()) {
                    add(HomeSection.FavoriteChannels(favoriteChannels))
                }
                if (favoriteVod.isNotEmpty()) {
                    add(HomeSection.FavoriteVod(favoriteVod))
                }
                if (recentChannels.isNotEmpty()) {
                    add(HomeSection.RecentChannels(recentChannels))
                }
                if (latestMovies.isNotEmpty()) {
                    add(HomeSection.LatestMovies(latestMovies))
                }
                if (latestSeries.isNotEmpty()) {
                    add(HomeSection.LatestSeries(latestSeries))
                }
                if (channelGroups.isNotEmpty()) {
                    add(HomeSection.ChannelGroups(channelGroups))
                }
            }

            HomeContentMix.VOD_ONLY -> {
                if (input.continueWatching.isNotEmpty()) {
                    add(HomeSection.ContinueWatching(input.continueWatching))
                }
                if (upNext.isNotEmpty()) {
                    add(HomeSection.UpNext(upNext))
                }
                if (latestMovies.isNotEmpty()) {
                    add(HomeSection.LatestMovies(latestMovies))
                }
                if (latestSeries.isNotEmpty()) {
                    add(HomeSection.LatestSeries(latestSeries))
                }
                if (favoriteVod.isNotEmpty()) {
                    add(HomeSection.FavoriteVod(favoriteVod))
                }
            }

            HomeContentMix.EMPTY -> Unit
        }
    }

    return HomeLayout(
        contentMix = contentMix,
        hero = hero,
        sections = sections
    )
}

fun HomeState.toSectionsInput(): HomeSectionsInput = HomeSectionsInput(
    playlist = playlist,
    continueWatching = continueWatching,
    upNext = upNext,
    favoriteChannels = favoriteChannels,
    recentChannels = recentChannels,
    previewChannels = previewChannels,
    channelGroups = channelGroups,
    nowPlaying = nowPlaying,
    latestMovies = latestMovies,
    allMovies = allMovies,
    latestSeries = latestSeries,
    allSeries = allSeries,
    favoriteMovies = favoriteMovies,
    favoriteSeries = favoriteSeries
)

fun buildHomeLayout(
    state: HomeState,
    maxRailItems: Int = 18,
    maxChannelItems: Int = 16,
    maxChannelGroups: Int = 12
): HomeLayout = buildHomeLayout(
    input = state.toSectionsInput(),
    maxRailItems = maxRailItems,
    maxChannelItems = maxChannelItems,
    maxChannelGroups = maxChannelGroups
)

fun resolveInitialTvFocusKey(layout: HomeLayout): String? {
    if (layout.isEmpty) return HomeFocusKeys.EMPTY_ACTION
    if (layout.hero != null) return HomeFocusKeys.HERO
    if (layout.contentMix == HomeContentMix.LIVE_ONLY &&
        layout.sections.any { it is HomeSection.LiveEntry }
    ) {
        return HomeFocusKeys.LIVE_ENTRY_PRIMARY
    }
    return layout.sections.firstNotNullOfOrNull { section ->
        when (section) {
            is HomeSection.LiveEntry -> HomeFocusKeys.LIVE_ENTRY_PRIMARY
            is HomeSection.ContinueWatching -> section.items.firstOrNull()?.let(HomeFocusKeys::continueWatching)
            is HomeSection.UpNext -> section.items.firstOrNull()?.let(HomeFocusKeys::upNext)
            is HomeSection.FavoriteChannels -> section.channels.firstOrNull()?.let(HomeFocusKeys::favoriteChannel)
            is HomeSection.RecentChannels -> section.channels.firstOrNull()?.let(HomeFocusKeys::recentChannel)
            is HomeSection.LiveChannels -> section.channels.firstOrNull()?.let(HomeFocusKeys::liveChannel)
            is HomeSection.ChannelGroups -> section.groups.firstOrNull()?.let { HomeFocusKeys.channelGroup(it.name) }
            is HomeSection.LatestMovies -> section.movies.firstOrNull()?.let(HomeFocusKeys::movie)
            is HomeSection.LatestSeries -> section.series.firstOrNull()?.let(HomeFocusKeys::series)
            is HomeSection.FavoriteVod -> section.items.firstOrNull()?.let(HomeFocusKeys::favoriteVod)
        }
    }
}

/**
 * Returns the real EPG playback progress in [0f, 1f], or null when no currently airing EPG
 * programme is available (callers must hide the progress bar rather than showing fake progress).
 */
fun epgProgramProgress(
    program: EpgProgram?,
    nowMs: Long = System.currentTimeMillis()
): Float? {
    if (program == null) return null
    val duration = program.endTime - program.startTime
    if (duration <= 0L) return null
    if (nowMs < program.startTime || nowMs >= program.endTime) return null
    return ((nowMs - program.startTime).toFloat() / duration.toFloat()).coerceIn(0f, 1f)
}

fun remainingMinutes(positionMs: Long, totalDurationMs: Long): Int? {
    if (totalDurationMs <= 0L) return null
    val remainingMs = totalDurationMs - positionMs
    if (remainingMs <= 0L) return null
    return ((remainingMs + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
}

/** Artwork behind the TV home rails for the focused item; [isPoster] marks a portrait fallback. */
data class HomeAmbientArt(val url: String, val isPoster: Boolean)

/** Movies and series only: channels, groups and resume cards keep the plain background. */
fun homeAmbientArt(focused: Any?): HomeAmbientArt? {
    val (backdrop, poster) = when (focused) {
        is Movie -> focused.backdropUrl to focused.posterUrl
        is Series -> focused.backdropUrl to focused.posterUrl
        else -> return null
    }
    return when {
        isUsableArtworkUrl(backdrop) -> HomeAmbientArt(backdrop, isPoster = false)
        isUsableArtworkUrl(poster) -> HomeAmbientArt(poster, isPoster = true)
        else -> null
    }
}
