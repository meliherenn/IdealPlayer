package com.idealplayer.app.ui.player

import com.idealplayer.app.core.model.Channel

/**
 * Tracks the active live channel and the previously watched live channel for one-press recall.
 * Updating with the same channel id keeps the previous recall target intact so repeated recall
 * presses flip cleanly between two distinct channels.
 */
internal class LiveChannelRecall {
    var current: Channel? = null
        private set
    var last: Channel? = null
        private set

    fun recordCurrent(channel: Channel?) {
        if (channel == null) return
        val active = current
        if (active != null && active.id == channel.id) {
            current = channel
            return
        }
        if (active != null) {
            last = active
        }
        current = channel
    }

    fun recallTarget(): Channel? = last?.takeIf { it.id != current?.id }

    fun clear() {
        current = null
        last = null
    }
}
