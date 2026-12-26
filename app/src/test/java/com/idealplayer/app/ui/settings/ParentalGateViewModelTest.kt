package com.idealplayer.app.ui.settings

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.security.ParentalAccessState
import com.idealplayer.app.core.security.ParentalControlManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ParentalGateViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val manager = mockk<ParentalControlManager>(relaxed = true)
    private val locked = ParentalAccessState(ready = true, isPinSet = true, enabled = true)
    private var runs = 0

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `without an active lock the action runs straight away`() = runTest(dispatcher) {
        for (open in listOf(
            ParentalAccessState(ready = true, isPinSet = false, enabled = false),
            locked.copy(enabled = false),
            locked.copy(recoveryRequired = true)
        )) {
            coEvery { manager.snapshot() } returns open
            runs = 0
            val gate = ParentalGateViewModel(manager)
            gate.run { runs++ }
            advanceUntilIdle()
            assertThat(runs).isEqualTo(1)
            assertThat(gate.isAsking.value).isFalse()
        }
    }

    @Test
    fun `an active lock runs the action once and only after the right PIN`() = runTest(dispatcher) {
        coEvery { manager.snapshot() } returns locked
        coEvery { manager.authorize("0000") } returns null
        coEvery { manager.authorize("1234") } returns mockk()
        val gate = ParentalGateViewModel(manager)
        gate.run { runs++ }
        advanceUntilIdle()
        assertThat(gate.isAsking.value).isTrue()

        gate.verify("0000") { }
        advanceUntilIdle()
        assertThat(runs).isEqualTo(0)
        assertThat(gate.isAsking.value).isTrue()

        gate.verify("1234") { }
        advanceUntilIdle()
        assertThat(runs).isEqualTo(1)
        assertThat(gate.isAsking.value).isFalse()
        coVerify(exactly = 1) { manager.revokeAuthorization() }
    }

    @Test
    fun `cancelling forgets the action`() = runTest(dispatcher) {
        coEvery { manager.snapshot() } returns locked
        coEvery { manager.authorize(any()) } returns mockk()
        val gate = ParentalGateViewModel(manager)
        gate.run { runs++ }
        advanceUntilIdle()
        gate.dismiss()
        gate.verify("1234") { }
        advanceUntilIdle()
        assertThat(runs).isEqualTo(0)
    }
}
