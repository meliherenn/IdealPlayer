package com.idealplayer.app.benchmark

import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.json.JSONArray
import org.json.JSONObject

/** Shared by functional auditing and profile collection; only isolated synthetic content. */
internal class AuditTvJourney(private val device: UiDevice) {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.context.createPackageContext(TARGET_PACKAGE, 0)
    private val contexts = listOf("tr", "en").map { language ->
        app.createConfigurationContext(android.content.res.Configuration(app.resources.configuration).apply {
            setLocale(java.util.Locale.forLanguageTag(language))
        })
    }
    private val checks = JSONArray()
    private val observations = JSONArray()
    private val cases = JSONArray()
    private var current = "setup"
    private var failed = 0
    private var fatal = 0
    private val imePackage = device.executeShellCommand("settings get secure default_input_method").trim().substringBefore('/')

    fun labels(name: String) = contexts.map { it.getString(it.resources.getIdentifier(name, "string", TARGET_PACKAGE)) }
    private fun texts(node: AccessibilityNodeInfo): List<String> {
        if (!node.refresh()) return emptyList()
        return listOfNotNull(node.text?.toString(), node.contentDescription?.toString()) +
            (0 until node.childCount).flatMap { node.getChild(it)?.let(::texts).orEmpty() }
    }
    private fun focus(): AccessibilityNodeInfo? {
        fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (!node.refresh()) return null
            if (node.isFocused) return node
            for (i in 0 until node.childCount) node.getChild(i)?.let(::find)?.let { return it }
            return null
        }
        return instrumentation.uiAutomation.rootInActiveWindow?.let(::find)
    }
    private fun label() = focus()?.let { texts(it).joinToString(" | ") }.orEmpty()
    private fun visible(): Boolean {
        val node = focus() ?: return false
        val bounds = Rect().also(node::getBoundsInScreen)
        return node.isVisibleToUser && Rect.intersects(bounds, Rect(0, 0, device.displayWidth, device.displayHeight))
    }
    private fun setupFocus(wanted: List<String>, contains: Boolean = false) {
        fun find(node: AccessibilityNodeInfo): Boolean {
            if (!node.refresh()) return false
            for (i in 0 until node.childCount) if (node.getChild(i)?.let(::find) == true) return true
            return node.isFocusable && wanted.any { target -> texts(node).any { it == target || (contains && it.contains(target)) } } &&
                node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        }
        check(instrumentation.uiAutomation.rootInActiveWindow?.let(::find) == true) { "Synthetic setup target missing" }
        Thread.sleep(200)
    }
    private fun verify(name: String, pass: Boolean) {
        checks.put(JSONObject().put("case", current).put("name", name).put("pass", pass))
        if (!pass) failed++
    }
    private fun record(name: String) {
        observations.put(JSONObject().put("case", current).put("checkpoint", name)
            .put("focus", label()).put("editable", focus()?.isEditable == true).put("visible", visible())
            .put("ime_window_visible", device.hasObject(By.pkg(imePackage))))
    }
    private fun await(timeout: Long = 8_000, condition: () -> Boolean): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeout
        while (!condition() && SystemClock.elapsedRealtime() < deadline) Thread.sleep(100)
        return condition()
    }
    private fun navigate(resource: String) {
        device.pressKeyCode(KeyEvent.KEYCODE_MENU); Thread.sleep(350)
        // Route entry is setup, not a scored drawer test. A public focus action avoids
        // racing Home's initial focus while the new Activity is still settling.
        check(await {
            runCatching {
                setupFocus(labels(resource))
                labels(resource).any { label().contains(it) }
            }.getOrDefault(false)
        }) { "Synthetic route setup unavailable" }
        device.pressDPadCenter(); Thread.sleep(800)
    }
    private fun movieActions() = labels("action_play") + labels("action_resume")
    private fun playing(): BenchmarkPlaybackStatus? {
        var latest: BenchmarkPlaybackStatus? = null
        await(15_000) { latest = device.playbackStatus(); latest?.let { it.confirmed && it.playing } == true }
        return latest?.takeIf { it.confirmed && it.playing }
    }
    private fun roundtripPlayer() {
        val initial = playing()
        verify("play-confirmed", initial != null)
        if (initial != null) {
            device.pressKeyCode(KeyEvent.KEYCODE_MEDIA_PAUSE)
            verify("pause-same-request", await { device.playbackStatus()?.let { !it.playing && it.requestId == initial.requestId } == true })
            device.pressKeyCode(KeyEvent.KEYCODE_MEDIA_PLAY)
            verify("resume-same-request", await { device.playbackStatus()?.let { it.playing && it.confirmed && it.requestId == initial.requestId } == true })
            val position = device.playbackStatus()?.positionMs ?: 0L
            device.pressKeyCode(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)
            verify("seek-same-request", await { device.playbackStatus()?.let {
                it.confirmed && it.requestId == initial.requestId && it.positionMs >= position + 5_000L
            } == true })
            device.pressKeyCode(KeyEvent.KEYCODE_MENU); Thread.sleep(400)
            verify("settings-visible-focus", visible())
            device.pressDPadDown(); Thread.sleep(180); verify("settings-down-visible", visible())
            device.pressDPadUp(); Thread.sleep(180); verify("settings-up-visible", visible())
            device.pressBack(); Thread.sleep(300)
            verify("settings-back-same-request", device.playbackStatus()?.let { it.playing && it.requestId == initial.requestId } == true)
            device.pressBack(); Thread.sleep(400); device.pressBack(); Thread.sleep(800)
            verify("detail-return-releases", device.waitForPlaybackReleased(10_000, requireEngineRelease = false))
        }
    }

    fun run(onlyCase: String? = null, restartTarget: Boolean = true): JSONObject {
        check(TARGET_PACKAGE == "com.idealplayer.app.r5benchmark")
        fun scenario(name: String, block: () -> Unit) {
            if (onlyCase != null && onlyCase != name) return
            current = name
            try {
                if (restartTarget) device.forceStopTarget()
                device.startTargetAndWait(); Thread.sleep(2_000)
                block(); cases.put(JSONObject().put("name", name).put("complete", true))
            } catch (error: Throwable) {
                fatal++; record("failure")
                runCatching {
                    val directory = java.io.File(instrumentation.context.getExternalFilesDir(null), "audit-tv").apply { mkdirs() }
                    device.dumpWindowHierarchy(java.io.File(directory, "$name-failure.xml"))
                }
                cases.put(JSONObject().put("name", name).put("complete", false).put("error_type", error.javaClass.simpleName))
            } finally { if (restartTarget) device.forceStopTarget() }
        }
        if (onlyCase == "live-profile") scenario("live-profile") {
            navigate("nav_live_tv")
            check(device.wait(Until.hasObject(By.text(FIRST_CHANNEL_TITLE)), 8_000))
            setupFocus(listOf(FIRST_CHANNEL_TITLE))
            device.pressKeyCode(KeyEvent.KEYCODE_PAGE_DOWN); Thread.sleep(400)
            verify("live-page-down-visible", visible())
            device.pressKeyCode(KeyEvent.KEYCODE_PAGE_UP); Thread.sleep(400)
            verify("live-page-roundtrip", label().contains(FIRST_CHANNEL_TITLE) && visible())
            device.pressDPadCenter()
            val initial = playing()
            verify("live-inline-confirmed", initial != null)
            if (initial != null) {
                device.pressDPadDown(); Thread.sleep(200)
                verify("live-focus-keeps-request", device.playbackStatus()?.let { it.playing && it.requestId == initial.requestId } == true)
                device.pressDPadRight(); Thread.sleep(400); device.pressDPadCenter()
                verify("live-fullscreen", await {
                    !device.hasObject(By.clazz("android.widget.EditText")) &&
                        device.playbackStatus()?.let { it.confirmed && it.requestId == initial.requestId } == true
                })
                repeat(2) {
                    if (!device.hasObject(By.clazz("android.widget.EditText"))) { device.pressBack(); Thread.sleep(500) }
                }
                verify("live-return-same-request", await {
                    device.hasObject(By.clazz("android.widget.EditText")) &&
                        device.playbackStatus()?.let { it.playing && it.confirmed && it.requestId == initial.requestId } == true
                })
            }
        }
        scenario("guide") {
            navigate("tv_guide")
            check(device.wait(Until.hasObject(By.text(FIRST_CHANNEL_TITLE)), 8_000))
            setupFocus(listOf(FIRST_CHANNEL_TITLE)); record("guide-channel-setup")
            repeat(3) { device.pressDPadDown(); Thread.sleep(160); verify("guide-down-$it-visible", visible()) }
            repeat(3) { device.pressDPadUp(); Thread.sleep(160); verify("guide-up-$it-visible", visible()) }
            record("guide-roundtrip")
            verify("guide-row-roundtrip", label().contains(FIRST_CHANNEL_TITLE))
            device.pressDPadCenter(); verify("guide-live-confirmed", playing() != null)
        }
        scenario("search") {
            navigate("nav_search")
            val field = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 8_000)
                ?: error("Search editor missing")
            field.text = "Grid Movie 0001"
            check(await { device.hasObject(By.desc("Grid Movie 0001")) })
            // IME windows and input routing settle independently on Android TV.
            Thread.sleep(1_000)
            record("search-ime-before-close")
            if (device.hasObject(By.pkg(imePackage))) {
                device.pressDPadDown(); Thread.sleep(200)
                verify("search-ime-down-keeps-keyboard", device.hasObject(By.pkg(imePackage)))
                verify("search-ime-down-keeps-query", field.text == "Grid Movie 0001")
            }
            if (device.hasObject(By.pkg(imePackage))) {
                device.pressBack()
                check(device.wait(Until.gone(By.pkg(imePackage)), 5_000))
            }
            Thread.sleep(500)
            verify("search-ime-closed", !device.hasObject(By.pkg(imePackage)))
            verify("search-editor-start", focus()?.isEditable == true)
            record("search-before-down")
            device.pressDPadDown(); Thread.sleep(250); record("search-after-down")
            val leftEditor = focus()?.isEditable == false && visible()
            verify("search-down-leaves-editor", leftEditor)
            if (leftEditor) {
                fun resultFocused() = focus()?.isEditable == false &&
                    Regex("Grid Movie [0-9]{4}").containsMatchIn(label()) && visible()
                repeat(4) {
                    if (!resultFocused()) { device.pressDPadDown(); Thread.sleep(180) }
                }
                record("search-result-before-left")
                // Geometry can enter the grid in its middle column. Navigate within the
                // row with native LEFT, rather than assuming DOWN selects the first card.
                if (resultFocused()) repeat(5) {
                    if (!label().contains("Grid Movie 0001")) { device.pressDPadLeft(); Thread.sleep(180) }
                }
                record("search-target-before-OK")
            }
            val reached = focus()?.isEditable == false && label().contains("Grid Movie 0001") && visible()
            verify("search-result-native-focus", reached)
            val opened = if (reached) {
                device.pressDPadCenter()
                movieActions().any { device.wait(Until.hasObject(By.text(it)), 3_000) }
            } else false
            verify("search-opens-detail", opened)
            if (opened) {
                device.pressBack(); Thread.sleep(800)
                val returned = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5_000)
                verify("search-detail-back-query", returned?.text == "Grid Movie 0001")
                Thread.sleep(1_000)
                if (device.hasObject(By.pkg(imePackage))) {
                    device.pressBack(); check(device.wait(Until.gone(By.pkg(imePackage)), 5_000))
                }
                setupFocus(labels("action_clear_search")); device.pressDPadCenter()
                verify("search-clear", await {
                    device.findObject(By.clazz("android.widget.EditText"))?.text.isNullOrEmpty()
                })
            } else {
                verify("search-detail-back-query", false); verify("search-clear", false)
            }
        }
        scenario("movie-detail") {
            navigate("nav_movies")
            check(device.wait(Until.hasObject(By.text("Grid Movie 0001")), 8_000))
            setupFocus(listOf("Grid Movie 0001"))
            repeat(2) { device.pressKeyCode(KeyEvent.KEYCODE_PAGE_DOWN); Thread.sleep(300); verify("movie-page-down-$it", visible()) }
            repeat(2) { device.pressKeyCode(KeyEvent.KEYCODE_PAGE_UP); Thread.sleep(300); verify("movie-page-up-$it", visible()) }
            verify("movie-page-roundtrip", label().contains("Grid Movie 0001"))
            device.pressDPadCenter()
            check(movieActions().any { device.wait(Until.hasObject(By.text(it)), 3_000) })
            record("detail-initial")
            setupFocus(movieActions()); device.pressDPadCenter(); roundtripPlayer()
        }
        scenario("series-detail") {
            navigate("nav_series")
            check(device.wait(Until.hasObject(By.text("Grid Series 0001")), 8_000))
            setupFocus(listOf("Grid Series 0001")); device.pressDPadCenter()
            check(device.wait(Until.hasObject(By.textContains("Synthetic episode")), 8_000))
            val seasons = contexts.map { it.getString(it.resources.getIdentifier("season_format", "string", TARGET_PACKAGE), 2) }
            setupFocus(seasons); device.pressDPadCenter()
            verify("season-two-content", device.wait(Until.hasObject(By.textContains("Synthetic episode 3")), 8_000))
            setupFocus(listOf("Synthetic episode 3"), contains = true); record("episode-setup")
            device.pressDPadCenter(); roundtripPlayer()
        }
        return JSONObject().put("scope", "API TV; real Guide/Search/Detail routes, synthetic content/local Exo")
            .put("status", if (failed == 0 && fatal == 0) "PASS" else "FAIL")
            .put("measurement_complete", fatal == 0 && cases.length() == if (onlyCase == null) 4 else 1)
            .put("failed_checks", failed).put("fatal_cases", fatal).put("checks", checks)
            .put("observations", observations).put("cases", cases)
    }
}

internal fun UiDevice.installProfileFixture(port: Int) {
    check(TARGET_PACKAGE == "com.idealplayer.app.r5benchmark")
    val result = executeShellCommand("am broadcast --user 0 -a com.idealplayer.app.benchmark.PROFILE_SETUP -n " +
        "$TARGET_PACKAGE/com.idealplayer.app.benchmark.BenchmarkFixtureReceiver --ei mediaPort $port --es engine EXOPLAYER")
    check("result=-1" in result && "seeded" in result) { "Profile fixture setup failed" }
}
