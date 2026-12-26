package com.idealplayer.app.data.repository

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement
import com.idealplayer.app.core.database.CategoryEntity
import com.idealplayer.app.core.database.ChannelEntity
import com.idealplayer.app.core.database.EpisodeEntity
import com.idealplayer.app.core.database.MovieEntity
import com.idealplayer.app.core.database.SeriesEntity
import com.idealplayer.app.core.model.ContentType
import com.idealplayer.app.core.security.SecretEnvelopeCodec
import com.idealplayer.app.data.parser.XtreamContentSection
import timber.log.Timber
import java.io.Closeable
import java.io.File

/** [storedId] is the main-database row this one continues, 0 for a new row. */
internal data class StagedRow<T>(val rowId: Long, val storedId: Long, val value: T)

/** What publication does with one staged row; a row that is stored as is already needs no write. */
internal data class RowPlan(val rowId: Long, val storedId: Long, val write: Boolean, val missingArtwork: Int = 0)

internal data class ArtworkRow(
    val rowId: Long, val name: String, val epgChannelId: String, val year: Int,
    val poster: String, val backdrop: String, val missing: Int
)

/**
 * Isolated SQLite database in application cache for staging large catalog imports
 * (e.g. 20,000+ items).
 *
 * Stores source secrets as envelopes with an import-scoped, memory-only key, including
 * in files left behind by process death. Reads decrypt only the requested bounded page;
 * the repository applies the permanent Keystore envelope when publishing to Room.
 * Callers control batch sizes and publish to Room in their own transaction. This store
 * does not bound upstream parser/merge memory or make publication atomic on its own.
 */
