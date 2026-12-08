package com.idealplayer.app.core.datastore

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PlaybackEngineProfileTest {

    @Test
    fun `legacy three-part profile format remains readable and respects 7-day TTL`() {
        val savedAt = 1_700_000_000_000L
        val legacyEntry = "$savedAt:channel-hash-1:VLC"

        val parsed = parsePlaybackEngineProfile(legacyEntry)
        assertThat(parsed).isEqualTo(
            StoredPlaybackEngineProfile(
                updatedAt = savedAt,
                profileKey = "channel-hash-1",
                engine = "VLC",
                reason = null
            )
        )

        // Valid right up to the 7-day TTL boundary
        assertThat(
            resolveActivePlaybackEngineProfile(
                entries = setOf(legacyEntry),
                profileKey = "channel-hash-1",
                nowMs = savedAt + PLAYBACK_ENGINE_PROFILE_TTL_MS
            )
        ).isEqualTo("VLC")

        // Expired 1 ms past 7 days
        assertThat(
            resolveActivePlaybackEngineProfile(
                entries = setOf(legacyEntry),
                profileKey = "channel-hash-1",
                nowMs = savedAt + PLAYBACK_ENGINE_PROFILE_TTL_MS + 1L
            )
        ).isNull()
    }

    @Test
    fun `four-part profile format encodes and decodes reason cleanly`() {
        val savedAt = 1_700_000_000_000L
        val profile = StoredPlaybackEngineProfile(
            updatedAt = savedAt,
            profileKey = "channel-hash-2",
            engine = "VLC",
            reason = "decoder"
        )
        val encoded = profile.encoded()
        assertThat(encoded).isEqualTo("$savedAt:channel-hash-2:VLC:decoder")
        assertThat(parsePlaybackEngineProfile(encoded)).isEqualTo(profile)
        assertThat(
            resolveActivePlaybackEngineProfile(
                entries = setOf(encoded),
                profileKey = "channel-hash-2",
                nowMs = savedAt + 1_000L
            )
        ).isEqualTo("VLC")
    }

    @Test
    fun `malformed entries are ignored and future timestamps are not prematurely expired`() {
        val savedAt = 1_700_000_000_000L
        assertThat(parsePlaybackEngineProfile("not-a-timestamp:key:VLC")).isNull()
        assertThat(parsePlaybackEngineProfile("$savedAt::VLC")).isNull()
        assertThat(parsePlaybackEngineProfile("$savedAt:key:")).isNull()
        assertThat(parsePlaybackEngineProfile("invalid")).isNull()

        val entry = "$savedAt:key-future:VLC:unsupported_format"
        assertThat(
            resolveActivePlaybackEngineProfile(
                entries = setOf("broken", entry),
                profileKey = "key-future",
                nowMs = savedAt - 5_000L
            )
        ).isEqualTo("VLC")
    }
}
