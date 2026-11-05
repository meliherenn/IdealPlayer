package com.idealplayer.app.core.common

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.lifecycle.LifecycleEventObserver
import java.lang.ref.WeakReference
import org.json.JSONArray
import org.json.JSONObject

/** Main-thread, opt-in numeric lifecycle/UI diagnostics; never retains channel models or URLs. */
internal object LiveNavigationProbe {
    data class Viewport(val index: Int, val offset: Int, val firstKey: Long?, val remembered: Long?)
    private var enabled = false
    private var activity = WeakReference<Activity>(null)
    private var activityId = 0
    private var destroyed = 0
    private var activityState = "NONE"
    private var liveId = 0
    private var liveSequence = 0
    private var livePresent = false
    private var active: Long? = null
    private var preview: Long? = null
    private var session: Long? = null
    private var selected = emptyList<Long>()
    private var viewport = Viewport(0, 0, null, null)
    private var loaded = 0
    private var total = 0
    private var group = -1
    private val events = mutableListOf<JSONObject>()

    fun start() {
        enabled = true
        events.clear()
    }

    fun bind(host: ComponentActivity) {
        activity = WeakReference(host)
        val id = ++activityId
        host.lifecycle.addObserver(LifecycleEventObserver { _, event ->
            if (enabled) {
                if (id == activityId) activityState = event.name
                if (event.name == "ON_DESTROY") destroyed++
                if (events.size < 512) events.add(JSONObject().put("activity", id)
                    .put("event", event.name).put("at_ms", SystemClock.elapsedRealtime()))
            }
        })
    }

    fun recreate(): Boolean {
        val current = activity.get()?.takeUnless { it.isFinishing || it.isDestroyed } ?: return false
        Handler(Looper.getMainLooper()).post { current.recreate() }
        return true
    }

    fun allocateLive(): Int = ++liveSequence

    fun attachLive(id: Int) {
        liveId = id
        livePresent = true
        active = null; preview = null; session = null; selected = emptyList()
        viewport = Viewport(0, 0, null, null); loaded = 0; total = 0; group = -1
    }

    fun detachLive(id: Int) { if (id == liveId) livePresent = false }

    fun committed(id: Int, activeId: Long?, previewId: Long?, selectedIds: List<Long>) {
        if (!enabled || id != liveId) return
        active = activeId; preview = previewId; selected = selectedIds.toList()
    }

    fun viewport(id: Int, value: Viewport, loadedCount: Int, totalCount: Int, groupIndex: Int) {
        if (!enabled || id != liveId) return
        viewport = value; loaded = loadedCount; total = totalCount; group = groupIndex
    }

    fun session(id: Int, channelId: Long?) {
        if (enabled && id == liveId) session = channelId
    }

    fun snapshot(): JSONObject = JSONObject().put("enabled", enabled).put("pid", Process.myPid())
        .put("at_ms", SystemClock.elapsedRealtime()).put("activity_created", activityId)
        .put("activity_destroyed", destroyed).put("activity_state", activityState)
        .put("live_instance", liveId).put("live_present", livePresent)
        .put("active_id", active ?: JSONObject.NULL).put("preview_id", preview ?: JSONObject.NULL)
        .put("session_id", session ?: JSONObject.NULL).put("selected_ids", JSONArray(selected))
        .put("first_index", viewport.index).put("scroll_offset", viewport.offset)
        .put("first_key", viewport.firstKey ?: JSONObject.NULL)
        .put("remembered_focus_id", viewport.remembered ?: JSONObject.NULL)
        .put("loaded", loaded).put("total", total).put("group_index", group)
        .put("lifecycle", JSONArray(events))
}
