package com.idealplayer.app.core.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class VideoOutputWatchdogTest {
    private val decoder = Any()

    @Test
    fun `frozen picture with advancing audio triggers a recovery`() {
        val watchdog = VideoOutputWatchdog()
        assertThat(watchdog.observe(rendered = 100, positionMs = 10_000, watching = true, nowMs = 0, decoder = decoder)).isFalse()
        assertThat(watchdog.observe(100, 11_000, true, 1_000, decoder)).isFalse()
        assertThat(watchdog.observe(100, 11_600, true, 1_600, decoder)).isTrue()
        assertThat(watchdog.recoveries).isEqualTo(1)
    }

    @Test
    fun `new frames keep the watchdog quiet`() {
        val watchdog = VideoOutputWatchdog()
        var rendered = 0
        for (t in 0..10_000 step 500) {
            rendered += 25
            assertThat(watchdog.observe(rendered, 10_000L + t, true, t.toLong(), decoder)).isFalse()
        }
    }

    @Test
    fun `paused or buffering playback is not a freeze`() {
        val watchdog = VideoOutputWatchdog()
        watchdog.observe(50, 5_000, true, 0, decoder)
        // Clock does not advance while buffering even though time passes.
        assertThat(watchdog.observe(50, 5_000, true, 4_000, decoder)).isFalse()
        assertThat(watchdog.observe(50, 5_000, false, 8_000, decoder)).isFalse()
    }

    @Test
    fun `recoveries are capped until reset`() {
        val watchdog = VideoOutputWatchdog()
        watchdog.observe(10, 0, true, 0, decoder)
        assertThat(watchdog.observe(10, 3_000, true, 3_000, decoder)).isTrue()
        assertThat(watchdog.observe(10, 6_000, true, 6_000, decoder)).isTrue()
        assertThat(watchdog.observe(10, 9_000, true, 9_000, decoder)).isFalse()

        watchdog.reset()
        watchdog.observe(10, 9_000, true, 9_000, decoder)
        assertThat(watchdog.observe(10, 12_000, true, 12_000, decoder)).isTrue()
    }

    @Test
    fun `a backward clock jump does not hide a freeze`() {
        val watchdog = VideoOutputWatchdog()
        watchdog.observe(3046, 54_415, true, 0, decoder)
        // Live window reset: the clock jumps ~10 s back, video stays frozen.
        assertThat(watchdog.observe(3046, 44_727, true, 300, decoder)).isFalse()
        assertThat(watchdog.observe(3046, 45_500, true, 1_100, decoder)).isFalse()
        assertThat(watchdog.observe(3046, 46_300, true, 1_900, decoder)).isTrue()
    }

    @Test
    fun `a replacement decoder restarts the frame clock`() {
        val watchdog = VideoOutputWatchdog()
        watchdog.observe(500, 0, true, 0, decoder)
        // New codec counters start at zero; that is not a stall.
        assertThat(watchdog.observe(0, 2_600, true, 2_600, Any())).isFalse()
    }

    @Test
    fun `freeze right after a surface swap is caught within a second`() {
        val watchdog = VideoOutputWatchdog()
        watchdog.onSurfaceSwapped(nowMs = 0)
        assertThat(watchdog.observe(rendered = 30, positionMs = 50_000, watching = true, nowMs = 0, decoder = decoder)).isFalse()
        assertThat(watchdog.observe(30, 50_500, true, 500, decoder)).isFalse()
        assertThat(watchdog.observe(30, 51_000, true, 1_000, decoder)).isTrue()
    }

    @Test
    fun `fast detection ends after the post swap window`() {
        val watchdog = VideoOutputWatchdog()
        watchdog.onSurfaceSwapped(nowMs = 0)
        watchdog.observe(30, 60_000, true, 10_000, decoder)
        assertThat(watchdog.observe(30, 61_000, true, 11_000, decoder)).isFalse()
        assertThat(watchdog.observe(30, 61_600, true, 11_600, decoder)).isTrue()
    }
}
