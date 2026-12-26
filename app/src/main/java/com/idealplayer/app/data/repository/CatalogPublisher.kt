package com.idealplayer.app.data.repository

import com.idealplayer.app.core.common.isUsableArtworkUrl
import com.idealplayer.app.core.database.CategoryDao
import com.idealplayer.app.core.database.ChannelDao
import com.idealplayer.app.core.database.ChannelEntity
import com.idealplayer.app.core.database.EpisodeDao
import com.idealplayer.app.core.database.EpisodeEntity
import com.idealplayer.app.core.database.MovieDao
import com.idealplayer.app.core.database.MovieEntity
import com.idealplayer.app.core.database.SeriesDao
import com.idealplayer.app.core.database.SeriesEntity
import com.idealplayer.app.core.model.ContentType
import com.idealplayer.app.core.security.SecretEnvelopeCodec
import com.idealplayer.app.data.parser.XtreamContentSection
import com.idealplayer.app.data.repository.CatalogStagingStore.Companion.BACKDROP
import com.idealplayer.app.data.repository.CatalogStagingStore.Companion.POSTER
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Brings a staged catalog into the main database in two steps.
 *
 * [prepare] does everything slow, matching rows with their stored versions, lending artwork and
 * encrypting addresses, while the app keeps reading and writing normally. [publish] runs inside the
 * caller's transaction, which blocks every other writer and each screen that opens meanwhile, so it
 * only writes the rows that differ. It reads their state again, because a favourite or a watch
 * position may have changed since [prepare].
 */
