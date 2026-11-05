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

/** Real components with synthetic revisions, plus real-route history/live counters; text only. */
@RunWith(AndroidJUnit4::class)
class ListIdentityDeviceTest {
    @Test fun listIdentityAndBoundedHistory() {
        check(TARGET_PACKAGE == "com.idealplayer.app.r5benchmark")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val output = File(instrumentation.context.getExternalFilesDir(null), "list-identity").apply { mkdirs() }
        val checks = JSONArray(); val observations = JSONArray(); val cases = JSONArray()
        var failed = 0; var fatal = 0; var current = "setup"
        val context = instrumentation.context.createPackageContext(TARGET_PACKAGE, 0)
        val localized = listOf("tr", "en").map { language ->
            context.createConfigurationContext(android.content.res.Configuration(context.resources.configuration).apply {
                setLocale(java.util.Locale.forLanguageTag(language))
            })
        }
        fun labels(name: String, vararg args: Any) = localized.map {
            it.getString(it.resources.getIdentifier(name, "string", TARGET_PACKAGE), *args)
        }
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
        fun visible(): Boolean {
            val node = focus() ?: return false
            val bounds = Rect().also(node::getBoundsInScreen)
            return node.isVisibleToUser && Rect.intersects(bounds, Rect(0, 0, device.displayWidth, device.displayHeight))
        }
        fun seek(wanted: List<String>, horizontal: Boolean) {
            repeat(20) {
                if (wanted.any { label().contains(it) } && visible()) return
                if (horizontal) device.pressDPadRight() else device.pressDPadDown()
                Thread.sleep(130)
            }
            check(wanted.any { label().contains(it) } && visible()) { "Component setup focus missing" }
        }
        fun status(): JSONObject = JSONObject(device.executeShellCommand(
            "cat /sdcard/Android/data/$TARGET_PACKAGE/files/list-identity.json"))
        fun command(revision: Int) {
            val response = device.executeShellCommand("am start -W --activity-single-top -n " +
                "$TARGET_PACKAGE/com.idealplayer.app.benchmark.ListIdentityMeasurementActivity --es case $current --ei revision $revision")
            check("Status: ok" in response)
            val deadline = SystemClock.elapsedRealtime() + 8_000
            while (SystemClock.elapsedRealtime() < deadline) {
                val value = runCatching { status() }.getOrNull()
                if (value?.optString("case") == current && value.optInt("revision") == revision) break
                Thread.sleep(80)
            }
            Thread.sleep(350)
            check(status().getString("case") == current && status().getInt("revision") == revision)
        }
        fun record(name: String): JSONObject = status().put("checkpoint", name)
            .put("native_focus", label()).put("visible", visible())
            .put("foreground_package", device.currentPackageName).also(observations::put)
        fun verify(name: String, pass: Boolean) {
            checks.put(JSONObject().put("case", current).put("name", name).put("pass", pass))
            if (!pass) failed++
        }
        fun click(expected: Int, name: String) {
            device.pressDPadCenter(); Thread.sleep(250)
            val observed = record(name)
            verify(name, observed.optInt("selected") == expected)
            if (observed.optInt("callbacks") == 0) device.dumpWindowHierarchy(File(output, "$current-$name.xml"))
        }
        fun scenario(name: String, body: () -> Unit) {
            current = name; val startFailures = failed
            try { body(); cases.put(JSONObject().put("name", name).put("complete", true).put("failed_checks", failed - startFailures)) }
            catch (error: Throwable) {
                fatal++; cases.put(JSONObject().put("name", name).put("complete", false).put("error_type", error.javaClass.simpleName))
                device.dumpWindowHierarchy(File(output, "$name-window.xml"))
            } finally { device.forceStopTarget() }
        }
        fun broadcast(action: String): String = device.executeShellCommand(
            "am broadcast --user 0 -a com.idealplayer.app.benchmark.$action -n " +
                "$TARGET_PACKAGE/com.idealplayer.app.benchmark.BenchmarkFixtureReceiver").also { check("result=-1" in it) }
        fun snapshot(name: String): JSONObject {
            check("composition_saved" in broadcast("COMPOSITION_SNAPSHOT"))
            return JSONObject(device.executeShellCommand("cat /sdcard/Android/data/$TARGET_PACKAGE/files/composition-metrics.json"))
                .also { File(output, "$name.json").writeText(it.toString(2)) }
        }
        fun navigate(resource: String) {
            device.pressKeyCode(KeyEvent.KEYCODE_MENU); Thread.sleep(350)
            repeat(20) { device.pressDPadUp(); Thread.sleep(50) }
            repeat(24) {
                if (labels(resource).any { label().contains(it) }) {
                    device.pressDPadCenter(); Thread.sleep(800); return
                }
                device.pressDPadDown(); Thread.sleep(100)
            }
            error("Synthetic route setup unavailable")
        }
        try {
            for (name in listOf("season", "quick", "audio", "subtitle", "quality")) scenario(name) {
                command(0)
                val wanted = when (name) {
                    "season" -> labels("season_format", 3)
                    "quick" -> listOf("Synthetic category 20")
                    else -> listOf("Synthetic $name 20")
                }
                seek(wanted, name == "season" || name == "quick")
                val initial = record("before-prepend")
                verify("initial-target", wanted.any { label().contains(it) } && visible())
                command(1); val inserted = record("after-prepend")
                verify("same-activity", initial.optInt("activity") == inserted.optInt("activity"))
                verify("prepend-keeps-focus", wanted.any { label().contains(it) } && visible())
                command(0); record("after-remove-inserted")
                verify("remove-keeps-focus", wanted.any { label().contains(it) } && visible())
                if (name == "quick") {
                    device.pressDPadRight(); Thread.sleep(180)
                    device.pressDPadRight(); Thread.sleep(180)
                    val browse = record("browse-before").getString("native_focus")
                    check(labels("action_browse_all").any { browse.contains(it) })
                    command(1)
                    record("browse-after-prepend")
                    verify("browse-prepend-keeps-focus", label() == browse && visible())
                    command(0)
                    record("browse-after-remove")
                    verify("browse-remove-keeps-focus", label() == browse && visible())
                }
                // In real settings, activation closes the section. Keep it last in a fresh
                // epoch so post-activation focus is not mistaken for list-update recovery.
                device.forceStopTarget(); command(0)
                seek(wanted, name == "season" || name == "quick")
                command(1); record("callback-after-prepend")
                click(if (name == "season") 3 else 20, "prepend-keeps-callback")
            }
            scenario("collision") {
                command(0); seek(labels("category_all"), horizontal = true)
                repeat(3) { device.pressDPadLeft(); Thread.sleep(120) }
                val first = Rect().also { focus()?.getBoundsInScreen(it) }
                device.pressDPadRight(); Thread.sleep(250)
                val second = Rect().also { focus()?.getBoundsInScreen(it) }
                verify("duplicate-label-separate-focus", second.left > first.left && visible())
                click(70, "category-named-all-selects-category")
            }
            for (name in listOf("aspect", "speed")) scenario(name) {
                command(0)
                device.pressDPadDown(); Thread.sleep(250)
                val initial = record("static-before")
                command(1); val after = record("static-after")
                verify("static-focus-unchanged", initial.getString("native_focus").isNotBlank() &&
                    initial.getString("native_focus") == after.getString("native_focus") && visible())
                click(if (name == "aspect") 100 else 50, "static-option-callback")
            }
            scenario("real-history-live") {
                val media = instrumentation.context.assets.open("synthetic-playback-300s.mp4").use { it.readBytes() }
                SyntheticMediaServer(media).use { server ->
                    val seed = device.executeShellCommand("am broadcast --user 0 -a com.idealplayer.app.benchmark.HOME_SETUP -n " +
                        "$TARGET_PACKAGE/com.idealplayer.app.benchmark.BenchmarkFixtureReceiver --ei mediaPort ${server.port} --es engine EXOPLAYER")
                    check("result=-1" in seed && "seeded" in seed)
                    check("composition_reset" in broadcast("COMPOSITION_RESET"))
                    device.startTargetAndWait(); Thread.sleep(3_000)
                    navigate("nav_continue_watching")
                    val initial = snapshot("history-initial")
                    verify("history-bounded-loaded", initial.optInt("history.filter.items") == 16 && initial.optInt("history.filter.runs") > 0)
                    // Public ACTION_FOCUS establishes only the dialog-launching setup button.
                    val clear = labels("action_clear_watch_history").firstNotNullOfOrNull {
                        device.wait(Until.findObject(By.text(it)), 2_000)
                    } ?: error("Synthetic clear button unavailable")
                    fun focusNode(node: AccessibilityNodeInfo): Boolean {
                        if (labels("action_clear_watch_history").any { texts(node).contains(it) } && node.isFocusable &&
                            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)) return true
                        for (i in 0 until node.childCount) if (node.getChild(i)?.let(::focusNode) == true) return true
                        return false
                    }
                    check(clear.isEnabled)
                    check(instrumentation.uiAutomation.rootInActiveWindow?.let(::focusNode) == true)
                    check("composition_reset" in broadcast("COMPOSITION_RESET"))
                    repeat(10) {
                        device.pressDPadCenter(); Thread.sleep(150); device.pressBack(); Thread.sleep(200)
                        verify("dialog-$it-return-focus", labels("action_clear_watch_history").any { label().contains(it) } && visible())
                    }
                    snapshot("history-dialogs")
                    check("composition_reset" in broadcast("COMPOSITION_RESET"))
                    navigate("nav_live_tv")
                    val live = snapshot("live-aliases")
                    verify("group-values-equal", live.optInt("live.groups.equal_values") == 1 && live.optInt("live.groups.count") > 0)
                    verify("channel-list-already-shared", live.optInt("live.channels.same_reference") == 1)
                    // This diagnoses the redundant group allocation; a baseline failure is retained.
                    verify("group-list-shared", live.optInt("live.groups.same_reference") == 1)
                }
            }
        } finally {
            File(output, "result.json").writeText(JSONObject().put("scope", "API31 TV; real component fixtures and real history/live routes")
                .put("status", if (failed == 0 && fatal == 0) "PASS" else "FAIL")
                .put("measurement_complete", fatal == 0 && cases.length() == 9).put("failed_checks", failed).put("fatal_cases", fatal)
                .put("checks", checks).put("observations", observations).put("cases", cases).toString(2))
            device.forceStopTarget()
        }
        check(failed == 0 && fatal == 0) { "List identity failures: $failed; incomplete cases: $fatal" }
    }
}
