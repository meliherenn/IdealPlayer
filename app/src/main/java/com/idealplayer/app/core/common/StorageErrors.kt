package com.idealplayer.app.core.common

import android.database.sqlite.SQLiteException
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.retryWhen
import timber.log.Timber

private const val FIRST_RETRY_MS = 1_000L
private const val MAX_RETRY_MS = 30_000L

/**
 * A full disk or a temporarily unreadable file would otherwise end the flow with an exception and
 * close the app. The last value stays on screen and reading is tried again with growing pauses.
 */
fun <T> Flow<T>.retryOnStorageError(): Flow<T> = retryWhen { cause, attempt ->
    val isStorageError = cause is SQLiteException || cause is IOException
    if (isStorageError) {
        Timber.w("Local storage read failed: %s", cause.javaClass.simpleName)
        delay(storageRetryDelayMs(attempt))
    }
    isStorageError
}

internal fun storageRetryDelayMs(attempt: Long): Long =
    (FIRST_RETRY_MS shl attempt.coerceIn(0, 5).toInt()).coerceAtMost(MAX_RETRY_MS)
