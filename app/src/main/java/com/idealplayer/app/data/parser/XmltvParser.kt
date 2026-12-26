package com.idealplayer.app.data.parser

import com.idealplayer.app.core.database.EpgProgramEntity
import com.idealplayer.app.core.common.rethrowIfCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import timber.log.Timber
import java.io.InputStream
import java.io.IOException
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import javax.xml.parsers.SAXParserFactory

/**
 * XMLTV format parser using Android's XmlPullParser.
 *
 * Parses <programme> elements from standard XMLTV XML.
 * All times are normalized to UTC milliseconds.
 *
 * XMLTV time format: "20240419120000 +0300"
 */
@Singleton
class XmltvParser @Inject constructor() {

    /**
     * Parse XMLTV stream and return a list of [EpgProgramEntity].
     * Runs on IO dispatcher.
     *
     * @param inputStream The XMLTV XML input
     * @param channelIdMap Optional mapping from XMLTV channel id to internal channel id
     *                     If null, uses the XMLTV channel-id directly.
     */
    suspend fun parse(
        inputStream: InputStream,
        channelIdMap: Map<String, String>? = null
    ): List<EpgProgramEntity> = parseDocument(inputStream, channelIdMap).programs

    /**
     * Parses programs together with the optional artwork declared on XMLTV <channel> nodes.
     * Keeping this separate from programme artwork lets repositories fill missing station
     * logos from the user's own EPG source without changing the long-standing [parse] API.
     */
    suspend fun parseDocument(
        inputStream: InputStream,
        channelIdMap: Map<String, String>? = null
    ): XmltvParseResult = parseDocument(inputStream, channelIdMap, XmltvParserLimits())

    internal suspend fun parseDocumentStreaming(
        inputStream: InputStream,
        channelIdMap: Map<String, String>? = null,
        limits: XmltvParserLimits = XmltvParserLimits(),
        timeWindow: XmltvTimeWindow? = null,
        batchSize: Int = 500,
        /**
         * Called when the guide holds more programmes than [XmltvParserLimits.maxPrograms]. Drops
         * already delivered programmes outside the narrower window and returns how many remain.
         * Without it an oversized guide fails.
         */
        onWindowNarrowed: ((XmltvTimeWindow) -> Int)? = null,
        onProgramBatch: suspend (List<EpgProgramEntity>) -> Unit
    ): XmltvParseResult {
        return withContext(Dispatchers.IO) {
            val coroutineContext = currentCoroutineContext()
            try {
                inputStream.use {
                    parseInternalStreaming(
                        inputStream = it,
                        channelIdMap = channelIdMap,
                        limits = limits,
                        timeWindow = timeWindow,
                        batchSize = batchSize,
                        onWindowNarrowed = onWindowNarrowed,
                        onProgramBatch = { batch ->
                            // SAX callbacks are synchronous. Retain the caller's cancellation and
                            // Room transaction context when bridging to the suspending sink.
                            kotlinx.coroutines.runBlocking(
                                coroutineContext.minusKey(kotlin.coroutines.ContinuationInterceptor)
                            ) { onProgramBatch(batch) }
                        },
                        checkCancellation = { coroutineContext.ensureActive() }
                    )
                }
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                e.findXmltvInputFailure()?.let { throw it }
                Timber.e("XMLTV parse failed: %s", e.javaClass.simpleName)
                if (e is IOException) throw e
                throw XmltvDocumentException()
            }
        }
    }

    internal suspend fun parseDocument(
        inputStream: InputStream,
        channelIdMap: Map<String, String>?,
        limits: XmltvParserLimits,
        timeWindow: XmltvTimeWindow? = null
    ): XmltvParseResult {
        return withContext(Dispatchers.IO) {
            val coroutineContext = currentCoroutineContext()
            try {
                val programs = mutableListOf<EpgProgramEntity>()
                val streamed = inputStream.use {
                    parseInternalStreaming(
                        inputStream = it,
                        channelIdMap = channelIdMap,
                        limits = limits,
                        timeWindow = timeWindow,
                        batchSize = 500,
                        onWindowNarrowed = null,
                        onProgramBatch = { batch -> programs.addAll(batch) },
                        checkCancellation = { coroutineContext.ensureActive() }
                    )
                }
                XmltvParseResult(programs, streamed.channelIcons)
            } catch (e: Exception) {
                e.rethrowIfCancellation()
                e.findXmltvInputFailure()?.let { throw it }
                // Provider XML can be embedded in parser exception messages.
                Timber.e("XMLTV parse failed: %s", e.javaClass.simpleName)
                if (e is IOException) throw e
                throw XmltvDocumentException()
            }
        }
    }

