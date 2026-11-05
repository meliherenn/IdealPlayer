package com.idealplayer.app.benchmark

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith

/** Same native input/fixture protocol on both APKs. Counts DAO calls, not SQL CPU or FPS. */
@RunWith(AndroidJUnit4::class)
class EpgRefreshMeasurementTest {
    @Test fun measure() {
        check(TARGET_PACKAGE == "com.idealplayer.app.r5benchmark")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val output = File(instrumentation.context.getExternalFilesDir(null), "epg-refresh").apply { mkdirs() }
        val result = JSONObject().put("scope", "API 31 TV emulator, synthetic local media")
        fun focusLabel(): String {
            fun focused(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if (!node.refresh()) return null
                if (node.isFocused) return node
                for (i in 0 until node.childCount) node.getChild(i)?.let(::focused)?.let { return it }
                return null
            }
            fun text(node: AccessibilityNodeInfo): String =
                listOfNotNull(node.text, node.contentDescription).joinToString(" | ") +
                    (0 until node.childCount).joinToString { node.getChild(it)?.let(::text).orEmpty() }
            return instrumentation.uiAutomation.rootInActiveWindow?.let(::focused)?.let(::text).orEmpty()
        }
        fun awaitFocus(label: String) {
            val deadline = SystemClock.elapsedRealtime() + 5_000
            while (!focusLabel().contains(label) && SystemClock.elapsedRealtime() < deadline) Thread.sleep(50)
            check(focusLabel().contains(label)) { "Unexpected focused channel" }
        }
        fun broadcast(action: String, expected: String) {
            val response = device.executeShellCommand("am broadcast --user 0 -a com.idealplayer.app.benchmark.$action " +
                "-n $TARGET_PACKAGE/com.idealplayer.app.benchmark.BenchmarkFixtureReceiver")
            check("result=-1" in response && expected in response) { "Benchmark action $action failed" }
        }
        fun snapshot(): JSONObject {
            broadcast("COMPOSITION_SNAPSHOT", "composition_saved")
            return JSONObject(device.executeShellCommand(
                "cat /sdcard/Android/data/$TARGET_PACKAGE/files/composition-metrics.json"))
        }
        fun key(code: Int) {
            val now = SystemClock.uptimeMillis()
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                check(instrumentation.uiAutomation.injectInputEvent(KeyEvent(
                    now, SystemClock.uptimeMillis(), action, code, 0, 0,
                    KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_DPAD), true))
            }
        }
        var stage = "setup"
        try {
            val media = instrumentation.context.assets.open("synthetic-playback-300s.mp4").use { it.readBytes() }
            SyntheticMediaServer(media).use { server ->
                device.forceStopTarget()
                device.installSyntheticFixture(server.port, "EXOPLAYER")
                device.startTargetAndWait()
                check(device.wait(Until.hasObject(By.text(FIRST_CHANNEL_TITLE)), 20_000))
                Thread.sleep(2_000)
                val app = instrumentation.context.createPackageContext(TARGET_PACKAGE, 0)
                val liveLabels = listOf("tr", "en").map { language ->
                    val localized = app.createConfigurationContext(android.content.res.Configuration(app.resources.configuration).apply {
                        setLocale(java.util.Locale.forLanguageTag(language))
                    })
                    localized.getString(localized.resources.getIdentifier("nav_live_tv", "string", TARGET_PACKAGE))
                }
                device.pressKeyCode(KeyEvent.KEYCODE_MENU)
                Thread.sleep(500)
                for (i in 0 until 6) {
                    if (liveLabels.any { focusLabel().contains(it) }) break
                    device.pressDPadDown(); Thread.sleep(200)
                }
                check(liveLabels.any { focusLabel().contains(it) })
                device.pressDPadCenter(); Thread.sleep(1_000)
                device.pressDPadRight(); Thread.sleep(300)
                device.pressDPadDown()
                awaitFocus(FIRST_CHANNEL_TITLE)
                Thread.sleep(1_000)

                stage = "rapid_dpad"
                broadcast("COMPOSITION_RESET", "composition_reset")
                val start = SystemClock.elapsedRealtime()
                repeat(40) { key(KeyEvent.KEYCODE_DPAD_DOWN); Thread.sleep(50) }
                awaitFocus("Benchmark Channel 41")
                repeat(40) { key(KeyEvent.KEYCODE_DPAD_UP); Thread.sleep(50) }
                awaitFocus(FIRST_CHANNEL_TITLE)
                Thread.sleep(750)
                result.put("rapid_dpad", snapshot().put("events", 80).put("gap_ms", 50)
                    .put("elapsed_ms", SystemClock.elapsedRealtime() - start).put("final_channel", 1))

                stage = "favorite_metadata"
                broadcast("COMPOSITION_RESET", "composition_reset")
                repeat(6) { device.pressKeyCode(KeyEvent.KEYCODE_PROG_YELLOW); Thread.sleep(250) }
                Thread.sleep(750)
                awaitFocus(FIRST_CHANNEL_TITLE)
                result.put("favorite_metadata", snapshot().put("toggle_events", 6))

                stage = "epg_commit_to_poll_to_ui"
                device.pressDPadCenter()
                val playing = device.requireConfirmedPlayback()
                Thread.sleep(750)
                broadcast("COMPOSITION_RESET", "composition_reset")
                broadcast("EPG_ADVANCE", "epg_refreshed")
                val committed = SystemClock.elapsedRealtime()
                check(device.wait(Until.hasObject(By.text("Refreshed · benchmark-channel-1")), 32_000)) {
                    "Committed EPG did not reach the unchanged visible window within the polling interval"
                }
                val refreshed = snapshot().put("commit_to_visible_ms", SystemClock.elapsedRealtime() - committed)
                check(refreshed.optLong("epg.live.lookup_completed") >= 1)
                check(refreshed.optLong("epg.current.dao_completed") >= 1)
                val after = device.requireConfirmedPlayback()
                check(after.playing && after.requestId == playing.requestId)
                awaitFocus(FIRST_CHANNEL_TITLE)
                result.put("epg_commit_to_poll_to_ui", refreshed)
                    .put("inline_playback_preserved", true).put("status", "PASS")
            }
        } catch (error: Throwable) {
            result.put("status", "FAIL").put("stage", stage).put("failure_type", error.javaClass.simpleName)
            device.dumpWindowHierarchy(File(output, "failure-window.xml"))
            throw error
        } finally {
            File(output, "result.json").writeText(result.toString(2))
            device.forceStopTarget()
        }
    }
}
