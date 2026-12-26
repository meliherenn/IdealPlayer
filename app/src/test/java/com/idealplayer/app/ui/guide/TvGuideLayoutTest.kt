package com.idealplayer.app.ui.guide

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.data.parser.EpgProgram
import org.junit.Test

class TvGuideLayoutTest {

    @Test
    fun `guide window starts one slot before rounded current time`() {
        val now = 10 * 60 * 60 * 1000L + 17 * 60 * 1000L

        assertThat(guideWindowStart(now)).isEqualTo(9 * 60 * 60 * 1000L + 30 * 60 * 1000L)
    }

    @Test
    fun `program layout clips items to visible window`() {
        val program = EpgProgram(
            channelId = "synthetic",
            title = "Program",
            startTime = 30 * 60_000L,
            endTime = 150 * 60_000L
        )

        val layout = guideProgramLayout(
            program = program,
            windowStart = 60 * 60_000L,
            windowEnd = 120 * 60_000L
        )

        assertThat(layout?.offsetMinutes).isEqualTo(0f)
        assertThat(layout?.durationMinutes).isEqualTo(60f)
    }

    @Test
    fun `program outside window has no layout`() {
        val program = EpgProgram("synthetic", "Program", startTime = 0L, endTime = 1_000L)

        assertThat(guideProgramLayout(program, 2_000L, 3_000L)).isNull()
    }

    @Test
    fun `program focus key stays stable for an unchanged guide cell`() {
        val program = EpgProgram(
            channelId = "synthetic",
            title = "Program",
            startTime = 60_000L,
            endTime = 120_000L
        )

        assertThat(guideProgramStableKey(channelId = 42L, program = program))
            .isEqualTo("42:60000:120000:Program")
    }

    @Test
    fun `header program selects currently airing programme over ended first slot`() {
        val ended = EpgProgram("ch1", "Morning News 9", startTime = 20_000L, endTime = 30_000L)
        val airing = EpgProgram("ch1", "Morning News 10", startTime = 30_000L, endTime = 40_000L)
        val upcoming = EpgProgram("ch1", "Morning News 11", startTime = 40_000L, endTime = 50_000L)

        assertThat(selectGuideHeaderProgram(listOf(ended, airing, upcoming), nowMs = 35_000L))
            .isEqualTo(airing)
        assertThat(selectGuideHeaderProgram(listOf(ended, airing, upcoming), nowMs = 30_000L))
            .isEqualTo(airing)
    }

    @Test
    fun `header program falls back to next upcoming programme when none is airing`() {
        val ended = EpgProgram("ch1", "Ended", startTime = 10_000L, endTime = 20_000L)
        val later = EpgProgram("ch1", "Later", startTime = 50_000L, endTime = 60_000L)
        val nextUp = EpgProgram("ch1", "Next Up", startTime = 30_000L, endTime = 40_000L)

        assertThat(selectGuideHeaderProgram(listOf(ended, later, nextUp), nowMs = 25_000L))
            .isEqualTo(nextUp)
    }

    @Test
    fun `header program returns null when only ended programmes exist`() {
        val ended = EpgProgram("ch1", "Ended", startTime = 10_000L, endTime = 20_000L)

        assertThat(selectGuideHeaderProgram(listOf(ended), nowMs = 25_000L)).isNull()
        assertThat(selectGuideHeaderProgram(emptyList(), nowMs = 25_000L)).isNull()
    }

    @Test
    fun `window label names the day and stays readable past midnight`() {
        val start = java.time.Instant.parse("2026-12-26T21:30:00Z").toEpochMilli()

        assertThat(guideWindowLabel(start, java.time.ZoneId.of("UTC"), java.util.Locale.ENGLISH))
            .isEqualTo("Sat 26 Dec · 21:30 – 01:30")
    }
}
