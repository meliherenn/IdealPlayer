package com.idealplayer.app.data.repository

import android.database.sqlite.SQLiteDatabase
import com.idealplayer.app.core.common.isUsableArtworkUrl
import com.idealplayer.app.core.database.ChannelEntity
import com.idealplayer.app.core.database.EpisodeEntity
import com.idealplayer.app.core.database.MovieEntity
import com.idealplayer.app.core.database.SeriesEntity
import com.idealplayer.app.core.security.SecretEnvelopeCodec
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/** Disk-backed refresh state. Neither old catalogs nor claimed identities accumulate in the heap. */
internal class CatalogStateIndex(
    private val db: SQLiteDatabase,
    private val codec: SecretEnvelopeCodec,
    private val lock: Any = Any()
) {
    // The random salt exists only for this import. Secret-bearing natural keys never reach disk.
    private val salt = ByteArray(32).also(SecureRandom()::nextBytes)
    private val json = Json

    init {
        synchronized(lock) {
            db.execSQL("CREATE TABLE prior_state (kind TEXT NOT NULL, source_id INTEGER NOT NULL, lookup TEXT NOT NULL, label TEXT NOT NULL, payload TEXT NOT NULL, claimed INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(kind, source_id))")
            // claim() must always use this index. Ordering by source_id tempts SQLite into walking the
            // (kind, source_id) primary key and checking every row of that kind per claim — O(n²)
            // over a refresh (minutes for ~10k movies on a TV stick, holding the publish
            // transaction the whole time) — so the queries name it with INDEXED BY.
            db.execSQL("CREATE INDEX prior_state_lookup ON prior_state(kind, lookup, claimed, label, source_id)")
            db.execSQL("CREATE TABLE prior_alias (kind TEXT NOT NULL, alias TEXT NOT NULL, source_id INTEGER NOT NULL, PRIMARY KEY(kind, alias, source_id)) WITHOUT ROWID")
            // Every identity of the new catalog, so an approximate match never takes a previous row
            // whose exact counterpart is still to come on a later page.
            db.execSQL("CREATE TABLE incoming (kind TEXT NOT NULL, lookup TEXT NOT NULL, label TEXT NOT NULL, PRIMARY KEY(kind, lookup, label)) WITHOUT ROWID")
            db.execSQL("CREATE TABLE catalog_artwork (kind TEXT NOT NULL, lookup TEXT NOT NULL, slot TEXT NOT NULL, value TEXT NOT NULL, PRIMARY KEY(kind, lookup, slot))")
        }
    }

    fun rememberChannels(rows: List<ChannelEntity>) = remember("channel", rows, ChannelEntity.serializer(), { it.id }, { it.contentIdentity() })
    fun rememberMovies(rows: List<MovieEntity>) = remember("movie", rows, MovieEntity.serializer(), { it.id }, { it.contentIdentity() })
    fun rememberSeries(rows: List<SeriesEntity>) = remember("series", rows, SeriesEntity.serializer(), { it.id }, { it.contentIdentity() })
    fun rememberEpisodes(rows: List<EpisodeEntity>) = remember("episode", rows, EpisodeEntity.serializer(), { it.id }, { it.contentIdentity() })

    fun expectChannels(rows: List<ChannelEntity>) = expect("channel", rows.map { it.contentIdentity() })
    fun expectMovies(rows: List<MovieEntity>) = expect("movie", rows.map { it.contentIdentity() })
    fun expectSeries(rows: List<SeriesEntity>) = expect("series", rows.map { it.contentIdentity() })
    fun expectEpisodes(rows: List<EpisodeEntity>) = expect("episode", rows.map { it.contentIdentity() })

    /** The new catalog no longer brings this kind; see [CatalogStagingStore.discardSection]. */
    fun forgetExpected(kind: String) = db.execSQL("DELETE FROM incoming WHERE kind = ?", arrayOf(kind))

    fun mergeChannels(rows: List<ChannelEntity>): List<ChannelEntity> = rows
        .zip(claim("channel", rows.map { it.contentIdentity() }, ChannelEntity.serializer()), ChannelEntity::withPreservedState)
        .map { row ->
            if (isUsableArtworkUrl(row.logoUrl)) row else row.copy(
                logoUrl = row.artworkLookupKeys().firstNotNullOfOrNull { artwork("channel", it, "poster") } ?: row.logoUrl
            )
        }

    fun mergeMovies(rows: List<MovieEntity>, syncTime: Long): List<MovieEntity> = rows
        .zip(claim("movie", rows.map { it.contentIdentity() }, MovieEntity.serializer())) { row, previous -> row.withPreservedState(previous, syncTime) }
        .map { row -> row.copy(
            posterUrl = resolveArtwork("movie", row.name, row.year, "poster", row.posterUrl),
            backdropUrl = resolveArtwork("movie", row.name, row.year, "backdrop", row.backdropUrl)
        ) }

    fun mergeSeries(rows: List<SeriesEntity>, syncTime: Long): List<SeriesEntity> = rows
        .zip(claim("series", rows.map { it.contentIdentity() }, SeriesEntity.serializer())) { row, previous -> row.withPreservedState(previous, syncTime) }
        .map { row -> row.copy(
            posterUrl = resolveArtwork("series", row.name, row.year, "poster", row.posterUrl),
            backdropUrl = resolveArtwork("series", row.name, row.year, "backdrop", row.backdropUrl)
        ) }

    fun mergeEpisodes(rows: List<EpisodeEntity>): List<EpisodeEntity> = rows
        .zip(claim("episode", rows.map { it.contentIdentity() }, EpisodeEntity.serializer()), EpisodeEntity::withPreservedState)

    fun episodePage(afterId: Long, limit: Int): List<EpisodeEntity> = db.rawQuery(
        "SELECT payload FROM prior_state WHERE kind = 'episode' AND source_id > ? ORDER BY source_id LIMIT ?",
        arrayOf(afterId.toString(), limit.toString())
    ).use { cursor -> buildList {
        while (cursor.moveToNext()) add(json.decodeFromString(EpisodeEntity.serializer(), codec.decryptOrEmpty(cursor.getString(0))))
    } }

    fun channelArtwork(rows: List<ChannelEntity>) = transaction {
        rows.forEach { row -> row.artworkLookupKeys().forEach { putArtwork("channel", it, "poster", row.logoUrl) } }
    }

    fun movieArtwork(rows: List<MovieEntity>) = transaction {
        rows.forEach { row -> catalogArtworkKey(row.name, row.year)?.let {
            putArtwork("movie", it, "poster", row.posterUrl)
            putArtwork("movie", it, "backdrop", row.backdropUrl)
        } }
    }

    fun seriesArtwork(rows: List<SeriesEntity>) = transaction {
        rows.forEach { row -> catalogArtworkKey(row.name, row.year)?.let {
            putArtwork("series", it, "poster", row.posterUrl)
            putArtwork("series", it, "backdrop", row.backdropUrl)
        } }
    }

    private fun <T> remember(kind: String, rows: List<T>, serializer: KSerializer<T>, id: (T) -> Long, identify: (T) -> ContentIdentity) = transaction {
        db.compileStatement("INSERT OR REPLACE INTO prior_state(kind, source_id, lookup, label, payload) VALUES (?, ?, ?, ?, ?)").use { stmt ->
            rows.forEach { row ->
                val identity = identify(row)
                stmt.bindString(1, kind)
                stmt.bindLong(2, id(row))
                stmt.bindString(3, digest(identity.key))
                stmt.bindString(4, digest(identity.label))
                stmt.bindString(5, codec.encrypt(json.encodeToString(serializer, row)))
                stmt.executeInsert()
                stmt.clearBindings()
                identity.fallbacks.forEach { alias ->
                    db.execSQL("INSERT OR IGNORE INTO prior_alias VALUES (?, ?, ?)", arrayOf<Any>(kind, digest(alias), id(row)))
                }
            }
        }
    }

    private fun expect(kind: String, identities: List<ContentIdentity>) = transaction {
        db.compileStatement("INSERT OR IGNORE INTO incoming VALUES (?, ?, ?)").use { stmt ->
            identities.forEach { identity ->
                stmt.bindString(1, kind)
                stmt.bindString(2, digest(identity.key))
                stmt.bindString(3, digest(identity.label))
                stmt.executeInsert()
                stmt.clearBindings()
            }
        }
    }

    /** One previous row per identity, in order. A previous row is never handed out twice. */
    private fun <T> claim(kind: String, identities: List<ContentIdentity>, serializer: KSerializer<T>): List<T?> = transaction {
        identities.map { identity ->
            val (sourceId, payload) = findPrevious(kind, identity) ?: return@map null
            db.execSQL("UPDATE prior_state SET claimed = 1 WHERE kind = ? AND source_id = ?", arrayOf<Any>(kind, sourceId))
            json.decodeFromString(serializer, codec.decryptOrEmpty(payload))
        }
    }

    private fun findPrevious(kind: String, identity: ContentIdentity): Pair<Long, String>? {
        val lookup = digest(identity.key)
        return firstRow(
            "SELECT source_id, payload FROM prior_state INDEXED BY prior_state_lookup " +
                "WHERE kind = ? AND lookup = ? AND claimed = 0 AND label = ? ORDER BY source_id LIMIT 1",
            kind, lookup, digest(identity.label)
        ) ?: firstRow(
            "SELECT source_id, payload FROM prior_state AS p INDEXED BY prior_state_lookup " +
                "WHERE kind = ? AND lookup = ? AND claimed = 0 AND NOT EXISTS (" +
                "SELECT 1 FROM incoming i WHERE i.kind = p.kind AND i.lookup = p.lookup AND i.label = p.label) " +
                "ORDER BY source_id LIMIT 1",
            kind, lookup
        ) ?: identity.fallbacks.firstNotNullOfOrNull { alias ->
            firstRow(
                "SELECT p.source_id, p.payload FROM prior_alias a CROSS JOIN prior_state p " +
                    "ON p.kind = a.kind AND p.source_id = a.source_id " +
                    "WHERE a.kind = ? AND a.alias = ? AND p.claimed = 0 AND NOT EXISTS (" +
                    "SELECT 1 FROM incoming i WHERE i.kind = p.kind AND i.lookup = p.lookup) " +
                    "ORDER BY a.source_id LIMIT 1",
                kind, digest(alias)
            )
        }
    }

    private fun firstRow(sql: String, vararg args: String): Pair<Long, String>? =
        db.rawQuery(sql, args).use { if (it.moveToFirst()) it.getLong(0) to it.getString(1) else null }

    private fun putArtwork(kind: String, key: String, slot: String, value: String) {
        if (isUsableArtworkUrl(value)) db.execSQL(
            "INSERT OR IGNORE INTO catalog_artwork VALUES (?, ?, ?, ?)", arrayOf(kind, digest(key), slot, codec.encrypt(value))
        )
    }

    private fun artwork(kind: String, key: String, slot: String): String? = db.rawQuery(
        "SELECT value FROM catalog_artwork WHERE kind = ? AND lookup = ? AND slot = ?", arrayOf(kind, digest(key), slot)
    ).use { if (it.moveToFirst()) codec.decryptOrEmpty(it.getString(0)).takeIf(::isUsableArtworkUrl) else null }

    private fun resolveArtwork(kind: String, name: String, year: Int, slot: String, current: String): String =
        if (isUsableArtworkUrl(current)) current else catalogArtworkKey(name, year)?.let { artwork(kind, it, slot) } ?: current

    private fun digest(key: String): String = MessageDigest.getInstance("SHA-256").run {
        update(salt)
        java.util.Base64.getEncoder().encodeToString(digest(key.toByteArray(Charsets.UTF_8)))
    }

    private inline fun <T> transaction(block: () -> T): T = synchronized(lock) {
        db.beginTransaction()
        try { return block().also { db.setTransactionSuccessful() } } finally { db.endTransaction() }
    }
}
