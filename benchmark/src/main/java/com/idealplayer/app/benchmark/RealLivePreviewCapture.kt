package com.idealplayer.app.benchmark

import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Opt-in capture against the foreground test app's existing user source. No fixture setup. */
@RunWith(AndroidJUnit4::class)
class RealLivePreviewCapture {
    @Test fun capture() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("An authorized saved-source run is required", args.getString("allowSavedSource") == "true")
        check(TARGET_PACKAGE == "com.idealplayer.app.r5benchmark")
        val label = args.getString("captureLabel").orEmpty()
        require(label.matches(Regex("[a-z0-9_]{1,40}")))
        val mode = args.getString("captureMode") ?: "navigation"
        require(mode == "navigation" || mode == "fullscreen")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        check(device.currentPackageName == TARGET_PACKAGE) { "Saved-source test app is not foreground" }
        val output = File(instrumentation.context.getExternalFilesDir(null), "real-live-preview/$label").apply { mkdirs() }
        val cpuScript = File(output, "cpu.sh").apply {
            writeText("""
                pid=${'$'}(pidof $TARGET_PACKAGE)
                [ -n "${'$'}pid" ] || exit 1
                cat /proc/${'$'}pid/task/${'$'}pid/stat
                for task in /proc/${'$'}pid/task/[0-9]*; do
                    read -r name < "${'$'}task/comm" || continue
                    if [ "${'$'}name" = RenderThread ]; then cat "${'$'}task/stat"; break; fi
                done
            """.trimIndent())
        }

        fun snapshot() = device.executeShellCommand("sh ${cpuScript.absolutePath}")
        fun inject(code: Int) {
            val down = SystemClock.uptimeMillis()
            val automation = instrumentation.uiAutomation
            check(automation.injectInputEvent(KeyEvent(down, down, KeyEvent.ACTION_DOWN, code, 0), true))
            check(automation.injectInputEvent(KeyEvent(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0), true))
        }

        val before = checkNotNull(device.playbackStatus())
        File(output, "cpu-before.txt").writeText(snapshot())
        device.executeShellCommand("dumpsys gfxinfo $TARGET_PACKAGE reset")
        val events = JSONArray()
        val monoStart = System.nanoTime()
        val elapsedStart = SystemClock.elapsedRealtimeNanos()
        val paceStart = SystemClock.uptimeMillis()
        if (mode == "navigation") {
            repeat(31) { index ->
                val wait = paceStart + index * 300L - SystemClock.uptimeMillis()
                if (wait > 0) Thread.sleep(wait)
                events.put(SystemClock.elapsedRealtimeNanos())
                val code = if ((index / 8) % 2 == 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP
                inject(code)
            }
            val remaining = paceStart + 31 * 300L - SystemClock.uptimeMillis()
            if (remaining > 0) Thread.sleep(remaining)
        } else {
            events.put(SystemClock.elapsedRealtimeNanos())
            inject(KeyEvent.KEYCODE_DPAD_CENTER)
            Thread.sleep(4_000)
        }
        val elapsedEnd = SystemClock.elapsedRealtimeNanos()
        val monoEnd = System.nanoTime()
        File(output, "cpu-after.txt").writeText(snapshot())
        File(output, "gfx.txt").writeText(device.executeShellCommand("dumpsys gfxinfo $TARGET_PACKAGE framestats"))
        val after = checkNotNull(device.playbackStatus())
        File(output, "result.json").writeText(JSONObject()
            .put("mode", mode).put("start_elapsed_ns", elapsedStart).put("end_elapsed_ns", elapsedEnd)
            .put("start_monotonic_ns", monoStart).put("end_monotonic_ns", monoEnd)
            .put("key_times_ns", events).put("before", before.numericState()).put("after", after.numericState())
            .toString(2))
    }

    private fun BenchmarkPlaybackStatus.numericState() = JSONObject()
        .put("request", requestId).put("position_ms", positionMs)
        .put("confirmed", confirmed).put("playing", playing).put("engine", engineName)
}
