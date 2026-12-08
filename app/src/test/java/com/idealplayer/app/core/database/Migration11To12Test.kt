package com.idealplayer.app.core.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Builds a real schema-11 database from the exported Room schema, then lets Room run
 * MIGRATION_11_12 and validate the result against the current entities on open.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Migration11To12Test {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun createVersion11(file: File) {
        val schema = Json.parseToJsonElement(
            File("schemas/com.idealplayer.app.core.database.IdealPlayerDatabase/11.json").readText()
        ).jsonObject["database"]!!.jsonObject
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            schema["entities"]!!.jsonArray.forEach { element ->
                val entity = element.jsonObject
                val table = entity["tableName"]!!.jsonPrimitive.content
                db.execSQL(entity["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                (entity["indices"]?.jsonArray ?: emptyList()).forEach { index ->
                    db.execSQL((index as JsonObject)["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            schema["setupQueries"]!!.jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, ?)",
                arrayOf(schema["identityHash"]!!.jsonPrimitive.content)
            )
            db.execSQL("INSERT INTO playlists (id, name, type, url, serverUrl, username, password, filePath, epgUrl, lastUpdated, lastUsed, isActive, channelCount, movieCount, seriesCount, sourceRevision) VALUES (1, 'P', 'M3U_URL', '', '', '', '', '', '', 0, 0, 1, 0, 0, 0, 0)")
            db.execSQL("INSERT INTO channels (id, playlistId, streamId, name, logoUrl, groupTitle, streamUrl, epgChannelId, catchupSource, isFavorite, lastWatched, sortOrder, isOnline) VALUES (7, 1, 0, 'TÜRK Spor-1 HD', '', 'Ulusal', 'http://x/1', '', '', 0, 0, 0, 1)")
            db.execSQL("INSERT INTO movies (id, playlistId, streamId, name, posterUrl, backdropUrl, streamUrl, genre, plot, `cast`, director, releaseDate, year, duration, rating, imdbId, tmdbId, containerExtension, categoryId, categoryName, isFavorite, lastPosition, lastWatched, totalDuration, addedAt, sourceOrder) VALUES (3, 1, 0, 'Işıklı Çiğdem', '', '', 'http://x/m', '', '', '', '', '', 0, 0, 0, '', 0, '', 0, 'Yerli', 0, 0, 0, 0, 0, 0)")
            db.version = 11
        }
    }

    @Test fun `migration keeps rows, backfills folded search keys and adds new tables`() = runBlocking<Unit> {
        val file = context.getDatabasePath("migration-11-12-${System.nanoTime()}.db").apply { parentFile?.mkdirs() }
        createVersion11(file)

        val db = Room.databaseBuilder(context, IdealPlayerDatabase::class.java, file.absolutePath)
            .addMigrations(
                IdealPlayerDatabase.MIGRATION_11_12,
                IdealPlayerDatabase.MIGRATION_12_13
            )
            .allowMainThreadQueries()
            .build()
        try {
            val channel = db.channelDao().getById(7)!!
            assertThat(channel.name).isEqualTo("TÜRK Spor-1 HD")
            assertThat(channel.searchKey).isEqualTo("turk spor 1 hd")
            db.openHelper.readableDatabase.query("SELECT searchKey FROM movies WHERE id = 3").use { c ->
                assertThat(c.moveToFirst()).isTrue()
                assertThat(c.getString(0)).isEqualTo("isikli cigdem")
            }

            db.providerAccountDao().upsert(ProviderAccountEntity(playlistId = 1, status = "Active", maxConnections = 1))
            assertThat(db.providerAccountDao().get(1)?.maxConnections).isEqualTo(1)
            db.categoryPreferenceDao().upsertAll(listOf(CategoryPreferenceEntity(1, "LIVE", "ulusal", hidden = true)))
            assertThat(db.categoryPreferenceDao().getAll(1, "LIVE").single().hidden).isTrue()

            // Deleting the playlist cascades to the new per-playlist tables.
            db.openHelper.writableDatabase.execSQL("DELETE FROM playlists WHERE id = 1")
            assertThat(db.providerAccountDao().get(1)).isNull()
            assertThat(db.categoryPreferenceDao().getAll(1, "LIVE")).isEmpty()
        } finally {
            db.close()
            file.delete()
        }
    }
}
