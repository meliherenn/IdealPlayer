package com.idealplayer.app.benchmark

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Text/trace only; emulator timings diagnose compilation and do not certify device performance. */
@RunWith(AndroidJUnit4::class)
class ProfileStartupBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()

    @Test fun withoutProfile() = measure(CompilationMode.None())
    @Test fun withRequiredProfile() = measure(CompilationMode.Partial(baselineProfileMode = BaselineProfileMode.Require))

    private fun measure(mode: CompilationMode) {
        check(TARGET_PACKAGE == "com.idealplayer.app.r5benchmark")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val bytes = instrumentation.context.assets.open("synthetic-playback-300s.mp4").use { it.readBytes() }
        SyntheticMediaServer(bytes).use { server ->
            device.forceStopTarget(); device.installProfileFixture(server.port)
            rule.measureRepeated(
                packageName = TARGET_PACKAGE, metrics = listOf(StartupTimingMetric()),
                compilationMode = mode, startupMode = StartupMode.COLD, iterations = 5,
                setupBlock = { pressHome() }
            ) { startActivityAndWait() }
        }
    }
}
