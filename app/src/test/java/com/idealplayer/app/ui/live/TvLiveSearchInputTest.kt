package com.idealplayer.app.ui.live

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.text.TextRange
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
class TvLiveSearchInputTest {
    @Test fun `editor starts from the retained ViewModel query`() = runTest {
        val runtime = Runtime(this)
        val queries = mutableListOf<String>()
        lateinit var input: TextFieldState
        try {
            runtime.mount { input = rememberTvLiveSearchInput("Synthetic 12", queries::add) }
            runtime.frame()
            assertThat(input.text.toString()).isEqualTo("Synthetic 12")
            assertThat(queries).containsExactly("Synthetic 12")
        } finally { runtime.close() }
    }

    @Test fun `rapid edits and selection survive a parent model acknowledgement`() = runTest {
        val runtime = Runtime(this)
        val modelQuery = mutableStateOf("")
        val queries = mutableListOf<String>()
        lateinit var input: TextFieldState
        try {
            runtime.mount { input = rememberTvLiveSearchInput(modelQuery.value, queries::add) }
            runtime.frame()
            val original = input
            input.edit { append("1"); append("2"); selection = TextRange(1) }
            modelQuery.value = "1" // An older acknowledgement must not overwrite the newer edit.
            runtime.frame()
            assertThat(input).isSameInstanceAs(original)
            assertThat(input.text.toString()).isEqualTo("12")
            assertThat(input.selection).isEqualTo(TextRange(1))
            assertThat(queries.last()).isEqualTo("12")
            assertThat(queries.count { it == "12" }).isEqualTo(1)
        } finally { runtime.close() }
    }

    @Test fun `caret movement does not start a new catalog query and clear publishes once`() = runTest {
        val runtime = Runtime(this)
        val queries = mutableListOf<String>()
        lateinit var input: TextFieldState
        try {
            runtime.mount { input = rememberTvLiveSearchInput("12", queries::add) }
            runtime.frame()
            input.edit { selection = TextRange(0) }
            runtime.frame()
            assertThat(queries).containsExactly("12")
            input.clearText()
            runtime.frame()
            input.clearText()
            runtime.frame()
            assertThat(queries).containsExactly("12", "").inOrder()
        } finally { runtime.close() }
    }

    @Test fun `query observer uses the current callback without restarting the editor`() = runTest {
        val runtime = Runtime(this)
        val oldQueries = mutableListOf<String>()
        val newQueries = mutableListOf<String>()
        val callback = mutableStateOf<(String) -> Unit>({ oldQueries += it })
        lateinit var input: TextFieldState
        try {
            runtime.mount { input = rememberTvLiveSearchInput("", callback.value) }
            runtime.frame()
            val original = input
            callback.value = { newQueries += it }
            runtime.frame()
            input.edit { append("12") }
            runtime.frame()
            assertThat(input).isSameInstanceAs(original)
            assertThat(oldQueries).containsExactly("")
            assertThat(newQueries).containsExactly("12")
        } finally { runtime.close() }
    }

    @Test fun `recreated screen restores the published query from its ViewModel`() = runTest {
        val runtime = Runtime(this)
        var retainedQuery = ""
        lateinit var input: TextFieldState
        try {
            runtime.mount { input = rememberTvLiveSearchInput(retainedQuery) { retainedQuery = it } }
            runtime.frame()
            input.edit { append("12") }
            runtime.frame()
            val original = input
            assertThat(retainedQuery).isEqualTo("12")
            runtime.mount { input = rememberTvLiveSearchInput(retainedQuery) { retainedQuery = it } }
            runtime.frame()
            assertThat(input).isNotSameInstanceAs(original)
            assertThat(input.text.toString()).isEqualTo("12")
        } finally { runtime.close() }
    }

    /** Runtime-only test: this does not render a field or exercise a native IME. */
    private class Runtime(private val scope: TestScope) {
        private val clock = BroadcastFrameClock()
        private val recomposer = Recomposer(scope.coroutineContext + clock)
        private val runner = scope.backgroundScope.launch(clock) { recomposer.runRecomposeAndApplyChanges() }
        private var composition: Composition? = null
        private var time = 0L
        fun mount(content: @Composable () -> Unit) {
            composition?.dispose()
            composition = Composition(EmptyApplier(), recomposer).also { it.setContent(content) }
        }
        fun frame() {
            Snapshot.sendApplyNotifications()
            scope.runCurrent()
            clock.sendFrame(++time)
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
