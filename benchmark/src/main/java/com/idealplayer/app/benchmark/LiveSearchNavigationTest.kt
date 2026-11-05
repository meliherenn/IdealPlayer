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
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith

/** Real screen, keyboard and D-pad regression, using only the isolated synthetic account. */
@RunWith(AndroidJUnit4::class)
class LiveSearchNavigationTest {
    @Test fun searchToChannels() {
        check(TARGET_PACKAGE == "com.idealplayer.app.r5benchmark")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val output = File(instrumentation.context.getExternalFilesDir(null), "live-search").apply { mkdirs() }
        val result = JSONObject().put("scope", "API 31 TV emulator, synthetic local media")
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
            fun current(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if (!node.refresh()) return null
                if (node.isFocused) return node
                for (i in 0 until node.childCount) node.getChild(i)?.let(::current)?.let { return it }
                return null
            }
            return instrumentation.uiAutomation.rootInActiveWindow?.let(::current)
        }
        fun focusLabel(): String {
            fun texts(node: AccessibilityNodeInfo): List<String> =
                listOfNotNull(node.text?.toString(), node.contentDescription?.toString()) +
                    (0 until node.childCount).flatMap { node.getChild(it)?.let(::texts).orEmpty() }
            return focus()?.let { texts(it).distinct().joinToString(" | ") } ?: "none"
        }
        fun awaitFocus(expected: String) {
            val deadline = SystemClock.elapsedRealtime() + 5_000
            while (SystemClock.elapsedRealtime() < deadline) {
                if (Regex(Regex.escape(expected) + "(?![0-9])").containsMatchIn(focusLabel())) return
                Thread.sleep(100)
            }
            error("Expected focus $expected; actual ${focusLabel()}")
        }
        fun awaitSearch() {
            val deadline = SystemClock.elapsedRealtime() + 5_000
            while (SystemClock.elapsedRealtime() < deadline) {
                if (focus()?.isEditable == true) return
                Thread.sleep(100)
            }
            error("Search field did not receive focus")
        }
        fun focusClearButton() {
            val clearLabels = labels("action_clear_search")
            fun containsLabel(node: AccessibilityNodeInfo): Boolean =
                node.contentDescription?.toString() in clearLabels ||
                    (0 until node.childCount).any { node.getChild(it)?.let(::containsLabel) == true }
            fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if (!node.refresh()) return null
                for (index in 0 until node.childCount) node.getChild(index)?.let(::find)?.let { return it }
                if (!node.isEditable && node.isFocusable && node.isClickable && containsLabel(node)) return node
                return null
            }
            // Public accessibility input focus selects the actual button without a touch click
            // or Tab. Its OK activation still travels through the native D-pad key pipeline.
            val clear = instrumentation.uiAutomation.rootInActiveWindow?.let(::find)
                ?: error("Focusable Clear button missing")
            check(clear.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            val deadline = SystemClock.elapsedRealtime() + 5_000
            while (SystemClock.elapsedRealtime() < deadline &&
                (focus()?.isEditable != false || clearLabels.none { focusLabel().contains(it) })) Thread.sleep(100)
            check(focus()?.isEditable == false && clearLabels.any { focusLabel().contains(it) }) {
                "Clear button did not receive input focus"
            }
            result.put("clear_button_focus_source", "AccessibilityNodeInfo.ACTION_FOCUS")
        }
        val imePackage = device.executeShellCommand("settings get secure default_input_method")
            .trim().substringBefore('/')
        var imeBackCount = 0
        fun closeIme() {
            Thread.sleep(1_000) // Focus and IME windows settle independently on API 31.
            if (device.hasObject(By.pkg(imePackage))) {
                imeBackCount++
                device.pressBack()
                check(device.wait(Until.gone(By.pkg(imePackage)), 5_000)) { "IME did not close" }
            }
            Thread.sleep(500) // IME input routing can outlive its accessibility window.
            if (device.hasObject(By.pkg(imePackage))) {
                result.put("ime_reopened_before_navigation", true)
                error("IME reopened before the navigation key")
            }
            awaitSearch()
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
                device.pressKeyCode(KeyEvent.KEYCODE_MENU)
                Thread.sleep(500)
                for (attempt in 0 until 6) {
                    if (labels("nav_live_tv").any { focusLabel().contains(it) }) break
                    device.pressDPadDown()
                    Thread.sleep(250)
                }
                check(labels("nav_live_tv").any { focusLabel().contains(it) }) { "Live drawer destination missing" }
                device.pressDPadCenter()
                Thread.sleep(1_000)
                check(device.wait(Until.hasObject(By.text(FIRST_CHANNEL_TITLE)), 10_000))

                stage = "search_down"
                device.pressDPadRight()
                awaitSearch()
                Thread.sleep(1_500)
                val initialImeVisible = device.hasObject(By.pkg(imePackage))
                result.put("initial_ime_visible", initialImeVisible)
                check(!initialImeVisible) { "Search focus automatically opened IME before DOWN" }
                result.put("initial_ime_back_count", imeBackCount)
                result.put("ime_closed_before_down", true)
                check(device.pressDPadDown())
                result.put("initial_down_sent", true)
                awaitFocus(FIRST_CHANNEL_TITLE)
                check(!device.hasObject(By.pkg(imePackage))) { "IME remained above the channel list" }
                result.put("search_down", "PASS").put("tab_events", 0)

                stage = "up_down_roundtrip"
                device.pressDPadUp()
                awaitSearch()
                closeIme()
                device.pressDPadCenter()
                check(device.wait(Until.hasObject(By.pkg(imePackage)), 5_000)) { "Search keyboard did not open" }
                device.pressDPadDown()
                Thread.sleep(300)
                check(device.hasObject(By.pkg(imePackage))) { "D-pad escaped the active IME" }
                check(device.hasObject(By.pkg(TARGET_PACKAGE).clazz("android.widget.EditText").focused(true)))
                result.put("ime_arrow_navigation", "PASS")
                closeIme()
                device.pressKeyCode(KeyEvent.KEYCODE_ENTER)
                check(device.wait(Until.hasObject(By.pkg(imePackage)), 5_000)) { "Enter did not open search input" }
                closeIme()
                result.put("keyboard_activation", "PASS")
                device.pressDPadDown()
                awaitFocus(FIRST_CHANNEL_TITLE)
                result.put("up_down_roundtrip", "PASS")

                stage = "page_navigation"
                device.pressKeyCode(KeyEvent.KEYCODE_PAGE_DOWN)
                awaitFocus("Benchmark Channel 11")
                device.pressDPadDown()
                awaitFocus("Benchmark Channel 12")

                stage = "retain_scroll"
                device.pressDPadLeft()
                for (attempt in 0 until 6) {
                    if (labels("category_all").any { focusLabel() == it }) break
                    device.pressDPadUp()
                    Thread.sleep(200)
                }
                check(labels("category_all").any { focusLabel() == it }) { "Category rail focus missing" }
                device.pressDPadRight()
                awaitSearch()
                closeIme()
                device.pressDPadDown()
                val deadline = SystemClock.elapsedRealtime() + 5_000
                var returned = 0
                while (SystemClock.elapsedRealtime() < deadline) {
                    returned = Regex("Benchmark Channel (\\d+)").find(focusLabel())?.groupValues?.get(1)?.toInt() ?: 0
                    if (returned in 8..12) break
                    Thread.sleep(100)
                }
                check(returned in 8..12) { "Search entry reset the scrolled viewport: $returned" }
                result.put("scroll_return_channel", returned)
                device.pressDPadDown()
                awaitFocus("Benchmark Channel ${(returned + 1).toString().padStart(2, '0')}")
                device.pressKeyCode(KeyEvent.KEYCODE_PAGE_UP)
                val remaining = (returned + 1 - 10).coerceAtLeast(1)
                awaitFocus("Benchmark Channel ${remaining.toString().padStart(2, '0')}")
                repeat(remaining - 1) { device.pressDPadUp(); Thread.sleep(150) }
                awaitFocus(FIRST_CHANNEL_TITLE)
                result.put("page_navigation", "PASS").put("retain_scroll", "PASS")

                stage = "query_filter"
                device.pressDPadUp()
                awaitSearch()
                closeIme()
                device.executeShellCommand("input text 12")
                check(device.wait(Until.hasObject(By.text("Benchmark Channel 12")), 10_000))
                device.pressDPadDown()
                awaitFocus("Benchmark Channel 12")
                result.put("query_filter", "PASS")

                stage = "empty_and_clear"
                device.pressDPadUp()
                awaitSearch()
                closeIme()
                device.pressKeyCode(KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON)
                device.executeShellCommand("input text no_matching_channel")
                check(labels("no_content").any { device.wait(Until.hasObject(By.text(it)), 5_000) })
                device.pressDPadDown()
                awaitSearch()
                focusClearButton()
                stage = "clear_button"
                device.pressDPadCenter()
                check(device.wait(Until.hasObject(By.text(FIRST_CHANNEL_TITLE)), 10_000))
                awaitSearch()
                check(!device.hasObject(By.pkg(imePackage))) { "Clear activated the keyboard" }
                result.put("clear_button", "PASS")
                device.pressDPadDown()
                awaitFocus(FIRST_CHANNEL_TITLE)
                result.put("empty_and_clear", "PASS")

                stage = "player_roundtrip"
                device.pressDPadCenter()
                device.requireConfirmedPlayback()
                Thread.sleep(1_000)
                device.pressDPadCenter()
                val playing = device.requireConfirmedPlayback()
                Thread.sleep(1_500)
                device.pressKeyCode(KeyEvent.KEYCODE_MEDIA_PAUSE)
                Thread.sleep(500)
                check(device.playbackStatus()?.playing == false)
                device.pressKeyCode(KeyEvent.KEYCODE_MEDIA_PLAY)
                Thread.sleep(500)
                check(device.requireConfirmedPlayback().requestId == playing.requestId)
                device.pressBack()
                Thread.sleep(500)
                device.pressBack()
                awaitFocus(FIRST_CHANNEL_TITLE)
                result.put("player_roundtrip", "PASS")

                stage = "inline_search_keeps_playback"
                Thread.sleep(1_000)
                val beforeSearch = device.requireConfirmedPlayback()
                device.pressDPadUp()
                awaitSearch()
                closeIme()
                device.pressDPadDown()
                awaitFocus(FIRST_CHANNEL_TITLE)
                val afterSearch = device.requireConfirmedPlayback()
                check(afterSearch.playing && afterSearch.requestId == beforeSearch.requestId) {
                    "Search navigation restarted or stopped inline playback"
                }
                result.put("inline_search_keeps_playback", "PASS").put("status", "PASS")
                result.put("total_ime_back_count", imeBackCount)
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
