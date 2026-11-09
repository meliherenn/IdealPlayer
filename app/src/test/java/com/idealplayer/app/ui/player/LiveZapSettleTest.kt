package com.idealplayer.app.ui.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class LiveZapSettleTest {

    @Test
    fun `a single channel change starts immediately`() {
        assertThat(liveZapSettleDelayMs(sincePreviousRequestMs = 5_000)).isEqualTo(0L)
        assertThat(liveZapSettleDelayMs(sincePreviousRequestMs = Long.MAX_VALUE / 2)).isEqualTo(0L)
    }

    @Test
    fun `presses during a zapping burst wait to settle`() {
        assertThat(liveZapSettleDelayMs(sincePreviousRequestMs = 0)).isEqualTo(ZAP_SETTLE_DELAY_MS)
        assertThat(liveZapSettleDelayMs(sincePreviousRequestMs = 300)).isEqualTo(ZAP_SETTLE_DELAY_MS)
        assertThat(liveZapSettleDelayMs(sincePreviousRequestMs = ZAP_BURST_WINDOW_MS)).isEqualTo(0L)
    }
}
