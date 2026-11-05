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

/** Actual TV grids. Public accessibility input focus is used only for documented setup. */
@RunWith(AndroidJUnit4::class)
class GridNavigationTest {
    @Test fun gridJumps() {
        check(TARGET_PACKAGE == "com.idealplayer.app.r5benchmark")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val output = File(instrumentation.context.getExternalFilesDir(null), "grid-navigation").apply { mkdirs() }
        val result = JSONObject().put("scope", "API 31 TV emulator; 1020 synthetic movies and 1020 series")
            .put("setup_focus", "AccessibilityNodeInfo.ACTION_FOCUS, then native D-pad/OK")
        val samples = JSONArray()
        val failures = JSONArray()
        fun focus(): AccessibilityNodeInfo? {
            fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if (!node.refresh()) return null
                if (node.isFocused) return node
                for (i in 0 until node.childCount) node.getChild(i)?.let(::find)?.let { return it }
                return null
            }
            return instrumentation.uiAutomation.rootInActiveWindow?.let(::find)
        }
        fun contains(node: AccessibilityNodeInfo, label: String): Boolean =
            node.text?.toString() == label || node.contentDescription?.toString() == label ||
                (0 until node.childCount).any { node.getChild(it)?.let { child -> contains(child, label) } == true }
        fun focused(label: String) = focus()?.let { contains(it, label) } == true
        fun nodeTitle(node: AccessibilityNodeInfo): String? {
                val pattern = Regex("Grid (?:Short )?(?:Movie|Series) [0-9]{4}")
                listOfNotNull(node.contentDescription, node.text).forEach { text ->
                    pattern.find(text)?.value?.let { return it }
                }
                for (i in 0 until node.childCount) node.getChild(i)?.let(::nodeTitle)?.let { return it }
                return null
        }
        fun title(): String = focus()?.let(::nodeTitle) ?: "none"
        fun present(label: String) = device.hasObject(By.desc(label)) || device.hasObject(By.text(label))
        fun awaitPresent(label: String) {
            val until = SystemClock.elapsedRealtime() + 8_000
            while (!present(label) && SystemClock.elapsedRealtime() < until) Thread.sleep(100)
            check(present(label)) { "Fixture card did not become visible" }
        }
        fun setupFocus(label: String) {
            val targetCard = Regex("(Grid (?:Short )?(?:Movie|Series)) ([0-9]{4})").matchEntire(label)
            fun find(node: AccessibilityNodeInfo, allowOtherCard: Boolean = false): AccessibilityNodeInfo? {
                if (!node.refresh()) return null
                for (i in 0 until node.childCount) node.getChild(i)?.let { find(it, allowOtherCard) }?.let { return it }
                return node.takeIf { it.isVisibleToUser && it.isFocusable && it.isClickable &&
                    (contains(it, label) || (allowOtherCard && targetCard != null &&
                        nodeTitle(it)?.startsWith(targetCard.groupValues[1] + " ") == true)) }
            }
            val root = instrumentation.uiAutomation.rootInActiveWindow ?: error("Setup window missing")
            val node = find(root) ?: find(root, allowOtherCard = true)
                ?: error("Setup focus target missing: $label")
            check(node.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            Thread.sleep(150)
            // Entering a focusRestorer group can restore another card. Normalize only the
            // unscored start using ordinary native arrows; never repair a scored page jump.
            var steps = 0
            while (!focused(label) && steps++ < 20) {
                val actualCard = Regex("(Grid (?:Short )?(?:Movie|Series)) ([0-9]{4})").matchEntire(title())
                if (targetCard == null || actualCard == null || actualCard.groupValues[1] != targetCard.groupValues[1]) break
                val current = actualCard.groupValues[2].toInt() - 1
                val target = targetCard.groupValues[2].toInt() - 1
                val code = when {
                    current / 5 > target / 5 -> KeyEvent.KEYCODE_DPAD_UP
                    current / 5 < target / 5 -> KeyEvent.KEYCODE_DPAD_DOWN
                    current % 5 > target % 5 -> KeyEvent.KEYCODE_DPAD_LEFT
                    else -> KeyEvent.KEYCODE_DPAD_RIGHT
                }
                device.pressKeyCode(code); Thread.sleep(150)
            }
            check(focused(label)) { "Setup focus did not settle" }
        }
        fun broadcast(action: String): String = device.executeShellCommand(
            "am broadcast --user 0 -a com.idealplayer.app.benchmark.$action " +
                "-n $TARGET_PACKAGE/com.idealplayer.app.benchmark.BenchmarkFixtureReceiver")
            .also { check("result=-1" in it) { "Grid fixture action failed" } }
        fun metrics(kind: String): List<Int> {
            val response = broadcast("GRID_METRICS_SNAPSHOT")
            val match = Regex("grid:([0-9]+):([0-9]+):([0-9]+):([0-9]+):([0-9]+):([0-9]+)")
                .find(response) ?: error("Grid metrics missing")
            return match.groupValues.drop(if (kind == "Movie") 1 else 4).take(3).map(String::toInt)
        }
        fun card(kind: String, number: Int, short: Boolean = false) =
            "Grid ${if (short) "Short " else ""}$kind ${number.toString().padStart(4, '0')}"
        fun observe(label: String, stage: String, from: String, code: Int) {
            val start = SystemClock.elapsedRealtime()
            val until = start + 1_500
            while (!focused(label) && SystemClock.elapsedRealtime() < until) Thread.sleep(50)
            val node = focus()
            val bounds = Rect().also { node?.getBoundsInScreen(it) }
            val visible = node?.isVisibleToUser == true &&
                Rect.intersects(bounds, Rect(0, 0, device.displayWidth, device.displayHeight))
            val item = JSONObject().put("stage", stage).put("from", from).put("keycode", code)
                .put("expected", label).put("actual", title()).put("focused_visible", visible)
                .put("focus_bounds", bounds.toShortString()).put("wait_ms", SystemClock.elapsedRealtime() - start)
            val pass = focused(label) && visible
            item.put("status", if (pass) "PASS" else "FAIL")
            samples.put(item)
            if (!pass) failures.put(item)
        }
        fun pressAndObserve(kind: String, expected: Int, code: Int, stage: String, short: Boolean = false) {
            val from = title()
            check(device.pressKeyCode(code))
            observe(card(kind, expected, short), stage, from, code)
        }
        fun category(kind: String, short: Boolean) {
            setupFocus(if (short) "Grid Short" else "Grid Alpha")
            device.pressDPadCenter()
            awaitPresent(card(kind, 1, short))
            Thread.sleep(200)
        }
        fun reset(kind: String) {
            category(kind, true); category(kind, false)
            setupFocus(card(kind, 1))
        }
        var stage = "setup"
        try {
            val media = instrumentation.context.assets.open("synthetic-playback-300s.mp4").use { it.readBytes() }
            SyntheticMediaServer(media).use { server ->
                device.forceStopTarget()
                val response = device.executeShellCommand("am broadcast --user 0 -a com.idealplayer.app.benchmark.GRID_SETUP " +
                    "-n $TARGET_PACKAGE/com.idealplayer.app.benchmark.BenchmarkFixtureReceiver --ei mediaPort ${server.port} --es engine EXOPLAYER")
                check("result=-1" in response && "seeded" in response)
                check("grid_started" in broadcast("GRID_METRICS_START"))
                device.startTargetAndWait()
                check(device.wait(Until.hasObject(By.pkg(TARGET_PACKAGE)), 20_000))
                Thread.sleep(2_000)
                val app = instrumentation.context.createPackageContext(TARGET_PACKAGE, 0)
                for (kind in listOf("Movie", "Series")) {
                    stage = "${kind}_navigation_setup"
                    val labels = listOf("tr", "en").map { language ->
                        val localized = app.createConfigurationContext(android.content.res.Configuration(app.resources.configuration).apply {
                            setLocale(java.util.Locale.forLanguageTag(language))
                        })
                        localized.getString(localized.resources.getIdentifier(
                            if (kind == "Movie") "nav_movies" else "nav_series", "string", TARGET_PACKAGE))
                    }
                    device.pressKeyCode(KeyEvent.KEYCODE_MENU); Thread.sleep(500)
                    val label = labels.firstOrNull { present(it) } ?: error("Drawer destination missing")
                    setupFocus(label); device.pressDPadCenter()
                    awaitPresent(card(kind, 1))
                    reset(kind)
                    val dimensions = metrics(kind)
                    check(dimensions[1] == 1_003 && dimensions[2] == 5)
                    val step = (dimensions[2] * 3).coerceAtLeast(10)
                    result.put("${kind.lowercase()}_jump_step", step)
                    val aliases = listOf(KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN,
                        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_PAGE_UP,
                        KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_REWIND)
                    for ((index, code) in aliases.withIndex()) {
                        stage = "${kind}_alias_$code"
                        reset(kind)
                        val positive = index < 3
                        if (!positive) {
                            device.pressKeyCode(KeyEvent.KEYCODE_PAGE_DOWN)
                            awaitPresent(card(kind, step + 1))
                            setupFocus(card(kind, step + 1))
                        }
                        val expected = if (positive) step + 1 else 1
                        pressAndObserve(kind, expected, code, stage)
                        pressAndObserve(kind, expected + 1, KeyEvent.KEYCODE_DPAD_RIGHT, "${stage}_next_right")
                        pressAndObserve(kind, expected + 6, KeyEvent.KEYCODE_DPAD_DOWN, "${stage}_next_down")
                    }
                    stage = "${kind}_partial_last_row"
                    category(kind, true); setupFocus(card(kind, 1, true))
                    pressAndObserve(kind, 16, KeyEvent.KEYCODE_PAGE_DOWN, stage, true)
                    pressAndObserve(kind, 17, KeyEvent.KEYCODE_DPAD_RIGHT, "${stage}_right", true)
                    pressAndObserve(kind, 17, KeyEvent.KEYCODE_CHANNEL_DOWN, "${stage}_clamp_last", true)
                    pressAndObserve(kind, 2, KeyEvent.KEYCODE_CHANNEL_UP, "${stage}_up", true)
                    pressAndObserve(kind, 1, KeyEvent.KEYCODE_PAGE_UP, "${stage}_clamp_first", true)

                    stage = "${kind}_rapid"
                    reset(kind)
                    repeat(3) { device.pressKeyCode(KeyEvent.KEYCODE_PAGE_DOWN) }
                    observe(card(kind, 46), stage, card(kind, 1), KeyEvent.KEYCODE_PAGE_DOWN)

                    if (failures.length() == 0) {
                        stage = "${kind}_deep_paging"
                        reset(kind)
                        var current = 1
                        var jumps = 0
                        while (current < 1_003 && jumps < 80) {
                            var sizes = metrics(kind)
                            if (current - 1 + step >= sizes[0] - 12 && sizes[0] < sizes[1]) {
                                val loaded = sizes[0]
                                val until = SystemClock.elapsedRealtime() + 5_000
                                while (sizes[0] <= loaded && SystemClock.elapsedRealtime() < until) {
                                    Thread.sleep(100); sizes = metrics(kind)
                                }
                                check(sizes[0] > loaded) { "Grid page append did not complete" }
                            }
                            val expected = (current - 1 + step).coerceAtMost(sizes[0] - 1) + 1
                            pressAndObserve(kind, expected, KeyEvent.KEYCODE_PAGE_DOWN, stage)
                            check(failures.length() == 0) { "Deep paging lost target focus" }
                            current = expected; jumps++
                        }
                        check(current == 1_003)
                        result.put("${kind.lowercase()}_deep_jumps", jumps)
                            .put("${kind.lowercase()}_deep_final", current)
                    } else result.put("${kind.lowercase()}_deep_paging", "SKIPPED after scored focus mismatch")
                    setupFocus("Grid Alpha") // Keep the next drawer setup independent of a scored focus loss.
                }
                result.put("mismatch_count", failures.length())
                check(failures.length() == 0) { "Scored grid focus mismatches: ${failures.length()}" }
                result.put("status", "PASS")
            }
        } catch (error: Throwable) {
            result.put("status", "FAIL").put("stage", stage).put("failure_type", error.javaClass.simpleName)
            device.dumpWindowHierarchy(File(output, "failure-window.xml"))
            throw error
        } finally {
            result.put("samples", samples).put("mismatches", failures)
            File(output, "result.json").writeText(result.toString(2))
            device.forceStopTarget()
        }
    }
}
