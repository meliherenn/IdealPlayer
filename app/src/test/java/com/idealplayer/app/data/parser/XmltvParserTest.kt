package com.idealplayer.app.data.parser

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import kotlinx.coroutines.runBlocking

class XmltvParserTest {

    private lateinit var parser: XmltvParser

    @Before
    fun setup() {
        parser = XmltvParser()
    }

    private fun xmlStream(xml: String) = ByteArrayInputStream(xml.trimIndent().toByteArray())

    // ─── Minimal valid XMLTV ────────────────────────────────────────────────

    private val minimalXmltv = """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE tv SYSTEM "xmltv.dtd">
        <tv generator-info-name="test">
            <channel id="ch1.example">
                <display-name>Test Channel</display-name>
            </channel>
            <programme start="20260419120000 +0300" stop="20260419130000 +0300" channel="ch1.example">
                <title lang="tr">Haber Bülteni</title>
                <desc lang="tr">Günün haberleri.</desc>
                <category lang="tr">Haber</category>
            </programme>
        </tv>
    """.trimIndent()

    @Test
    fun `parse minimal XMLTV produces one program`() = runTest {
        val programs = parser.parse(xmlStream(minimalXmltv))
        assertThat(programs).hasSize(1)
    }

    @Test
    fun `parsed program has correct channel id`() = runTest {
        val programs = parser.parse(xmlStream(minimalXmltv))
        assertThat(programs[0].channelId).isEqualTo("ch1.example")
    }

    @Test
    fun `parsed program has correct title`() = runTest {
        val programs = parser.parse(xmlStream(minimalXmltv))
        assertThat(programs[0].title).isEqualTo("Haber Bülteni")
    }

    @Test
    fun `parsed program has correct description`() = runTest {
        val programs = parser.parse(xmlStream(minimalXmltv))
        assertThat(programs[0].description).isEqualTo("Günün haberleri.")
    }

    @Test
    fun `parsed program has correct genre`() = runTest {
        val programs = parser.parse(xmlStream(minimalXmltv))
        assertThat(programs[0].genre).isEqualTo("Haber")
    }

    @Test
    fun `start time is normalized to UTC millis`() = runTest {
        val programs = parser.parse(xmlStream(minimalXmltv))
        // 2026-04-19 12:00:00 +0300 = 2026-04-19 09:00:00 UTC
        // UTC epoch ms: 1776589200000
        val expectedUtc = 1776589200000L
        assertThat(programs[0].startTime).isEqualTo(expectedUtc)
    }

    @Test
    fun `end time is after start time`() = runTest {
        val programs = parser.parse(xmlStream(minimalXmltv))
        assertThat(programs[0].endTime).isGreaterThan(programs[0].startTime)
    }

    @Test
    fun `duration is exactly one hour`() = runTest {
        val programs = parser.parse(xmlStream(minimalXmltv))
        val durationMs = programs[0].endTime - programs[0].startTime
        assertThat(durationMs).isEqualTo(3_600_000L)
    }

    // ─── Multiple programs ───────────────────────────────────────────────────

    private val multiProgram = """
        <?xml version="1.0" encoding="UTF-8"?>
        <tv>
            <programme start="20260419090000 +0000" stop="20260419100000 +0000" channel="bbc.one">
                <title>Morning News</title>
            </programme>
            <programme start="20260419100000 +0000" stop="20260419110000 +0000" channel="bbc.one">
                <title>Documentary</title>
            </programme>
            <programme start="20260419090000 +0000" stop="20260419095000 +0000" channel="ch2">
                <title>Sport</title>
            </programme>
        </tv>
    """.trimIndent()

    @Test
    fun `parse multiple programs from multiple channels`() = runTest {
        val programs = parser.parse(xmlStream(multiProgram))
        assertThat(programs).hasSize(3)
    }

    @Test
    fun `programs are grouped by channel`() = runTest {
        val programs = parser.parse(xmlStream(multiProgram))
        val bbcPrograms = programs.filter { it.channelId == "bbc.one" }
        assertThat(bbcPrograms).hasSize(2)
    }

    // ─── Channel ID remapping ────────────────────────────────────────────────

