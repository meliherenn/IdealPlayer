package com.idealplayer.app.core.model

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.R
import com.idealplayer.app.core.common.InputSizeLimitExceededException
import com.idealplayer.app.core.common.Resource
import com.idealplayer.app.data.repository.PlaylistRepository
import com.idealplayer.app.ui.catalog.catalogSyncErrorRes
import com.idealplayer.app.data.parser.InvalidPlaylistException
import java.io.FileNotFoundException
import java.io.IOException
import java.net.UnknownHostException
import kotlinx.serialization.SerializationException
import org.junit.Test

class CatalogSyncFailureTest {

    @Test
    fun `max playlist size limit is 200 MiB`() {
        assertThat(PlaylistRepository.MAX_PLAYLIST_BYTES).isEqualTo(200L * 1024L * 1024L)
    }

    @Test
    fun `classifies direct and wrapped InputSizeLimitExceededException as SIZE_LIMIT`() {
        val direct = InputSizeLimitExceededException(PlaylistRepository.MAX_PLAYLIST_BYTES)
        val wrapped = IllegalStateException("wrapper", direct)

        assertThat(classifyCatalogSyncFailure(direct)).isEqualTo(CatalogSyncFailure.SIZE_LIMIT)
        assertThat(classifyCatalogSyncFailure(wrapped)).isEqualTo(CatalogSyncFailure.SIZE_LIMIT)
        assertThat(Resource.Error("failed", direct).catalogSyncFailure()).isEqualTo(CatalogSyncFailure.SIZE_LIMIT)
    }

    @Test
    fun `names the reason the user can act on`() {
        mapOf(
            UnknownHostException() to CatalogSyncFailure.UNREACHABLE,
            IOException("network") to CatalogSyncFailure.UNREACHABLE,
            CatalogHttpException(503) to CatalogSyncFailure.UNREACHABLE,
            CatalogHttpException(429) to CatalogSyncFailure.UNREACHABLE,
            CatalogHttpException(401) to CatalogSyncFailure.ACCESS_DENIED,
            CatalogHttpException(403) to CatalogSyncFailure.ACCESS_DENIED,
            CatalogHttpException(404) to CatalogSyncFailure.INVALID_SOURCE,
            CatalogAccountException(CatalogSyncFailure.ACCOUNT_INACTIVE, "x") to CatalogSyncFailure.ACCOUNT_INACTIVE,
            InvalidPlaylistException(InvalidPlaylistException.Reason.UNSUPPORTED_DOCUMENT) to CatalogSyncFailure.INVALID_SOURCE,
            FileNotFoundException() to CatalogSyncFailure.INVALID_SOURCE,
            SerializationException("html") to CatalogSyncFailure.INVALID_SOURCE,
            IllegalStateException("wrapper", CatalogHttpException(401)) to CatalogSyncFailure.ACCESS_DENIED
        ).forEach { (error, expected) ->
            assertThat(classifyCatalogSyncFailure(error)).isEqualTo(expected)
        }
    }

    @Test
    fun `every reason has its own text with and without existing content`() {
        val texts = CatalogSyncFailure.entries.flatMap {
            listOf(catalogSyncErrorRes(it, hasExistingContent = true), catalogSyncErrorRes(it, hasExistingContent = false))
        }
        assertThat(texts).containsNoDuplicates()
    }

    @Test
    fun `classifies other exceptions and null as UNKNOWN`() {
        assertThat(classifyCatalogSyncFailure(IllegalStateException("bug"))).isEqualTo(CatalogSyncFailure.UNKNOWN)
        assertThat(classifyCatalogSyncFailure(null)).isEqualTo(CatalogSyncFailure.UNKNOWN)
        assertThat(Resource.Error("failed").catalogSyncFailure()).isEqualTo(CatalogSyncFailure.UNKNOWN)
    }

    @Test
    fun `maps failure and existing content presence to distinct string resources`() {
        assertThat(
            catalogSyncErrorRes(CatalogSyncFailure.SIZE_LIMIT, hasExistingContent = false)
        ).isEqualTo(R.string.catalog_sync_initial_failed_size_limit)

        assertThat(
            catalogSyncErrorRes(CatalogSyncFailure.SIZE_LIMIT, hasExistingContent = true)
        ).isEqualTo(R.string.catalog_sync_failed_size_limit)

        assertThat(
            catalogSyncErrorRes(CatalogSyncFailure.UNKNOWN, hasExistingContent = false)
        ).isEqualTo(R.string.catalog_sync_initial_failed)

        assertThat(
            catalogSyncErrorRes(CatalogSyncFailure.UNKNOWN, hasExistingContent = true)
        ).isEqualTo(R.string.catalog_sync_failed)
    }
}
