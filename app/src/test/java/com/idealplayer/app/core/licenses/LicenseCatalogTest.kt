package com.idealplayer.app.core.licenses

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LicenseCatalogTest {
    private val root = listOf(File("../third_party/licenses"), File("third_party/licenses")).first(File::isDirectory)

    @Test fun `every packaged component resolves to a licence text that exists`() {
        listOf("component-notices" to 200, "native-notices" to 60).forEach { (folder, minimum) ->
            val entries = parseLicenseIndex(File(root, "$folder/index.json").readText(), folder)

            assertTrue("$folder has ${entries.size}", entries.size > minimum)
            entries.forEach { entry ->
                assertTrue(entry.title, entry.title.isNotBlank())
                entry.assetPaths.forEach { assertTrue(it, File(root, it).isFile) }
            }
        }
    }

    @Test fun `long texts are split into small blocks without losing lines`() {
        val text = (1..30).joinToString("\r\n") { "line $it" } + "\n\nlast"

        val blocks = splitLicenseText(text)

        assertEquals(4, blocks.size)
        assertEquals((1..30).map { "line $it" } + "last", blocks.flatMap { it.lines() })
    }
}