    @Test
    fun `channel id map is applied`() = runTest {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
                <programme start="20260419090000 +0000" stop="20260419100000 +0000" channel="trt.1">
                    <title>Test</title>
                </programme>
            </tv>
        """.trimIndent()
        val idMap = mapOf("trt.1" to "internal-channel-42")
        val programs = parser.parse(xmlStream(xml), idMap)
        assertThat(programs[0].channelId).isEqualTo("internal-channel-42")
    }

    @Test
    fun `channel display name map is applied when XMLTV id differs`() = runTest {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
                <channel id="xml-random-id">
                    <display-name>TRT 1 HD</display-name>
                </channel>
                <programme start="20260419090000 +0000" stop="20260419100000 +0000" channel="xml-random-id">
                    <title>Test</title>
                </programme>
            </tv>
        """.trimIndent()
        val idMap = mapOf("trt-1-hd" to "trt.1")
        val programs = parser.parse(xmlStream(xml), idMap)
        assertThat(programs[0].channelId).isEqualTo("trt.1")
    }

    // ─── Edge cases ──────────────────────────────────────────────────────────

    @Test
    fun `empty XMLTV returns empty list`() = runTest {
        val xml = """<?xml version="1.0"?><tv></tv>"""
        val programs = parser.parse(xmlStream(xml))
        assertThat(programs).isEmpty()
    }

    @Test
    fun `duplicate programmes are retained only once`() = runTest {
        val duplicate = """
            <?xml version="1.0"?>
            <tv>
                <programme start="20260419090000 +0000" stop="20260419100000 +0000" channel="ch1">
                    <title>Repeated</title>
                </programme>
                <programme start="20260419090000 +0000" stop="20260419100000 +0000" channel="ch1">
                    <title>Repeated</title>
                </programme>
            </tv>
        """.trimIndent()

        assertThat(parser.parse(xmlStream(duplicate))).hasSize(1)
    }

    @Test
    fun `programme count above configured limit fails closed`() {
        val xml = """
            <?xml version="1.0"?>
            <tv>
                <programme start="20260419090000 +0000" stop="20260419100000 +0000" channel="ch1"><title>One</title></programme>
                <programme start="20260419100000 +0000" stop="20260419110000 +0000" channel="ch1"><title>Two</title></programme>
            </tv>
        """.trimIndent()

        assertThrows(XmltvParseLimitExceededException::class.java) {
            runBlocking {
                parser.parseDocument(
                    inputStream = xmlStream(xml),
                    channelIdMap = null,
                    limits = XmltvParserLimits(maxPrograms = 1)
                )
            }
        }
    }

    @Test
    fun `oversized text is truncated without dropping valid programme`() = runTest {
        val xml = """
            <?xml version="1.0"?>
            <tv>
                <programme start="20260419090000 +0000" stop="20260419100000 +0000" channel="ch1">
                    <title>${"Long title".repeat(10)}</title>
                </programme>
            </tv>
        """.trimIndent()

        val parsed = parser.parseDocument(
            inputStream = xmlStream(xml),
            channelIdMap = null,
            limits = XmltvParserLimits(maxTextChars = 12)
        )

        assertThat(parsed.programs.single().title).hasLength(12)
    }

    @Test
    fun `program without title is skipped`() = runTest {
        val xml = """
            <?xml version="1.0"?>
            <tv>
                <programme start="20260419090000 +0000" stop="20260419100000 +0000" channel="ch1">
                    <desc>No title here</desc>
                </programme>
            </tv>
        """.trimIndent()
        val programs = parser.parse(xmlStream(xml))
        assertThat(programs).isEmpty()
    }

    @Test
    fun `malformed time string is skipped`() = runTest {
        val xml = """
            <?xml version="1.0"?>
            <tv>
                <programme start="NOT_A_DATE" stop="ALSO_NOT_A_DATE" channel="ch1">
                    <title>Bad Time</title>
                </programme>
            </tv>
        """.trimIndent()
        val programs = parser.parse(xmlStream(xml))
        assertThat(programs).isEmpty()
    }

    @Test
    fun `icon url is captured`() = runTest {
        val xml = """
            <?xml version="1.0"?>
            <tv>
                <programme start="20260419090000 +0000" stop="20260419100000 +0000" channel="ch1">
                    <title>Show</title>
                    <icon src="http://example.com/poster.jpg"/>
                </programme>
            </tv>
        """.trimIndent()
        val programs = parser.parse(xmlStream(xml))
        assertThat(programs).hasSize(1)
        assertThat(programs[0].posterUrl).isEqualTo("http://example.com/poster.jpg")
    }

