package com.idealplayer.app.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.worker.METADATA_CACHE_RETENTION_MS
import com.idealplayer.app.core.worker.pruneExpiredMetadataCache
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MetadataCachePruningTest {
    private lateinit var database: IdealPlayerDatabase

    @Before
    fun before() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, IdealPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun after() {
        database.close()
    }

    @Test
    fun `pruneExpiredMetadataCache removes rows older than 30 days and keeps recent rows`() = runBlocking<Unit> {
        val now = 1_750_000_000_000L
        val dao = database.metadataCacheDao()
        dao.insert(
            MetadataCacheEntity(
                title = "Expired Movie",
                year = 2020,
                language = "tr",
                contentType = "MOVIE",
                cachedAt = now - METADATA_CACHE_RETENTION_MS - 1_000L
            )
        )
        dao.insert(
            MetadataCacheEntity(
                title = "Recent Movie",
                year = 2024,
                language = "tr",
                contentType = "MOVIE",
                cachedAt = now - METADATA_CACHE_RETENTION_MS + 60_000L
            )
        )

        pruneExpiredMetadataCache(dao, now)

        assertThat(dao.find("Expired Movie", 2020, "tr", "MOVIE")).isNull()
        assertThat(dao.find("Recent Movie", 2024, "tr", "MOVIE")).isNotNull()
    }
}
