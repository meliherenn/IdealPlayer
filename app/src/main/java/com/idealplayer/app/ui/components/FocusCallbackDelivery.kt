package com.idealplayer.app.ui.components

/** Delivers focus gain inline while preserving identity refreshes on an already focused card. */
internal class FocusCallbackDelivery<K : Any> {
    private var focused = false
    private var deliveredIdentity: K? = null

    fun onFocusChanged(isFocused: Boolean, identity: K, onFocused: () -> Unit): Boolean {
        focused = isFocused
        if (!isFocused) {
            deliveredIdentity = null
            return false
        }
        return deliverIfChanged(identity, onFocused)
    }

    fun onIdentityObserved(identity: K, onFocused: () -> Unit): Boolean =
        focused && deliverIfChanged(identity, onFocused)

    private fun deliverIfChanged(identity: K, onFocused: () -> Unit): Boolean {
        if (deliveredIdentity == identity) return false
        deliveredIdentity = identity
        onFocused()
        return true
    }
}
