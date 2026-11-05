package com.idealplayer.app.ui.components

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.*
import org.junit.Test

/** Shared navigator contract; actual LazyGrid attachment is exercised by the native test. */
@OptIn(ExperimentalCoroutinesApi::class)
class TvLazyGridNavigationTest {
    @Test fun `partial last row clamps to a content key and up keeps the flat jump step`() = runTest {
        val keys = (1L..17L).map { 30_000L + it }
        val focused = mutableListOf<Long>()
        val indices = mutableListOf<Int>()
        val navigator = TvLazyListFocus(this, { keys }, { indices += it },
            { delay(16) }, { focused += it; true })
        navigator.moveBy(keys.first(), 15); advanceUntilIdle()
        navigator.moveBy(focused.last(), 15); advanceUntilIdle()
        navigator.moveBy(focused.last(), -15); advanceUntilIdle()
        navigator.moveBy(focused.last(), -15); advanceUntilIdle()
        assertThat(focused).containsExactly(30_016L, 30_017L, 30_002L, 30_001L).inOrder()
        assertThat(indices).containsExactly(15, 16, 1, 0).inOrder()
    }

    @Test fun `selection cancels pending focus and clears the accumulated destination`() = runTest {
        val keys = (1L..60L).toList()
        val focused = mutableListOf<Long>()
        val navigator = TvLazyListFocus(this, { keys }, {},
            { delay(16) }, { focused += it; true })
        navigator.moveBy(1L, 15); runCurrent()
        navigator.cancelMove()
        advanceUntilIdle()
        assertThat(focused).isEmpty()
        // The next operation starts at the actual card, not the cancelled pending key 16.
        navigator.moveBy(2L, 15); advanceUntilIdle()
        assertThat(focused).containsExactly(17L)
    }
}
