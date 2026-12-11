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
 * Builds a real schema-12 database from the exported Room schema, then lets Room run
 * MIGRATION_12_13 and validate the result against the current v13 entities on open.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Migration12To13Test {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun createVersion12(file: File) {
        val schema = Json.parseToJsonElement(
            File("schemas/com.idealplayer.app.core.database.IdealPlayerDatabase/12.json").readText()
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
            db.execSQL(
                "INSERT INTO playlists (id, name, type, url, serverUrl, username, password, filePath, epgUrl, lastUpdated, lastUsed, isActive, channelCount, movieCount, seriesCount, sourceRevision) " +
                    "VALUES (1, 'Synthetic', 'M3U_URL', '', '', '', '', '', '', 0, 0, 1, 1, 0, 0, 0)"
            )
            db.execSQL(
                "INSERT INTO channels (id, playlistId, streamId, name, logoUrl, groupTitle, streamUrl, epgChannelId, catchupSource, isFavorite, lastWatched, sortOrder, isOnline, searchKey) " +
                    "VALUES (7, 1, 0, 'News 1', '', 'News', 'https://stream.example.test/1', '', '', 1, 0, 0, 1, 'news 1')"
            )
            db.version = 12
        }
    }

    @Test
    fun `migration preserves existing rows with null channelNumber and stores new numbers`() = runBlocking<Unit> {
        val file = context.getDatabasePath("migration-12-13-${System.nanoTime()}.db").apply { parentFile?.mkdirs() }
        createVersion12(file)

        val db = Room.databaseBuilder(context, IdealPlayerDatabase::class.java, file.absolutePath)
            .addMigrations(IdealPlayerDatabase.MIGRATION_12_13)
            .allowMainThreadQueries()
            .build()
        try {
            val existing = db.channelDao().getById(7)!!
            assertThat(existing.name).isEqualTo("News 1")
            assertThat(existing.isFavorite).isTrue()
            assertThat(existing.channelNumber).isNull()

            db.channelDao().insertAll(
                listOf(
                    ChannelEntity(
                        id = 8,
                        playlistId = 1,
                        name = "Sports 101",
                        streamUrl = "https://stream.example.test/101",
                        channelNumber = 101
                    )
                )
            )
            val inserted = db.channelDao().getById(8)!!
            assertThat(inserted.channelNumber).isEqualTo(101)
            assertThat(inserted.toModel().channelNumber).isEqualTo(101)
            assertThat(inserted.toCatalogModel().channelNumber).isEqualTo(101)
        } finally {
            db.close()
            file.delete()
        }
    }
}
