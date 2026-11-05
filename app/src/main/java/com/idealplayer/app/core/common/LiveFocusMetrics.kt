package com.idealplayer.app.core.common

import android.os.Debug
import android.os.SystemClock
import android.view.Choreographer
import org.json.JSONArray
import org.json.JSONObject

/** Opt-in main-thread diagnostics: numeric identities/times only, no content or URLs. */
internal object LiveFocusMetrics {
    private class Event(val id: Long, val gainNs: Long, val tick: Long) {
        var deliveredNs: Long? = null
        var deliveredTick: Long? = null
        var appliedNs: Long? = null
        var appliedTick: Long? = null
        var lostNs: Long? = null
        var deliveries = 0
    }
    private class Row {
        var samples = 0
        var background = 0L; var primary = 0L; var secondary = 0L; var scale = 0f
        var backgroundChanges = 0; var primaryChanges = 0; var secondaryChanges = 0; var scaleChanges = 0
        var rowCalls = 0; var rowCpu = 0L; var textCalls = 0; var textCpu = 0L
    }
    private var enabled = false
    private var phase = ""
    private var ticks = 0L
    private var startedNs = 0L
    private var active: Long? = null
    private var duplicateGains = 0
    private var clockCalls = 0
    private var clockCpu = 0L
    private val events = mutableListOf<Event>()
    private val latest = mutableMapOf<Long, Event>()
    private val rows = mutableMapOf<Long, Row>()
    private val callback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!enabled) return
            ticks++
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    fun start(name: String) {
        require(name in setOf("steady", "scroll", "rapid", "inline"))
        stop()
        events.clear(); latest.clear(); rows.clear()
        ticks = 0; active = null; duplicateGains = 0; clockCalls = 0; clockCpu = 0
        phase = name; startedNs = SystemClock.elapsedRealtimeNanos(); enabled = true
        Choreographer.getInstance().postFrameCallback(callback)
    }

    fun stop() {
        enabled = false
        Choreographer.getInstance().removeFrameCallback(callback)
    }

    fun focusChanged(id: Long, focused: Boolean) {
        if (!enabled) return
        if (!focused) {
            latest[id]?.let { if (it.lostNs == null) it.lostNs = SystemClock.elapsedRealtimeNanos() }
            if (active == id) active = null
        } else if (active == id) {
            duplicateGains++
        } else if (events.size < 2_048) {
            val event = Event(id, SystemClock.elapsedRealtimeNanos(), ticks)
            events.add(event); latest[id] = event; active = id
        }
    }

    fun delivered(id: Long) {
        if (!enabled) return
        latest[id]?.let {
            it.deliveries++
            if (it.deliveredNs == null) {
                it.deliveredNs = SystemClock.elapsedRealtimeNanos(); it.deliveredTick = ticks
            }
        }
    }

    fun previewApplied(id: Long?) {
        if (!enabled) return
        latest[id]?.let {
            if (it.deliveredNs != null && it.appliedNs == null) {
                it.appliedNs = SystemClock.elapsedRealtimeNanos(); it.appliedTick = ticks
            }
        }
    }

    fun beginCpu(): Long = if (enabled) Debug.threadCpuTimeNanos() else 0L

    fun textCpu(id: Long, start: Long) {
        if (!enabled || start == 0L) return
        val elapsed = Debug.threadCpuTimeNanos() - start
        rows.getOrPut(id) { Row() }.let { it.textCalls++; it.textCpu += elapsed }
    }

    fun rowCpu(id: Long, start: Long) {
        if (!enabled || start == 0L) return
        val elapsed = Debug.threadCpuTimeNanos() - start
        rows.getOrPut(id) { Row() }.let { it.rowCalls++; it.rowCpu += elapsed }
    }

    fun calibrateClock() {
        if (!enabled) return
        val start = Debug.threadCpuTimeNanos()
        val elapsed = Debug.threadCpuTimeNanos() - start
        clockCalls++; clockCpu += elapsed
    }

    fun appearance(id: Long, background: Long, primary: Long, secondary: Long, scale: Float) {
        if (!enabled) return
        val row = rows.getOrPut(id) { Row() }
        if (row.samples++ > 0) {
            if (row.background != background) row.backgroundChanges++
            if (row.primary != primary) row.primaryChanges++
            if (row.secondary != secondary) row.secondaryChanges++
            if (row.scale != scale) row.scaleChanges++
        }
        row.background = background; row.primary = primary; row.secondary = secondary; row.scale = scale
    }

    fun snapshot(): JSONObject {
        val endNs = SystemClock.elapsedRealtimeNanos()
        return JSONObject().put("phase", phase)
        .put("start_elapsed_ns", startedNs).put("end_elapsed_ns", endNs)
        .put("elapsed_ns", endNs - startedNs)
        .put("ticks", ticks).put("tick_scope", "Choreographer callbacks, not presented frames")
        .put("duplicate_gain_notifications", duplicateGains)
        .put("clock_calls", clockCalls).put("clock_cpu_ns", clockCpu)
        .put("composition", JSONObject(CompositionMetrics.snapshot()))
        .put("events", JSONArray(events.map { e ->
            JSONObject().put("id", e.id).put("gain_ns", e.gainNs).put("gain_tick", e.tick)
                .put("delivered_ns", e.deliveredNs ?: JSONObject.NULL)
                .put("delivered_tick", e.deliveredTick ?: JSONObject.NULL)
                .put("applied_ns", e.appliedNs ?: JSONObject.NULL)
                .put("applied_tick", e.appliedTick ?: JSONObject.NULL)
                .put("lost_ns", e.lostNs ?: JSONObject.NULL).put("delivery_calls", e.deliveries)
        }))
        .put("rows", JSONArray(rows.toSortedMap().map { (id, r) ->
            JSONObject().put("id", id).put("appearance_samples", r.samples)
                .put("primary_value", r.primary).put("secondary_value", r.secondary)
                .put("background_changes", r.backgroundChanges).put("primary_changes", r.primaryChanges)
                .put("secondary_changes", r.secondaryChanges).put("scale_changes", r.scaleChanges)
                .put("row_calls", r.rowCalls).put("row_cpu_ns", r.rowCpu)
                .put("text_calls", r.textCalls).put("text_cpu_ns", r.textCpu)
        }))
    }
}