    private fun parseInternalStreaming(
        inputStream: InputStream,
        channelIdMap: Map<String, String>?,
        limits: XmltvParserLimits,
        timeWindow: XmltvTimeWindow?,
        batchSize: Int,
        onWindowNarrowed: ((XmltvTimeWindow) -> Int)?,
        onProgramBatch: (List<EpgProgramEntity>) -> Unit,
        checkCancellation: () -> Unit
    ): XmltvParseResult {
        val programKeys = hashSetOf<String>()
        val channelIds = hashSetOf<String>()
        val channelDisplayNames = linkedMapOf<String, MutableList<String>>()
        val channelIcons = linkedMapOf<String, String>()
        val currentBatch = mutableListOf<EpgProgramEntity>()
        val pendingOpenPrograms = linkedMapOf<String, ProgramBuilder>()
        var totalProgramCount = 0
        var activeWindow = timeWindow
        var full = false
        // Every programme of a channel resolves to the same internal id (or "" if unmatched).
        // Cache per XMLTV channel id and bound cache size so huge feeds with unmatched channels
        // do not retain unbounded entries.
        val resolvedProgramChannelIds = hashMapOf<String, String>()

        fun flushBatch() {
            if (currentBatch.isEmpty()) return
            onProgramBatch(ArrayList(currentBatch))
            currentBatch.clear()
        }

        /** Gives up distant days so every channel keeps its programmes around now. */
        fun makeRoom() {
            val narrow = onWindowNarrowed
                ?: throw XmltvParseLimitExceededException("program count", limits.maxPrograms)
            flushBatch()
            while (totalProgramCount >= limits.maxPrograms) {
                val narrower = activeWindow?.narrowed()
                if (narrower == null) {
                    full = true
                    Timber.w("XMLTV guide is larger than the limit even for the nearest day")
                    return
                }
                activeWindow = narrower
                totalProgramCount = narrow(narrower)
            }
            // Dropped programmes no longer count; the database ignores a repeated one.
            programKeys.clear()
        }

        fun emitProgram(builder: ProgramBuilder) {
            if (full || !builder.isValid()) return
            if (activeWindow?.overlaps(builder.startTime, builder.endTime) == false) return
            if (!programKeys.add(builder.deduplicationKey())) return
            if (totalProgramCount >= limits.maxPrograms) {
                makeRoom()
                if (full || activeWindow?.overlaps(builder.startTime, builder.endTime) == false) return
            }
            totalProgramCount++
            currentBatch.add(builder.build(builder.resolvedChannelId))
            if (currentBatch.size >= batchSize) flushBatch()
        }

        fun cacheResolvedChannel(xmlChannelId: String, resolvedId: String) {
            if (resolvedProgramChannelIds.size >= RESOLVED_CHANNEL_CACHE_LIMIT) {
                resolvedProgramChannelIds.clear()
            }
            resolvedProgramChannelIds[xmlChannelId] = resolvedId
        }

        fun resolveMatchedChannelId(xmlChannelId: String): String {
            if (xmlChannelId.isBlank()) return ""
            resolvedProgramChannelIds[xmlChannelId]?.let { return it }
            val matched = matchEpgChannelId(
                xmlChannelId = xmlChannelId,
                displayNames = channelDisplayNames[xmlChannelId].orEmpty(),
                channelIdMap = channelIdMap
            ).orEmpty()
            cacheResolvedChannel(xmlChannelId, matched)
            return matched
        }

        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
            disableFeature("http://xml.org/sax/features/external-general-entities")
            disableFeature("http://xml.org/sax/features/external-parameter-entities")
            disableFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd")
        }

