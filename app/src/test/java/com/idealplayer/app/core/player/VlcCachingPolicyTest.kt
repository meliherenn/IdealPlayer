package com.idealplayer.app.core.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class VlcCachingPolicyTest {

    @Test
    fun `VOD network caching is capped at 5000ms instead of buffering 30000ms`() {
        assertThat(
            resolveVlcNetworkCachingMs(
                isLive = false,
                configuredLatencyMode = "BALANCED",
                configuredBufferMs = 30_000L
            )
        ).isEqualTo(5_000L)

        assertThat(
            resolveVlcNetworkCachingMs(
                isLive = false,
                configuredLatencyMode = "BALANCED",
                configuredBufferMs = 2_500L
            )
        ).isEqualTo(2_500L)

        assertThat(
            resolveVlcNetworkCachingMs(
                isLive = false,
                configuredLatencyMode = "BALANCED",
                configuredBufferMs = 0L
            )
        ).isEqualTo(500L)
    }

    @Test
    fun `live network caching preserves existing latency mode values`() {
        assertThat(resolveVlcNetworkCachingMs(true, "LOW_LATENCY", 30_000L)).isEqualTo(500L)
        assertThat(resolveVlcNetworkCachingMs(true, "BALANCED", 30_000L)).isEqualTo(1_500L)
        assertThat(resolveVlcNetworkCachingMs(true, "STABLE", 30_000L)).isEqualTo(3_000L)
    }
}
