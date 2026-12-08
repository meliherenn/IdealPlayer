package com.idealplayer.app.core.catchup

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.model.Channel
import com.idealplayer.app.core.model.PlaylistType
import org.junit.Test
import java.time.Instant

class CatchupUrlResolverTest {

    private val resolver = CatchupUrlResolver()
    private val channel = Channel(
        playlistId = 1L,
        streamId = 42,
        name = "Synthetic Channel",
        streamUrl = "https://media.example.test/live/42.ts",
        catchupSource = "{utc}:{duration}:{start}"
    )

    @Test
    fun `template uses UTC timestamps`() {
        val start = Instant.parse("2026-06-29T12:34:00Z").toEpochMilli()

        val result = resolver.resolve(channel, start, 60)

        assertThat(result).isEqualTo("1782736440:60:2026-06-29:12-34")
    }

    @Test
    fun `xtream catchup URL uses UTC start and duration`() {
        val start = Instant.parse("2026-06-29T12:34:00Z").toEpochMilli()
        val xtreamChannel = channel.copy(catchupSource = "")

        val result = resolver.resolve(
            channel = xtreamChannel,
            startTimeMs = start,
            durationMins = 45,
            serverUrl = "https://provider.example/",
            username = "user",
            password = "pass"
        )

        assertThat(result).isEqualTo(
            "https://provider.example/timeshift/user/pass/45/2026-06-29:12-34/42.ts"
        )
    }

    @Test
    fun `server and manual zones change wall-clock values but not epoch placeholders`() {
        val start = Instant.parse("2026-06-29T12:34:00Z").toEpochMilli()
        val istanbul = catchupZone(CatchupTimeMode.SERVER, 0, "Europe/Istanbul")

        assertThat(resolver.resolve(channel, start, 60, zone = istanbul))
            .isEqualTo("1782736440:60:2026-06-29:15-34")
        assertThat(
            resolver.resolve(
                channel.copy(catchupSource = ""), start, 45,
                serverUrl = "https://provider.example/", username = "user", password = "pass",
                zone = catchupZone(CatchupTimeMode.MANUAL, -90, "")
            )
        ).isEqualTo("https://provider.example/timeshift/user/pass/45/2026-06-29:11-04/42.ts")
    }

    @Test
    fun `unknown or invalid server zones fall back to UTC`() {
        assertThat(catchupZone(CatchupTimeMode.SERVER, 0, "")).isEqualTo(java.time.ZoneOffset.UTC)
        assertThat(catchupZone(CatchupTimeMode.SERVER, 0, "Mars/Olympus")).isEqualTo(java.time.ZoneOffset.UTC)
        assertThat(CatchupTimeMode.from("server")).isEqualTo(CatchupTimeMode.SERVER)
        assertThat(CatchupTimeMode.from("garbage")).isEqualTo(CatchupTimeMode.UTC)
    }

    @Test
    fun `supportsCatchupFor checks catchupSource or Xtream stream id`() {
        val m3uPlain = channel.copy(streamId = 0, catchupSource = "", supportsCatchup = false)
        val m3uWithCatchup = channel.copy(streamId = 0, catchupSource = "{utc}", supportsCatchup = true)
        val xtreamWithId = channel.copy(streamId = 42, catchupSource = "", supportsCatchup = false)
        val xtreamWithoutId = channel.copy(streamId = 0, catchupSource = "", supportsCatchup = false)

        assertThat(m3uPlain.supportsCatchupFor(PlaylistType.M3U_URL)).isFalse()
        assertThat(m3uWithCatchup.supportsCatchupFor(PlaylistType.M3U_URL)).isTrue()
        assertThat(xtreamWithId.supportsCatchupFor(PlaylistType.XTREAM_CODES)).isTrue()
        assertThat(xtreamWithoutId.supportsCatchupFor(PlaylistType.XTREAM_CODES)).isFalse()
        assertThat(xtreamWithId.supportsCatchupFor(PlaylistType.M3U_URL)).isFalse()
        assertThat(xtreamWithId.supportsCatchupFor(null)).isFalse()
    }
}
