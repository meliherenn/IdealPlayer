package com.idealplayer.app.core.model

import kotlinx.serialization.Serializable

enum class PlaylistType {
    M3U_URL,
    M3U_FILE,
    XTREAM_CODES
}

enum class ContentType {
    LIVE,
    MOVIE,
    SERIES
}



@Serializable
data class Playlist(
    val id: Long = 0,
    val name: String,
    val type: PlaylistType,
    val url: String = "",
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val filePath: String = "",
    val epgUrl: String = "",
    val lastUpdated: Long = System.currentTimeMillis(),
    val lastUsed: Long = 0,
    val isActive: Boolean = false,
    val channelCount: Int = 0,
    val movieCount: Int = 0,
    val seriesCount: Int = 0,
    val sourceRevision: Long = 0
)

data class PlaylistSummary(
    val id: Long,
    val name: String,
    val type: PlaylistType,
    val isActive: Boolean,
    val channelCount: Int,
    val movieCount: Int,
    val seriesCount: Int,
    val requiresCredentialReentry: Boolean = false,
    val sourceRevision: Long = 0
)

/** Repository-bound source material; UI and navigation should use [PlaylistSummary]. */
data class PlaylistSourceSecrets(
    val playlistUrl: String = "",
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val epgUrl: String = "",
    val requiresCredentialReentry: Boolean = false
)

fun Playlist.toSummary(requiresCredentialReentry: Boolean = false): PlaylistSummary =
    PlaylistSummary(
        id = id,
        name = name,
        type = type,
        isActive = isActive,
        channelCount = channelCount,
        movieCount = movieCount,
        seriesCount = seriesCount,
        requiresCredentialReentry = requiresCredentialReentry,
        sourceRevision = sourceRevision
    )

data class Channel(
    val id: Long = 0,
    val playlistId: Long,
    val streamId: Int = 0,
    val name: String,
    val logoUrl: String = "",
    val groupTitle: String = "",
    val streamUrl: String,
    val epgChannelId: String = "",
    val catchupSource: String = "",
    val isFavorite: Boolean = false,
    val lastWatched: Long = 0,
    val sortOrder: Int = 0,
    val playbackAvailable: Boolean = streamUrl.isNotBlank(),
    val supportsCatchup: Boolean = catchupSource.isNotBlank(),
    val channelNumber: Int? = null
)

data class Movie(
    val id: Long = 0,
    val playlistId: Long,
    val streamId: Int = 0,
    val name: String,
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val streamUrl: String,
    val genre: String = "",
    val plot: String = "",
    val cast: String = "",
    val director: String = "",
    val releaseDate: String = "",
    val year: Int = 0,
    val duration: Int = 0,
    val rating: Double = 0.0,
    val imdbId: String = "",
    val tmdbId: Int = 0,
    val containerExtension: String = "",
    val categoryId: Int = 0,
    val categoryName: String = "",
    val isFavorite: Boolean = false,
    val lastPosition: Long = 0,
    val lastWatched: Long = 0,
    val totalDuration: Long = 0,
    val addedAt: Long = 0,
    val sourceOrder: Int = 0,
    val playbackAvailable: Boolean = streamUrl.isNotBlank()
) {
    /** Runtime rounded to whole minutes for display. */
    val durationMinutes: Int get() = (duration.coerceAtLeast(0) + 30) / 60

    /** Where Play starts: a finished film starts over instead of opening on its last seconds. */
    val resumePosition: Long get() = if (isPlayedToEnd(lastPosition, totalDuration)) 0L else lastPosition
}

private fun isPlayedToEnd(position: Long, duration: Long): Boolean =
    duration > 0L && position >= duration * 0.95

data class Series(
    val id: Long = 0,
    val playlistId: Long,
    val seriesId: Int = 0,
    val name: String,
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val genre: String = "",
    val plot: String = "",
    val cast: String = "",
    val director: String = "",
    val releaseDate: String = "",
    val year: Int = 0,
    val rating: Double = 0.0,
    val imdbId: String = "",
    val tmdbId: Int = 0,
    val categoryId: Int = 0,
    val categoryName: String = "",
    val isFavorite: Boolean = false,
    val lastWatchedEpisodeId: Long = 0,
    val seasonCount: Int = 0,
    val episodeCount: Int = 0,
    val episodesRefreshedAt: Long = 0,
    val addedAt: Long = 0,
    val sourceOrder: Int = 0
)

data class Season(
    val id: Long = 0,
    val seriesId: Long,
    val seasonNumber: Int,
    val name: String = "",
    val posterUrl: String = "",
    val episodeCount: Int = 0
)

data class Episode(
    val id: Long = 0,
    val seriesId: Long,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val name: String,
    val plot: String = "",
    val posterUrl: String = "",
    val streamUrl: String,
    /** Provider runtime in seconds (Xtream `duration_secs`). */
    val duration: Int = 0,
    val rating: Double = 0.0,
    val containerExtension: String = "",
    val isFavorite: Boolean = false,
    val lastPosition: Long = 0,
    val lastWatched: Long = 0,
    val totalDuration: Long = 0,
    val playbackAvailable: Boolean = streamUrl.isNotBlank()
) {
    /** Provider runtime rounded to whole minutes for display. */
    val durationMinutes: Int get() = (duration.coerceAtLeast(0) + 30) / 60

    /** Played to the end (same 95% threshold as Continue Watching and Up Next). */
    val isWatchedToEnd: Boolean get() = isPlayedToEnd(lastPosition, totalDuration)

    /** Where Play starts: a finished episode starts over instead of skipping to the next one. */
    val resumePosition: Long get() = if (isWatchedToEnd) 0L else lastPosition
}

data class Category(
    val id: Long = 0,
    val playlistId: Long,
    val categoryId: Int = 0,
    val name: String,
    val contentType: ContentType,
    val parentId: Int = 0,
    val itemCount: Int = 0
)

data class EpgProgram(
    val id: Long = 0,
    val channelId: String,
    val title: String,
    val description: String = "",
    val startTime: Long,
    val endTime: Long,
    val posterUrl: String = "",
    val genre: String = ""
)

data class WatchHistoryItem(
    val id: Long = 0,
    val contentId: Long,
    val contentType: ContentType,
    val title: String,
    val posterUrl: String = "",
    val streamUrl: String,
    val position: Long = 0,
    val totalDuration: Long = 0,
    val progress: Float = 0f,
    val timestamp: Long = System.currentTimeMillis(),
    val seasonNumber: Int = 0,
    val episodeNumber: Int = 0,
    val seriesName: String = "",
    /** Owning series for SERIES rows (contentId is the episode); 0 when unknown. Not persisted. */
    val seriesId: Long = 0
)

data class SearchResult(
    val id: Long,
    val title: String,
    val posterUrl: String = "",
    val contentType: ContentType,
    val genre: String = "",
    val year: Int = 0,
    val rating: Double = 0.0,
    val streamUrl: String = ""
)

data class ContentDetail(
    val id: Long,
    val title: String,
    val posterUrl: String,
    val backdropUrl: String,
    val genre: String,
    val plot: String,
    val cast: String,
    val director: String,
    val year: Int,
    val duration: Int,
    val rating: Double,
    val contentType: ContentType,
    val streamUrl: String,
    val isFavorite: Boolean,
    val lastPosition: Long,
    val seasons: List<Season> = emptyList(),
    val episodes: List<Episode> = emptyList()
)
