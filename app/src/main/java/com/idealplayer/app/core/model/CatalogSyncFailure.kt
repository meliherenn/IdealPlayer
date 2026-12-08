package com.idealplayer.app.core.model

import com.idealplayer.app.core.common.InputSizeLimitExceededException
import com.idealplayer.app.core.common.Resource

/** Privacy-safe failure categories for playlist/catalog synchronization. */
enum class CatalogSyncFailure {
    SIZE_LIMIT,
    UNKNOWN
}

fun classifyCatalogSyncFailure(throwable: Throwable?): CatalogSyncFailure =
    if (generateSequence(throwable) { it.cause }.any { it is InputSizeLimitExceededException }) {
        CatalogSyncFailure.SIZE_LIMIT
    } else {
        CatalogSyncFailure.UNKNOWN
    }

fun Resource.Error.catalogSyncFailure(): CatalogSyncFailure =
    classifyCatalogSyncFailure(throwable)
