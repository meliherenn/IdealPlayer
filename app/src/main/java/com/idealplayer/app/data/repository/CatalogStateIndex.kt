package com.idealplayer.app.data.repository

import android.database.sqlite.SQLiteDatabase
import com.idealplayer.app.core.common.isUsableArtworkUrl
import com.idealplayer.app.core.database.ChannelEntity
import com.idealplayer.app.core.database.EpisodeEntity
import com.idealplayer.app.core.database.MovieEntity
import com.idealplayer.app.core.database.SeriesEntity
import java.security.MessageDigest
import java.security.SecureRandom

/** A stored row handed to one new row. [source] is the digest of its addresses, blank if not known. */
internal data class PreviousRow(val id: Long, val source: String)

/**
 * Disk-backed refresh state. Neither old catalogs nor claimed identities accumulate in the heap.
 * Only salted digests of the identities are kept; the rows themselves stay in the main database.
 */
internal class CatalogStateIndex(
    private val db: SQLiteDatabase,
    private val lock: Any = Any()
) {
    // The random salt exists only for this import. Secret-bearing natural keys never reach disk.
    private val salt = ByteArray(32).also(SecureRandom()::nextBytes)
    private val sha256 = MessageDigest.getInstance("SHA-256")

    init {
        synchronized(lock) {
            db.execSQL("CREATE TABLE prior_state (kind TEXT NOT NULL, source_id INTEGER NOT NULL, lookup TEXT NOT NULL, label TEXT NOT NULL, source TEXT NOT NULL, claimed INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(kind, source_id))")
            // claim() must always use this index. Ordering by source_id tempts SQLite into walking the
            // (kind, source_id) primary key and checking every row of that kind per claim — O(n²)
            // over a refresh (minutes for ~10k movies on a TV stick) — so the queries name it with
            // INDEXED BY.
            db.execSQL("CREATE INDEX prior_state_lookup ON prior_state(kind, lookup, claimed, label, source_id)")
            db.execSQL("CREATE TABLE prior_alias (kind TEXT NOT NULL, alias TEXT NOT NULL, source_id INTEGER NOT NULL, PRIMARY KEY(kind, alias, source_id)) WITHOUT ROWID")
            // Every identity of the new catalog, so an approximate match never takes a previous row
            // whose exact counterpart is still to come on a later page.
            db.execSQL("CREATE TABLE incoming (kind TEXT NOT NULL, lookup TEXT NOT NULL, label TEXT NOT NULL, PRIMARY KEY(kind, lookup, label)) WITHOUT ROWID")
        }
    }

    /** [source] returns the plain addresses of a row, or null when they should be written again anyway. */
    fun rememberChannels(rows: List<ChannelEntity>, source: (ChannelEntity) -> String?) = remember("channel", rows, { it.id }, { it.contentIdentity() }, source)
    fun rememberMovies(rows: List<MovieEntity>, source: (MovieEntity) -> String?) = remember("movie", rows, { it.id }, { it.contentIdentity() }, source)
    fun rememberSeries(rows: List<SeriesEntity>) = remember("series", rows, { it.id }, { it.contentIdentity() }, { "" })
    fun rememberEpisodes(rows: List<EpisodeEntity>, source: (EpisodeEntity) -> String?) = remember("episode", rows, { it.id }, { it.contentIdentity() }, source)

    fun expectChannels(rows: List<ChannelEntity>) = expect("channel", rows.map { it.contentIdentity() })
    fun expectMovies(rows: List<MovieEntity>) = expect("movie", rows.map { it.contentIdentity() })
    fun expectSeries(rows: List<SeriesEntity>) = expect("series", rows.map { it.contentIdentity() })
    fun expectEpisodes(rows: List<EpisodeEntity>) = expect("episode", rows.map { it.contentIdentity() })

    /** The new catalog no longer brings this kind; see [CatalogStagingStore.discardSection]. */
    fun forgetExpected(kind: String) = db.execSQL("DELETE FROM incoming WHERE kind = ?", arrayOf(kind))

    /** One previous row per identity, in order. A previous row is never handed out twice. */
    fun claim(kind: String, identities: List<ContentIdentity>): List<PreviousRow?> = transaction {
        db.compileStatement("UPDATE prior_state SET claimed = 1 WHERE kind = ? AND source_id = ?").use { stmt ->
            identities.map { identity ->
                findPrevious(kind, identity)?.also {
                    stmt.bindString(1, kind)
                    stmt.bindLong(2, it.id)
                    stmt.executeUpdateDelete()
                }
            }
        }
    }

    /** Stored rows the new catalog no longer has. Complete only after every new row was claimed. */
    fun unclaimedPage(kind: String, afterId: Long, limit: Int): List<Long> = db.rawQuery(
        "SELECT source_id FROM prior_state WHERE kind = ? AND source_id > ? AND claimed = 0 ORDER BY source_id LIMIT ?",
        arrayOf(kind, afterId.toString(), limit.toString())
    ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getLong(0)) } }

    fun sourceDigest(source: String): String = synchronized(lock) { digest(source) }

    private fun <T> remember(
        kind: String, rows: List<T>, id: (T) -> Long, identify: (T) -> ContentIdentity, source: (T) -> String?
    ) = transaction {
        db.compileStatement("INSERT OR REPLACE INTO prior_state(kind, source_id, lookup, label, source) VALUES (?, ?, ?, ?, ?)").use { stmt ->
            rows.forEach { row ->
                val identity = identify(row)
                stmt.bindString(1, kind)
                stmt.bindLong(2, id(row))
                stmt.bindString(3, digest(identity.key))
                stmt.bindString(4, digest(identity.label))
                stmt.bindString(5, source(row)?.let(::digest).orEmpty())
                stmt.executeInsert()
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
            }
        }
    }

    private fun findPrevious(kind: String, identity: ContentIdentity): PreviousRow? {
        val lookup = digest(identity.key)
        return firstRow(
            "SELECT source_id, source FROM prior_state INDEXED BY prior_state_lookup " +
                "WHERE kind = ? AND lookup = ? AND claimed = 0 AND label = ? ORDER BY source_id LIMIT 1",
            kind, lookup, digest(identity.label)
        ) ?: firstRow(
            "SELECT source_id, source FROM prior_state AS p INDEXED BY prior_state_lookup " +
                "WHERE kind = ? AND lookup = ? AND claimed = 0 AND NOT EXISTS (" +
                "SELECT 1 FROM incoming i WHERE i.kind = p.kind AND i.lookup = p.lookup AND i.label = p.label) " +
                "ORDER BY source_id LIMIT 1",
            kind, lookup
        ) ?: identity.fallbacks.firstNotNullOfOrNull { alias ->
            firstRow(
                "SELECT p.source_id, p.source FROM prior_alias a CROSS JOIN prior_state p " +
                    "ON p.kind = a.kind AND p.source_id = a.source_id " +
                    "WHERE a.kind = ? AND a.alias = ? AND p.claimed = 0 AND NOT EXISTS (" +
                    "SELECT 1 FROM incoming i WHERE i.kind = p.kind AND i.lookup = p.lookup) " +
                    "ORDER BY a.source_id LIMIT 1",
                kind, digest(alias)
            )
        }
    }

    private fun firstRow(sql: String, vararg args: String): PreviousRow? =
        db.rawQuery(sql, args).use { if (it.moveToFirst()) PreviousRow(it.getLong(0), it.getString(1)) else null }

    /** Call only while holding [lock]; the digest instance is shared. */
    private fun digest(key: String): String {
        sha256.update(salt)
        return java.util.Base64.getEncoder().encodeToString(sha256.digest(key.toByteArray(Charsets.UTF_8)))
    }

    private inline fun <T> transaction(block: () -> T): T = synchronized(lock) {
        db.beginTransaction()
        try { return block().also { db.setTransactionSuccessful() } } finally { db.endTransaction() }
    }
}

