package com.idealplayer.app.benchmark

import android.graphics.Rect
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

/** Native Live TV focus, callback/row work and pinned inline playback. Text-only evidence. */
@RunWith(AndroidJUnit4::class)
class LiveFocusDeliveryTest {
    @Test fun liveFocusDelivery() {
        check(TARGET_PACKAGE == "com.idealplayer.app.r5benchmark")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val output = File(instrumentation.context.getExternalFilesDir(null), "live-focus").apply { mkdirs() }
        val result = JSONObject().put("scope", "API 31 TV emulator; synthetic channels/local MP4")
        val phases = JSONArray()
        val steps = JSONArray()
        val app = instrumentation.context.createPackageContext(TARGET_PACKAGE, 0)
        val localized = listOf("tr", "en").map { language ->
            app.createConfigurationContext(android.content.res.Configuration(app.resources.configuration).apply {
                setLocale(java.util.Locale.forLanguageTag(language))
            })
        }
        fun labels(name: String) = localized.map {
            it.getString(it.resources.getIdentifier(name, "string", TARGET_PACKAGE))
        }.distinct()
        fun focus(): AccessibilityNodeInfo? {
            fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if (!node.refresh()) return null
                if (node.isFocused) return node
                for (i in 0 until node.childCount) node.getChild(i)?.let(::find)?.let { return it }
                return null
            }
            return instrumentation.uiAutomation.rootInActiveWindow?.let(::find)
        }
        fun texts(node: AccessibilityNodeInfo): List<String> {
            if (!node.refresh()) return emptyList()
            return listOfNotNull(node.text?.toString(), node.contentDescription?.toString()) +
                (0 until node.childCount).flatMap { node.getChild(it)?.let(::texts).orEmpty() }
        }
        fun focusLabel() = focus()?.let { texts(it).distinct().joinToString(" | ") }.orEmpty()
        fun title(index: Int) = "Benchmark Channel ${index.toString().padStart(2, '0')}"
        fun focused(index: Int) = Regex(Regex.escape(title(index)) + "(?![0-9])").containsMatchIn(focusLabel())
        fun awaitFocus(index: Int) {
            val deadline = SystemClock.elapsedRealtime() + 6_000
            while (!focused(index) && SystemClock.elapsedRealtime() < deadline) Thread.sleep(50)
            check(focused(index)) { "Live focus target mismatch" }
        }
        fun broadcast(action: String, extras: String = "") = device.executeShellCommand(
            "am broadcast --user 0 -a com.idealplayer.app.benchmark.$action " +
                "-n $TARGET_PACKAGE/com.idealplayer.app.benchmark.BenchmarkFixtureReceiver $extras")
            .also { check("result=-1" in it) { "Live metrics action failed" } }
        fun snapshot(stop: Boolean = false): JSONObject {
            check("live_saved" in broadcast(if (stop) "LIVE_METRICS_STOP" else "LIVE_METRICS_SAMPLE"))
            return JSONObject(device.executeShellCommand("cat /sdcard/Android/data/$TARGET_PACKAGE/files/live-focus-metrics.json"))
        }
        fun start(name: String) {
            device.executeShellCommand("dumpsys gfxinfo $TARGET_PACKAGE reset")
            check("live_started" in broadcast("LIVE_METRICS_START", "--es phase $name"))
            Thread.sleep(300)
        }
        fun finish(name: String, samples: JSONArray = JSONArray()) {
            Thread.sleep(700)
            phases.put(snapshot(true).put("samples", samples))
            File(output, "$name-frames.txt").writeText(device.executeShellCommand("dumpsys gfxinfo $TARGET_PACKAGE framestats"))
        }
        fun observe(index: Int, phase: String) {
            awaitFocus(index)
            val node = focus()
            val bounds = Rect().also { node?.getBoundsInScreen(it) }
            val visible = node?.isVisibleToUser == true &&
                Rect.intersects(bounds, Rect(0, 0, device.displayWidth, device.displayHeight))
            steps.put(JSONObject().put("phase", phase).put("expected", index)
                .put("visible", visible).put("bounds", bounds.toShortString()))
            check(visible) { "Focused Live row is not visible" }
        }
        fun steady(name: String, distance: Int) {
            start(name)
            val samples = JSONArray()
            var current = 1
            repeat(distance * 2) { index ->
                if (index < distance) { device.pressDPadDown(); current++ }
                else { device.pressDPadUp(); current-- }
                Thread.sleep(500)
                observe(current, name)
                samples.put(snapshot().put("from", if (index < distance) current - 1 else current + 1).put("target", current))
            }
            finish(name, samples)
        }
        fun rapid(name: String, distance: Int) {
            start(name)
            val sentAt = SystemClock.elapsedRealtime()
            repeat(distance * 2) { index ->
                val code = if (index < distance) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP
                val now = SystemClock.uptimeMillis()
                check(instrumentation.uiAutomation.injectInputEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0), false))
                check(instrumentation.uiAutomation.injectInputEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0), false))
                Thread.sleep(125)
            }
            observe(1, name)
            val duration = SystemClock.elapsedRealtime() - sentAt
            finish(name)
            phases.getJSONObject(phases.length() - 1).put("input_pairs", distance * 2).put("input_window_ms", duration)
        }
        var stage = "setup"
        try {
            val media = instrumentation.context.assets.open("synthetic-playback-300s.mp4").use { it.readBytes() }
            SyntheticMediaServer(media).use { server ->
                device.forceStopTarget(); device.installSyntheticFixture(server.port, "EXOPLAYER")
                device.startTargetAndWait()
                check(device.wait(Until.hasObject(By.text(FIRST_CHANNEL_TITLE)), 20_000))
                Thread.sleep(2_000)
                device.pressKeyCode(KeyEvent.KEYCODE_MENU); Thread.sleep(500)
                for (attempt in 0 until 6) {
                    if (labels("nav_live_tv").any { focusLabel().contains(it) }) break
                    device.pressDPadDown(); Thread.sleep(250)
                }
                check(labels("nav_live_tv").any { focusLabel().contains(it) })
                device.pressDPadCenter(); Thread.sleep(1_000)
                device.pressDPadRight(); Thread.sleep(500)
                check(focus()?.isEditable == true)
                val ime = device.executeShellCommand("settings get secure default_input_method").trim().substringBefore('/')
                check(!device.hasObject(By.pkg(ime))) { "Unexpected IME on search focus" }
                device.pressDPadDown(); awaitFocus(1); Thread.sleep(1_000)
                result.put("setup", "Native MENU/arrows/OK/search DOWN; no Tab or accessibility focus")

                stage = "steady"; steady(stage, 5)
                stage = "scroll"; steady(stage, 8)
                stage = "rapid"; rapid(stage, 20)

                stage = "inline"
                device.pressDPadCenter(); val playing = device.requireConfirmedPlayback()
                check(playing.playing && playing.engineName == "EXOPLAYER")
                Thread.sleep(1_000); rapid(stage, 10)
                val after = device.requireConfirmedPlayback()
                check(after.playing && after.requestId == playing.requestId)
                result.put("inline_request_preserved_during_focus", true)

                stage = "favorite"
                val initiallyFavorite = labels("remove_from_favorites").any { focusLabel().contains(it) }
                check(initiallyFavorite || labels("add_to_favorites").any { focusLabel().contains(it) })
                result.put("favorite_initial", initiallyFavorite)
                val favoriteChecks = JSONArray()
                result.put("favorite_checks", favoriteChecks)
                for (expected in listOf(!initiallyFavorite, initiallyFavorite)) {
                    val action = if (expected) "remove_from_favorites" else "add_to_favorites"
                    device.pressKeyCode(KeyEvent.KEYCODE_PROG_YELLOW)
                    val deadline = SystemClock.elapsedRealtime() + 5_000
                    while (labels(action).none { focusLabel().contains(it) } && SystemClock.elapsedRealtime() < deadline) Thread.sleep(100)
                    val success = labels(action).any { focusLabel().contains(it) }
                    favoriteChecks.put(JSONObject().put("expected_favorite", expected).put("success", success)
                        .put("observed_add", labels("add_to_favorites").any { focusLabel().contains(it) })
                        .put("observed_remove", labels("remove_from_favorites").any { focusLabel().contains(it) }))
                    check(success) { "Favorite did not update" }
                    awaitFocus(1)
                }
                check(device.requireConfirmedPlayback().requestId == playing.requestId)
                result.put("favorite_roundtrip_same_focus_request", true)
                stage = "fullscreen"
                device.pressDPadCenter()
                val fullscreen = device.requireConfirmedPlayback()
                Thread.sleep(1_500)
                result.put("fullscreen_entry_kept_inline_request", fullscreen.requestId == playing.requestId)
                device.pressKeyCode(KeyEvent.KEYCODE_MEDIA_PAUSE); Thread.sleep(500)
                check(device.playbackStatus()?.playing == false)
                device.pressKeyCode(KeyEvent.KEYCODE_MEDIA_PLAY); Thread.sleep(500)
                check(device.requireConfirmedPlayback().let { it.playing && it.requestId == fullscreen.requestId })
                result.put("pause_resume_same_request", true)
                device.pressBack(); Thread.sleep(500)
                device.pressBack(); awaitFocus(1)
                result.put("fullscreen_return_focus", true).put("status", "PASS")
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
