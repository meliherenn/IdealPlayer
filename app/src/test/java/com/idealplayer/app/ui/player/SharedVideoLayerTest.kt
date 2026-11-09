package com.idealplayer.app.ui.player

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.player.PlayerEngine
import com.idealplayer.app.core.player.PlayerState
import io.mockk.mockk
import org.junit.Test

class SharedVideoLayerTest {

    private val engine = mockk<PlayerEngine>(relaxed = true)
    private val surface = PlayerSurfaceHostState(playerReady = true, playbackActive = true, shellMode = PlayerShellMode.TV)

    private fun slot(token: Any, priority: Int, engine: PlayerEngine? = this.engine) =
        SharedVideoSlotSpec(token, priority, null, engine, PlayerState(), surface)

    @Test
    fun `fullscreen slot wins over a preview registered later`() {
        val preview = slot("preview", SharedVideoSlotPriority.PREVIEW)
        val fullscreen = slot("full", SharedVideoSlotPriority.FULLSCREEN)
        assertThat(selectActiveSlot(listOf(fullscreen, preview))?.token).isEqualTo("full")
        assertThat(selectActiveSlot(listOf(preview, fullscreen))?.token).isEqualTo("full")
    }

    @Test
    fun `latest slot wins on equal priority and slots without engine are ignored`() {
        val a = slot("a", SharedVideoSlotPriority.PREVIEW)
        val b = slot("b", SharedVideoSlotPriority.PREVIEW)
        val noEngine = slot("none", SharedVideoSlotPriority.FULLSCREEN, engine = null)
        assertThat(selectActiveSlot(listOf(a, b, noEngine))?.token).isEqualTo("b")
        assertThat(selectActiveSlot(listOf(noEngine))).isNull()
    }
}
