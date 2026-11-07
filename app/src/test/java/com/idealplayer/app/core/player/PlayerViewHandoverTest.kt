package com.idealplayer.app.core.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PlayerViewHandoverTest {

    @Test
    fun `fullscreen view waits for its surface while the preview surface still renders`() {
        assertThat(
            shouldDeferPlayerViewHandover(
                hasCurrentView = true,
                currentSurfaceReady = true,
                incomingIsSurfaceView = true,
                incomingSurfaceValid = false
            )
        ).isTrue()
    }

    @Test
    fun `incoming view with a valid surface takes over immediately`() {
        assertThat(
            shouldDeferPlayerViewHandover(
                hasCurrentView = true,
                currentSurfaceReady = true,
                incomingIsSurfaceView = true,
                incomingSurfaceValid = true
            )
        ).isFalse()
    }

    @Test
    fun `nothing to keep when there is no rendering surface`() {
        assertThat(
            shouldDeferPlayerViewHandover(
                hasCurrentView = false,
                currentSurfaceReady = false,
                incomingIsSurfaceView = true,
                incomingSurfaceValid = false
            )
        ).isFalse()
        assertThat(
            shouldDeferPlayerViewHandover(
                hasCurrentView = true,
                currentSurfaceReady = false,
                incomingIsSurfaceView = true,
                incomingSurfaceValid = false
            )
        ).isFalse()
    }

    @Test
    fun `texture based views are not deferred`() {
        assertThat(
            shouldDeferPlayerViewHandover(
                hasCurrentView = true,
                currentSurfaceReady = true,
                incomingIsSurfaceView = false,
                incomingSurfaceValid = false
            )
        ).isFalse()
    }
}
