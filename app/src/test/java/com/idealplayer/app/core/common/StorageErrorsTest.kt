package com.idealplayer.app.core.common

import android.database.sqlite.SQLiteFullException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class StorageErrorsTest {
    @Test fun `a storage failure keeps earlier values and reading resumes`() = runTest {
        var reads = 0
        val source = flow {
            reads++
            emit("read $reads")
            if (reads < 3) throw SQLiteFullException("disk is full")
        }

        assertEquals(listOf("read 1", "read 2", "read 3"), source.retryOnStorageError().toList())
        assertEquals(3_000L, currentTime)
    }

    @Test fun `programming errors are not hidden`() {
        val source = flow<Int> { throw IllegalStateException("bug") }

        assertThrows(IllegalStateException::class.java) {
            runTest { source.retryOnStorageError().first() }
        }
    }

    @Test fun `the pause between attempts is capped`() {
        assertEquals(1_000L, storageRetryDelayMs(0))
        assertEquals(30_000L, storageRetryDelayMs(50))
    }
}
