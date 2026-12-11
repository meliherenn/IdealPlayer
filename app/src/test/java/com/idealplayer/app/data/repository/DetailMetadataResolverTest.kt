package com.idealplayer.app.data.repository

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.metadata.MetadataResult
import kotlinx.coroutines.test.runTest
import org.junit.Test

class DetailMetadataResolverTest {

    private val tmdbMatch = MetadataResult(tmdbId = 42, overview = "Synthetic TMDB plot")
    private val providerInfo = MetadataResult(overview = "Synthetic provider plot", genre = "Drama")

    @Test
    fun `TMDB match wins and the provider is never asked`() = runTest {
        var providerCalls = 0
        val result = resolveDetailMetadata(
            knownTmdbId = 0,
            lookupTmdb = { tmdbMatch },
            loadProvider = { providerCalls++; providerInfo }
        )

        assertThat(result).isEqualTo(tmdbMatch)
        assertThat(providerCalls).isEqualTo(0)
    }

    @Test
    fun `provider info fills the page when TMDB finds nothing`() = runTest {
        val result = resolveDetailMetadata(
            knownTmdbId = 0,
            lookupTmdb = { null },
            loadProvider = { providerInfo }
        )

        assertThat(result?.overview).isEqualTo("Synthetic provider plot")
        assertThat(result?.genre).isEqualTo("Drama")
    }

    @Test
    fun `provider tmdb id gets a second TMDB attempt`() = runTest {
        val requestedIds = mutableListOf<Int>()
        val result = resolveDetailMetadata(
            knownTmdbId = 0,
            lookupTmdb = { id -> requestedIds += id; tmdbMatch.takeIf { id == 42 } },
            loadProvider = { providerInfo.copy(tmdbId = 42) }
        )

        assertThat(requestedIds).containsExactly(0, 42).inOrder()
        assertThat(result).isEqualTo(tmdbMatch)
    }

    @Test
    fun `unconfirmed provider tmdb id is not adopted as identity`() = runTest {
        val result = resolveDetailMetadata(
            knownTmdbId = 0,
            lookupTmdb = { null },
            loadProvider = { providerInfo.copy(tmdbId = 77) }
        )

        assertThat(result?.tmdbId).isEqualTo(0)
        assertThat(result?.overview).isEqualTo("Synthetic provider plot")
    }

    @Test
    fun `same id as the failed lookup is not retried`() = runTest {
        val requestedIds = mutableListOf<Int>()
        resolveDetailMetadata(
            knownTmdbId = 77,
            lookupTmdb = { id -> requestedIds += id; null },
            loadProvider = { providerInfo.copy(tmdbId = 77) }
        )

        assertThat(requestedIds).containsExactly(77)
    }

    @Test
    fun `empty provider info leaves the result empty`() = runTest {
        val result = resolveDetailMetadata(
            knownTmdbId = 0,
            lookupTmdb = { null },
            loadProvider = { MetadataResult() }
        )

        assertThat(result).isNull()
    }
}