/**
 * Lends artwork between catalog rows with the same title. Building the keys is the slowest part of
 * a refresh, so [CatalogPublisher] uses this only when a row lacks artwork that another one has.
 */
internal class CatalogArtworkIndex(private val db: SQLiteDatabase, private val lock: Any) {
    init {
        synchronized(lock) {
            db.execSQL("CREATE TABLE artwork_offer (kind TEXT NOT NULL, lookup TEXT NOT NULL, slot INTEGER NOT NULL, value TEXT NOT NULL, PRIMARY KEY(kind, lookup, slot)) WITHOUT ROWID")
            db.execSQL("CREATE TABLE artwork_wanted (kind TEXT NOT NULL, slot INTEGER NOT NULL, row_id INTEGER NOT NULL, rank INTEGER NOT NULL, lookup TEXT NOT NULL, PRIMARY KEY(kind, slot, row_id, rank)) WITHOUT ROWID")
        }
    }

    fun transaction(block: CatalogArtworkIndex.() -> Unit) = synchronized(lock) {
        db.beginTransaction()
        try { block(); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }

    /** The first usable value offered for a key wins. */
    fun offer(kind: String, keys: List<String>, slot: Int, value: String) {
        if (isUsableArtworkUrl(value)) keys.forEach { key ->
            db.execSQL("INSERT OR IGNORE INTO artwork_offer VALUES (?, ?, ?, ?)", arrayOf<Any>(kind, key, slot, value))
        }
    }

    /** [keys] in order of preference. */
    fun want(kind: String, slot: Int, rowId: Long, keys: List<String>) = keys.forEachIndexed { rank, key ->
        db.execSQL("INSERT OR IGNORE INTO artwork_wanted VALUES (?, ?, ?, ?, ?)", arrayOf<Any>(kind, slot, rowId, rank, key))
    }

    fun matches(kind: String, slot: Int, afterRowId: Long, limit: Int): Map<Long, String> = db.rawQuery(
        // With MIN() SQLite takes the other columns from the row that has the minimum.
        "SELECT w.row_id, o.value, MIN(w.rank) FROM artwork_wanted w JOIN artwork_offer o " +
            "ON o.kind = w.kind AND o.lookup = w.lookup AND o.slot = w.slot " +
            "WHERE w.kind = ? AND w.slot = $slot AND w.row_id > ? GROUP BY w.row_id ORDER BY w.row_id LIMIT ?",
        arrayOf(kind, afterRowId.toString(), limit.toString())
    ).use { c -> buildMap { while (c.moveToNext()) put(c.getLong(0), c.getString(1)) } }
}
