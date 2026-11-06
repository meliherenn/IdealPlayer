package com.idealplayer.app.core.worker

import com.google.common.truth.Truth.assertThat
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
}
