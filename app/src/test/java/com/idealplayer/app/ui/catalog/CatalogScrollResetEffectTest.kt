package com.idealplayer.app.ui.catalog

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.snapshots.Snapshot
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CatalogScrollResetEffectTest {
    @Test fun `only category sort and query changes reset list and grid positions`() = runTest {
        val category = mutableStateOf<String?>(null)
        val query = mutableStateOf("")
        val sort = mutableStateOf(CatalogSortOption.TITLE)
        val dataRevision = mutableIntStateOf(0)
        val list = LazyListState(25, 12)
        val grid = LazyGridState(18, 8)
        var resets = 0
        val runtime = Runtime(this)
        try {
            runtime.mount {
                // Force an unrelated parent update, as paging or EPG state would do.
                if (dataRevision.intValue >= 0) {
                    CatalogScrollResetEffect(category.value, query.value, sort.value) {
                        resets++
                        list.requestScrollToItem(0)
                        grid.requestScrollToItem(0)
                    }
                }
            }
            runtime.frame()
            assertThat(resets).isEqualTo(0)
            assertThat(list.firstVisibleItemIndex).isEqualTo(25)
            assertThat(grid.firstVisibleItemIndex).isEqualTo(18)

            category.value = "Alpha"
            runtime.frame()
            assertThat(resets).isEqualTo(1)
            assertThat(list.firstVisibleItemIndex).isEqualTo(0)
            assertThat(list.firstVisibleItemScrollOffset).isEqualTo(0)
            assertThat(grid.firstVisibleItemIndex).isEqualTo(0)
            assertThat(grid.firstVisibleItemScrollOffset).isEqualTo(0)

            list.requestScrollToItem(16, 4)
            grid.requestScrollToItem(12, 6)
            dataRevision.intValue++
            runtime.frame()
            assertThat(resets).isEqualTo(1)
            assertThat(list.firstVisibleItemIndex).isEqualTo(16)
            assertThat(grid.firstVisibleItemIndex).isEqualTo(12)

            sort.value = CatalogSortOption.RATING
            runtime.frame()
            assertThat(resets).isEqualTo(2)
            query.value = "Synthetic"
            runtime.frame()
            assertThat(resets).isEqualTo(3)
            assertThat(list.firstVisibleItemIndex).isEqualTo(0)
            assertThat(grid.firstVisibleItemIndex).isEqualTo(0)
        } finally {
            runtime.close()
        }
    }

    @Test fun `saved selection preserves return scroll but a changed selection resets it`() = runTest {
        val category = mutableStateOf<String?>("Alpha")
        val list = LazyListState(20, 5)
        var resets = 0
        val runtime = Runtime(this)
        val content: @Composable () -> Unit = {
            CatalogScrollResetEffect(category.value) {
                resets++
                list.requestScrollToItem(0)
            }
        }
        try {
            val registry = SaveableStateRegistry(null) { true }
            runtime.mount(registry, content)
            runtime.frame()
            category.value = "Beta"
            runtime.frame()
            assertThat(resets).isEqualTo(1)
            val saved = registry.performSave()

            list.requestScrollToItem(30, 9)
            runtime.mount(SaveableStateRegistry(saved) { true }, content)
            runtime.frame()
            assertThat(resets).isEqualTo(1)
            assertThat(list.firstVisibleItemIndex).isEqualTo(30)
            assertThat(list.firstVisibleItemScrollOffset).isEqualTo(9)

            category.value = "Alpha"
            runtime.frame()
            assertThat(resets).isEqualTo(2)
            assertThat(list.firstVisibleItemIndex).isEqualTo(0)
        } finally {
            runtime.close()
        }
    }

    /** Compose runtime only: no Android view tree, rendering, or device focus is exercised. */
    private class Runtime(private val scope: TestScope) {
        private val clock = BroadcastFrameClock()
        private val recomposer = Recomposer(scope.coroutineContext + clock)
        private val runner = scope.backgroundScope.launch(clock) { recomposer.runRecomposeAndApplyChanges() }
        private var composition: Composition? = null
        private var frameTime = 0L

        fun mount(
            registry: SaveableStateRegistry = SaveableStateRegistry(null) { true },
            content: @Composable () -> Unit
        ) {
            composition?.dispose()
            composition = Composition(EmptyApplier(), recomposer).also {
                it.setContent {
                    CompositionLocalProvider(LocalSaveableStateRegistry provides registry, content = content)
                }
            }
        }

        fun frame() {
            Snapshot.sendApplyNotifications()
            scope.runCurrent()
            clock.sendFrame(++frameTime)
            scope.runCurrent()
        }

        fun close() {
            composition?.dispose()
            recomposer.cancel()
            runner.cancel()
        }
    }

    private class EmptyApplier : AbstractApplier<Unit>(Unit) {
        override fun insertBottomUp(index: Int, instance: Unit) = Unit
        override fun insertTopDown(index: Int, instance: Unit) = Unit
        override fun move(from: Int, to: Int, count: Int) = Unit
        override fun remove(index: Int, count: Int) = Unit
        override fun onClear() = Unit
    }
}