    @Test
    fun `channel icon is captured and resolved through display name mapping`() = runTest {
        val xml = """
            <?xml version="1.0"?>
            <tv>
                <channel id="provider-random-id">
                    <display-name>TR • Tele 1 HD</display-name>
                    <icon src="https://images.example/tele1.png"/>
                </channel>
                <programme start="20260419090000 +0000" stop="20260419100000 +0000" channel="provider-random-id">
                    <title>Morning Show</title>
                </programme>
            </tv>
        """.trimIndent()

        val result = parser.parseDocument(
            xmlStream(xml),
            channelIdMap = mapOf("tele-1" to "tele-1")
        )

        assertThat(result.channelIcons)
            .containsEntry("tele-1", "https://images.example/tele1.png")
        assertThat(result.programs).hasSize(1)
    }

    // ─── Pre-limit filtering (VP-02) ─────────────────────────────────────────

    @Test
    fun `unmatched channels are dropped before programme and channel limits are counted`() = runTest {
        val xml = buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("<tv>")
            repeat(10) { i ->
                appendLine("""<channel id="unmatched-$i"><display-name>Other $i</display-name><icon src="https://images.example/other-$i.png"/></channel>""")
            }
            appendLine("""<channel id="wanted.xml"><display-name>TRT 1 HD</display-name><icon src="https://images.example/trt1.png"/></channel>""")
            repeat(10) { i ->
                appendLine("""<programme start="20260419090000 +0000" stop="20260419100000 +0000" channel="unmatched-$i"><title>Noise $i A</title></programme>""")
                appendLine("""<programme start="20260419100000 +0000" stop="20260419110000 +0000" channel="unmatched-$i"><title>Noise $i B</title></programme>""")
            }
            appendLine("""<programme start="20260419090000 +0000" stop="20260419100000 +0000" channel="wanted.xml"><title>Kept One</title></programme>""")
            appendLine("""<programme start="20260419100000 +0000" stop="20260419110000 +0000" channel="wanted.xml"><title>Kept Two</title></programme>""")
            appendLine("</tv>")
        }

        val result = parser.parseDocument(
            inputStream = xmlStream(xml),
            channelIdMap = mapOf("trt-1" to "trt-1"),
            limits = XmltvParserLimits(maxPrograms = 2, maxChannels = 1)
        )