        var currentProgram: ProgramBuilder? = null
        var currentTag: String? = null
        var currentLang: String = ""
        var currentChannelId: String? = null
        val currentChannelDisplayNames = mutableListOf<String>()
        var currentChannelIcon: String? = null
        var rootSeen = false
        val textBuffer = StringBuilder()

        factory.newSAXParser().parse(InputSource(inputStream.asXmltvReader()), object : DefaultHandler() {
            override fun startElement(
                uri: String?,
                localName: String?,
                qName: String,
                attributes: Attributes
            ) {
                checkCancellation()
                if (!rootSeen) {
                    if (qName != "tv") throw XmltvDocumentException()
                    rootSeen = true
                }
                when (qName) {
                    "channel" -> {
                        currentChannelId = attributes.getValue("id").orEmpty().take(limits.maxTextChars)
                        currentChannelDisplayNames.clear()
                        currentChannelIcon = null
                    }

                    "programme" -> {
                        val channelXmlId = attributes.getValue("channel")
                            .orEmpty()
                            .take(limits.maxTextChars)
                        val matchedChannelId = resolveMatchedChannelId(channelXmlId)
                        if (matchedChannelId.isBlank()) {
                            currentProgram = null
                            return
                        }
                        enforceChannelLimit(channelIds, channelXmlId, limits.maxChannels)
                        val startMs = parseXmltvTimeToEpochMillis(attributes.getValue("start").orEmpty())
                        if (startMs <= 0L) {
                            currentProgram = null
                            return
                        }
                        pendingOpenPrograms.remove(channelXmlId)?.let { pending ->
                            pending.endTime = inferMissingStopTime(pending.startTime, nextStartTimeMs = startMs)
                            emitProgram(pending)
                        }
                        val rawStop = attributes.getValue("stop").orEmpty().trim()
                        if (rawStop.isBlank()) {
                            currentProgram = if (activeWindow.let { it != null && startMs > it.endMs }) {
                                null
                            } else {
                                ProgramBuilder(
                                    channelId = channelXmlId,
                                    resolvedChannelId = matchedChannelId,
                                    startTime = startMs,
                                    endTime = -1L
                                )
                            }
                        } else {
                            val stopMs = parseXmltvTimeToEpochMillis(rawStop)
                            val inWindow = activeWindow?.overlaps(startMs, stopMs) != false
                            currentProgram = if (stopMs > startMs && inWindow) {
                                ProgramBuilder(
                                    channelId = channelXmlId,
                                    resolvedChannelId = matchedChannelId,
                                    startTime = startMs,
                                    endTime = stopMs
                                )
                            } else {
                                null
                            }
                        }
                    }

                    "display-name" -> {
                        if (currentChannelId != null) {
                            currentTag = qName
                            currentLang = attributes.getValue("lang").orEmpty()
                            textBuffer.setLength(0)
                        }
                    }

                    "title", "desc", "category", "sub-title" -> {
                        if (currentProgram != null) {
                            currentTag = qName
                            currentLang = attributes.getValue("lang").orEmpty()
                            textBuffer.setLength(0)
                        }
                    }

                    "icon" -> {
                        val iconUrl = attributes.getValue("src")
                            .orEmpty()
                            .trim()
                            .take(limits.maxTextChars)
                        if (currentProgram != null) {
                            currentProgram?.iconUrl = iconUrl
                        } else if (iconUrl.isNotBlank() && currentChannelId?.isNotBlank() == true && currentChannelIcon == null) {
                            currentChannelIcon = iconUrl
                        }
                    }
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                checkCancellation()
                if (currentTag != null) {
                    val remaining = limits.maxTextChars - textBuffer.length
                    if (remaining > 0) {
                        textBuffer.append(ch, start, minOf(length, remaining))
                    }
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String) {
                val text = if (currentTag == qName) textBuffer.toString().trim() else ""
                when (qName) {
                    "channel" -> {
                        currentChannelId?.takeIf(String::isNotBlank)?.let { id ->
                            val existingNames = channelDisplayNames[id]
                            val combinedNames = if (existingNames != null) {
                                existingNames + currentChannelDisplayNames
                            } else {
                                currentChannelDisplayNames
                            }
                            val matchedId = matchEpgChannelId(id, combinedNames, channelIdMap)
                            if (!matchedId.isNullOrBlank()) {
                                enforceChannelLimit(channelIds, id, limits.maxChannels)
                                if (currentChannelDisplayNames.isNotEmpty()) {
                                    val names = channelDisplayNames.getOrPut(id) { mutableListOf() }
                                    currentChannelDisplayNames.forEach { name ->
                                        if (name !in names && names.size < limits.maxDisplayNamesPerChannel) {
                                            names.add(name)
                                        }
                                    }
                                }
                                cacheResolvedChannel(id, matchedId)
                                currentChannelIcon?.let { icon -> channelIcons.putIfAbsent(id, icon) }
                            } else {
                                cacheResolvedChannel(id, "")
                            }
                        }
                        currentChannelId = null
                        currentChannelDisplayNames.clear()
                        currentChannelIcon = null
                    }

                    "display-name" -> {
                        if (text.isNotBlank() && currentChannelId?.isNotBlank() == true) {
                            if (text !in currentChannelDisplayNames &&
                                currentChannelDisplayNames.size < limits.maxDisplayNamesPerChannel
                            ) {
                                currentChannelDisplayNames.add(text)
                            }
                        }
                    }

                    "title" -> currentProgram?.consumeTitle(text, currentLang)
                    "desc" -> currentProgram?.consumeDescription(text, currentLang)
                    "category" -> currentProgram?.consumeCategory(text)
                    "sub-title" -> currentProgram?.consumeSubTitle(text)
                    "programme" -> {
                        currentProgram?.let { builder ->
                            when {
                                builder.isValid() -> emitProgram(builder)
                                builder.isPendingStop() -> pendingOpenPrograms[builder.channelId] = builder
                            }
                        }
                        currentProgram = null
                    }
                }

                if (currentTag == qName) {
                    currentTag = null
                    currentLang = ""
                    textBuffer.setLength(0)
                }
            }

            override fun endDocument() {
                pendingOpenPrograms.values.forEach { pending ->
                    pending.endTime = inferMissingStopTime(pending.startTime, nextStartTimeMs = null)
                    emitProgram(pending)
                }
                pendingOpenPrograms.clear()
                flushBatch()
            }
        })
        checkCancellation()
        if (!rootSeen) throw XmltvDocumentException()

        val resolvedChannelIcons = linkedMapOf<String, String>()
        channelIcons.forEach { (xmlChannelId, iconUrl) ->
            val resolvedChannelId = matchEpgChannelId(
                xmlChannelId = xmlChannelId,
                displayNames = channelDisplayNames[xmlChannelId].orEmpty(),
                channelIdMap = channelIdMap
            )
            if (!resolvedChannelId.isNullOrBlank()) {
                resolvedChannelIcons.putIfAbsent(resolvedChannelId, iconUrl)
            }
        }

        Timber.d(
            "XMLTV stream-parsed %d total programs and %d channel icons",
            totalProgramCount,
            resolvedChannelIcons.size
        )
        return XmltvParseResult(emptyList(), resolvedChannelIcons)
    }

    private fun SAXParserFactory.disableFeature(feature: String) {
        runCatching { setFeature(feature, false) }
    }

    private fun enforceChannelLimit(
        channelIds: MutableSet<String>,
        channelId: String,
        maxChannels: Int
    ) {
        if (channelId !in channelIds && channelIds.size >= maxChannels) {
            throw XmltvParseLimitExceededException("channel count", maxChannels)
        }
        channelIds.add(channelId)
    }

    // ─── Builder helpers ────────────────────────────────────────────────────────

    private class ProgramBuilder(
        val channelId: String,
        val resolvedChannelId: String,
        val startTime: Long,
        var endTime: Long
    ) {
        var title: String = ""
        var description: String = ""
        var genre: String = ""
        var iconUrl: String = ""
        var subTitle: String = ""

        fun consumeTitle(text: String, lang: String) {
            if (text.isBlank()) return
            if (title.isBlank() || lang.startsWith("tr") || lang.startsWith("en")) {
                title = text
            }
        }

        fun consumeDescription(text: String, lang: String) {
            if (text.isBlank()) return
            if (description.isBlank() || lang.startsWith("tr") || lang.startsWith("en")) {
                description = text
            }
        }

        fun consumeCategory(text: String) {
            if (text.isNotBlank() && genre.isBlank()) {
                genre = text
            }
        }

        fun consumeSubTitle(text: String) {
            if (text.isNotBlank() && subTitle.isBlank()) {
                subTitle = text
            }
        }

        fun isValid() = title.isNotBlank() && startTime > 0 && endTime > startTime

        fun isPendingStop() = title.isNotBlank() && startTime > 0 && endTime < 0L

        fun deduplicationKey(): String = "$channelId\u0000$startTime\u0000$endTime\u0000$title"

        fun build(resolvedChannelId: String = channelId) = EpgProgramEntity(
            channelId = resolvedChannelId,
            title = buildFullTitle(),
            description = description,
            startTime = startTime,
            endTime = endTime,
            posterUrl = iconUrl,
            genre = genre
        )

        private fun buildFullTitle(): String {
            return if (subTitle.isNotBlank()) "$title: $subTitle" else title
        }
    }

    private companion object {
        const val RESOLVED_CHANNEL_CACHE_LIMIT = 8_192
    }
}

internal const val DEFAULT_XMLTV_MISSING_STOP_DURATION_MS = 60L * 60L * 1000L
internal const val MAX_INFERRED_XMLTV_PROGRAM_DURATION_MS = 24L * 60L * 60L * 1000L

internal fun inferMissingStopTime(
    startTimeMs: Long,
    nextStartTimeMs: Long?,
    defaultDurationMs: Long = DEFAULT_XMLTV_MISSING_STOP_DURATION_MS,
    maxInferredDurationMs: Long = MAX_INFERRED_XMLTV_PROGRAM_DURATION_MS
): Long = if (
    nextStartTimeMs != null &&
    nextStartTimeMs > startTimeMs &&
    nextStartTimeMs - startTimeMs <= maxInferredDurationMs
) {
    nextStartTimeMs
} else {
    startTimeMs + defaultDurationMs
}

internal data class XmltvTimeWindow(
    val startMs: Long,
    val endMs: Long,
    /** The moment the guide is for; the last part of the window to be given up. */
    val focusMs: Long = startMs + (endMs - startMs) / 2
) {
    init {
        require(endMs >= startMs) { "endMs must not precede startMs" }
    }

    /** History goes first, then half of what is ahead; null once only the nearest hours are left. */
    fun narrowed(): XmltvTimeWindow? {
        val past = focusMs - startMs
        val future = endMs - focusMs
        return when {
            past > DAY_MS -> copy(startMs = focusMs - maxOf(DAY_MS, past / 3))
            future / 2 >= MIN_FUTURE_MS -> copy(endMs = focusMs + future / 2)
            else -> null
        }
    }

    fun overlaps(programStartMs: Long, programEndMs: Long): Boolean =
        programEndMs >= startMs && programStartMs <= endMs

    companion object {
        const val DEFAULT_PAST_RETENTION_MS = 7L * 24 * 60 * 60 * 1000L
        const val DEFAULT_FUTURE_HORIZON_MS = 14L * 24 * 60 * 60 * 1000L

        fun around(
            nowMs: Long,
            pastRetentionMs: Long = DEFAULT_PAST_RETENTION_MS,
            futureHorizonMs: Long = DEFAULT_FUTURE_HORIZON_MS
        ): XmltvTimeWindow = XmltvTimeWindow(
            startMs = nowMs - pastRetentionMs,
            endMs = nowMs + futureHorizonMs,
            focusMs = nowMs
        )

        private const val DAY_MS = 24L * 60 * 60 * 1000L
        private const val MIN_FUTURE_MS = 6L * 60 * 60 * 1000L
    }
}

internal data class XmltvParserLimits(
    val maxPrograms: Int = 150_000,
    val maxChannels: Int = 50_000,
    val maxTextChars: Int = 16_384,
    val maxDisplayNamesPerChannel: Int = 8
) {
    init {
        require(maxPrograms > 0)
        require(maxChannels > 0)
        require(maxTextChars > 0)
        require(maxDisplayNamesPerChannel > 0)
    }
}

internal class XmltvParseLimitExceededException(
    limitName: String,
    limit: Int
) : IOException("XMLTV $limitName exceeds the configured limit of $limit")

class XmltvDocumentException : IOException("Invalid XMLTV document")

private fun Throwable.findXmltvInputFailure(): Throwable? {
    var candidate: Throwable? = this
    val visited = hashSetOf<Throwable>()
    while (candidate != null && visited.add(candidate)) {
        if (candidate is IOException || candidate is kotlinx.coroutines.CancellationException) return candidate
        candidate = candidate.cause
    }
    return null
}

data class XmltvParseResult(
    val programs: List<EpgProgramEntity> = emptyList(),
    val channelIcons: Map<String, String> = emptyMap()
)

/**
 * Data class for EPG program used in the UI (not the Room entity).
 */
data class EpgProgram(
    val channelId: String,
    val title: String,
    val description: String = "",
    val startTime: Long,
    val endTime: Long,
    val posterUrl: String = "",
    val genre: String = ""
) {
    val durationMs: Long get() = endTime - startTime
    val isCurrentlyAiring: Boolean get() {
        val now = System.currentTimeMillis()
        return startTime <= now && endTime > now
    }
    val progressFraction: Float get() {
        if (!isCurrentlyAiring) return 0f
        val now = System.currentTimeMillis()
        return ((now - startTime).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }
}

fun EpgProgramEntity.toUiModel() = EpgProgram(
    channelId = channelId,
    title = title,
    description = description,
    startTime = startTime,
    endTime = endTime,
    posterUrl = posterUrl,
    genre = genre
)

/**
 * Parse an XMLTV time string to epoch milliseconds.
 *
 * Accepts `20240419120000 +0300`, any shorter form the DTD allows (`202404191200`), and the zone
 * written as `+03:00`, `Z`, `UTC`, `GMT` or a zone name.
 *
 * When the string carries no usable zone it is read in [fallbackZone] (the device zone by
 * default). The DTD asks for UTC, but feeds without an offset are written in local time, and this
 * matches [parseXtreamDateMs] in XtreamEpgParser; UTC would shift "now playing" by the offset.
 *
 * @return epoch millis, or -1L if the string is blank/unparseable.
 */
internal fun parseXmltvTimeToEpochMillis(
    timeStr: String,
    fallbackZone: ZoneId = ZoneId.systemDefault()
): Long {
    val cleaned = timeStr.trim()
    val digits = cleaned.takeWhile { it in '0'..'9' }
    if (digits.length !in 8..14 || digits.length % 2 != 0) {
        if (cleaned.isNotEmpty()) Timber.w("Cannot parse XMLTV time")
        return -1L
    }
    return try {
        LocalDateTime.of(
            digits.substring(0, 4).toInt(), digits.timePart(4), digits.timePart(6),
            digits.timePart(8), digits.timePart(10), digits.timePart(12)
        ).atZone(xmltvZone(cleaned.drop(digits.length).trim()) ?: fallbackZone).toInstant().toEpochMilli()
    } catch (_: DateTimeException) {
        Timber.w("Cannot parse XMLTV time")
        -1L
    }
}

private fun String.timePart(index: Int): Int = if (index < length) substring(index, index + 2).toInt() else 0

private fun xmltvZone(value: String): ZoneId? = if (value.isEmpty()) null else try {
    // ZoneId reads "+0300", "+03:00", "Z", "UTC", "GMT", "UTC+3" and region names.
    ZoneId.of(value, ZoneId.SHORT_IDS)
} catch (_: DateTimeException) {
    null
}
