package com.idealplayer.app.data.parser

import com.idealplayer.app.core.common.limitedTo
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.PushbackInputStream
import java.io.Reader
import java.nio.charset.Charset
import java.util.zip.GZIPInputStream

const val MAX_XMLTV_COMPRESSED_BYTES = 128L * 1024L * 1024L
const val MAX_XMLTV_EXPANDED_BYTES = 512L * 1024L * 1024L

/**
 * Unpacks a guide download. Only the gzip signature decides: a `.gz` address or content type is no
 * proof, because the HTTP client has already unpacked a response sent with `Content-Encoding`.
 */
fun InputStream.asXmltvInputStream(
    maxCompressedBytes: Long = MAX_XMLTV_COMPRESSED_BYTES,
    maxExpandedBytes: Long = MAX_XMLTV_EXPANDED_BYTES
): InputStream {
    val pushback = PushbackInputStream(BufferedInputStream(this), 2)
    val prefix = pushback.peek(2)
    val gzipped = prefix.size == 2 && prefix[0] == 0x1f.toByte() && prefix[1] == 0x8b.toByte()

    // Apply a budget both before and after decompression. The expanded limit is what prevents a
    // small gzip payload from behaving like a zip bomb on low-memory TV hardware.
    val decoded = if (gzipped) GZIPInputStream(pushback.limitedTo(maxCompressedBytes)) else pushback
    return decoded.limitedTo(maxExpandedBytes)
}

/**
 * Decodes the document with the encoding it declares. Android's XML parser assumes UTF-8 for a raw
 * byte stream, so a Turkish guide in ISO-8859-9 or windows-1254 would fail as malformed.
 */
internal fun InputStream.asXmltvReader(): Reader {
    val pushback = PushbackInputStream(this, XML_DECLARATION_BYTES)
    val prefix = pushback.peek(XML_DECLARATION_BYTES)
    fun startsWith(vararg bytes: Int) =
        prefix.size >= bytes.size && bytes.indices.all { prefix[it] == bytes[it].toByte() }

    val (charset, markLength) = when {
        startsWith(0xEF, 0xBB, 0xBF) -> Charsets.UTF_8 to 3
        startsWith(0xFF, 0xFE) -> Charsets.UTF_16LE to 2
        startsWith(0xFE, 0xFF) -> Charsets.UTF_16BE to 2
        startsWith(0x3C, 0x00) -> Charsets.UTF_16LE to 0
        startsWith(0x00, 0x3C) -> Charsets.UTF_16BE to 0
        else -> declaredCharset(prefix) to 0
    }
    repeat(markLength) { pushback.read() }
    return pushback.reader(charset).buffered()
}

private fun declaredCharset(prefix: ByteArray): Charset {
    val name = XML_ENCODING.find(prefix.toString(Charsets.ISO_8859_1))?.groupValues?.get(1)
        ?: return Charsets.UTF_8
    // The declaration was readable one byte at a time, so a claim of UTF-16 cannot be true.
    return runCatching { Charset.forName(name) }.getOrNull()
        ?.takeUnless { it.name().startsWith("UTF-16") || it.name().startsWith("UTF-32") }
        ?: Charsets.UTF_8
}

private fun PushbackInputStream.peek(count: Int): ByteArray {
    val buffer = ByteArray(count)
    var filled = 0
    while (filled < count) {
        val read = read(buffer, filled, count - filled)
        if (read < 0) break
        filled += read
    }
    if (filled > 0) unread(buffer, 0, filled)
    return buffer.copyOf(filled)
}

private const val XML_DECLARATION_BYTES = 256
private val XML_ENCODING = Regex("""^\s*<\?xml[^>]*?encoding\s*=\s*["']([A-Za-z0-9._:-]+)["']""")
