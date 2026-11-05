package com.idealplayer.app.ui.components

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FocusCallbackDeliveryTest {
    private val first = Triple(1L, 101L, "MOVIE")
    private val changed = Triple(1L, 202L, "MOVIE")

    @Test fun gainIsDeliveredInlineAndTheFollowingEffectDoesNotDuplicateIt() {
        val delivery = FocusCallbackDelivery<Triple<Long, Long, String>>()
        val calls = mutableListOf<String>()
        assertThat(delivery.onFocusChanged(true, first) { calls += "gain" }).isTrue()
        assertThat(calls).containsExactly("gain")
        assertThat(delivery.onIdentityObserved(first) { calls += "effect" }).isFalse()
        assertThat(delivery.onFocusChanged(true, first) { calls += "duplicate" }).isFalse()
        assertThat(calls).containsExactly("gain")
    }

    @Test fun identityRefreshWhileFocusedKeepsTheExistingNotification() {
        val delivery = FocusCallbackDelivery<Triple<Long, Long, String>>()
        val ids = mutableListOf<Long>()
        delivery.onFocusChanged(true, first) { ids += first.second }
        assertThat(delivery.onIdentityObserved(changed) { ids += changed.second }).isTrue()
        assertThat(delivery.onIdentityObserved(changed) { ids += -1L }).isFalse()
        assertThat(ids).containsExactly(101L, 202L).inOrder()
    }

    @Test fun aLateEffectAfterFocusLossCannotNotifyTheOldCard() {
        val delivery = FocusCallbackDelivery<Triple<Long, Long, String>>()
        val calls = mutableListOf<String>()
        delivery.onFocusChanged(true, first) { calls += "gain" }
        assertThat(delivery.onFocusChanged(false, first) { calls += "loss" }).isFalse()
        assertThat(delivery.onIdentityObserved(changed) { calls += "late" }).isFalse()
        assertThat(calls).containsExactly("gain")
    }

    @Test fun refocusingTheSameIdentityCallsTheCurrentCallbackAgain() {
        val delivery = FocusCallbackDelivery<Triple<Long, Long, String>>()
        val calls = mutableListOf<String>()
        delivery.onFocusChanged(true, first) { calls += "first callback" }
        delivery.onFocusChanged(false, first) { error("Focus loss must not notify") }
        assertThat(delivery.onFocusChanged(true, first) { calls += "current callback" }).isTrue()
        assertThat(calls).containsExactly("first callback", "current callback").inOrder()
    }
}
