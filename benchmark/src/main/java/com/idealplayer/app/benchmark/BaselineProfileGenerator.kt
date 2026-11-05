package com.idealplayer.app.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.Assume.assumeTrue

@RunWith(AndroidJUnit4::class)
@LargeTest
class BaselineProfileGenerator {
    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun fixtureStartup() {
        assumeTrue("Synthetic profiles require the isolated target", TARGET_PACKAGE == "com.idealplayer.app.r5benchmark")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val bytes = instrumentation.context.assets.open("synthetic-playback-300s.mp4").use { it.readBytes() }
        SyntheticMediaServer(bytes).use { server ->
            device.forceStopTarget(); device.installProfileFixture(server.port)
            baselineProfileRule.collect(
                packageName = TARGET_PACKAGE, includeInStartupProfile = true,
                maxIterations = 3, stableIterations = 2,
                filterPredicate = { !it.contains("Lcom/idealplayer/app/benchmark/") }
            ) {
                pressHome(); startActivityAndWait(); device.waitForIdle()
            }
        }
    }

    @Test fun liveProfile() = collectTvJourney("live-profile")
    @Test fun guideProfile() = collectTvJourney("guide")
    @Test fun searchProfile() = collectTvJourney("search")
    @Test fun movieProfile() = collectTvJourney("movie-detail")
    @Test fun seriesProfile() = collectTvJourney("series-detail")

    private fun collectTvJourney(name: String) {
        assumeTrue("Synthetic profiles require the isolated target", TARGET_PACKAGE == "com.idealplayer.app.r5benchmark")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val bytes = instrumentation.context.assets.open("synthetic-playback-300s.mp4").use { it.readBytes() }
        SyntheticMediaServer(bytes).use { server ->
            device.forceStopTarget(); device.installProfileFixture(server.port)
            var iteration = 0
            baselineProfileRule.collect(
                packageName = TARGET_PACKAGE, includeInStartupProfile = false,
                maxIterations = 3, stableIterations = 2,
                filterPredicate = { !it.contains("Lcom/idealplayer/app/benchmark/") }
            ) {
                // Keep the process alive until the rule flushes its ART profile.
                val result = AuditTvJourney(device).run(onlyCase = name, restartTarget = false)
                val output = java.io.File(instrumentation.context.getExternalFilesDir(null), "profile-audit").apply { mkdirs() }
                java.io.File(output, "$name-${++iteration}.json").writeText(result.toString(2))
                check(result.getString("status") == "PASS") { "Profile journey failed its functional contracts" }
            }
        }
    }

    @Test
    fun launcherStartup() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        baselineProfileRule.collect(
            packageName = TARGET_PACKAGE,
            includeInStartupProfile = true
        ) {
            pressHome()
            startActivityAndWait()
            device.waitForIdle()
        }
    }

    @Test
    fun tvFocusJourneys() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        baselineProfileRule.collect(
            packageName = TARGET_PACKAGE,
            includeInStartupProfile = false
        ) {
            pressHome()
            startActivityAndWait()
            device.waitForIdle()

            // Cover a deterministic 10-foot focus journey. Resetting to the left edge keeps
            // the journey useful both for the two-card first-run state and for populated Home
            // rails, without relying on provider data or synthetic production records.
            repeat(12) { device.pressDPadLeft() }
            device.waitForIdle()
            repeat(8) {
                device.pressDPadRight()
                device.waitForIdle()
                device.pressDPadLeft()
                device.waitForIdle()
            }
            device.pressBack()
            device.waitForIdle()
        }
    }
}

internal val TARGET_PACKAGE: String
    get() = androidx.test.platform.app.InstrumentationRegistry.getArguments()
        .getString("targetPackage") ?: "com.idealplayer.app"