        assertThat(result.programs.map { it.title }).containsExactly("Kept One", "Kept Two").inOrder()
        assertThat(result.programs.map { it.channelId }).containsExactly("trt-1", "trt-1")
        assertThat(result.channelIcons).containsExactly("trt-1", "https://images.example/trt1.png")
    }

    @Test
    fun `programmes outside time window are dropped before limit is counted`() = runTest {
        val windowStart = parseXmltvTimeToEpochMillis("20260419080000 +0000")
        val windowEnd = parseXmltvTimeToEpochMillis("20260419120000 +0000")
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
                <programme start="20260410080000 +0000" stop="20260410090000 +0000" channel="ch1"><title>Too Old 1</title></programme>
                <programme start="20260411080000 +0000" stop="20260411090000 +0000" channel="ch1"><title>Too Old 2</title></programme>
                <programme start="20260419073000 +0000" stop="20260419083000 +0000" channel="ch1"><title>Overlaps Start</title></programme>
                <programme start="20260419113000 +0000" stop="20260419123000 +0000" channel="ch1"><title>Overlaps End</title></programme>
                <programme start="20260501080000 +0000" stop="20260501090000 +0000" channel="ch1"><title>Too Far 1</title></programme>
                <programme start="20260502080000 +0000" stop="20260502090000 +0000" channel="ch1"><title>Too Far 2</title></programme>
            </tv>
        """.trimIndent()

        val streamed = mutableListOf<String>()
        parser.parseDocumentStreaming(
            inputStream = xmlStream(xml),
            channelIdMap = mapOf("ch1" to "ch1"),
            limits = XmltvParserLimits(maxPrograms = 2),
            timeWindow = XmltvTimeWindow(windowStart, windowEnd),
            batchSize = 1
        ) { batch ->
            streamed.addAll(batch.map { it.title })
        }

        assertThat(streamed).containsExactly("Overlaps Start", "Overlaps End").inOrder()
    }

    @Test
    fun `kept programmes exceeding limit still fail closed`() {
        val windowStart = parseXmltvTimeToEpochMillis("20260419080000 +0000")
        val windowEnd = parseXmltvTimeToEpochMillis("20260419120000 +0000")
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
                <programme start="20260419090000 +0000" stop="20260419100000 +0000" channel="ch1"><title>One</title></programme>
                <programme start="20260419100000 +0000" stop="20260419110000 +0000" channel="ch1"><title>Two</title></programme>
                <programme start="20260419110000 +0000" stop="20260419120000 +0000" channel="ch1"><title>Three</title></programme>
            </tv>
        """.trimIndent()

        assertThrows(XmltvParseLimitExceededException::class.java) {
            runBlocking {
                parser.parseDocument(
                    inputStream = xmlStream(xml),
                    channelIdMap = mapOf("ch1" to "ch1"),
                    limits = XmltvParserLimits(maxPrograms = 2),
                    timeWindow = XmltvTimeWindow(windowStart, windowEnd)
                )
            }
        }
    }

    @Test
    fun `an oversized guide keeps the days around now for every channel`() = runTest {
        val now = parseXmltvTimeToEpochMillis("20260419120000 +0000")
        val hour = 3_600_000L
        val format = java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z").withZone(java.time.ZoneOffset.UTC)
        fun stamp(time: Long) = format.format(java.time.Instant.ofEpochMilli(time))
        // Two channels, one programme an hour, a week back and two weeks ahead: 1008 programmes.
        val xml = buildString {
            append("<tv>")
            for (channel in listOf("ch1", "ch2")) for (offset in -168 until 336) {
                val start = now + offset * hour
                append("""<programme start="${stamp(start)}" stop="${stamp(start + hour)}" channel="$channel"><title>$offset</title></programme>""")
            }
            append("</tv>")
        }
        val kept = mutableListOf<com.idealplayer.app.core.database.EpgProgramEntity>()
        parser.parseDocumentStreaming(
            inputStream = xmlStream(xml),
            limits = XmltvParserLimits(maxPrograms = 200),
            timeWindow = XmltvTimeWindow.around(now),
            batchSize = 7,
            onWindowNarrowed = { window ->
                kept.removeAll { !window.overlaps(it.startTime, it.endTime) }
                kept.size
            }
        ) { kept += it }

        assertThat(kept.size).isAtMost(200)
        for (channel in listOf("ch1", "ch2")) {
            val hours = kept.filter { it.channelId == channel }.map { it.title.toInt() }
            assertThat(hours).containsAtLeastElementsIn(-24..23)
            assertThat(hours).containsNoDuplicates()
        }
    }

    // ─── Missing stop timestamp inference (VP-03) ────────────────────────────

    @Test
    fun `missing stop uses next programme start on same channel and default duration for last`() = runTest {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
                <programme start="20260419090000 +0000" channel="ch1"><title>Morning</title></programme>
                <programme start="20260419091500 +0000" channel="ch2"><title>Other Channel 1</title></programme>
                <programme start="20260419103000 +0000" channel="ch1"><title>Midday</title></programme>
                <programme start="20260419104500 +0000" channel="ch2"><title>Other Channel 2</title></programme>
                <programme start="20260419110000 +0000" channel="ch1"><title>Afternoon</title></programme>
            </tv>
        """.trimIndent()

        val programs = parser.parse(xmlStream(xml))
        val ch1 = programs.filter { it.channelId == "ch1" }
        val ch2 = programs.filter { it.channelId == "ch2" }

        assertThat(ch1.map { it.title }).containsExactly("Morning", "Midday", "Afternoon").inOrder()
        assertThat(ch1[0].endTime).isEqualTo(ch1[1].startTime)
        assertThat(ch1[0].endTime - ch1[0].startTime).isEqualTo(90L * 60_000L)
        assertThat(ch1[1].endTime).isEqualTo(ch1[2].startTime)
        assertThat(ch1[1].endTime - ch1[1].startTime).isEqualTo(30L * 60_000L)
        assertThat(ch1[2].endTime - ch1[2].startTime).isEqualTo(DEFAULT_XMLTV_MISSING_STOP_DURATION_MS)

        assertThat(ch2.map { it.title }).containsExactly("Other Channel 1", "Other Channel 2").inOrder()
        assertThat(ch2[0].endTime).isEqualTo(ch2[1].startTime)
        assertThat(ch2[1].endTime - ch2[1].startTime).isEqualTo(DEFAULT_XMLTV_MISSING_STOP_DURATION_MS)
    }

    @Test
    fun `missing stop falls back to default duration when next programme is out of order`() = runTest {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
                <programme start="20260419110000 +0000" channel="ch1"><title>Later First</title></programme>
                <programme start="20260419100000 +0000" stop="20260419103000 +0000" channel="ch1"><title>Earlier Next</title></programme>
            </tv>
        """.trimIndent()

        val programs = parser.parse(xmlStream(xml))

        assertThat(programs.map { it.title }).containsExactly("Later First", "Earlier Next").inOrder()
        assertThat(programs[0].endTime - programs[0].startTime).isEqualTo(DEFAULT_XMLTV_MISSING_STOP_DURATION_MS)
        assertThat(programs[1].endTime - programs[1].startTime).isEqualTo(30L * 60_000L)
    }

    @Test
    fun `missing stop respects time window filtering before counting against maxPrograms`() = runTest {
        val windowStart = parseXmltvTimeToEpochMillis("20260419100000 +0000")
        val windowEnd = parseXmltvTimeToEpochMillis("20260419120000 +0000")
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <tv>
                <programme start="20260418080000 +0000" channel="ch1"><title>Old One</title></programme>
                <programme start="20260418090000 +0000" channel="ch1"><title>Old Two</title></programme>
                <programme start="20260418100000 +0000" stop="20260418110000 +0000" channel="ch1"><title>Old Three</title></programme>
                <programme start="20260419110000 +0000" channel="ch1"><title>In Window</title></programme>
                <programme start="20260419130000 +0000" channel="ch1"><title>Future Out</title></programme>
            </tv>
        """.trimIndent()

        val result = parser.parseDocument(
            inputStream = xmlStream(xml),
            channelIdMap = mapOf("ch1" to "ch1"),
            limits = XmltvParserLimits(maxPrograms = 1),
            timeWindow = XmltvTimeWindow(windowStart, windowEnd)
        )

        assertThat(result.programs).hasSize(1)
        assertThat(result.programs.single().title).isEqualTo("In Window")
        assertThat(result.programs.single().endTime)
            .isEqualTo(parseXmltvTimeToEpochMillis("20260419130000 +0000"))
    }

    // ─── EpgProgram UI model ─────────────────────────────────────────────────

    @Test
    fun `EpgProgram progressFraction is between 0 and 1`() {
        val now = System.currentTimeMillis()
        val program = EpgProgram(
            channelId = "ch1",
            title = "Test",
            startTime = now - 1_800_000L,  // started 30min ago
            endTime = now + 1_800_000L     // ends in 30min
        )
        assertThat(program.isCurrentlyAiring).isTrue()
        assertThat(program.progressFraction).isGreaterThan(0f)
        assertThat(program.progressFraction).isLessThan(1f)
        // Should be ~0.5 (halfway through)
        assertThat(program.progressFraction).isWithin(0.05f).of(0.5f)
    }

    @Test
    fun `EpgProgram not airing has zero progress`() {
        val now = System.currentTimeMillis()
        val program = EpgProgram(
            channelId = "ch1",
            title = "Past Show",
            startTime = now - 7_200_000L,  // 2h ago
            endTime = now - 3_600_000L     // ended 1h ago
        )
        assertThat(program.isCurrentlyAiring).isFalse()
        assertThat(program.progressFraction).isEqualTo(0f)
    }

    @Test
    fun `EpgProgram durationMs is correct`() {
        val start = System.currentTimeMillis()
        val end = start + 3_600_000L
        val program = EpgProgram("ch1", "Show", startTime = start, endTime = end)
        assertThat(program.durationMs).isEqualTo(3_600_000L)
    }
}
