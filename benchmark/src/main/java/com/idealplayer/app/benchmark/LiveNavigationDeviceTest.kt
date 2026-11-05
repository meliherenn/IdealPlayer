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

/** Text-only, isolated TV navigation/lifecycle contracts. No provider content or engine mutation. */
@RunWith(AndroidJUnit4::class)
class LiveNavigationDeviceTest {
    @Test fun liveNavigationLifecycle() {
        check(TARGET_PACKAGE == "com.idealplayer.app.r5benchmark")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val output = File(instrumentation.context.getExternalFilesDir(null), "live-navigation").apply { mkdirs() }
        val result = JSONObject().put("scope", "API31 TV emulator; synthetic 180-channel fixture")
        val checks = JSONArray(); val observations = JSONArray(); val pages = JSONArray(); val cases = JSONArray()
        var failed = 0
        var fatal = 0
        var currentCase = "setup"
        val app = instrumentation.context.createPackageContext(TARGET_PACKAGE, 0)
        val localized = listOf("tr", "en").map { language ->
            app.createConfigurationContext(android.content.res.Configuration(app.resources.configuration).apply {
                setLocale(java.util.Locale.forLanguageTag(language))
            })
        }
        fun labels(name: String) = localized.map { it.getString(it.resources.getIdentifier(name, "string", TARGET_PACKAGE)) }
        fun texts(node: AccessibilityNodeInfo): List<String> {
            if (!node.refresh()) return emptyList()
            return listOfNotNull(node.text?.toString(), node.contentDescription?.toString()) +
                (0 until node.childCount).flatMap { node.getChild(it)?.let(::texts).orEmpty() }
        }
        fun focus(): AccessibilityNodeInfo? {
            fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if (!node.refresh()) return null
                if (node.isFocused) return node
                for (i in 0 until node.childCount) node.getChild(i)?.let(::find)?.let { return it }
                return null
            }
            return instrumentation.uiAutomation.rootInActiveWindow?.let(::find)
        }
        fun label() = focus()?.let { texts(it).joinToString(" | ") }.orEmpty()
        fun index(): Int = Regex("Benchmark Channel (\\d+)(?![0-9])").find(label())?.groupValues?.get(1)?.toInt() ?: 0
        fun waitFocus(expected: Int, timeout: Long = 6_000): Boolean {
            val deadline = SystemClock.elapsedRealtime() + timeout
            while (index() != expected && SystemClock.elapsedRealtime() < deadline) Thread.sleep(70)
            return index() == expected
        }
        fun requireFocus(expected: Int) { check(waitFocus(expected)) { "Setup/page focus target missing" } }
        fun action(name: String): String = device.executeShellCommand(
            "am broadcast --user 0 -a com.idealplayer.app.benchmark.$name " +
                "-n $TARGET_PACKAGE/com.idealplayer.app.benchmark.BenchmarkFixtureReceiver")
            .also { check("result=-1" in it) { "Navigation probe action failed" } }
        fun status(): JSONObject {
            check("nav_saved" in action("NAV_PROBE_STATUS"))
            return JSONObject(device.executeShellCommand("cat /sdcard/Android/data/$TARGET_PACKAGE/files/live-navigation.json"))
        }
        fun waitStatus(timeout: Long = 10_000, condition: (JSONObject) -> Boolean): JSONObject {
            val deadline = SystemClock.elapsedRealtime() + timeout
            var value = status()
            while (!condition(value) && SystemClock.elapsedRealtime() < deadline) { Thread.sleep(100); value = status() }
            return value
        }
        fun record(name: String): JSONObject {
            val value = status()
            val node = focus(); val bounds = Rect().also { node?.getBoundsInScreen(it) }
            value.put("case", currentCase).put("checkpoint", name).put("native_focus_index", index())
                .put("native_focus_visible", node?.isVisibleToUser == true && Rect.intersects(bounds, Rect(0, 0, device.displayWidth, device.displayHeight)))
                .put("focus_bounds", bounds.toShortString())
            observations.put(value)
            return value
        }
        fun verify(name: String, pass: Boolean) {
            checks.put(JSONObject().put("case", currentCase).put("name", name).put("pass", pass))
            if (!pass) failed++
        }
        fun playing(channel: Int): JSONObject = waitStatus { it.optBoolean("confirmed") && it.optBoolean("playing") && it.optLong("engine_media_id") == 10_000L + channel }
        fun returnFromPlayer(expected: Int): JSONObject {
            device.pressBack(); Thread.sleep(500); device.pressBack()
            val start = SystemClock.elapsedRealtime()
            val focused = waitFocus(expected, 10_000)
            waitStatus { it.optBoolean("live_present") }
            return record("returned").put("return_wait_ms", SystemClock.elapsedRealtime() - start)
                .put("expected_focus_reached", focused)
        }
        fun verifyLive(name: String, data: JSONObject, expectedFocus: Int, expectedPlaying: Int) {
            verify("$name-focus", data.optInt("native_focus_index") == expectedFocus && data.optBoolean("native_focus_visible"))
            verify("$name-depth", data.optInt("first_index") >= 140)
            verify("$name-channel-coherence", data.optLong("active_id") == 10_000L + expectedPlaying &&
                data.optLong("preview_id") == 10_000L + expectedPlaying && data.optLong("session_id") == 10_000L + expectedPlaying &&
                data.optLong("engine_media_id") == 10_000L + expectedPlaying && data.optBoolean("confirmed") && data.optBoolean("playing"))
        }
        fun resumeTask() {
            val response = device.executeShellCommand("am start -W --activity-single-top -n $TARGET_PACKAGE/com.idealplayer.app.MainActivity")
            check("Status: ok" in response)
            waitStatus { it.optString("activity_state") == "ON_RESUME" }
            Thread.sleep(800)
        }
        fun scenario(name: String, body: () -> Unit) {
            currentCase = name
            val before = failed
            try {
                body()
                cases.put(JSONObject().put("name", name).put("complete", true).put("failed_checks", failed - before))
            } catch (error: Throwable) {
                fatal++
                cases.put(JSONObject().put("name", name).put("complete", false).put("error_type", error.javaClass.simpleName))
                device.dumpWindowHierarchy(File(output, "$name-window.xml"))
            } finally { device.forceStopTarget() }
        }
        try {
            val bytes = instrumentation.context.assets.open("synthetic-playback-300s.mp4").use { it.readBytes() }
            SyntheticMediaServer(bytes).use { server ->
                fun setupDeep() {
                    device.forceStopTarget(); device.installSyntheticFixture(server.port, "EXOPLAYER")
                    check("nav_started" in action("NAV_PROBE_START")); device.startTargetAndWait()
                    check(device.wait(Until.hasObject(By.text(FIRST_CHANNEL_TITLE)), 20_000)); Thread.sleep(2_000)
                    device.pressKeyCode(KeyEvent.KEYCODE_MENU); Thread.sleep(400)
                    repeat(6) { if (labels("nav_live_tv").none { label().contains(it) }) { device.pressDPadDown(); Thread.sleep(200) } }
                    check(labels("nav_live_tv").any { label().contains(it) }); device.pressDPadCenter(); Thread.sleep(700)
                    device.pressDPadRight(); Thread.sleep(400); check(focus()?.isEditable == true)
                    device.pressDPadDown(); requireFocus(1)
                    for (step in 1..15) {
                        if (step == 10) {
                            val loaded = waitStatus { it.optInt("loaded") >= 101 }
                            check(loaded.optInt("loaded") >= 101) { "Deep setup page was not loaded" }
                        }
                        device.pressKeyCode(KeyEvent.KEYCODE_PAGE_DOWN); requireFocus(1 + step * 10)
                        val node = focus()
                        pages.put(JSONObject().put("case", currentCase).put("expected", 1 + step * 10)
                            .put("actual", index()).put("visible", node?.isVisibleToUser == true))
                    }
                    waitStatus { it.optInt("loaded") >= 151 && it.optLong("remembered_focus_id") == 10_151L }
                    device.pressDPadCenter(); playing(151)
                    device.pressDPadDown(); requireFocus(152); device.pressDPadDown(); requireFocus(153)
                    waitStatus { it.optLong("remembered_focus_id") == 10_153L && it.optLong("session_id") == 10_151L }
                }

                scenario("deep-return") {
                    setupDeep()
                    val initial = record("pinned-preview")
                    verifyLive("initial", initial, 153, 151)
                    verify("pinned-selected", initial.getJSONArray("selected_ids").toString() == "[10151]")
                    // RIGHT enters the playing preview; OK expands the playing channel.
                    device.pressDPadRight(); Thread.sleep(400); device.pressDPadCenter()
                    val full = waitStatus { !it.optBoolean("live_present") && it.optBoolean("confirmed") }
                    verify("expand-plays-pinned-channel", full.optLong("engine_media_id") == 10_151L)
                    verify("expand-keeps-request", full.optLong("request_id") == initial.optLong("request_id"))
                    val back = returnFromPlayer(153)
                    waitStatus { it.optBoolean("confirmed") }
                    val restored = record("return-stable")
                    verifyLive("return", restored, 153, 151)
                    verify("return-keeps-request", restored.optLong("request_id") == full.optLong("request_id"))
                    if (back.optBoolean("expected_focus_reached")) {
                        device.pressDPadCenter(); playing(153)
                        repeat(3) { cycle ->
                            val request = status().optLong("request_id")
                            device.pressDPadCenter(); waitStatus { !it.optBoolean("live_present") && it.optBoolean("confirmed") }
                            val value = returnFromPlayer(153)
                            playing(153)
                            verify("rapid-$cycle-focus", value.optBoolean("expected_focus_reached") && value.optBoolean("native_focus_visible"))
                            verify("rapid-$cycle-request", status().optLong("request_id") == request)
                        }
                    }
                }

                scenario("background-recreate") {
                    setupDeep(); val initial = record("before-home")
                    device.pressHome(); check(device.wait(Until.hasObject(By.pkg(device.launcherPackageName)), 10_000))
                    verify("home-stops-playback", device.waitForPlaybackReleased(10_000, requireEngineRelease = false))
                    record("hidden"); resumeTask(); playing(151)
                    val resumed = record("resumed"); verifyLive("resume", resumed, 153, 151)
                    verify("resume-same-activity", initial.optInt("activity_created") == resumed.optInt("activity_created"))
                    verify("resume-new-request", resumed.optLong("request_id") > initial.optLong("request_id"))
                    check("nav_recreate_requested" in action("NAV_PROBE_RECREATE"))
                    waitStatus { it.optInt("activity_created") > resumed.optInt("activity_created") && it.optBoolean("live_present") }
                    waitFocus(153, 10_000); playing(151)
                    val recreated = record("recreated"); verifyLive("recreate", recreated, 153, 151)
                    verify("recreate-new-activity", recreated.optInt("activity_created") > resumed.optInt("activity_created"))
                    verify("recreate-keeps-request", recreated.optLong("request_id") == resumed.optLong("request_id"))
                }

                scenario("fullscreen-zap-return") {
                    setupDeep(); device.pressDPadUp(); requireFocus(152); device.pressDPadUp(); requireFocus(151)
                    device.pressDPadCenter(); waitStatus { !it.optBoolean("live_present") && it.optBoolean("confirmed") }
                    device.pressKeyCode(KeyEvent.KEYCODE_CHANNEL_UP)
                    val zapped = playing(152); record("zapped")
                    verify("fullscreen-zap-target", zapped.optLong("engine_media_id") == 10_152L && zapped.optBoolean("playing"))
                    returnFromPlayer(151)
                    waitStatus { it.optBoolean("confirmed") }
                    val restored = record("zap-return-stable")
                    verify("zap-return-focus", restored.optInt("native_focus_index") == 151 && restored.optBoolean("native_focus_visible"))
                    verify("zap-return-depth", restored.optInt("first_index") >= 140)
                    // Do not choose a new channel policy. Whichever existing inline identity is
                    // restored must agree with preview/session/confirmed media.
                    val active = restored.optLong("active_id")
                    verify("zap-return-coherence", active > 0 && active == restored.optLong("preview_id") && active == restored.optLong("session_id") &&
                        active == restored.optLong("engine_media_id") && restored.optBoolean("confirmed") && restored.optBoolean("playing"))
                }

                scenario("process-death") {
                    setupDeep(); val initial = record("before-process-death")
                    device.pressHome(); check(device.waitForPlaybackReleased(10_000, requireEngineRelease = false))
                    device.executeShellCommand("am kill $TARGET_PACKAGE")
                    val deadline = SystemClock.elapsedRealtime() + 8_000
                    while (device.executeShellCommand("pidof $TARGET_PACKAGE").trim().isNotEmpty() && SystemClock.elapsedRealtime() < deadline) Thread.sleep(100)
                    check(device.executeShellCommand("pidof $TARGET_PACKAGE").trim().isEmpty()) { "Background fixture process was not killed" }
                    check("nav_started" in action("NAV_PROBE_START")); resumeTask(); Thread.sleep(1_000)
                    val restored = record("process-restored")
                    verify("process-changed", restored.optInt("pid") != initial.optInt("pid"))
                    if (restored.optBoolean("live_present") && restored.optLong("remembered_focus_id") == 10_153L) {
                        val reached = waitFocus(153, 12_000)
                        val stable = record("saved-focus-restore")
                        verify("process-saved-focus", reached && stable.optBoolean("native_focus_visible"))
                        verify("process-saved-depth", stable.optInt("first_index") >= 140)
                    }
                    // Cold-process auto-play is observed, not imposed as a new product policy.
                }
            }
        } finally {
            result.put("checks", checks).put("observations", observations).put("navigation_steps", pages).put("cases", cases)
                .put("failed_checks", failed).put("fatal_cases", fatal).put("measurement_complete", fatal == 0 && cases.length() == 4)
                .put("status", if (failed == 0 && fatal == 0) "PASS" else "FAIL")
            File(output, "result.json").writeText(result.toString(2))
            device.forceStopTarget()
        }
        check(failed == 0 && fatal == 0) { "Navigation/lifecycle contract failures: $failed; incomplete cases: $fatal" }
    }
}
