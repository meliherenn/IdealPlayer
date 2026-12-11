package com.idealplayer.app.data.parser

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class XtreamEpisodeNumberTest {

    @Test fun `distinct provider numbers are kept even when titles disagree`() {
        val numbers = resolveXtreamEpisodeNumbers(
            season = 1,
            episodes = listOf(1 to "Sample - S01E07", 2 to "Sample - S01E08")
        )
        assertThat(numbers).containsExactly(1, 2).inOrder()
    }

    @Test fun `missing provider numbers fall back to list position`() {
        val numbers = resolveXtreamEpisodeNumbers(
            season = 1,
            episodes = listOf(0 to "Pilot", 0 to "Second")
        )
        assertThat(numbers).containsExactly(1, 2).inOrder()
    }

    @Test fun `duplicate provider numbers use the title episode for this season`() {
        val numbers = resolveXtreamEpisodeNumbers(
            season = 1,
            episodes = listOf(
                1 to "Sample [SUN] - S01E04 - Episode 4",
                1 to "Sample (2026) - S01E01 - Episode 1",
                1 to "Sample - special"
            )
        )
        assertThat(numbers).containsExactly(4, 1, 1).inOrder()
    }

    @Test fun `title numbers for another season are ignored`() {
        val numbers = resolveXtreamEpisodeNumbers(
            season = 2,
            episodes = listOf(3 to "Sample - S01E05", 3 to "Sample - S02E06")
        )
        assertThat(numbers).containsExactly(3, 6).inOrder()
    }
}
