package com.idealplayer.app.core.model

import com.idealplayer.app.core.common.InputSizeLimitExceededException
import com.idealplayer.app.core.common.Resource
import java.io.FileNotFoundException
import java.io.IOException
import retrofit2.HttpException

/** Privacy-safe failure categories for playlist/catalog synchronization. */
enum class CatalogSyncFailure {
    SIZE_LIMIT,
    ACCESS_DENIED,
    ACCOUNT_INACTIVE,
    UNREACHABLE,
    INVALID_SOURCE,
    UNKNOWN
}

/** The provider answered, but refused the request. Never carries the address or the response. */
class CatalogHttpException(val code: Int) : Exception("Playlist request failed: HTTP $code")

/** The provider answered the login with "no". */
class CatalogAccountException(val failure: CatalogSyncFailure, message: String) : Exception(message)

/** The source was read, but what came back is not a playlist or catalog. */
open class InvalidCatalogSourceException(message: String) : IOException(message)

fun classifyCatalogSyncFailure(throwable: Throwable?): CatalogSyncFailure =
    generateSequence(throwable) { it.cause }.take(MAX_CAUSE_DEPTH)
        .firstNotNullOfOrNull(::catalogSyncFailureOf)
        ?: CatalogSyncFailure.UNKNOWN

fun Resource.Error.catalogSyncFailure(): CatalogSyncFailure =
    classifyCatalogSyncFailure(throwable)

private fun catalogSyncFailureOf(error: Throwable): CatalogSyncFailure? = when (error) {
    is InputSizeLimitExceededException -> CatalogSyncFailure.SIZE_LIMIT
    is CatalogAccountException -> error.failure
    is CatalogHttpException -> httpFailure(error.code)
    is HttpException -> httpFailure(error.code())
    // SecurityException: the permission to read a picked file was withdrawn.
    // IllegalArgumentException: an unusable address, or (SerializationException) not a catalog.
    is InvalidCatalogSourceException, is FileNotFoundException, is SecurityException,
    is IllegalArgumentException -> CatalogSyncFailure.INVALID_SOURCE
    is IOException -> CatalogSyncFailure.UNREACHABLE
    else -> null
}

private fun httpFailure(code: Int): CatalogSyncFailure = when (code) {
    401, 403 -> CatalogSyncFailure.ACCESS_DENIED
    408, 429 -> CatalogSyncFailure.UNREACHABLE
    in 400..499 -> CatalogSyncFailure.INVALID_SOURCE
    else -> CatalogSyncFailure.UNREACHABLE
}

private const val MAX_CAUSE_DEPTH = 10
