package com.idealplayer.app.benchmark

import android.os.SystemClock
import android.os.Trace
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

/** PERF-X diagnostics on real TV routes. No screenshots, provider data or rendering overrides. */
@RunWith(AndroidJUnit4::class)
class FrameDiagnosticsTest {
    @Test fun activeScreens() {
        check(TARGET_PACKAGE == "com.idealplayer.app.r5benchmark")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val tag = InstrumentationRegistry.getArguments().getString("measurementTag").orEmpty()
        require(tag.isEmpty() || tag.matches(Regex("[a-z0-9_]{1,40}")))
        val base = File(instrumentation.context.getExternalFilesDir(null), "frame-diagnostics")
        val output = (if (tag.isEmpty()) base else File(base, tag)).apply { mkdirs() }
        val result = JSONObject().put("scope", "API ${android.os.Build.VERSION.SDK_INT} TV ${android.os.Build.MODEL}; synthetic local data")
            .put("measurement_tag", tag)
        val mode = InstrumentationRegistry.getArguments().getString("traceMode") ?: "full"
        require(mode in setOf("none", "minimal", "full"))
        val allowedScenes = setOf("launcher", "home_horizontal", "home_vertical", "live_dpad", "categories",
            "movies_pages", "guide_dpad", "player_overlay_idle", "player_hidden_idle")
        val requested = InstrumentationRegistry.getArguments().getString("measurementScenes")
            ?.split(',')?.toSet() ?: allowedScenes
        require(requested.isNotEmpty() && allowedScenes.containsAll(requested))
        val prepareForShell = InstrumentationRegistry.getArguments().getString("prepareForShell") == "true"
        require(!prepareForShell || (mode == "none" && requested == setOf("live_dpad")))
        fun wants(vararg names: String) = names.any(requested::contains)
        result.put("trace_mode", mode).put("requested_scenes", JSONArray(requested.toList()))
        val cases = JSONArray()
        var shellSequence = 0
        fun shell(command: String): String {
            // UiAutomation runs argv directly; a script is required for stdin pipes/redirection.
            val script = File(output, "command-${shellSequence++}.sh")
            script.writeText("#!/system/bin/sh\n$command\n")
            return device.executeShellCommand("sh ${script.absolutePath}")
        }
        val app = instrumentation.context.createPackageContext(TARGET_PACKAGE, 0)
        val localized = listOf("tr", "en").map { language ->
            app.createConfigurationContext(android.content.res.Configuration(app.resources.configuration).apply {
                setLocale(java.util.Locale.forLanguageTag(language))
            })
        }
        fun labels(name: String) = localized.map {
            it.getString(it.resources.getIdentifier(name, "string", TARGET_PACKAGE))
        }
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
        fun texts(node: AccessibilityNodeInfo): List<String> =
            listOfNotNull(node.text?.toString(), node.contentDescription?.toString()) +
                (0 until node.childCount).flatMap { node.getChild(it)?.let(::texts).orEmpty() }
        fun focusText(): String = focus()?.let { texts(it).distinct().joinToString(" | ") } ?: "none"
        fun setupFocus(matches: (AccessibilityNodeInfo) -> Boolean) {
            fun find(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                if (!node.refresh()) return null
                for (i in 0 until node.childCount) node.getChild(i)?.let(::find)?.let { return it }
                return node.takeIf { it.isVisibleToUser && it.isFocusable && it.isClickable && matches(it) }
            }
            val node = instrumentation.uiAutomation.rootInActiveWindow?.let(::find) ?: error("Diagnostic setup focus missing")
            check(node.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
            Thread.sleep(300)
            check(focus() != null) { "Diagnostic setup did not receive input focus" }
        }
        fun setupFocus(label: String) = setupFocus { contains(it, label) }
        fun awaitText(text: String) {
            val deadline = SystemClock.elapsedRealtime() + 10_000
            while (!device.hasObject(By.textContains(text)) && !device.hasObject(By.descContains(text)) &&
                SystemClock.elapsedRealtime() < deadline) Thread.sleep(100)
            check(device.hasObject(By.textContains(text)) || device.hasObject(By.descContains(text))) {
                "Diagnostic route content missing"
            }
        }
        fun enter(destination: String) {
            device.pressKeyCode(KeyEvent.KEYCODE_MENU); Thread.sleep(500)
            val text = labels(destination).firstOrNull { device.hasObject(By.text(it)) || device.hasObject(By.desc(it)) }
                ?: error("Diagnostic drawer destination missing")
            setupFocus(text); device.pressDPadCenter(); Thread.sleep(1_000)
        }
        fun rawKey(code: Int) {
            val time = SystemClock.uptimeMillis()
            check(instrumentation.uiAutomation.injectInputEvent(KeyEvent(time, time, KeyEvent.ACTION_DOWN, code, 0), true))
            check(instrumentation.uiAutomation.injectInputEvent(KeyEvent(time, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0), true))
        }
        fun measure(name: String, packageName: String = TARGET_PACKAGE, idle: Boolean = false, action: (JSONArray) -> Unit) {
            check(name.matches(Regex("[a-z0-9_]+")))
            if (name !in requested) return
            Thread.sleep(2_000)
            val config = File(output, "$name.pbtxt")
            val atrace = if (mode == "full") """
                  atrace_categories: "gfx"
                  atrace_categories: "view"
                  atrace_categories: "wm"
                  atrace_categories: "am"
                  atrace_categories: "input"
                  atrace_apps: "$TARGET_PACKAGE"
                  atrace_apps: "com.idealplayer.app.benchmark"
            """.trimIndent() else ""
            config.writeText("""
                buffers { size_kb: 32768 fill_policy: RING_BUFFER }
                duration_ms: 60000
                write_into_file: true
                file_write_period_ms: 1000
                data_sources { config { name: "linux.ftrace" ftrace_config {
                  ftrace_events: "sched/sched_switch"
                  ftrace_events: "sched/sched_waking"
                  ftrace_events: "power/cpu_frequency"
                  ftrace_events: "power/cpu_idle"
                  $atrace
                } } }
                data_sources { config { name: "linux.process_stats" process_stats_config { scan_all_processes_on_start: true } } }
                data_sources { config { name: "android.surfaceflinger.frametimeline" } }
                data_sources { config { name: "gpu.renderstages" } }
                data_sources { config { name: "gpu.counters" } }
                flush_period_ms: 1000
            """.trimIndent())
            val key = if (tag.isEmpty()) "idealplayer_perfx_$name" else "idealplayer_perfx_${tag}_$name"
            val remote = "/data/misc/perfetto-traces/$key.perfetto-trace"
            // Read in the shell domain and stream the config; retain Perfetto CLI errors.
            val startTrace = if (mode != "none") shell("cat ${config.absolutePath} | perfetto --txt -c - -o $remote --detach=$key 2>&1") else "disabled control"
            File(output, "$name-trace-start.txt").writeText(startTrace)
            fun cpuSnapshot(): String = shell("""
                pid=${'$'}(pidof $packageName)
                if [ -n "${'$'}pid" ]; then
                  for task in /proc/${'$'}pid/task/[0-9]*; do
                    tid=${'$'}{task##*/}
                    name=${'$'}(cat "${'$'}task/comm" 2>/dev/null)
                    if [ "${'$'}tid" = "${'$'}pid" ] || [ "${'$'}name" = "RenderThread" ]; then
                      cat "${'$'}task/stat" 2>/dev/null
                    fi
                  done
                fi
            """.trimIndent())
            File(output, "$name-cpu-before.txt").writeText(cpuSnapshot())
            device.executeShellCommand("dumpsys gfxinfo $packageName reset")
            val observations = JSONArray()
            val startMono = System.nanoTime()
            val start = SystemClock.elapsedRealtimeNanos()
            val markerEnabled = Trace.isEnabled()
            Trace.beginSection("PERFX_$name")
            try { action(observations) } finally { Trace.endSection() }
            val end = SystemClock.elapsedRealtimeNanos()
            val endMono = System.nanoTime()
            File(output, "$name-cpu-after.txt").writeText(cpuSnapshot())
            File(output, "$name-gfx.txt").writeText(device.executeShellCommand("dumpsys gfxinfo $packageName framestats"))
            File(output, "$name-trace-stop.txt").writeText(if (mode != "none") shell("perfetto --attach=$key --stop 2>&1") else "disabled control")
            val traceBytes = if (mode != "none") shell("wc -c < $remote 2>/dev/null").trim().toLongOrNull() ?: 0L else 0L
            check(mode == "none" || traceBytes > 1_000) { "Perfetto trace was not captured" }
            cases.put(JSONObject().put("name", name).put("package", packageName).put("idle_control", idle)
                .put("start_elapsed_ns", start).put("end_elapsed_ns", end).put("elapsed_ms", (end - start) / 1_000_000)
                .put("start_monotonic_ns", startMono).put("end_monotonic_ns", endMono)
                .put("trace_mode", mode).put("trace_marker_enabled_at_start", markerEnabled)
                .put("trace_path", if (mode == "none") JSONObject.NULL else remote).put("trace_bytes", traceBytes)
                .put("focus_after", focusText()).put("observations", observations))
            File(output, "result.json").writeText(result.put("cases", cases).toString(2))
        }
        fun arrows(first: Int, second: Int, batch: Int = 10): (JSONArray) -> Unit = { observations ->
            val start = SystemClock.elapsedRealtime()
            repeat(80) { index ->
                rawKey(if ((index / batch) % 2 == 0) first else second)
                if (index % 10 == 0 || index % 10 == 9) observations.put(JSONObject().put("step", index + 1).put("focus", focusText()))
                val remaining = start + (index + 1) * 125 - SystemClock.elapsedRealtime()
                if (remaining > 0) Thread.sleep(remaining)
            }
            check(focus() != null) { "Active diagnostic navigation lost input focus" }
        }
        var stage = "capabilities"
        var leaveForShell = false
        try {
            File(output, "perfetto-query.txt").writeText(device.executeShellCommand("perfetto --query"))
            File(output, "perfetto-help.txt").writeText(shell("perfetto --help 2>&1"))
            val homeComponent = device.executeShellCommand(
                "cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME")
                .lineSequence().last { '/' in it }.trim()
            val launcher = homeComponent.substringBefore('/')
            check(launcher.matches(Regex("[a-zA-Z0-9_.]+")))
            result.put("launcher_package", launcher)
            device.forceStopTarget(); device.pressHome(); Thread.sleep(2_000)
            if (wants("launcher")) {
            stage = "launcher"
            measure("launcher", launcher, action = arrows(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_LEFT, 1))

            }

            val mediaBytes = instrumentation.context.assets.open("synthetic-playback-300s.mp4").use { it.readBytes() }
            SyntheticMediaServer(mediaBytes).use { media ->
                stage = "fixture"
                val response = device.executeShellCommand("am broadcast --user 0 -a com.idealplayer.app.benchmark.GRID_SETUP " +
                    "-n $TARGET_PACKAGE/com.idealplayer.app.benchmark.BenchmarkFixtureReceiver --ei mediaPort ${media.port} --es engine EXOPLAYER")
                check("result=-1" in response && "seeded" in response)
                device.startTargetAndWait(); Thread.sleep(3_000)
                if (wants("home_horizontal", "home_vertical")) {
                stage = "home"
                // Move down to the first visible media rail; only setup is allowed to use public focus.
                device.pressDPadDown(); Thread.sleep(250)
                setupFocus { node -> texts(node).any { Regex("Grid (?:Short )?Movie [0-9]{4}").containsMatchIn(it) } }
                // A focusRestorer group may retain the following rail during unscored setup.
                if (!Regex("Grid (?:Short )?Movie [0-9]{4}").containsMatchIn(focusText())) {
                    device.pressDPadUp(); Thread.sleep(250)
                }
                check(Regex("Grid (?:Short )?Movie [0-9]{4}").containsMatchIn(focusText()))
                measure("home_horizontal", action = arrows(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_LEFT))
                measure("home_vertical", action = arrows(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP, 3))

                }

                if (wants("live_dpad", "categories")) {
                stage = "live"
                enter("nav_live_tv"); awaitText(FIRST_CHANNEL_TITLE); setupFocus(FIRST_CHANNEL_TITLE)
                if (prepareForShell) {
                    check(focus()?.let { contains(it, FIRST_CHANNEL_TITLE) } == true)
                    leaveForShell = true
                    result.put("focus_before_shell", focusText())
                } else {
                    measure("live_dpad", action = arrows(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP))
                }
                if (wants("categories")) {
                stage = "categories"
                setupFocus("Benchmark Group 1"); device.pressDPadCenter(); Thread.sleep(500)
                measure("categories") { observations ->
                    val start = SystemClock.elapsedRealtime()
                    repeat(10) { index ->
                        rawKey(if (index % 2 == 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP)
                        rawKey(KeyEvent.KEYCODE_DPAD_CENTER)
                        val remaining = start + (index + 1) * 1_000 - SystemClock.elapsedRealtime()
                        if (remaining > 0) Thread.sleep(remaining)
                        observations.put(JSONObject().put("step", index + 1).put("focus", focusText()))
                    }
                }

                }
                }

                if (wants("movies_pages")) {
                stage = "movies"
                enter("nav_movies"); awaitText("Grid Movie 0001")
                setupFocus("Grid Alpha"); device.pressDPadCenter(); Thread.sleep(500)
                setupFocus("Grid Movie 0001")
                measure("movies_pages") { observations ->
                    val start = SystemClock.elapsedRealtime()
                    repeat(20) { index ->
                        rawKey(KeyEvent.KEYCODE_PAGE_DOWN)
                        val remaining = start + (index + 1) * 500 - SystemClock.elapsedRealtime()
                        if (remaining > 0) Thread.sleep(remaining)
                        observations.put(JSONObject().put("step", index + 1).put("focus", focusText()))
                    }
                    check(focus()?.let { contains(it, "Grid Movie 0301") } == true) { "20 page jumps did not reach expected focus" }
                }
                }
                if (wants("guide_dpad")) {
                stage = "guide"
                enter("tv_guide"); awaitText("Program")
                setupFocus { node -> texts(node).any { it.contains("Program") } }
                measure("guide_dpad", action = arrows(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP))

                }

                if (wants("player_overlay_idle", "player_hidden_idle")) {
                stage = "player"
                device.forceStopTarget(); device.installSyntheticFixture(media.port, "EXOPLAYER")
                device.startTargetAndWait(); Thread.sleep(2_000)
                enter("nav_live_tv"); awaitText(FIRST_CHANNEL_TITLE); setupFocus(FIRST_CHANNEL_TITLE)
                device.pressDPadCenter(); device.requireConfirmedPlayback()
                device.pressDPadCenter(); val playing = device.requireConfirmedPlayback()
                measure("player_overlay_idle", idle = true) { Thread.sleep(30_000) }
                device.pressBack(); Thread.sleep(500)
                measure("player_hidden_idle", idle = true) { Thread.sleep(30_000) }
                check(device.requireConfirmedPlayback().let { it.playing && it.requestId == playing.requestId }) {
                    "Player diagnostics changed playback identity or confirmation"
                }
                result.put("player_confirmed_same_request", true)
                }
                result.put("status", if (leaveForShell) "PREPARED_FOR_SHELL" else "PASS")
            }
        } catch (error: Throwable) {
            leaveForShell = false
            result.put("status", "FAIL").put("stage", stage).put("failure_type", error.javaClass.simpleName)
            device.dumpWindowHierarchy(File(output, "failure-window.xml"))
            throw error
        } finally {
            File(output, "result.json").writeText(result.put("cases", cases).toString(2))
            // Explicit setup-only mode lets the host measure native shell input after
            // UiAutomation disconnects. No active player is left behind.
            if (!leaveForShell) device.forceStopTarget()
        }
    }
}
