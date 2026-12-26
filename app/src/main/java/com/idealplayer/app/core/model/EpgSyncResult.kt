package com.idealplayer.app.core.model

enum class EpgSyncFailure { INVALID_DOCUMENT, TRANSPORT, SIZE_LIMIT, STORAGE }

sealed interface EpgSyncResult {
    data class Success(val programCount: Int) : EpgSyncResult
    /** [isTransient]: the source may well work in a few minutes, unlike one that answered "no". */
    data class Failure(
        val reason: EpgSyncFailure,
        val isTransient: Boolean = reason == EpgSyncFailure.TRANSPORT
    ) : EpgSyncResult
    data object StaleSource : EpgSyncResult
}
