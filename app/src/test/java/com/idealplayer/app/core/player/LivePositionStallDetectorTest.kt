package com.idealplayer.app.core.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LivePositionStallDetectorTest {
    private val detector = LivePositionStallDetector(stallAfterMs = 5_000L)

    @Test
    fun `a clock that stops is a stall and moving again ends it`() {
        assertThat(detector.isStalled(1_000L, nowMs = 0L)).isFalse()
        assertThat(detector.isStalled(1_500L, nowMs = 500L)).isFalse()
        assertThat(detector.isStalled(1_500L, nowMs = 5_400L)).isFalse()
        assertThat(detector.isStalled(1_500L, nowMs = 5_500L)).isTrue()
        assertThat(detector.isStalled(1_600L, nowMs = 6_000L)).isFalse()
    }

    @Test
    fun `resuming after a pause starts a new measurement`() {
        detector.isStalled(1_000L, nowMs = 0L)
        detector.reset()
        assertThat(detector.isStalled(1_000L, nowMs = 60_000L)).isFalse()
    }
}
