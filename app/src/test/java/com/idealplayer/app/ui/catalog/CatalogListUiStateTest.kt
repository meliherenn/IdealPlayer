package com.idealplayer.app.ui.catalog

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.model.CatalogPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogListUiStateTest {
    @Test fun `pending replacement is loading until an empty result actually arrives`() = runTest {
        val pager = CatalogPager<Int>()
        pager.reset(backgroundScope) { _, _ -> CatalogPage(listOf(1), 1) }
        runCurrent()
        val replacement = CompletableDeferred<CatalogPage<Int>>()
        pager.reset(backgroundScope) { _, _ -> replacement.await() }
        runCurrent()
        assertThat(pager.state.value.uiState()).isEqualTo(CatalogListUiState.Loading)
        assertThat(pager.state.value.uiState().blocksContentFocus).isFalse()
        replacement.complete(CatalogPage(emptyList(), 0))
        runCurrent()
        assertThat(pager.state.value.uiState()).isEqualTo(CatalogListUiState.Empty)
        assertThat(pager.state.value.uiState().blocksContentFocus).isTrue()
    }

    @Test fun `initial failure exposes retry and retry returns to loading`() = runTest {
        val retry = CompletableDeferred<CatalogPage<Int>>()
        var fail = true
        val pager = CatalogPager<Int>()
        pager.reset(backgroundScope) { _, _ ->
            if (fail) { fail = false; error("synthetic failure") }
            retry.await()
        }
        runCurrent()
        assertThat(pager.state.value.uiState()).isEqualTo(CatalogListUiState.Failed)
        assertThat(pager.state.value.uiState().blocksContentFocus).isFalse()
        pager.retry()
        runCurrent()
        assertThat(pager.state.value.uiState()).isEqualTo(CatalogListUiState.Loading)
        retry.complete(CatalogPage(listOf(2), 1))
        runCurrent()
        assertThat(pager.state.value.uiState()).isEqualTo(CatalogListUiState.Content)
    }

    @Test fun `retained content stays reachable during refresh and append failure`() {
        for (loading in listOf(false, true)) {
            for (failed in listOf(false, true)) {
                val state = catalogListUiState(60, loading, failed)
                assertThat(state).isEqualTo(CatalogListUiState.Content)
                assertThat(state.blocksContentFocus).isFalse()
            }
        }
    }

    private fun CatalogPageState<*>.uiState() = catalogListUiState(items.size, isLoading, failed)
}
