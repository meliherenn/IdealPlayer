package com.idealplayer.app.core.diagnostics

import java.io.IOException
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppHealthLogTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun `a crash line has types and location but never the message`() {
        val secret = "http://tv.example.test/live/user/synthetic-password/1.ts"
        val error = IllegalStateException(secret, IOException("cannot open $secret"))

        val line = describeCrash(error, Instant.parse("2026-12-26T10:15:42Z"), "1.3.0")

        assertTrue(line, line.startsWith("2026-12-26T10:15:00Z v1.3.0 "))
        assertTrue(line, line.contains("java.lang.IllegalStateException < java.io.IOException"))
        assertTrue(line, line.contains("AppHealthLogTest"))
        assertFalse(line, line.contains("synthetic-password"))
        assertFalse(line, line.contains("example.test"))
    }

    @Test fun `only the newest crashes are kept`() {
        val file = folder.newFile()
        file.delete()
        repeat(8) { appendCrash(file, "crash $it") }

        assertEquals(listOf("crash 3", "crash 4", "crash 5", "crash 6", "crash 7"), file.readLines())
    }
}
