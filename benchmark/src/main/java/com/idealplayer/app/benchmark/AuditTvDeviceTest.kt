package com.idealplayer.app.benchmark

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AuditTvDeviceTest {
    @Test fun guideSearchAndDetails() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        val media = instrumentation.context.assets.open("synthetic-playback-300s.mp4").use { it.readBytes() }
        SyntheticMediaServer(media).use { server ->
            device.forceStopTarget(); device.installProfileFixture(server.port)
            val result = AuditTvJourney(device).run()
            val output = File(instrumentation.context.getExternalFilesDir(null), "audit-tv").apply { mkdirs() }
            File(output, "result.json").writeText(result.toString(2))
            check(result.getString("status") == "PASS") { "AUD-X TV checks failed or incomplete" }
        }
    }
}
