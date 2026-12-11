package com.idealplayer.app.core.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * Resolves the Media3 load retry delay for IPTV HTTP error codes.
 * Returns:
 * - [C.TIME_UNSET] to stop retrying immediately (permanent 4xx or exhausted transient 406/429/503)
 * - a positive delay in milliseconds for bounded backoff retries
 * - `null` to delegate to Media3's default policy
 */
internal fun resolveIptvHttpRetryDelayMs(
    responseCode: Int,
    errorCount: Int,
    retryAfterHeader: String? = null
): Long? = when (responseCode) {
    401, 403, 404, 410 -> C.TIME_UNSET

    406, 429, 503 -> {
        val baseDelayMs = when (errorCount) {
            1 -> IPTV_TRANSIENT_HTTP_FIRST_RETRY_MS
            2 -> IPTV_TRANSIENT_HTTP_SECOND_RETRY_MS
            else -> return C.TIME_UNSET
        }
        val retryAfterMs = parseRetryAfterSecondsMs(retryAfterHeader)
        if (retryAfterMs != null) {
            retryAfterMs.coerceIn(baseDelayMs, IPTV_TRANSIENT_HTTP_MAX_RETRY_MS)
        } else {
            baseDelayMs
        }
    }

    else -> null
}

internal fun parseRetryAfterSecondsMs(headerValue: String?): Long? {
    val seconds = headerValue?.trim()?.toLongOrNull() ?: return null
    if (seconds <= 0L) return null
    return if (seconds > Long.MAX_VALUE / 1_000L) Long.MAX_VALUE else seconds * 1_000L
}

@OptIn(UnstableApi::class)
internal fun findInvalidResponseCodeException(error: Throwable?): HttpDataSource.InvalidResponseCodeException? {
    var current: Throwable? = error
    var depth = 0
    while (current != null && depth < 8) {
        if (current is HttpDataSource.InvalidResponseCodeException) return current
        current = current.cause
        depth++
    }
    return null
}

/**
 * Media3 [LoadErrorHandlingPolicy] tailored for IPTV providers:
 * - Never retries definitive HTTP rejections (401, 403, 404, 410) so errors surface immediately
 *   and single-connection accounts are not hammered.
 * - Uses short bounded backoff (1.5s, 3s, then stop) for connection-limit/rate-limit/busy
 *   responses (406, 429, 503), honoring numeric `Retry-After` headers up to 5s.
 * - Delegates all other errors to [DefaultLoadErrorHandlingPolicy].
 */
@OptIn(UnstableApi::class)
internal class IptvLoadErrorHandlingPolicy(
    isLive: Boolean
) : DefaultLoadErrorHandlingPolicy(
    if (isLive) LIVE_MIN_LOADABLE_RETRY_COUNT else VOD_MIN_LOADABLE_RETRY_COUNT
) {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val httpError = findInvalidResponseCodeException(loadErrorInfo.exception)
        if (httpError != null) {
            val retryAfter = httpError.headerFields
                .entries
                .firstOrNull { it.key.equals("Retry-After", ignoreCase = true) }
                ?.value
                ?.firstOrNull()
            resolveIptvHttpRetryDelayMs(
                responseCode = httpError.responseCode,
                errorCount = loadErrorInfo.errorCount,
                retryAfterHeader = retryAfter
            )?.let { return it }
        }
        return super.getRetryDelayMsFor(loadErrorInfo)
    }

    companion object {
        const val LIVE_MIN_LOADABLE_RETRY_COUNT = 4
        const val VOD_MIN_LOADABLE_RETRY_COUNT = 3
    }
}

internal const val IPTV_TRANSIENT_HTTP_FIRST_RETRY_MS = 1_500L
internal const val IPTV_TRANSIENT_HTTP_SECOND_RETRY_MS = 3_000L
internal const val IPTV_TRANSIENT_HTTP_MAX_RETRY_MS = 5_000L
