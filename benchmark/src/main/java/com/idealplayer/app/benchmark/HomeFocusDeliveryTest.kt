package com.idealplayer.app.benchmark

import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Real Home rails: focus event -> callback -> collected HomeState. Numeric diagnostics only. */
@RunWith(AndroidJUnit4::class)
class HomeFocusDeliveryTest {
    @Test fun homeFocusDelivery() {
        check(TARGET_PACKAGE == "com.idealplayer.app.r5benchmark")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val output = File(instrumentation.context.getExternalFilesDir(null), "home-focus").apply { mkdirs() }
        val result = JSONObject().put("scope", "API 31 TV emulator; synthetic continue-watching and channel rails")
        val phases = JSONArray()
        val steps = JSONArray()
        fun contains(node: AccessibilityNodeInfo, label: String): Boolean =
            node.text?.toString() == label || node.contentDescription?.toString() == label ||
                (0 until node.childCount).any { node.getChild(it)?.let { child -> contains(child, label) } == true }
        fun focus(): AccessibilityNodeInfo? {
            fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if (!node.refresh()) return null
                if (node.isFocused) return node
                for (i in 0 until node.childCount) node.getChild(i)?.let(::find)?.let { return it }
                return null
            }
            return instrumentation.uiAutomation.rootInActiveWindow?.let(::find)
        }
        fun focused(label: String) = focus()?.let { contains(it, label) } == true
        fun awaitFocus(label: String) {
            val deadline = SystemClock.elapsedRealtime() + 6_000
            while (!focused(label) && SystemClock.elapsedRealtime() < deadline) Thread.sleep(50)
            check(focused(label)) { "Home focus did not reach expected item" }
        }
        fun findTarget(label: String): AccessibilityNodeInfo? {
            fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if (!node.refresh()) return null
                for (i in 0 until node.childCount) node.getChild(i)?.let(::find)?.let { return it }
                return node.takeIf { it.isVisibleToUser && it.isFocusable && it.isClickable && contains(it, label) }
            }
            return instrumentation.uiAutomation.rootInActiveWindow?.let(::find)
        }
        fun setupFocus(label: String) {
            repeat(6) {
                if (findTarget(label) == null) { device.pressDPadDown(); Thread.sleep(300) }
            }
            val node = findTarget(label) ?: error("Home setup item missing")
            check(node.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            Thread.sleep(250)
            // Public input focus may restore the group's previous child. Only setup uses
            // ordinary arrows to normalize to the first card, never a scored movement.
            repeat(16) { if (!focused(label)) { device.pressDPadLeft(); Thread.sleep(100) } }
            awaitFocus(label)
            Thread.sleep(500)
        }
        fun broadcast(action: String, extras: String = ""): String = device.executeShellCommand(
            "am broadcast --user 0 -a com.idealplayer.app.benchmark.$action " +
                "-n $TARGET_PACKAGE/com.idealplayer.app.benchmark.BenchmarkFixtureReceiver $extras")
            .also { check("result=-1" in it) { "Home fixture/measurement action failed" } }
        fun start(phase: String) {
            check("home_started" in broadcast("HOME_METRICS_START", "--es phase $phase"))
            Thread.sleep(300)
        }
        fun snapshot() {
            Thread.sleep(500)
            check("home_saved" in broadcast("HOME_METRICS_SNAPSHOT"))
            phases.put(JSONObject(device.executeShellCommand(
                "cat /sdcard/Android/data/$TARGET_PACKAGE/files/home-focus-metrics.json")))
        }
        fun title(kind: String, index: Int) = if (kind == "history")
            "Home Resume ${index.toString().padStart(2, '0')}" else "Benchmark Channel ${index.toString().padStart(2, '0')}"
        fun observe(kind: String, index: Int, phase: String, code: Int) {
            val expected = title(kind, index)
            awaitFocus(expected)
            Thread.sleep(350) // Geometry is sampled after existing focus animations settle.
            val node = focus()
            val bounds = Rect().also { node?.getBoundsInScreen(it) }
            val visible = node?.isVisibleToUser == true &&
                Rect.intersects(bounds, Rect(0, 0, device.displayWidth, device.displayHeight))
            steps.put(JSONObject().put("phase", phase).put("expected", expected)
                .put("keycode", code).put("visible", visible).put("bounds", bounds.toShortString()))
            check(visible) { "Focused Home card is not visible" }
        }
        var stage = "setup"
        try {
            val bytes = instrumentation.context.assets.open("synthetic-playback-300s.mp4").use { it.readBytes() }
            SyntheticMediaServer(bytes).use { server ->
                device.forceStopTarget()
                check("seeded" in broadcast("HOME_SETUP", "--ei mediaPort ${server.port} --es engine EXOPLAYER"))
                device.startTargetAndWait(); Thread.sleep(3_000)
                setupFocus(title("history", 1))
                stage = "history_steady"
                start(stage)
                for (index in 2..9) {
                    device.pressDPadRight(); observe("history", index, stage, KeyEvent.KEYCODE_DPAD_RIGHT)
                }
                for (index in 8 downTo 1) {
                    device.pressDPadLeft(); observe("history", index, stage, KeyEvent.KEYCODE_DPAD_LEFT)
                }
                snapshot()

                stage = "history_rapid"
                start(stage)
                repeat(3) {
                    val time = SystemClock.uptimeMillis()
                    check(instrumentation.uiAutomation.injectInputEvent(KeyEvent(time, time, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, 0), false))
                    check(instrumentation.uiAutomation.injectInputEvent(KeyEvent(time, time, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT, 0), false))
                }
                observe("history", 4, stage, KeyEvent.KEYCODE_DPAD_RIGHT)
                snapshot()

                stage = "channel_steady"
                setupFocus(title("channel", 1)); start(stage)
                for (index in 2..9) {
                    device.pressDPadRight(); observe("channel", index, stage, KeyEvent.KEYCODE_DPAD_RIGHT)
                }
                for (index in 8 downTo 1) {
                    device.pressDPadLeft(); observe("channel", index, stage, KeyEvent.KEYCODE_DPAD_LEFT)
                }
                snapshot()

                stage = "home_player"
                device.pressDPadCenter(); val playing = device.requireConfirmedPlayback()
                device.pressKeyCode(KeyEvent.KEYCODE_MEDIA_PAUSE); Thread.sleep(500)
                check(device.playbackStatus()?.playing == false)
                device.pressKeyCode(KeyEvent.KEYCODE_MEDIA_PLAY); Thread.sleep(500)
                check(device.requireConfirmedPlayback().let { it.playing && it.requestId == playing.requestId })
                result.put("home_channel_player_pause_resume_same_request", true)
                result.put("status", "PASS")
            }
        } catch (error: Throwable) {
            result.put("status", "FAIL").put("stage", stage).put("failure_type", error.javaClass.simpleName)
            device.dumpWindowHierarchy(File(output, "failure-window.xml"))
            throw error
        } finally {
            result.put("phases", phases).put("steps", steps)
            File(output, "result.json").writeText(result.toString(2))
            device.forceStopTarget()
        }
    }
}
