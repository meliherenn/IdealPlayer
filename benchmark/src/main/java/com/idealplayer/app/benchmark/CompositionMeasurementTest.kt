package com.idealplayer.app.benchmark

import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith

/** Actual TV screens, isolated synthetic account and media. No screenshots or provider data. */
@RunWith(AndroidJUnit4::class)
class CompositionMeasurementTest {
    @Test fun measure() {
        check(TARGET_PACKAGE == "com.idealplayer.app.r5benchmark")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val output = File(instrumentation.context.getExternalFilesDir(null), "composition").apply { mkdirs() }
        val result = JSONObject().put("scope", "Android TV emulator, synthetic local media")
        val app = instrumentation.context.createPackageContext(TARGET_PACKAGE, 0)
        val localized = listOf("tr", "en").map { language ->
            app.createConfigurationContext(android.content.res.Configuration(app.resources.configuration).apply {
                setLocale(java.util.Locale.forLanguageTag(language))
            })
        }
        fun labels(name: String) = localized.map {
            it.getString(it.resources.getIdentifier(name, "string", TARGET_PACKAGE))
        }.distinct()
        fun focusLabel(): String {
            fun texts(node: AccessibilityNodeInfo): List<String> =
                listOfNotNull(node.text?.toString(), node.contentDescription?.toString()) +
                    (0 until node.childCount).flatMap { index -> node.getChild(index)?.let(::texts).orEmpty() }
            val root = instrumentation.uiAutomation.rootInActiveWindow ?: return "none"
            fun currentFocus(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if (!node.refresh()) return null
                if (node.isFocused) return node
                for (index in 0 until node.childCount) {
                    node.getChild(index)?.let { currentFocus(it) }?.let { return it }
                }
                return null
            }
            val candidate = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            val focused = candidate?.takeIf { it.refresh() && it.isFocused }
                ?: currentFocus(root) ?: return "none"
            return texts(focused).distinct().joinToString(" | ")
        }
        fun broadcast(action: String, expected: String) {
            val response = device.executeShellCommand("am broadcast --user 0 -a com.idealplayer.app.benchmark.$action " +
                "-n $TARGET_PACKAGE/com.idealplayer.app.benchmark.BenchmarkFixtureReceiver")
            check("result=-1" in response && expected in response) { "Composition action $action failed" }
        }
        fun snapshot(name: String): JSONObject {
            broadcast("COMPOSITION_SNAPSHOT", "composition_saved")
            val data = device.executeShellCommand("cat /sdcard/Android/data/$TARGET_PACKAGE/files/composition-metrics.json")
            return JSONObject(data).also { File(output, "$name.json").writeText(it.toString(2)) }
        }
        fun phase(name: String, durationMs: Long = 20_000): JSONObject {
            broadcast("COMPOSITION_RESET", "composition_reset")
            val start = SystemClock.elapsedRealtime()
            Thread.sleep(durationMs)
            return snapshot(name).put("elapsed_ms", SystemClock.elapsedRealtime() - start)
        }
        try {
            val media = instrumentation.context.assets.open("synthetic-playback-300s.mp4").use { it.readBytes() }
            SyntheticMediaServer(media).use { server ->
                device.forceStopTarget()
                device.installSyntheticFixture(server.port, "EXOPLAYER")
                device.startTargetAndWait()
                check(device.wait(Until.hasObject(By.text(FIRST_CHANNEL_TITLE)), 20_000))
                Thread.sleep(2_000) // Let the persisted app language finish applying.
                device.pressKeyCode(KeyEvent.KEYCODE_MENU)
                Thread.sleep(500)
                labels("nav_live_tv").firstNotNullOfOrNull {
                    device.wait(Until.findObject(By.text(it)), 2_000)
                }
                    ?: error("Live TV destination unavailable")
                // Keep TV in keyboard mode. Touch-clicking a drawer label changes the input
                // mode and makes subsequent focus observations unsuitable for a D-pad test.
                for (attempt in 0 until 6) {
                    if (labels("nav_live_tv").any { focusLabel().contains(it) }) break
                    device.pressDPadDown()
                    Thread.sleep(200)
                }
                check(labels("nav_live_tv").any { focusLabel().contains(it) }) { "Live TV drawer focus unavailable" }
                device.pressDPadCenter()
                Thread.sleep(1_000)
                device.pressDPadRight()
                Thread.sleep(250)
                // Single-line search consumes DPAD_DOWN while it owns input focus. Establish
                // the list's starting focus with Tab; the scored movement below is D-pad only.
                result.put("focus_setup", "Tab into channel list; category/search traversal is not scored")
                for (attempt in 0 until 12) {
                    if (focusLabel().contains(FIRST_CHANNEL_TITLE)) break
                    device.pressKeyCode(KeyEvent.KEYCODE_TAB)
                    Thread.sleep(250)
                }
                check(focusLabel().contains(FIRST_CHANNEL_TITLE)) { "First channel did not receive focus: ${focusLabel()}" }
                Thread.sleep(1_000) // Let the asynchronous search IME transition settle.
                // The IME can finish opening after Tab moved app focus to the row. Its
                // window then consumes D-pad events despite the app's focused row node.
                val imePackage = device.executeShellCommand("settings get secure default_input_method")
                    .trim().substringBefore('/')
                if (device.hasObject(By.pkg(imePackage))) {
                    device.pressBack()
                    check(device.wait(Until.gone(By.pkg(imePackage)), 5_000)) { "IME still owns navigation" }
                }
                check(focusLabel().contains(FIRST_CHANNEL_TITLE)) { "IME dismissal changed the channel focus" }
                result.put("ime_hidden_before_scored_navigation", true)
                Thread.sleep(500)

                val steps = JSONArray()
                device.executeShellCommand("dumpsys gfxinfo $TARGET_PACKAGE reset")
                repeat(10) { index ->
                    broadcast("COMPOSITION_RESET", "composition_reset")
                    if (index < 5) device.pressDPadDown() else device.pressDPadUp()
                    Thread.sleep(400)
                    val focused = focusLabel()
                    val expected = if (index < 5) index + 2 else 10 - index
                    check(focused.contains("Benchmark Channel ${expected.toString().padStart(2, '0')}")) {
                        "Unexpected D-pad target at step $index: $focused"
                    }
                    steps.put(snapshot("dpad-$index").put("step", index).put("focus", focused))
                }
                File(output, "dpad-frames.txt").writeText(device.executeShellCommand("dumpsys gfxinfo $TARGET_PACKAGE framestats"))
                result.put("dpad", steps)
                result.put("idle", phase("live-idle"))

                // First OK starts inline; the second opens fullscreen with the same content.
                device.pressDPadCenter()
                device.requireConfirmedPlayback()
                Thread.sleep(2_000)
                result.put("inline_1", phase("live-inline-1"))
                result.put("inline_2", phase("live-inline-2"))
                device.pressDPadCenter()
                device.requireConfirmedPlayback()
                Thread.sleep(2_000)
                result.put("fullscreen_overlay_1", phase("tv-overlay-1"))
                result.put("fullscreen_overlay_2", phase("tv-overlay-2"))
                device.pressBack() // Hide the visible overlay.
                Thread.sleep(500)
                result.put("fullscreen_hidden_1", phase("tv-hidden-1"))
                result.put("fullscreen_hidden_2", phase("tv-hidden-2"))

                val beforePause = device.requireConfirmedPlayback()
                device.pressKeyCode(KeyEvent.KEYCODE_MEDIA_PAUSE)
                Thread.sleep(500)
                check(device.playbackStatus()?.playing == false) { "Pause shortcut failed" }
                device.pressKeyCode(KeyEvent.KEYCODE_MEDIA_PLAY)
                Thread.sleep(500)
                check(device.requireConfirmedPlayback().playing) { "Resume shortcut failed" }
                check(device.playbackStatus()?.requestId == beforePause.requestId) { "Pause/resume replaced the request" }
                Thread.sleep(2_500)
                device.pressBack() // Return from fullscreen to the existing channel list.
                Thread.sleep(1_000)
                result.put("return_focus", focusLabel())
                check(focusLabel().contains(FIRST_CHANNEL_TITLE)) { "Fullscreen return lost the channel focus" }
                result.put("status", "PASS")
            }
        } catch (error: Throwable) {
            result.put("status", "FAIL").put("failure_type", error.javaClass.simpleName)
            device.dumpWindowHierarchy(File(output, "failure-window.xml"))
            throw error
        } finally {
            File(output, "result.json").writeText(result.toString(2))
            device.forceStopTarget()
        }
    }
}
