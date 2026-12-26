package com.idealplayer.app.core.worker

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.database.MetadataCacheDao
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test

class CatalogRefreshWorkerTest {
    @org.junit.Test fun `fresh catalog survives brief app switches but stale missing and clock reset refresh`() {
        val now = 100_000_000L
        val interval = CATALOG_FOREGROUND_REFRESH_INTERVAL_MS
        assertThat(catalogNeedsForegroundRefresh(now - 1, true, now)).isFalse()
        // Re-opening the app within the interval must not re-run a full catalog/guide import.
        assertThat(catalogNeedsForegroundRefresh(now - 15 * 60 * 1_000L, true, now)).isFalse()
        assertThat(catalogNeedsForegroundRefresh(now - (interval - 1), true, now)).isFalse()
        assertThat(catalogNeedsForegroundRefresh(now - interval, true, now)).isTrue()
        assertThat(catalogNeedsForegroundRefresh(now, false, now)).isTrue()
        assertThat(catalogNeedsForegroundRefresh(0, true, now)).isTrue()
        assertThat(catalogNeedsForegroundRefresh(now + 1, true, now)).isTrue()
    }

    @Test
    fun `foreground catalog refresh waits for the first UI render`() {
        assertThat(catalogRefreshInitialDelaySeconds(isTv = false)).isAtLeast(1L)
        assertThat(catalogRefreshInitialDelaySeconds(isTv = true)).isAtMost(5L)
        assertThat(catalogRefreshInitialDelaySeconds(isTv = true))
            .isGreaterThan(catalogRefreshInitialDelaySeconds(isTv = false))
    }

    @Test
    fun `metadata cache eviction cutoff targets 30 days ago and never goes negative`() {
        val now = 1_750_000_000_000L
        assertThat(metadataCacheEvictionCutoff(now)).isEqualTo(now - METADATA_CACHE_RETENTION_MS)
        assertThat(metadataCacheEvictionCutoff(1_000L)).isEqualTo(0L)
    }

    @Test
    fun `pruneExpiredMetadataCache deletes rows older than 30 days`() = runTest {
        val dao = mockk<MetadataCacheDao>(relaxed = true)
        val now = 1_750_000_000_000L

        pruneExpiredMetadataCache(dao, now)

        coVerify(exactly = 1) { dao.deleteOld(now - METADATA_CACHE_RETENTION_MS) }
    }

    @Test
    fun `repeated refresh failures wait longer each time`() {
        val minute = 60_000L
        assertThat((1..4).map(::catalogRefreshBackoffMs))
            .containsExactly(15 * minute, 60 * minute, 360 * minute, 360 * minute).inOrder()
    }
}
