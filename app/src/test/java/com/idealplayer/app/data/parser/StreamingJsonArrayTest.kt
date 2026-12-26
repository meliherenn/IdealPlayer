package com.idealplayer.app.data.parser

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.network.dto.XtreamLiveStream
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertThrows
import org.junit.Test

class StreamingJsonArrayTest {
    private val json = Json { ignoreUnknownKeys = true }
    private fun decode(text: String): List<XtreamLiveStream> = buildList {
        json.readCatalogArray(text.toResponseBody(), XtreamLiveStream.serializer(), {}) { add(it) }
    }

    @Test fun `escaped delimiters unicode and nested ignored data do not split records`() {
        val rows = decode("""[{"stream_id":1,"name":"ç } [ \\\"","extra":{"nested":[1,2]}},{"stream_id":2,"name":"ş"}]""")
        assertThat(rows.map { it.streamId }).containsExactly(1, 2).inOrder()
        assertThat(rows[1].name).isEqualTo("ş")
    }

    @Test fun `malformed suffix trailing comma and unterminated record fail the entire response`() {
        for (text in listOf("[{\"stream_id\":1,\"name\":\"one\"}", "[]oops", "[{},]", "[{\"name\":\"unfinished")) {
            assertThat(runCatching { decode(text) }.isFailure).isTrue()
        }
        assertThat(decode("[ ]\n")).isEmpty()
    }

    @Test fun `record byte budget is independent of neighboring records`() {
        val item = """{"stream_id":1,"name":"${"x".repeat(180_000)}"}"""
        assertThat(decode("[$item,$item]")).hasSize(2)
        val oversized = "{\"name\":\"${"x".repeat(262_144)}\"}"
        assertThat(decode("[$item,$oversized,$item]")).hasSize(2)
        assertThrows(IOException::class.java) { decode("[$oversized]") }
    }

    @Test fun `one unreadable record is skipped but a response without readable records fails`() {
        val rows = decode("""[{"stream_id":1,"name":"one"},{"stream_id":{"bad":1}},{"stream_id":3,"name":"three"}]""")
        assertThat(rows.map { it.streamId }).containsExactly(1, 3).inOrder()
        assertThrows(IOException::class.java) { decode("""[{"stream_id":{"bad":1}}]""") }
    }

    @Test fun `an empty object is an empty list while any other object is an error`() {
        assertThat(decode(" { } ")).isEmpty()
        assertThrows(IOException::class.java) { decode("""{"user_info":{"auth":0}}""") }
    }

    @Test fun `cancellation and sink failures propagate and close response`() {
        val body = "[{\"name\":\"one\"}]".toResponseBody()
        assertThrows(CancellationException::class.java) {
            json.readCatalogArray(body, XtreamLiveStream.serializer(), { throw CancellationException() }) { error("unreachable") }
        }
        assertThrows(IllegalStateException::class.java) {
            json.readCatalogArray("[{}]".toResponseBody(), XtreamLiveStream.serializer(), {}) { error("sink") }
        }
    }
}
