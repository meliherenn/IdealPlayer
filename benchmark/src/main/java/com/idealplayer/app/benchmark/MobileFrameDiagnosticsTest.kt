package com.idealplayer.app.benchmark

import android.os.SystemClock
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

/** Physical or emulator phone rendering diagnostics; never changes display/user settings. */
@RunWith(AndroidJUnit4::class)
class MobileFrameDiagnosticsTest {
    @Test fun homeAndCatalogFrames() {
        check(TARGET_PACKAGE == "com.idealplayer.app.r5benchmark")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        check(device.isMobileProfile())
        val tag = InstrumentationRegistry.getArguments().getString("measurementTag").orEmpty()
        require(tag.matches(Regex("[a-z0-9_]{1,40}")))
        val output = File(instrumentation.context.getExternalFilesDir(null), "mobile-frame-diagnostics/$tag").apply { mkdirs() }
        val cases = JSONArray()
        val result = JSONObject().put("scope", "API ${android.os.Build.VERSION.SDK_INT} phone ${android.os.Build.MODEL}; synthetic local data")
            .put("measurement_tag", tag).put("cases", cases)
        var sequence = 0
        fun shell(command: String): String {
            val script = File(output, "command-${sequence++}.sh")
            script.writeText("#!/system/bin/sh\n$command\n")
            return device.executeShellCommand("sh ${script.absolutePath}")
        }
        fun capture(name: String, idle: Boolean = false, block: () -> Unit) {
            Thread.sleep(2_000)
            check(device.hasObject(By.pkg(TARGET_PACKAGE))) { "Diagnostic target is not visible" }
            val key = "idealplayer_mobile_${tag}_$name"
            val remote = "/data/misc/perfetto-traces/$key.perfetto-trace"
            val config = File(output, "$name.pbtxt")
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
                  atrace_categories: "gfx"
                  atrace_categories: "view"
                  atrace_categories: "wm"
                  atrace_categories: "am"
                  atrace_apps: "$TARGET_PACKAGE"
                } } }
                data_sources { config { name: "linux.process_stats" process_stats_config { scan_all_processes_on_start: true } } }
                data_sources { config { name: "android.surfaceflinger.frametimeline" } }
                data_sources { config { name: "gpu.renderstages" } }
                data_sources { config { name: "gpu.counters" } }
                flush_period_ms: 1000
            """.trimIndent())
            File(output, "$name-trace-start.txt").writeText(shell("cat ${config.absolutePath} | perfetto --txt -c - -o $remote --detach=$key 2>&1"))
            device.executeShellCommand("dumpsys gfxinfo $TARGET_PACKAGE reset")
            val start = SystemClock.elapsedRealtimeNanos()
            block()
            val end = SystemClock.elapsedRealtimeNanos()
            File(output, "$name-gfx.txt").writeText(device.executeShellCommand("dumpsys gfxinfo $TARGET_PACKAGE framestats"))
            File(output, "$name-trace-stop.txt").writeText(shell("perfetto --attach=$key --stop 2>&1"))
            val bytes = shell("wc -c < $remote 2>/dev/null").trim().toLongOrNull() ?: 0L
            check(bytes > 1_000) { "Physical trace capture failed" }
            cases.put(JSONObject().put("name", name).put("package", TARGET_PACKAGE).put("idle_control", idle)
                .put("start_elapsed_ns", start).put("end_elapsed_ns", end).put("elapsed_ms", (end-start)/1_000_000)
                .put("trace_path", remote).put("trace_bytes", bytes).put("observations", JSONArray()))
            File(output, "result.json").writeText(result.toString(2))
        }
        fun scroll() {
            repeat(12) { index ->
                val down = (index / 3) % 2 == 0
                val x = device.displayWidth / 2
                val low = (device.displayHeight * 0.78).toInt()
                val high = (device.displayHeight * 0.30).toInt()
                device.swipe(x, if (down) low else high, x, if (down) high else low, 24)
                Thread.sleep(400)
            }
        }
        try {
            val media = instrumentation.context.assets.open("synthetic-playback-300s.mp4").use { it.readBytes() }
            SyntheticMediaServer(media).use { server ->
                device.forceStopTarget(); device.installProfileFixture(server.port)
                device.forceStopTarget(); device.startTargetAndWait()
                check(device.wait(Until.hasObject(By.pkg(TARGET_PACKAGE)), 10_000))
                Thread.sleep(2_000)
                capture("home_scroll", block = ::scroll)
                device.forceStopTarget(); device.startTargetAndWait(); Thread.sleep(2_000)
                val app = instrumentation.context.createPackageContext(TARGET_PACKAGE, 0)
                val labels = listOf("tr", "en").map { language ->
                    val ctx = app.createConfigurationContext(android.content.res.Configuration(app.resources.configuration).apply {
                        setLocale(java.util.Locale.forLanguageTag(language))
                    })
                    ctx.getString(ctx.resources.getIdentifier("nav_movies", "string", TARGET_PACKAGE))
                }
                val movieTab = labels.firstNotNullOfOrNull { label ->
                    device.findObject(By.text(label)) ?: device.findObject(By.desc(label))
                } ?: error("Movies tab missing")
                var action = movieTab
                while (!action.isClickable) action = action.parent ?: error("Movies action missing")
                val bounds = action.visibleBounds
                device.executeShellCommand("input touchscreen tap ${bounds.centerX()} ${bounds.centerY()}")
                check(device.wait(Until.hasObject(By.desc("Grid Movie 0001")), 10_000) || device.hasObject(By.text("Grid Movie 0001")))
                capture("movies_scroll", block = ::scroll)
                capture("catalog_idle", idle = true) { Thread.sleep(15_000) }
            }
            result.put("status", "PASS")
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
