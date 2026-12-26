package com.idealplayer.app.data.parser

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.common.InputSizeLimitExceededException
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class XmltvInputStreamTest {

    @Test
    fun `asXmltvInputStream decompresses gzip xmltv`() {
        val xml = """<?xml version="1.0"?><tv></tv>"""
        val gzipped = ByteArrayOutputStream().use { output ->
            GZIPOutputStream(output).use { gzip ->
                gzip.write(xml.toByteArray())
            }
            output.toByteArray()
        }

        val decoded = gzipped.inputStream()
            .asXmltvInputStream()
            .bufferedReader()
            .readText()

        assertThat(decoded).isEqualTo(xml)
    }

    @Test
    fun `expanded gzip payload cannot exceed its memory budget`() {
        val gzipped = ByteArrayOutputStream().use { output ->
            GZIPOutputStream(output).use { gzip ->
                gzip.write("x".repeat(1_024).toByteArray())
            }
            output.toByteArray()
        }

        assertThrows(InputSizeLimitExceededException::class.java) {
            gzipped.inputStream()
                .asXmltvInputStream(
                    maxCompressedBytes = 1_024,
                    maxExpandedBytes = 128
                )
                .readBytes()
        }
    }

    @Test
    fun `plain XMLTV is held to the expanded budget only`() {
        fun read(expanded: Long) = "123456".byteInputStream()
            .asXmltvInputStream(maxCompressedBytes = 2, maxExpandedBytes = expanded)
            .readBytes().size

        assertThat(read(expanded = 6)).isEqualTo(6)
        assertThrows(InputSizeLimitExceededException::class.java) { read(expanded = 5) }
    }

    @Test
    fun `reader follows the declared encoding and byte order marks`() {
        val name = "Çağrı İşığı"
        fun document(encoding: String) = """<?xml version="1.0" encoding="$encoding"?><tv>$name</tv>"""
        fun decode(bytes: ByteArray) = bytes.inputStream().asXmltvReader().readText()

        for (encoding in listOf("ISO-8859-9", "windows-1254", "UTF-8")) {
            assertThat(decode(document(encoding).toByteArray(charset(encoding)))).contains("<tv>$name</tv>")
        }
        // Without a usable declaration the document is UTF-8, as XML requires.
        assertThat(decode("<tv>$name</tv>".toByteArray())).contains(name)
        assertThat(decode(document("no-such-charset").toByteArray())).contains(name)
        assertThat(decode(document("UTF-16").toByteArray())).contains(name)
        assertThat(decode("\uFEFF<tv>$name</tv>".toByteArray())).isEqualTo("<tv>$name</tv>")
        assertThat(decode("\uFEFF<tv>$name</tv>".toByteArray(Charsets.UTF_16LE))).isEqualTo("<tv>$name</tv>")
        assertThat(decode("<tv>$name</tv>".toByteArray(Charsets.UTF_16BE))).isEqualTo("<tv>$name</tv>")
    }
}
