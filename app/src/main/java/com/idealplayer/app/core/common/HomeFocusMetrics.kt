package com.idealplayer.app.core.common

import android.os.SystemClock
import android.view.Choreographer
import com.idealplayer.app.core.model.Channel
import com.idealplayer.app.core.model.WatchHistoryItem
import org.json.JSONArray
import org.json.JSONObject

/** Opt-in callback delivery diagnostics. Only numeric identities/times; no model/URL is retained. */
internal object HomeFocusMetrics {
    private data class Key(val kind: String, val id: Long)
    private class Event(val key: Key, val gainNs: Long, val gainTick: Long) {
        var deliveredNs: Long? = null
        var deliveredTick: Long? = null
        var appliedNs: Long? = null
        var appliedTick: Long? = null
        var lostNs: Long? = null
    }
    @Volatile private var enabled = false
    private var ticks = 0L
    private var phase = ""
    private var active: Key? = null
    private var duplicateGains = 0
    private val events = mutableListOf<Event>()
    private val latest = mutableMapOf<Key, Event>()
    private val callback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!enabled) return
            ticks++
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun start(name: String) {
        require(name in setOf("history_steady", "history_rapid", "channel_steady"))
        stop()
        events.clear(); latest.clear(); ticks = 0; active = null; duplicateGains = 0
        phase = name
        enabled = true
        Choreographer.getInstance().postFrameCallback(callback)
    }

    fun stop() {
        enabled = false
        Choreographer.getInstance().removeFrameCallback(callback)
    }

    fun focusChanged(kind: String, id: Long, focused: Boolean) {
        if (!enabled) return
        val key = Key(kind, id)
        if (!focused) {
            latest[key]?.let { if (it.lostNs == null) it.lostNs = SystemClock.elapsedRealtimeNanos() }
            if (active == key) active = null
        } else if (active == key) {
            duplicateGains++
        } else if (events.size < 1_024) {
            val event = Event(key, SystemClock.elapsedRealtimeNanos(), ticks)
            events.add(event); latest[key] = event; active = key
        }
    }

    fun delivered(kind: String, id: Long) {
        if (!enabled) return
        latest[Key(kind, id)]?.let {
            if (it.deliveredNs == null) {
                it.deliveredNs = SystemClock.elapsedRealtimeNanos()
                it.deliveredTick = ticks
            }
        }
    }

    fun applied(content: Any?) {
        if (!enabled) return
        val key = when (content) {
            is WatchHistoryItem -> Key("history", content.id)
            is Channel -> Key("channel", content.id)
            else -> return
        }
        latest[key]?.let {
            if (it.deliveredNs != null && it.appliedNs == null) {
                it.appliedNs = SystemClock.elapsedRealtimeNanos()
                it.appliedTick = ticks
            }
        }
    }

    fun snapshot(): JSONObject = JSONObject().put("phase", phase).put("vsync_ticks", ticks)
        .put("duplicate_gain_notifications", duplicateGains)
        .put("frame_counter_scope", "Choreographer callback ticks, not presented UI frames")
        .put("events", JSONArray(events.map { event ->
            JSONObject().put("kind", event.key.kind).put("id", event.key.id)
                .put("gain_ns", event.gainNs).put("gain_tick", event.gainTick)
                .put("delivered_ns", event.deliveredNs ?: JSONObject.NULL)
                .put("delivered_tick", event.deliveredTick ?: JSONObject.NULL)
                .put("applied_ns", event.appliedNs ?: JSONObject.NULL)
                .put("applied_tick", event.appliedTick ?: JSONObject.NULL)
                .put("lost_ns", event.lostNs ?: JSONObject.NULL)
        }))
}
