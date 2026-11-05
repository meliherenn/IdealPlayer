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

/** Real catalog images/decoders/cache, with ordinary D-pad movement and numeric-only diagnostics. */
@RunWith(AndroidJUnit4::class)
class ArtworkDecodeTest {
    @Test fun catalogArtwork() {
        check(TARGET_PACKAGE == "com.idealplayer.app.r5benchmark")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val output = File(instrumentation.context.getExternalFilesDir(null), "artwork-decode").apply { mkdirs() }
        val result = JSONObject().put("scope", "API 31 TV emulator; synthetic JPEG/PNG catalog")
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
        fun awaitCard(label: String) {
            val deadline = SystemClock.elapsedRealtime() + 8_000
            while (!device.hasObject(By.desc(label)) && SystemClock.elapsedRealtime() < deadline) Thread.sleep(100)
            check(device.hasObject(By.desc(label))) { "Artwork fixture card missing" }
        }
        fun setupFocus(label: String) {
            fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if (!node.refresh()) return null
                for (i in 0 until node.childCount) node.getChild(i)?.let(::find)?.let { return it }
                return node.takeIf { it.isVisibleToUser && it.isFocusable && it.isClickable && contains(it, label) }
            }
            val node = instrumentation.uiAutomation.rootInActiveWindow?.let(::find) ?: error("Setup target missing")
            check(node.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            Thread.sleep(200)
            check(focused(label)) { "Setup target did not receive focus" }
        }
        fun broadcast(action: String, extras: String = ""): String = device.executeShellCommand(
            "am broadcast --user 0 -a com.idealplayer.app.benchmark.$action " +
                "-n $TARGET_PACKAGE/com.idealplayer.app.benchmark.BenchmarkFixtureReceiver $extras")
            .also { check("result=-1" in it) { "Artwork fixture action failed" } }
        fun snapshot(name: String, requests: Int) {
            Thread.sleep(2_000) // Identical settle interval before each measured phase.
            check("artwork_saved" in broadcast("ARTWORK_METRICS_SNAPSHOT"))
            val metrics = JSONObject(device.executeShellCommand(
                "cat /sdcard/Android/data/$TARGET_PACKAGE/files/artwork-metrics.json"))
            val memory = device.executeShellCommand("dumpsys meminfo $TARGET_PACKAGE")
            val pss = Regex("TOTAL PSS:\\s*([0-9]+)").find(memory)?.groupValues?.get(1)?.toLong()
                ?: error("Process PSS missing")
            check(metrics.getInt("errors") == 0) { "Artwork request error" }
            phases.put(JSONObject().put("phase", name).put("metrics", metrics)
                .put("pss_kb", pss).put("http_requests_before_settle", requests))
        }
        fun move(kind: String, number: Int, code: Int) {
            device.pressKeyCode(code)
            val label = "Grid $kind ${number.toString().padStart(4, '0')}"
            val deadline = SystemClock.elapsedRealtime() + 5_000
            while (!focused(label) && SystemClock.elapsedRealtime() < deadline) Thread.sleep(50)
            val bounds = Rect().also { focus()?.getBoundsInScreen(it) }
            val visible = focus()?.isVisibleToUser == true &&
                Rect.intersects(bounds, Rect(0, 0, device.displayWidth, device.displayHeight))
            val pass = focused(label) && visible
            steps.put(JSONObject().put("keycode", code).put("expected", label).put("focused_visible", pass))
            check(pass) { "Artwork traversal lost card focus" }
            Thread.sleep(1_000)
        }
        var stage = "setup"
        try {
            SyntheticMediaServer().use { media ->
                SyntheticArtworkServer(instrumentation.context).use { images ->
                    device.forceStopTarget()
                    broadcast("ARTWORK_SETUP", "--ei mediaPort ${media.port} --ei artworkPort ${images.port} --es engine EXOPLAYER")
                    device.startTargetAndWait()
                    Thread.sleep(5_000) // Home settles before the measured catalog entry.
                    val app = instrumentation.context.createPackageContext(TARGET_PACKAGE, 0)
                    val localized = listOf("tr", "en").map { language ->
                        app.createConfigurationContext(android.content.res.Configuration(app.resources.configuration).apply {
                            setLocale(java.util.Locale.forLanguageTag(language))
                        })
                    }
                    fun enter(kind: String) {
                        device.pressKeyCode(KeyEvent.KEYCODE_MENU); Thread.sleep(500)
                        val labels = localized.map { it.getString(it.resources.getIdentifier(
                            if (kind == "Movie") "nav_movies" else "nav_series", "string", TARGET_PACKAGE)) }
                        val label = labels.firstOrNull { device.hasObject(By.text(it)) || device.hasObject(By.desc(it)) }
                            ?: error("Catalog drawer destination missing")
                        setupFocus(label); device.pressDPadCenter()
                        awaitCard("Grid $kind 0001")
                        setupFocus("Grid $kind 0001")
                    }
                    check("artwork_started" in broadcast("ARTWORK_METRICS_START"))
                    stage = "movies_initial"
                    enter("Movie"); snapshot(stage, images.requests.get())
                    stage = "movies_forward"
                    repeat(6) { move("Movie", 1 + (it + 1) * 15, KeyEvent.KEYCODE_PAGE_DOWN) }
                    snapshot(stage, images.requests.get())
                    stage = "movies_return"
                    repeat(6) { move("Movie", 91 - (it + 1) * 15, KeyEvent.KEYCODE_PAGE_UP) }
                    move("Movie", 2, KeyEvent.KEYCODE_DPAD_RIGHT)
                    move("Movie", 7, KeyEvent.KEYCODE_DPAD_DOWN)
                    snapshot(stage, images.requests.get())
                    stage = "series_initial"
                    enter("Series"); snapshot(stage, images.requests.get())
                    stage = "series_forward"
                    repeat(2) { move("Series", 1 + (it + 1) * 15, KeyEvent.KEYCODE_PAGE_DOWN) }
                    move("Series", 32, KeyEvent.KEYCODE_DPAD_RIGHT)
                    move("Series", 37, KeyEvent.KEYCODE_DPAD_DOWN)
                    snapshot(stage, images.requests.get())
                    result.put("http_requests", images.requests.get()).put("status", "PASS")
                }
            }
        } catch (error: Throwable) {
            result.put("status", "FAIL").put("stage", stage).put("failure_type", error.javaClass.simpleName)
            device.dumpWindowHierarchy(File(output, "failure-window.xml"))
            throw error
        } finally {
            result.put("phases", phases).put("focus_steps", steps)
            File(output, "result.json").writeText(result.toString(2))
            device.forceStopTarget()
        }
    }
}
