package com.idealplayer.app.core.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SurfaceSwapPolicyTest {

    @Test
    fun `streams keep setOutputSurface until they freeze after a swap`() {
        val policy = SurfaceSwapPolicy()
        policy.onStreamStarted("a")
        assertThat(policy.reinitForCurrentStream).isFalse()
        policy.onFreezeAfterSwap("a")
        assertThat(policy.reinitForCurrentStream).isTrue()
        policy.onStreamStarted("b")
        assertThat(policy.reinitForCurrentStream).isFalse()
        policy.onStreamStarted("a")
        assertThat(policy.reinitForCurrentStream).isTrue()
    }

    @Test
    fun `memory is bounded to recent streams`() {
        val policy = SurfaceSwapPolicy()
        repeat(65) { policy.onFreezeAfterSwap("s$it") }
        policy.onStreamStarted("s0")
        assertThat(policy.reinitForCurrentStream).isFalse()
        policy.onStreamStarted("s64")
        assertThat(policy.reinitForCurrentStream).isTrue()
    }

    @Test
    fun `only amlogic codecs are re-created`() {
        assertThat(isAmlogicVideoCodec("c2.amlogic.avc.decoder")).isTrue()
        assertThat(isAmlogicVideoCodec("OMX.amlogic.hevc.decoder.awesome2")).isTrue()
        assertThat(isAmlogicVideoCodec("c2.android.avc.decoder")).isFalse()
        assertThat(isAmlogicVideoCodec("c2.qti.avc.decoder")).isFalse()
    }
}