internal class CatalogPublisher(
    private val channelDao: ChannelDao,
    private val movieDao: MovieDao,
    private val seriesDao: SeriesDao,
    private val episodeDao: EpisodeDao,
    private val categoryDao: CategoryDao,
    private val secretCodec: SecretEnvelopeCodec,
    private val staging: CatalogStagingStore,
    private val sections: Set<XtreamContentSection>,
    /** M3U lists carry their episodes. Xtream episodes load per series and stay while it exists. */
    private val listHasEpisodes: Boolean,
    private val syncTime: Long
) {
    private val playlistId = staging.playlistId
    private val index = staging.stateIndex

    suspend fun prepare(onItemsPrepared: (Int) -> Unit) {
        if (XtreamContentSection.LIVE in sections) prepareChannels(onItemsPrepared)
        if (XtreamContentSection.MOVIES in sections) prepareMovies(onItemsPrepared)
        if (XtreamContentSection.SERIES in sections) {
            prepareSeries(onItemsPrepared)
            if (listHasEpisodes) prepareEpisodes(onItemsPrepared)
        }
    }

    /** Returns how many rows were written. */
    suspend fun publish(): Int {
        var written = 0
        if (XtreamContentSection.LIVE in sections) {
            forEachRemoved("channel", channelDao::deleteByIds)
            written += write(
                read = { staging.readChannels(PAGE, it, ready = true) }, stored = channelDao::getByIds, id = ChannelEntity::id,
                merge = ChannelEntity::withPreservedState, insert = channelDao::insertAll, update = channelDao::updateAll
            )
            categoryDao.deleteByPlaylistAndContentType(playlistId, ContentType.LIVE.name)
        }
        if (XtreamContentSection.MOVIES in sections) {
            forEachRemoved("movie", movieDao::deleteByIds)
            written += write(
                read = { staging.readMovies(PAGE, it, ready = true) }, stored = movieDao::getByIds, id = MovieEntity::id,
                merge = { row, previous -> row.withPreservedState(previous, syncTime) },
                insert = movieDao::insertAll, update = movieDao::updateAll
            )
            categoryDao.deleteByPlaylistAndContentType(playlistId, ContentType.MOVIE.name)
        }
        if (XtreamContentSection.SERIES in sections) {
            if (listHasEpisodes) forEachRemoved("episode", episodeDao::deleteByIds)
            forEachRemoved("series") { ids ->
                if (!listHasEpisodes) episodeDao.deleteBySeriesIds(ids)
                seriesDao.deleteByIds(ids)
            }
            written += write(
                read = { staging.readSeries(PAGE, it, ready = true) }, stored = seriesDao::getByIds, id = SeriesEntity::id,
                merge = { row, previous -> row.withPreservedState(previous, syncTime) },
                insert = seriesDao::insertAll, update = seriesDao::updateAll
            )
            if (listHasEpisodes) {
                written += write(
                    read = { after -> withStoredSeries(staging.readEpisodes(PAGE, after, ready = true)) },
                    stored = episodeDao::getByIds, id = EpisodeEntity::id, merge = EpisodeEntity::withPreservedState,
                    insert = episodeDao::insertAll, update = episodeDao::updateAll
                )
                seriesDao.recountEpisodes(playlistId)
            }
            categoryDao.deleteByPlaylistAndContentType(playlistId, ContentType.SERIES.name)
        }
        var offset = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val categories = staging.readCategories(PAGE, offset).ifEmpty { break }
            categoryDao.insertAll(categories)
            offset += categories.size
        }
        return written
    }

    private suspend fun prepareChannels(onItemsPrepared: (Int) -> Unit) {
        remember({ channelDao.getRefreshPage(playlistId, it, PAGE) }, ChannelEntity::id) { rows ->
            val sources = rows.associate { it.id to plainSource(it.streamId > 0, it.streamUrl, it.catchupSource) }
            index.rememberChannels(rows.map { row ->
                sources[row.id]?.let { row.copy(streamUrl = it[0], catchupSource = it[1]) }
                    ?: if (row.streamId > 0) row else row.copy(streamUrl = secretCodec.decryptOrEmpty(row.streamUrl))
            }) { sources[it.id]?.joinToString("\n") }
        }
        plan(
            table = "channels", kind = "channel", posterColumn = "logoUrl",
            read = { staging.readChannels(PAGE, it) }, stored = channelDao::getByIds, id = ChannelEntity::id,
            identity = ChannelEntity::contentIdentity, merge = ChannelEntity::withPreservedState,
            source = { it.streamUrl + "\n" + it.catchupSource },
            sameAsStored = { merged, previous ->
                merged.copy(streamUrl = previous.streamUrl, catchupSource = previous.catchupSource) == previous
            },
            poster = ChannelEntity::logoUrl, backdrop = null, onItemsPrepared = onItemsPrepared
        )
        lendArtwork("channels", "channel", "logoUrl", keys = {
            ChannelEntity(playlistId = playlistId, name = it.name, epgChannelId = it.epgChannelId, streamUrl = "", searchKey = "")
                .artworkLookupKeys()
        }) { ids ->
            channelDao.getByIds(ids).map { ArtworkRow(it.id, it.name, it.epgChannelId, 0, it.logoUrl, "", 0) }
        }
        seal("channels", listOf("streamUrl", "catchupSource"))
    }

    private suspend fun prepareMovies(onItemsPrepared: (Int) -> Unit) {
        remember({ movieDao.getRefreshPage(playlistId, it, PAGE) }, MovieEntity::id) { rows ->
            val sources = rows.associate { it.id to plainSource(it.streamId > 0, it.streamUrl) }
            index.rememberMovies(rows.map { row ->
                sources[row.id]?.let { row.copy(streamUrl = it[0]) }
                    ?: if (row.streamId > 0) row else row.copy(streamUrl = secretCodec.decryptOrEmpty(row.streamUrl))
            }) { sources[it.id]?.single() }
        }
        plan(
            table = "movies", kind = "movie", posterColumn = "posterUrl",
            read = { staging.readMovies(PAGE, it) }, stored = movieDao::getByIds, id = MovieEntity::id,
            identity = MovieEntity::contentIdentity, merge = { row, previous -> row.withPreservedState(previous, syncTime) },
            source = MovieEntity::streamUrl,
            sameAsStored = { merged, previous -> merged.copy(streamUrl = previous.streamUrl) == previous },
            poster = MovieEntity::posterUrl, backdrop = MovieEntity::backdropUrl, onItemsPrepared = onItemsPrepared
        )
        lendArtwork("movies", "movie", "posterUrl", ::titleKeys) { ids ->
            movieDao.getByIds(ids).map { ArtworkRow(it.id, it.name, "", it.year, it.posterUrl, it.backdropUrl, 0) }
        }
        seal("movies", listOf("streamUrl"))
    }

    private suspend fun prepareSeries(onItemsPrepared: (Int) -> Unit) {
        remember({ seriesDao.getRefreshPage(playlistId, it, PAGE) }, SeriesEntity::id, index::rememberSeries)
        plan(
            table = "series", kind = "series", posterColumn = "posterUrl",
            read = { staging.readSeries(PAGE, it) }, stored = seriesDao::getByIds, id = SeriesEntity::id,
            identity = SeriesEntity::contentIdentity, merge = { row, previous -> row.withPreservedState(previous, syncTime) },
            source = { "" }, sameAsStored = { merged, previous -> merged == previous },
            poster = SeriesEntity::posterUrl, backdrop = SeriesEntity::backdropUrl, onItemsPrepared = onItemsPrepared
        )
        lendArtwork("series", "series", "posterUrl", ::titleKeys) { ids ->
            seriesDao.getByIds(ids).map { ArtworkRow(it.id, it.name, "", it.year, it.posterUrl, it.backdropUrl, 0) }
        }
    }

    private suspend fun prepareEpisodes(onItemsPrepared: (Int) -> Unit) {
        remember({ episodeDao.getRefreshPage(playlistId, it, PAGE) }, EpisodeEntity::id) { rows ->
            val sources = rows.associate { it.id to plainSource(false, it.streamUrl) }
            index.rememberEpisodes(rows.map { row ->
                row.copy(streamUrl = sources[row.id]?.single() ?: secretCodec.decryptOrEmpty(row.streamUrl))
            }) { sources[it.id]?.single() }
        }
        plan(
            table = "episodes", kind = "episode", posterColumn = null,
            read = { after ->
                val page = staging.readEpisodes(PAGE, after)
                val seriesIds = staging.storedSeriesIds(page.mapTo(mutableSetOf()) { it.value.first })
                page.map { StagedRow(it.rowId, it.storedId, it.value.second.copy(seriesId = seriesIds.getValue(it.value.first))) }
            },
            stored = episodeDao::getByIds, id = EpisodeEntity::id, identity = EpisodeEntity::contentIdentity,
            merge = EpisodeEntity::withPreservedState, source = EpisodeEntity::streamUrl,
            sameAsStored = { merged, previous -> merged.seriesId > 0 && merged.copy(streamUrl = previous.streamUrl) == previous },
            poster = null, backdrop = null, onItemsPrepared = onItemsPrepared
        )
        seal("episodes", listOf("streamUrl"))
    }

    /**
     * The plain addresses of a stored row, or null when it has to be written again: not in a batch
     * envelope yet, or unreadable. A single envelope costs one Keystore call per value, too slow for
     * a whole catalog, and Xtream rows ([hasProviderId]) are recognised without their address.
     */
    private fun plainSource(hasProviderId: Boolean, vararg values: String): List<String>? {
        if (values.any { it.isNotBlank() && !it.startsWith(SecretEnvelopeCodec.BATCH_PREFIX) }) return null
        val plain = values.map(secretCodec::decryptOrEmpty)
        val unreadable = values.indices.any { values[it].isNotBlank() && plain[it].isBlank() }
        return plain.takeUnless { unreadable && hasProviderId }
    }

    private suspend fun <T> remember(load: suspend (Long) -> List<T>, id: (T) -> Long, save: (List<T>) -> Unit) {
        var afterId = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = load(afterId).ifEmpty { return }
            save(page)
            afterId = id(page.last())
        }
    }

    private suspend fun <T> plan(
        table: String, kind: String, posterColumn: String?,
        read: (Long) -> List<StagedRow<T>>, stored: suspend (List<Long>) -> List<T>, id: (T) -> Long,
        identity: (T) -> ContentIdentity, merge: (T, T?) -> T, source: (T) -> String, sameAsStored: (T, T) -> Boolean,
        poster: ((T) -> String)?, backdrop: ((T) -> String)?, onItemsPrepared: (Int) -> Unit
    ) {
        var afterRowId = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = read(afterRowId).ifEmpty { return }
            val claims = index.claim(kind, page.map { identity(it.value) })
            val previousById = claims.filterNotNull().map { it.id }.let { if (it.isEmpty()) emptyMap() else stored(it).associateBy(id) }
            val keptPosters = mutableMapOf<Long, String>()
            val keptBackdrops = mutableMapOf<Long, String>()
            staging.savePlan(table, page.zip(claims) { row, claim ->
                val previous = claim?.let { previousById[it.id] }
                val merged = merge(row.value, previous)
                fun missing(read: ((T) -> String)?, slot: Int, kept: MutableMap<Long, String>): Int = when {
                    read == null -> 0
                    !isUsableArtworkUrl(read(merged)) -> slot
                    else -> 0.also { if (read(merged) != read(row.value)) kept[row.rowId] = read(merged) }
                }
                RowPlan(
                    rowId = row.rowId,
                    storedId = previous?.let(id) ?: 0L,
                    write = previous == null || claim.source != index.sourceDigest(source(row.value)) || !sameAsStored(merged, previous),
                    missingArtwork = missing(poster, POSTER, keptPosters) or missing(backdrop, BACKDROP, keptBackdrops)
                )
            })
            // Artwork only the stored row had: other rows of the same title may borrow it.
            if (keptPosters.isNotEmpty() && posterColumn != null) staging.saveArtwork(table, posterColumn, keptPosters, write = false)
            if (keptBackdrops.isNotEmpty()) staging.saveArtwork(table, "backdropUrl", keptBackdrops, write = false)
            onItemsPrepared(page.size)
            afterRowId = page.last().rowId
        }
    }

    private fun titleKeys(row: ArtworkRow): List<String> = listOfNotNull(catalogArtworkKey(row.name, row.year))

    /** Fills missing artwork from rows with the same title, then from stored rows about to go. */
    private suspend fun lendArtwork(
        table: String, kind: String, posterColumn: String, keys: (ArtworkRow) -> List<String>,
        loadStored: suspend (List<Long>) -> List<ArtworkRow>
    ) {
        fun ArtworkRow.usable(slot: Int) = isUsableArtworkUrl(if (slot == POSTER) poster else backdrop)
        val lacking = staging.artworkSlots(table, lacking = true).let { if (table == "channels") it and POSTER else it }
        if (lacking == 0) return
        val slots = listOf(POSTER, BACKDROP).filter { it and lacking != 0 }
        var offered = staging.artworkSlots(table, lacking = false)
        forEachRemoved(kind) { ids ->
            val rows = loadStored(ids)
            slots.forEach { slot -> if (rows.any { it.usable(slot) }) offered = offered or slot }
        }
        val wanted = slots.filter { it and offered != 0 }
        if (wanted.isEmpty()) return

        val artwork = staging.artworkIndex
        fun offer(row: ArtworkRow, keys: List<String>) = wanted.forEach { slot ->
            artwork.offer(kind, keys, slot, if (slot == POSTER) row.poster else row.backdrop)
        }
        var afterRowId = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = staging.artworkPage(table, afterRowId, PAGE).ifEmpty { break }
            artwork.transaction {
                page.forEach { row ->
                    val rowKeys = keys(row)
                    offer(row, rowKeys)
                    wanted.forEach { slot -> if (row.missing and slot != 0) want(kind, slot, row.rowId, rowKeys) }
                }
            }
            afterRowId = page.last().rowId
        }
        forEachRemoved(kind) { ids ->
            val rows = loadStored(ids)
            artwork.transaction { rows.forEach { offer(it, keys(it)) } }
        }
        wanted.forEach { slot ->
            var after = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val matches = artwork.matches(kind, slot, after, PAGE).ifEmpty { break }
                staging.saveArtwork(table, if (slot == POSTER) posterColumn else "backdropUrl", matches, write = true)
                after = matches.keys.max()
            }
        }
    }

    private suspend fun seal(table: String, columns: List<String>) {
        var afterRowId = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = staging.sealedPage(table, columns, afterRowId, PAGE).ifEmpty { return }
            val sealed = secretCodec.encryptBatch(page.flatMap { it.second }).chunked(columns.size)
            staging.saveSealed(table, columns, page.mapIndexed { position, row -> row.first to sealed[position] })
            afterRowId = page.last().first
        }
    }

    private suspend fun forEachRemoved(kind: String, action: suspend (List<Long>) -> Unit) {
        var afterId = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val ids = index.unclaimedPage(kind, afterId, PAGE).ifEmpty { return }
            action(ids)
            afterId = ids.last()
        }
    }

    private suspend fun withStoredSeries(page: List<StagedRow<Pair<String, EpisodeEntity>>>): List<StagedRow<EpisodeEntity?>> {
        if (page.isEmpty()) return emptyList()
        val byName = seriesDao.getByNames(playlistId, page.map { it.value.first }.distinct()).associateBy { it.name }
        return page.map { row ->
            StagedRow(row.rowId, row.storedId, byName[row.value.first]?.let { row.value.second.copy(seriesId = it.id) })
        }
    }

    /** A null value has nowhere to go and is skipped. */
    private suspend fun <T : Any> write(
        read: suspend (Long) -> List<StagedRow<out T?>>, stored: suspend (List<Long>) -> List<T>, id: (T) -> Long,
        merge: (T, T?) -> T, insert: suspend (List<T>) -> Unit, update: suspend (List<T>) -> Unit
    ): Int {
        var written = 0
        var afterRowId = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = read(afterRowId).ifEmpty { return written }
            val storedIds = page.mapNotNull { row -> row.storedId.takeIf { it > 0 } }
            val currentById = if (storedIds.isEmpty()) emptyMap() else stored(storedIds).associateBy(id)
            val (changed, added) = page.mapNotNull { row ->
                row.value?.let { value -> merge(value, currentById[row.storedId]) }
            }.partition { id(it) > 0 }
            if (changed.isNotEmpty()) update(changed)
            if (added.isNotEmpty()) insert(added)
            written += changed.size + added.size
            afterRowId = page.last().rowId
        }
    }

    private companion object {
        const val PAGE = 500
    }
}
