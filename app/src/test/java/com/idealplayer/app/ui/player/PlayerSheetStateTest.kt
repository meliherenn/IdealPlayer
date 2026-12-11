package com.idealplayer.app.ui.player

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class PlayerSheetStateTest {

    @Test
    fun `opening a sheet when none is open activates it immediately`() {
        val next = PlayerSheetState().open(PlayerModalSheet.SETTINGS, settingsSection = "audio")

        assertThat(next.activeSheet).isEqualTo(PlayerModalSheet.SETTINGS)
        assertThat(next.settingsInitialSection).isEqualTo("audio")
        assertThat(next.pendingSheet).isNull()
        assertThat(next.isDismissing).isFalse()
    }

    @Test
    fun `switching from settings to channels on mobile dismisses settings first then opens channels`() {
        val opened = PlayerSheetState().open(PlayerModalSheet.SETTINGS)
        val transitioning = opened.open(PlayerModalSheet.CHANNELS, animateTransition = true)

        assertThat(transitioning.activeSheet).isEqualTo(PlayerModalSheet.SETTINGS)
        assertThat(transitioning.pendingSheet).isEqualTo(PlayerModalSheet.CHANNELS)
        assertThat(transitioning.isDismissing).isTrue()

        val afterDismiss = transitioning.onActiveSheetDismissed()
        assertThat(afterDismiss.activeSheet).isEqualTo(PlayerModalSheet.CHANNELS)
        assertThat(afterDismiss.pendingSheet).isNull()
        assertThat(afterDismiss.isDismissing).isFalse()
        assertThat(afterDismiss.settingsInitialSection).isNull()
    }

    @Test
    fun `switching from settings to sleep timer sequences dismiss then open`() {
        val opened = PlayerSheetState().open(PlayerModalSheet.SETTINGS)
        val transitioning = opened.open(PlayerModalSheet.SLEEP_TIMER, animateTransition = true)

        assertThat(transitioning.activeSheet).isEqualTo(PlayerModalSheet.SETTINGS)
        assertThat(transitioning.pendingSheet).isEqualTo(PlayerModalSheet.SLEEP_TIMER)
        assertThat(transitioning.isDismissing).isTrue()

        val afterDismiss = transitioning.onActiveSheetDismissed()
        assertThat(afterDismiss.activeSheet).isEqualTo(PlayerModalSheet.SLEEP_TIMER)
        assertThat(afterDismiss.pendingSheet).isNull()
        assertThat(afterDismiss.isDismissing).isFalse()
    }

    @Test
    fun `switching without animation swaps directly without leaving prior sheet open`() {
        val opened = PlayerSheetState().open(PlayerModalSheet.SETTINGS, settingsSection = "info")
        val swapped = opened.open(PlayerModalSheet.CHANNELS, animateTransition = false)

        assertThat(swapped.activeSheet).isEqualTo(PlayerModalSheet.CHANNELS)
        assertThat(swapped.settingsInitialSection).isNull()
        assertThat(swapped.pendingSheet).isNull()
        assertThat(swapped.isDismissing).isFalse()
    }

    @Test
    fun `dismissing without pending sheet clears state`() {
        val opened = PlayerSheetState().open(PlayerModalSheet.CHANNELS)
        val cleared = opened.onActiveSheetDismissed()

        assertThat(cleared.hasOpenSheet).isFalse()
        assertThat(cleared.activeSheet).isNull()
        assertThat(cleared.pendingSheet).isNull()
        assertThat(cleared.isDismissing).isFalse()
    }

    @Test
    fun `requestDismiss cancels pending transition`() {
        val transitioning = PlayerSheetState()
            .open(PlayerModalSheet.SETTINGS)
            .open(PlayerModalSheet.CHANNELS, animateTransition = true)

        val dismissed = transitioning.requestDismiss(animate = true).onActiveSheetDismissed()
        assertThat(dismissed.hasOpenSheet).isFalse()
        assertThat(dismissed.activeSheet).isNull()
    }
}
