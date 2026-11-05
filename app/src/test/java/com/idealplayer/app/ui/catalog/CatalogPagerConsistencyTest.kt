package com.idealplayer.app.ui.catalog

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.model.CatalogPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogPagerConsistencyTest {
    private data class Row(val id: Int, val favorite: Boolean = false)

    @Test fun `confirmed favorite survives an append that captured the older rows`() = runTest {
        val append = CompletableDeferred<CatalogPage<Row>>()
        val observed = MutableStateFlow(listOf(Row(1), Row(2), Row(3)))
        val pager = CatalogPager(2, Row::id)
        pager.observeItems(backgroundScope) { size -> observed.map { it.take(size) } }
        pager.reset(backgroundScope) { offset, _ ->
            if (offset == 0) CatalogPage(listOf(Row(1), Row(2)), 3) else append.await()
        }
        runCurrent()
        pager.append()
        runCurrent()
        observed.value = listOf(Row(1, true), Row(2), Row(3))
        runCurrent()
        append.complete(CatalogPage(listOf(Row(3)), 3))
        runCurrent()
        assertThat(pager.state.value.items).containsExactly(Row(1, true), Row(2), Row(3)).inOrder()
    }

    @Test fun `append failure and retry cannot roll a confirmed favorite back`() = runTest {
        val append = CompletableDeferred<Unit>()
        var fail = true
        val pager = CatalogPager(2, Row::id)
        pager.reset(backgroundScope) { offset, _ ->
            if (offset == 0) CatalogPage(listOf(Row(1), Row(2)), 3) else {
                append.await()
                if (fail) { fail = false; error("synthetic append failure") }
                CatalogPage(listOf(Row(3)), 3)
            }
        }
        runCurrent()
        pager.append()
        runCurrent()
        pager.replaceItem(Row(1, true))
        append.complete(Unit)
        runCurrent()
        assertThat(pager.state.value.failed).isTrue()
        assertThat(pager.state.value.items.first().favorite).isTrue()
        pager.retry()
        runCurrent()
        assertThat(pager.state.value.items.first().favorite).isTrue()
        assertThat(pager.state.value.items).hasSize(3)
    }

    @Test fun `observed row updates stay in the pager without fetching its pages again`() = runTest {
        var fetches = 0
        val rows = MutableStateFlow(listOf(Row(1), Row(2)))
        val pager = CatalogPager(2, Row::id)
        pager.observeItems(backgroundScope) { rows }
        pager.reset(backgroundScope) { _, _ -> fetches++; CatalogPage(rows.value, 2) }
        runCurrent()
        val owner = pager.state.value.generation
        rows.value = listOf(Row(1, true), Row(2))
        runCurrent()
        assertThat(pager.state.value.items.first().favorite).isTrue()
        assertThat(pager.state.value.generation).isEqualTo(owner)
        assertThat(fetches).isEqualTo(1)
    }

    @Test fun `observed membership change invalidates an append with stale offsets`() = runTest {
        val stale = CompletableDeferred<Unit>()
        val rows = MutableStateFlow(listOf(Row(1), Row(2)))
        val pager = CatalogPager(2, Row::id)
        var appending = false
        pager.observeItems(backgroundScope) { rows }
        pager.reset(backgroundScope) { offset, _ ->
            if (offset > 0 && appending) {
                withContext(NonCancellable) { stale.await() }
                CatalogPage(listOf(Row(3)), 3)
            } else CatalogPage(rows.value, rows.value.size + 1)
        }
        runCurrent()
        appending = true
        pager.append()
        runCurrent()
        rows.value = listOf(Row(7), Row(8))
        runCurrent()
        stale.complete(Unit)
        runCurrent()
        assertThat(pager.state.value.items).containsExactly(Row(7), Row(8)).inOrder()
    }

    @Test fun `source replacement clears row overrides even when identities are reused`() = runTest {
        val pager = CatalogPager(2, Row::id)
        pager.reset(backgroundScope) { _, _ -> CatalogPage(listOf(Row(1)), 1) }
        runCurrent()
        pager.replaceItem(Row(1, true))
        pager.reset(backgroundScope) { _, _ -> CatalogPage(listOf(Row(1)), 1) }
        runCurrent()
        assertThat(pager.state.value.items.single().favorite).isFalse()
        pager.clear()
        pager.replaceItem(Row(1, true))
        assertThat(pager.state.value.items).isEmpty()
    }
}
