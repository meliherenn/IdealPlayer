package com.idealplayer.app.data.repository

import com.idealplayer.app.core.common.isUsableArtworkUrl
import com.idealplayer.app.metadata.MetadataResult

/**
 * Decides what fills a movie/series detail page.
 *
 * TMDB wins when it can confidently match. When it cannot (provider-mangled titles, local
 * releases TMDB does not list), the provider's own VOD/series info is the fallback so the page
 * is not left with only a title and a play button. A provider `tmdb_id` gets one more TMDB
 * attempt; if TMDB still does not confirm it, the id is dropped so an unverified provider claim
 * never becomes the title's identity.
 */
internal suspend fun resolveDetailMetadata(
    knownTmdbId: Int,
    lookupTmdb: suspend (tmdbId: Int) -> MetadataResult?,
    loadProvider: suspend () -> MetadataResult?
): MetadataResult? {
    lookupTmdb(knownTmdbId)?.let { return it }

    val provider = loadProvider() ?: return null
    if (provider.tmdbId > 0 && provider.tmdbId != knownTmdbId) {
        lookupTmdb(provider.tmdbId)?.let { return it }
    }
    return provider.copy(tmdbId = 0).takeIf { it.hasDetailContent() }
}

internal fun MetadataResult.hasDetailContent(): Boolean =
    overview.isNotBlank() ||
        genre.isNotBlank() ||
        cast.isNotBlank() ||
        director.isNotBlank() ||
        isUsableArtworkUrl(posterUrl) ||
        isUsableArtworkUrl(backdropUrl) ||
        runtime > 0 ||
        rating > 0.0
