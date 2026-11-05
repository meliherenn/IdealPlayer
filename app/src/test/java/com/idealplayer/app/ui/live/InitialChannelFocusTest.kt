package com.idealplayer.app.ui.live

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class InitialChannelFocusTest {
    private val firstPage = (1L..60L).toList()

    private fun plan(
        target: Long? = 153L, index: Int = 152, keys: List<Long> = firstPage,
        total: Int = 180, loading: Boolean = false, more: Boolean = false,
        canLoad: Boolean = true, failed: Boolean = false, scopeChanged: Boolean = false
    ) = initialChannelFocusAction(target, index, keys, total, loading, more, canLoad, failed, scopeChanged)

    @Test fun `saved key beyond the first page loads waits then focuses by key`() {
        assertThat(plan()).isEqualTo(InitialChannelFocusAction.LOAD_MORE)
        assertThat(plan(more = true)).isEqualTo(InitialChannelFocusAction.WAIT)
        assertThat(plan(keys = (1L..120L).toList())).isEqualTo(InitialChannelFocusAction.LOAD_MORE)
        assertThat(plan(keys = (1L..120L).toList(), more = true))
            .isEqualTo(InitialChannelFocusAction.WAIT)
        assertThat(plan(keys = (1L..180L).toList(), canLoad = false))
            .isEqualTo(InitialChannelFocusAction.REQUEST_TARGET)
    }

    @Test fun `empty initial pager does not consume a valid saved restoration`() {
        assertThat(plan(keys = emptyList(), total = 0, canLoad = false))
            .isEqualTo(InitialChannelFocusAction.WAIT_FOR_CATALOG)
        assertThat(plan(loading = true)).isEqualTo(InitialChannelFocusAction.WAIT)
        assertThat(plan()).isEqualTo(InitialChannelFocusAction.LOAD_MORE)
        assertThat(plan(keys = emptyList(), total = 0, failed = true))
            .isEqualTo(InitialChannelFocusAction.FALLBACK)
    }

    @Test fun `removed target stops at the saved index instead of scanning the catalogue`() {
        assertThat(plan(keys = (1L..180L).filterNot { it == 153L }, total = 5_000))
            .isEqualTo(InitialChannelFocusAction.FALLBACK)
    }

    @Test fun `changed category or query cancels a pending restoration`() {
        assertThat(plan(scopeChanged = true)).isEqualTo(InitialChannelFocusAction.CANCEL)
        assertThat(plan(target = 1L, index = 0, scopeChanged = true))
            .isEqualTo(InitialChannelFocusAction.CANCEL)
    }

    @Test fun `a present key is restored without waiting for unrelated append work`() {
        assertThat(plan(target = 53L, index = 52, more = true))
            .isEqualTo(InitialChannelFocusAction.REQUEST_TARGET)
    }

    @Test fun `loading waits while failed or exhausted pages fall back`() {
        assertThat(plan(loading = true)).isEqualTo(InitialChannelFocusAction.WAIT)
        assertThat(plan(failed = true)).isEqualTo(InitialChannelFocusAction.FALLBACK)
        assertThat(plan(canLoad = false)).isEqualTo(InitialChannelFocusAction.FALLBACK)
    }

    @Test fun `unknown or out of range anchors do not trigger speculative loading`() {
        assertThat(plan(target = null)).isEqualTo(InitialChannelFocusAction.FALLBACK)
        assertThat(plan(index = -1)).isEqualTo(InitialChannelFocusAction.FALLBACK)
        assertThat(plan(index = 500)).isEqualTo(InitialChannelFocusAction.FALLBACK)
    }
}
