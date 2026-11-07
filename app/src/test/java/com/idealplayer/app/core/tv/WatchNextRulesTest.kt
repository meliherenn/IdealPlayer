package com.idealplayer.app.core.tv

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.model.ContentType
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WatchNextRulesTest {
    private val minute = 60_000L

    @Test fun `movies start at two minutes or three percent and finish in the credits`() {
        val twoHours = 120 * minute
        assertThat(movieWatchNextAction(90_000, twoHours)).isEqualTo(WatchNextAction.SKIP)
        assertThat(movieWatchNextAction(2 * minute, twoHours)).isEqualTo(WatchNextAction.CONTINUE)
        // 3 % of a 30 minute short film (54 s) comes before two minutes.
        assertThat(movieWatchNextAction(55_000, 30 * minute)).isEqualTo(WatchNextAction.CONTINUE)
        assertThat(movieWatchNextAction(twoHours - 5 * minute, twoHours)).isEqualTo(WatchNextAction.FINISHED)
        assertThat(movieWatchNextAction(60 * minute, 0)).isEqualTo(WatchNextAction.SKIP)
    }

    @Test fun `episodes start at two minutes and finish with less than three minutes left`() {
        assertThat(episodeWatchNextAction(minute, 45 * minute)).isEqualTo(WatchNextAction.SKIP)
        assertThat(episodeWatchNextAction(10 * minute, 45 * minute)).isEqualTo(WatchNextAction.CONTINUE)
        assertThat(episodeWatchNextAction(43 * minute, 45 * minute)).isEqualTo(WatchNextAction.FINISHED)
    }

    @Test fun `launcher artwork never carries provider credentials or stream paths`() {
        assertThat(launcherSafeArtwork("https://image.tmdb.org/t/p/w500/poster.jpg")).isNotNull()
        assertThat(launcherSafeArtwork("http://panel.example/images/a.png?username=u&password=p")).isNull()
        assertThat(launcherSafeArtwork("http://u:p@panel.example/a.png")).isNull()
        assertThat(launcherSafeArtwork("http://panel.example/movie/user/pass/12.jpg")).isNull()
        assertThat(launcherSafeArtwork("content://media/1")).isNull()
        assertThat(launcherSafeArtwork("")).isNull()
    }

    @Test fun `keys are stable per movie and per series`() {
        assertThat(watchNextKey(ContentType.MOVIE, 12)).isEqualTo("idealplayer:movie:12")
        assertThat(watchNextKey(ContentType.SERIES, 7)).isEqualTo("idealplayer:series:7")
    }
}