class CatalogStagingStore(
    context: Context,
    val playlistId: Long
) : Closeable {

    // Per-record hardware Keystore calls while consuming an HTTP response can exhaust
    // its call timeout on real devices. The disposable cache never needs a durable key.
    private val secretCodec = SecretEnvelopeCodec.forTransientStorage()

    private val dbFile: File = File(
        context.cacheDir,
        "catalog_staging_${playlistId}_${System.currentTimeMillis()}_${(0..9999).random()}.db"
    )
    private val dbLock = Any()
    private var db: SQLiteDatabase? = null
    private val lockFile = File(dbFile.path + ".lock")
    private val lockHandle: java.io.RandomAccessFile
    private val fileLock: java.nio.channels.FileLock
    internal val artworkIndex by lazy { CatalogArtworkIndex(requireDb(), dbLock) }
    internal val stateIndex by lazy { CatalogStateIndex(requireDb(), dbLock) }

    init {
        cleanupAbandoned(context.cacheDir)
        val parent = dbFile.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        lockHandle = java.io.RandomAccessFile(lockFile, "rw")
        fileLock = lockHandle.channel.lock()
        db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        createSchema()
    }

    private fun requireDb(): SQLiteDatabase =
        db ?: throw IllegalStateException("CatalogStagingStore is closed or discarded")

    private fun createSchema() {
        val database = requireDb()
        database.execSQL("PRAGMA synchronous = OFF")

        database.execSQL("""
            CREATE TABLE IF NOT EXISTS channels (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                streamId INTEGER NOT NULL,
                name TEXT NOT NULL,
                logoUrl TEXT NOT NULL,
                groupTitle TEXT NOT NULL,
                streamUrl TEXT NOT NULL,
                epgChannelId TEXT NOT NULL,
                catchupSource TEXT NOT NULL,
                sortOrder INTEGER NOT NULL,
                channelNumber INTEGER,
                searchKey TEXT NOT NULL,
                missingArtwork INTEGER NOT NULL DEFAULT 0,
                storedId INTEGER NOT NULL DEFAULT 0,
                ready INTEGER NOT NULL DEFAULT 0
            )
        """.trimIndent())

        database.execSQL("""
            CREATE TABLE IF NOT EXISTS movies (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                streamId INTEGER NOT NULL,
                name TEXT NOT NULL,
                posterUrl TEXT NOT NULL,
                backdropUrl TEXT NOT NULL,
                streamUrl TEXT NOT NULL,
                genre TEXT NOT NULL,
                plot TEXT NOT NULL,
                castMembers TEXT NOT NULL,
                director TEXT NOT NULL,
                releaseDate TEXT NOT NULL,
                year INTEGER NOT NULL,
                duration INTEGER NOT NULL,
                rating REAL NOT NULL,
                imdbId TEXT NOT NULL,
                tmdbId INTEGER NOT NULL,
                containerExtension TEXT NOT NULL,
                categoryId INTEGER NOT NULL,
                categoryName TEXT NOT NULL,
                addedAt INTEGER NOT NULL,
                sourceOrder INTEGER NOT NULL,
                searchKey TEXT NOT NULL,
                missingArtwork INTEGER NOT NULL DEFAULT 0,
                storedId INTEGER NOT NULL DEFAULT 0,
                ready INTEGER NOT NULL DEFAULT 0
            )
        """.trimIndent())

        database.execSQL("""
            CREATE TABLE IF NOT EXISTS series (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                seriesId INTEGER NOT NULL,
                name TEXT NOT NULL,
                posterUrl TEXT NOT NULL,
                backdropUrl TEXT NOT NULL,
                genre TEXT NOT NULL,
                plot TEXT NOT NULL,
                castMembers TEXT NOT NULL,
                director TEXT NOT NULL,
                releaseDate TEXT NOT NULL,
                year INTEGER NOT NULL,
                rating REAL NOT NULL,
                imdbId TEXT NOT NULL,
                tmdbId INTEGER NOT NULL,
                categoryId INTEGER NOT NULL,
                categoryName TEXT NOT NULL,
                seasonCount INTEGER NOT NULL,
                episodeCount INTEGER NOT NULL,
                episodesRefreshedAt INTEGER NOT NULL,
                addedAt INTEGER NOT NULL,
                sourceOrder INTEGER NOT NULL,
                searchKey TEXT NOT NULL,
                missingArtwork INTEGER NOT NULL DEFAULT 0,
                storedId INTEGER NOT NULL DEFAULT 0,
                ready INTEGER NOT NULL DEFAULT 0
            )
        """.trimIndent())

        database.execSQL("""
            CREATE TABLE IF NOT EXISTS episodes (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                seriesName TEXT NOT NULL,
                seriesId INTEGER NOT NULL,
                seasonNumber INTEGER NOT NULL,
                episodeNumber INTEGER NOT NULL,
                name TEXT NOT NULL,
                plot TEXT NOT NULL,
                posterUrl TEXT NOT NULL,
                streamUrl TEXT NOT NULL,
                duration INTEGER NOT NULL,
                rating REAL NOT NULL,
                containerExtension TEXT NOT NULL,
                sourceEpisodeId TEXT NOT NULL,
                storedId INTEGER NOT NULL DEFAULT 0,
                ready INTEGER NOT NULL DEFAULT 0
            )
        """.trimIndent())

        database.execSQL("""
            CREATE TABLE IF NOT EXISTS categories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                categoryId INTEGER NOT NULL,
                name TEXT NOT NULL,
                contentType TEXT NOT NULL,
                parentId INTEGER NOT NULL,
                itemCount INTEGER NOT NULL
            )
        """.trimIndent())

        database.execSQL("""
            CREATE TABLE IF NOT EXISTS epg_urls (
                url TEXT PRIMARY KEY
            )
        """.trimIndent())

        database.execSQL("CREATE INDEX IF NOT EXISTS idx_episodes_seriesName ON episodes(seriesName)")
        database.execSQL("CREATE TABLE m3u_series_counts (name TEXT PRIMARY KEY, episodes INTEGER NOT NULL)")
    }

    fun nextEpisodeIndex(seriesName: String): Int = synchronized(dbLock) {
        val database = requireDb()
        val previous = database.rawQuery("SELECT episodes FROM m3u_series_counts WHERE name = ?", arrayOf(seriesName)).use {
            if (it.moveToFirst()) it.getInt(0) else 0
        }
        database.execSQL("INSERT OR REPLACE INTO m3u_series_counts VALUES (?, ?)", arrayOf<Any>(seriesName, previous + 1))
        previous
    }

    fun insertChannels(channels: List<ChannelEntity>) = synchronized(dbLock) {
        if (channels.isEmpty()) return
        stateIndex.expectChannels(channels)
        val database = requireDb()
        database.beginTransaction()
        try {
            val stmt: SQLiteStatement = database.compileStatement("""
                INSERT INTO channels (streamId, name, logoUrl, groupTitle, streamUrl, epgChannelId, catchupSource, sortOrder, channelNumber, searchKey)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent())
            for (ch in channels) {
                stmt.bindLong(1, ch.streamId.toLong())
                stmt.bindString(2, ch.name)
                stmt.bindString(3, ch.logoUrl)
                stmt.bindString(4, ch.groupTitle)
                stmt.bindString(5, secretCodec.encrypt(ch.streamUrl))
                stmt.bindString(6, ch.epgChannelId)
                stmt.bindString(7, secretCodec.encrypt(ch.catchupSource))
                stmt.bindLong(8, ch.sortOrder.toLong())
                if (ch.channelNumber != null) stmt.bindLong(9, ch.channelNumber.toLong()) else stmt.bindNull(9)
                stmt.bindString(10, ch.searchKey)
                stmt.executeInsert()
                stmt.clearBindings()
            }
            stmt.close()
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
    }

    fun insertMovies(movies: List<MovieEntity>) = synchronized(dbLock) {
        if (movies.isEmpty()) return
        stateIndex.expectMovies(movies)
        val database = requireDb()
        database.beginTransaction()
        try {
            val stmt: SQLiteStatement = database.compileStatement("""
                INSERT INTO movies (streamId, name, posterUrl, backdropUrl, streamUrl, genre, plot, castMembers,
                    director, releaseDate, year, duration, rating, imdbId, tmdbId, containerExtension,
                    categoryId, categoryName, addedAt, sourceOrder, searchKey)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent())
            for (m in movies) {
                stmt.bindLong(1, m.streamId.toLong())
                stmt.bindString(2, m.name)
                stmt.bindString(3, m.posterUrl)
                stmt.bindString(4, m.backdropUrl)
                stmt.bindString(5, secretCodec.encrypt(m.streamUrl))
                stmt.bindString(6, m.genre)
                stmt.bindString(7, m.plot)
                stmt.bindString(8, m.cast)
                stmt.bindString(9, m.director)
                stmt.bindString(10, m.releaseDate)
                stmt.bindLong(11, m.year.toLong())
                stmt.bindLong(12, m.duration.toLong())
                stmt.bindDouble(13, m.rating)
                stmt.bindString(14, m.imdbId)
                stmt.bindLong(15, m.tmdbId.toLong())
                stmt.bindString(16, m.containerExtension)
                stmt.bindLong(17, m.categoryId.toLong())
                stmt.bindString(18, m.categoryName)
                stmt.bindLong(19, m.addedAt)
                stmt.bindLong(20, m.sourceOrder.toLong())
                stmt.bindString(21, m.searchKey)
                stmt.executeInsert()
                stmt.clearBindings()
            }
            stmt.close()
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
    }

    fun insertSeries(series: List<SeriesEntity>) = synchronized(dbLock) {
        if (series.isEmpty()) return
        stateIndex.expectSeries(series)
        val database = requireDb()
        database.beginTransaction()
        try {
            val stmt: SQLiteStatement = database.compileStatement("""
                INSERT INTO series (seriesId, name, posterUrl, backdropUrl, genre, plot, castMembers,
                    director, releaseDate, year, rating, imdbId, tmdbId, categoryId, categoryName,
                    seasonCount, episodeCount, episodesRefreshedAt, addedAt, sourceOrder, searchKey)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent())
            for (s in series) {
                stmt.bindLong(1, s.seriesId.toLong())
                stmt.bindString(2, s.name)
                stmt.bindString(3, s.posterUrl)
                stmt.bindString(4, s.backdropUrl)
                stmt.bindString(5, s.genre)
                stmt.bindString(6, s.plot)
                stmt.bindString(7, s.cast)
                stmt.bindString(8, s.director)
                stmt.bindString(9, s.releaseDate)
                stmt.bindLong(10, s.year.toLong())
                stmt.bindDouble(11, s.rating)
                stmt.bindString(12, s.imdbId)
                stmt.bindLong(13, s.tmdbId.toLong())
                stmt.bindLong(14, s.categoryId.toLong())
                stmt.bindString(15, s.categoryName)
                stmt.bindLong(16, s.seasonCount.toLong())
                stmt.bindLong(17, s.episodeCount.toLong())
                stmt.bindLong(18, s.episodesRefreshedAt)
                stmt.bindLong(19, s.addedAt)
                stmt.bindLong(20, s.sourceOrder.toLong())
                stmt.bindString(21, s.searchKey)
                stmt.executeInsert()
                stmt.clearBindings()
            }
            stmt.close()
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
    }

    fun insertEpisodes(episodes: List<EpisodeEntity>, seriesName: String = "") = synchronized(dbLock) {
        if (episodes.isEmpty()) return
        stateIndex.expectEpisodes(episodes)
        val database = requireDb()
        database.beginTransaction()
        try {
            val stmt: SQLiteStatement = database.compileStatement("""
                INSERT INTO episodes (seriesName, seriesId, seasonNumber, episodeNumber, name,
                    plot, posterUrl, streamUrl, duration, rating, containerExtension, sourceEpisodeId)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent())
            for (ep in episodes) {
                stmt.bindString(1, seriesName)
                stmt.bindLong(2, ep.seriesId)
                stmt.bindLong(3, ep.seasonNumber.toLong())
                stmt.bindLong(4, ep.episodeNumber.toLong())
                stmt.bindString(5, ep.name)
                stmt.bindString(6, ep.plot)
                stmt.bindString(7, ep.posterUrl)
                stmt.bindString(8, secretCodec.encrypt(ep.streamUrl))
                stmt.bindLong(9, ep.duration.toLong())
                stmt.bindDouble(10, ep.rating)
                stmt.bindString(11, ep.containerExtension)
                stmt.bindString(12, ep.sourceEpisodeId)
                stmt.executeInsert()
                stmt.clearBindings()
            }
            stmt.close()
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
    }

    fun insertCategories(categories: List<CategoryEntity>) = synchronized(dbLock) {
        if (categories.isEmpty()) return
        val database = requireDb()
        database.beginTransaction()
        try {
            val stmt: SQLiteStatement = database.compileStatement("""
                INSERT INTO categories (categoryId, name, contentType, parentId, itemCount)
                VALUES (?, ?, ?, ?, ?)
            """.trimIndent())
            for (cat in categories) {
                stmt.bindLong(1, cat.categoryId.toLong())
                stmt.bindString(2, cat.name)
                stmt.bindString(3, cat.contentType)
                stmt.bindLong(4, cat.parentId.toLong())
                stmt.bindLong(5, cat.itemCount.toLong())
                stmt.executeInsert()
                stmt.clearBindings()
            }
            stmt.close()
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
    }

    fun insertEpgUrls(urls: List<String>) = synchronized(dbLock) {
        if (urls.isEmpty()) return
        val database = requireDb()
        database.beginTransaction()
        try {
            val stmt: SQLiteStatement = database.compileStatement("INSERT OR IGNORE INTO epg_urls (url) VALUES (?)")
            for (url in urls) {
                if (url.isNotBlank()) {
                    stmt.bindString(1, secretCodec.encrypt(url.trim()))
                    stmt.executeInsert()
                    stmt.clearBindings()
                }
            }
            stmt.close()
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
    }

    /** Drops what was staged of a section that will not be published; its stored content stays. */
    internal fun discardSection(section: XtreamContentSection) = synchronized(dbLock) {
        val (table, kind, contentType) = when (section) {
            XtreamContentSection.LIVE -> Triple("channels", "channel", ContentType.LIVE)
            XtreamContentSection.MOVIES -> Triple("movies", "movie", ContentType.MOVIE)
            XtreamContentSection.SERIES -> Triple("series", "series", ContentType.SERIES)
        }
        val database = requireDb()
        database.execSQL("DELETE FROM $table")
        database.execSQL("DELETE FROM categories WHERE contentType = ?", arrayOf(contentType.name))
        stateIndex.forgetExpected(kind)
    }

    internal fun sectionCount(section: XtreamContentSection): Int = when (section) {
        XtreamContentSection.LIVE -> channelCount()
        XtreamContentSection.MOVIES -> movieCount()
        XtreamContentSection.SERIES -> seriesCount()
    }

    fun channelCount(): Int = queryCount("channels")
    fun movieCount(): Int = queryCount("movies")
    fun seriesCount(): Int = queryCount("series")
    fun episodeCount(): Int = queryCount("episodes")
    fun categoryCount(): Int = queryCount("categories")

    fun totalItems(): Int = channelCount() + movieCount() + seriesCount() + episodeCount() + categoryCount()

    fun getEpgUrls(): List<String> {
        val database = requireDb()
        val result = mutableListOf<String>()
        database.rawQuery("SELECT url FROM epg_urls", null).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(secretCodec.decryptOrEmpty(cursor.getString(0)))
            }
        }
        return result
    }

    private fun queryCount(tableName: String): Int {
        val database = requireDb()
        return database.rawQuery("SELECT COUNT(*) FROM $tableName", null).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    /**
     * New rows in list order, after [afterRowId]. With [ready] only the rows [CatalogPublisher] marked
     * for writing, their addresses still in the permanent envelope.
     */
    internal fun readChannels(limit: Int, afterRowId: Long = 0, ready: Boolean = false): List<StagedRow<ChannelEntity>> =
        readPage("streamId, name, logoUrl, groupTitle, streamUrl, epgChannelId, catchupSource, sortOrder, channelNumber, searchKey",
            "channels", limit, afterRowId, ready) { c ->
            ChannelEntity(
                playlistId = playlistId,
                streamId = c.getInt(0),
                name = c.getString(1),
                logoUrl = c.getString(2),
                groupTitle = c.getString(3),
                streamUrl = c.address(4, ready),
                epgChannelId = c.getString(5),
                catchupSource = c.address(6, ready),
                sortOrder = c.getInt(7),
                channelNumber = if (c.isNull(8)) null else c.getInt(8),
                searchKey = c.getString(9)
            )
        }

    internal fun readMovies(limit: Int, afterRowId: Long = 0, ready: Boolean = false): List<StagedRow<MovieEntity>> =
        readPage("streamId, name, posterUrl, backdropUrl, streamUrl, genre, plot, castMembers, director, releaseDate, year, " +
            "duration, rating, imdbId, tmdbId, containerExtension, categoryId, categoryName, addedAt, sourceOrder, searchKey",
            "movies", limit, afterRowId, ready) { c ->
            MovieEntity(
                playlistId = playlistId,
                streamId = c.getInt(0),
                name = c.getString(1),
                posterUrl = c.getString(2),
                backdropUrl = c.getString(3),
                streamUrl = c.address(4, ready),
                genre = c.getString(5),
                plot = c.getString(6),
                cast = c.getString(7),
                director = c.getString(8),
                releaseDate = c.getString(9),
                year = c.getInt(10),
                duration = c.getInt(11),
                rating = c.getDouble(12),
                imdbId = c.getString(13),
                tmdbId = c.getInt(14),
                containerExtension = c.getString(15),
                categoryId = c.getInt(16),
                categoryName = c.getString(17),
                addedAt = c.getLong(18),
                sourceOrder = c.getInt(19),
                searchKey = c.getString(20)
            )
        }

    internal fun readSeries(limit: Int, afterRowId: Long = 0, ready: Boolean = false): List<StagedRow<SeriesEntity>> =
        readPage("seriesId, name, posterUrl, backdropUrl, genre, plot, castMembers, director, releaseDate, year, rating, " +
            "imdbId, tmdbId, categoryId, categoryName, seasonCount, episodeCount, episodesRefreshedAt, addedAt, sourceOrder, searchKey",
            "series", limit, afterRowId, ready) { c ->
            SeriesEntity(
                playlistId = playlistId,
                seriesId = c.getInt(0),
                name = c.getString(1),
                posterUrl = c.getString(2),
                backdropUrl = c.getString(3),
                genre = c.getString(4),
                plot = c.getString(5),
                cast = c.getString(6),
                director = c.getString(7),
                releaseDate = c.getString(8),
                year = c.getInt(9),
                rating = c.getDouble(10),
                imdbId = c.getString(11),
                tmdbId = c.getInt(12),
                categoryId = c.getInt(13),
                categoryName = c.getString(14),
                seasonCount = c.getInt(15),
                episodeCount = c.getInt(16),
                episodesRefreshedAt = c.getLong(17),
                addedAt = c.getLong(18),
                sourceOrder = c.getInt(19),
                searchKey = c.getString(20)
            )
        }

    /** M3U episodes with the name of their series; the series row gets its id only on publication. */
    internal fun readEpisodes(limit: Int, afterRowId: Long = 0, ready: Boolean = false): List<StagedRow<Pair<String, EpisodeEntity>>> =
        readPage("seriesName, seasonNumber, episodeNumber, name, plot, posterUrl, streamUrl, duration, rating, containerExtension, sourceEpisodeId",
            "episodes", limit, afterRowId, ready) { c ->
            c.getString(0) to EpisodeEntity(
                seriesId = 0L,
                seasonNumber = c.getInt(1),
                episodeNumber = c.getInt(2),
                name = c.getString(3),
                plot = c.getString(4),
                posterUrl = c.getString(5),
                streamUrl = c.address(6, ready),
                duration = c.getInt(7),
                rating = c.getDouble(8),
                containerExtension = c.getString(9),
                sourceEpisodeId = c.getString(10)
            )
        }

    private fun <T> readPage(
        columns: String, table: String, limit: Int, afterRowId: Long, ready: Boolean, map: (Cursor) -> T
    ): List<StagedRow<T>> {
        // The two plan columns come last, so the mappers can count from zero.
        val planColumn = columns.count { it == ',' } + 1
        return requireDb().rawQuery(
            "SELECT $columns, id, storedId FROM $table WHERE id > ?${if (ready) " AND ready = 1" else ""} ORDER BY id LIMIT ?",
            arrayOf(afterRowId.toString(), limit.toString())
        ).use { c -> buildList {
            while (c.moveToNext()) add(StagedRow(c.getLong(planColumn), c.getLong(planColumn + 1), map(c)))
        } }
    }

    private fun Cursor.address(column: Int, sealed: Boolean): String =
        getString(column).let { if (sealed) it else secretCodec.decryptOrEmpty(it) }

    /** Ids of the stored series the staged ones continue, by name; 0 for a new series. */
    internal fun storedSeriesIds(names: Collection<String>): Map<String, Long> {
        val database = requireDb()
        database.execSQL("CREATE INDEX IF NOT EXISTS idx_series_name ON series(name)")
        return names.associateWith { name ->
            database.rawQuery("SELECT storedId FROM series WHERE name = ? ORDER BY id DESC LIMIT 1", arrayOf(name))
                .use { if (it.moveToFirst()) it.getLong(0) else 0L }
        }
    }

    internal fun savePlan(table: String, plans: List<RowPlan>) = inTransaction {
        compileStatement("UPDATE $table SET storedId = ?, ready = ? WHERE id = ?").use { stmt ->
            plans.forEach { plan ->
                stmt.bindLong(1, plan.storedId)
                stmt.bindLong(2, if (plan.write) 1L else 0L)
                stmt.bindLong(3, plan.rowId)
                stmt.executeUpdateDelete()
            }
        }
        plans.filter { it.missingArtwork != 0 }.forEach { plan ->
            execSQL("UPDATE $table SET missingArtwork = ? WHERE id = ?", arrayOf<Any>(plan.missingArtwork, plan.rowId))
        }
    }

    /** Artwork slots some row lacks ([lacking]) or some row has. */
    internal fun artworkSlots(table: String, lacking: Boolean): Int = listOf(POSTER, BACKDROP).filter { slot ->
        requireDb().rawQuery("SELECT 1 FROM $table WHERE missingArtwork & $slot ${if (lacking) "!=" else "="} 0 LIMIT 1", null)
            .use { it.moveToFirst() }
    }.sum()

    /** The columns artwork matching needs, without opening any address. */
    internal fun artworkPage(table: String, afterRowId: Long, limit: Int): List<ArtworkRow> {
        val columns = if (table == "channels") "name, epgChannelId, 0, logoUrl, ''" else "name, '', year, posterUrl, backdropUrl"
        return requireDb().rawQuery(
            "SELECT id, $columns, missingArtwork FROM $table WHERE id > ? ORDER BY id LIMIT ?",
            arrayOf(afterRowId.toString(), limit.toString())
        ).use { c -> buildList {
            while (c.moveToNext()) add(ArtworkRow(
                rowId = c.getLong(0), name = c.getString(1), epgChannelId = c.getString(2), year = c.getInt(3),
                poster = c.getString(4), backdrop = c.getString(5), missing = c.getInt(6)
            ))
        } }
    }

    /** [write] marks the row for writing; without it the value is only offered to other rows. */
    internal fun saveArtwork(table: String, column: String, values: Map<Long, String>, write: Boolean) = inTransaction {
        values.forEach { (rowId, value) ->
            execSQL("UPDATE $table SET $column = ?${if (write) ", ready = 1" else ""} WHERE id = ?", arrayOf<Any>(value, rowId))
        }
    }

    /** Replaces the import-scoped envelopes with permanent ones, so publishing only copies them. */
    internal fun saveSealed(table: String, columns: List<String>, values: List<Pair<Long, List<String>>>) = inTransaction {
        compileStatement("UPDATE $table SET ${columns.joinToString { "$it = ?" }} WHERE id = ?").use { stmt ->
            values.forEach { (rowId, sealed) ->
                sealed.forEachIndexed { index, value -> stmt.bindString(index + 1, value) }
                stmt.bindLong(columns.size + 1, rowId)
                stmt.executeUpdateDelete()
            }
        }
    }

    internal fun sealedPage(table: String, columns: List<String>, afterRowId: Long, limit: Int): List<Pair<Long, List<String>>> =
        requireDb().rawQuery(
            "SELECT id, ${columns.joinToString()} FROM $table WHERE id > ? AND ready = 1 ORDER BY id LIMIT ?",
            arrayOf(afterRowId.toString(), limit.toString())
        ).use { c -> buildList {
            while (c.moveToNext()) add(c.getLong(0) to columns.indices.map { secretCodec.decryptOrEmpty(c.getString(it + 1)) })
        } }

    internal fun readyCount(table: String): Int = queryCount("$table WHERE ready = 1")

    private inline fun inTransaction(block: SQLiteDatabase.() -> Unit) = synchronized(dbLock) {
        val database = requireDb()
        database.beginTransaction()
        try {
            database.block()
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
    }

    fun readCategories(limit: Int, offset: Int): List<CategoryEntity> {
        val database = requireDb()
        val list = mutableListOf<CategoryEntity>()
        database.rawQuery("""
            SELECT categoryId, name, contentType, parentId, itemCount
            FROM categories ORDER BY id LIMIT ? OFFSET ?
        """.trimIndent(), arrayOf(limit.toString(), offset.toString())).use { c ->
            while (c.moveToNext()) {
                list.add(CategoryEntity(
                    playlistId = playlistId,
                    categoryId = c.getInt(0),
                    name = c.getString(1),
                    contentType = c.getString(2),
                    parentId = c.getInt(3),
                    itemCount = c.getInt(4)
                ))
            }
        }
        return list
    }

    fun discard() {
        close()
        try {
            SQLiteDatabase.deleteDatabase(dbFile)
            lockFile.delete()
        } catch (e: Exception) {
            Timber.w("Failed to delete staging db file: %s", e.message)
        }
    }

    fun diskSizeBytes(): Long = if (dbFile.exists()) dbFile.length() else 0L

    override fun close() {
        if (db == null) return
        try {
            db?.close()
        } catch (e: Exception) {
            // ignore
        } finally {
            db = null
            if (fileLock.isValid) fileLock.release()
            lockHandle.close()
        }
    }

    companion object {
        /** Bits of the missingArtwork column. A channel logo counts as its poster. */
        internal const val POSTER = 1
        internal const val BACKDROP = 2

        /** Locked imports are never removed; scan work is capped on every new import. */
        internal fun cleanupAbandoned(cacheDir: File) {
            if (!cacheDir.isDirectory) return
            java.nio.file.Files.newDirectoryStream(cacheDir.toPath(), "catalog_staging_*.db").use { paths ->
                var inspected = 0
                for (path in paths) {
                    if (inspected++ == 32) break
                    val candidate = path.toFile()
                    val lock = File(candidate.path + ".lock")
                    try {
                        java.io.RandomAccessFile(lock, "rw").use { handle ->
                            val acquired = handle.channel.tryLock() ?: return@use
                            acquired.use { SQLiteDatabase.deleteDatabase(candidate) }
                        }
                        if (!candidate.exists()) lock.delete()
                    } catch (_: java.nio.channels.OverlappingFileLockException) {
                        // Another active import in this process owns the file.
                    } catch (_: java.io.IOException) {
                        // A later import can retry a file that is temporarily unavailable.
                    }
                }
            }
        }
    }
}
