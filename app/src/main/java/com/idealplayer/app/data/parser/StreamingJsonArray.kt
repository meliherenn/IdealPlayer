package com.idealplayer.app.data.parser

import com.idealplayer.app.core.common.limitedTo
import com.idealplayer.app.core.model.InvalidCatalogSourceException
import java.io.ByteArrayOutputStream
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.ResponseBody
import timber.log.Timber

// The catalog is streamed into disk-backed staging, so these only stop a runaway response.
private const val MAX_CATALOG_BYTES = 256L * 1024 * 1024
private const val MAX_CATALOG_ITEMS = 500_000
private const val MAX_CATALOG_ITEM_BYTES = 256 * 1024

/**
 * Owns the response body; at most one bounded JSON object is decoded at a time.
 *
 * A record the app cannot read is skipped so one bad title does not cost the user the whole
 * section. A response in which no record is readable still fails.
 */
internal fun <T : Any> Json.readCatalogArray(
    body: ResponseBody,
    serializer: DeserializationStrategy<T>,
    cancellationCheck: () -> Unit,
    consume: (T) -> Unit
) {
    body.use {
        val input = body.byteStream().limitedTo(MAX_CATALOG_BYTES).buffered(8192)
        var bytesRead = 0
        fun read(): Int {
            if (bytesRead++ % 8192 == 0) cancellationCheck()
            return input.read()
        }
        fun nextToken(): Int {
            var value = read()
            while (value == 32 || value == 9 || value == 10 || value == 13) value = read()
            return value
        }
        fun malformed(): Nothing = throw InvalidCatalogSourceException("Invalid catalog JSON array")
        val opening = nextToken()
        // PHP panels encode an empty list as an empty object.
        if (opening == '{'.code) {
            if (nextToken() != '}'.code || nextToken() != -1) malformed()
            return
        }
        if (opening != '['.code) malformed()
        var token = nextToken()
        val record = ByteArrayOutputStream(4096)
        var count = 0
        var skipped = 0
        if (token != ']'.code) while (true) {
            cancellationCheck()
            if (token != '{'.code) malformed()
            if (++count > MAX_CATALOG_ITEMS) throw InvalidCatalogSourceException("Catalog exceeds the item limit")
            record.reset()
            var depth = 0
            var quoted = false
            var escaped = false
            var oversized = false
            do {
                if (token < 0) malformed()
                if (record.size() >= MAX_CATALOG_ITEM_BYTES) oversized = true else record.write(token)
                if (quoted) {
                    if (escaped) escaped = false
                    else if (token == '\\'.code) escaped = true
                    else if (token == '"'.code) quoted = false
                } else when (token) {
                    '"'.code -> quoted = true
                    '{'.code, '['.code -> if (++depth > 128) throw InvalidCatalogSourceException("Catalog nesting exceeds the limit")
                    '}'.code, ']'.code -> depth--
                }
                if (depth > 0) token = read()
            } while (depth > 0)
            val item = if (oversized) null else try {
                decodeFromString(serializer, record.toString(Charsets.UTF_8.name()))
            } catch (_: SerializationException) {
                null
            }
            if (item == null) skipped++ else consume(item)
            token = nextToken()
            if (token == ']'.code) break
            if (token != ','.code) malformed()
            token = nextToken()
        }
        // A valid prefix followed by a truncated/error response must not publish a partial snapshot.
        if (nextToken() != -1) malformed()
        if (skipped > 0) {
            if (skipped == count) throw InvalidCatalogSourceException("Catalog contains no readable item")
            Timber.w("Skipped %d unreadable catalog items of %d", skipped, count)
        }
        cancellationCheck()
    }
}
