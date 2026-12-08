package com.idealplayer.app.core.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.idealplayer.app.R
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/**
 * Stream error categories for user-friendly messages.
 */
enum class StreamErrorType {
    NO_INTERNET,       // Device has no network connection at all
    STREAM_OFFLINE,    // Network OK, but the stream itself is unreachable
    PLAYBACK_ERROR,    // Generic playback error (codec, auth, etc.)
    CONNECTION_LIMIT,  // Provider refused a new session (account connection limit)
    UNKNOWN
}

data class RetryState(
    val isRetrying: Boolean = false,
    val attempt: Int = 0,
    val maxAttempts: Int = 3,
    val errorType: StreamErrorType = StreamErrorType.UNKNOWN,
    val userMessage: String = "",
    val nextRetryInSeconds: Int = 0
)

/**
 * Exponential Backoff Retry Manager for stream playback.
 *
 * Strategy:
 * - Up to 3 retry attempts
 * - Backoff delays: 1s → 3s → 8s (±20% jitter; at least 5s for CONNECTION_LIMIT)
 * - Awaits each attempt's result before scheduling the next round or declaring exhaustion
 * - Differentiates NO_INTERNET vs STREAM_OFFLINE
 * - Observes ConnectivityManager to detect reconnection
 * - Exposes [state] flow for UI binding
 */
@Singleton
class StreamRetryManager internal constructor(
    private val context: Context?,
    dispatcher: CoroutineDispatcher,
    private val networkAvailableProvider: (() -> Boolean)? = null,
    private val waitForNetworkProvider: (suspend () -> Unit)? = null,
    private val stringProvider: ((Int, Array<out Any>) -> String)? = null,
    private val delayJitterFraction: () -> Double = { Random.nextDouble(-0.2, 0.2) }
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        context = context,
        dispatcher = Dispatchers.Main
    )

    private val _state = MutableStateFlow(RetryState())
    val state: StateFlow<RetryState> = _state.asStateFlow()

    private val scope = CoroutineScope(dispatcher + SupervisorJob())
    private var retryJob: Job? = null
    private var connectivityCallback: ConnectivityManager.NetworkCallback? = null

    private val connectivityManager: ConnectivityManager? by lazy {
        context?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    }

    /**
     * Current network connectivity status.
     */
    val isNetworkAvailable: Boolean
        get() = networkAvailableProvider?.invoke() ?: run {
            val cm = connectivityManager ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }

    /**
     * Classify the given [PlaybackState] / [errorMessage] into a [StreamErrorType].
     */
    fun classifyError(errorMessage: String?, failure: PlaybackFailure? = null): StreamErrorType {
        if (!isNetworkAvailable) return StreamErrorType.NO_INTERNET
        failure?.let { return streamErrorTypeFor(it) }

        val msg = errorMessage?.lowercase(java.util.Locale.ROOT) ?: return StreamErrorType.STREAM_OFFLINE
        return when {
            msg.contains("connection") || msg.contains("network") ||
                msg.contains("timeout") || msg.contains("unreachable") -> StreamErrorType.STREAM_OFFLINE
            msg.contains("codec") || msg.contains("format") ||
                msg.contains("decode") -> StreamErrorType.PLAYBACK_ERROR
            else -> StreamErrorType.STREAM_OFFLINE
        }
    }

    /** Build a locale-aware retry message for the given error. */
    fun buildUserMessage(errorType: StreamErrorType, attempt: Int, maxAttempts: Int): String {
        return resolveString(retryAttemptMessageRes(errorType), attempt, maxAttempts)
    }

    /**
     * Start retry cycle. Calls [onRetry] at each attempt and awaits its boolean outcome
     * (`true` = playback confirmed, `false` = attempt failed).
     * Calls [onExhausted] only after all attempts complete without confirmation.
     */
    fun startRetry(
        errorMessage: String?,
        failure: PlaybackFailure? = null,
        onRetry: suspend () -> Boolean,
        onExhausted: (StreamErrorType) -> Unit
    ) {
        retryJob?.cancel()
        val errorType = classifyError(errorMessage, failure)
        val maxAttempts = RETRY_MAX_ATTEMPTS

        retryJob = scope.launch {
            for (attempt in 1..maxAttempts) {
                val delayMs = computeRetryDelayMs(
                    attempt = attempt,
                    errorType = errorType,
                    jitterFraction = delayJitterFraction()
                )

                var remainingMs = delayMs
                var secondsLeft = ((remainingMs + 999L) / 1_000L).toInt()
                _state.value = RetryState(
                    isRetrying = true,
                    attempt = attempt,
                    maxAttempts = maxAttempts,
                    errorType = errorType,
                    userMessage = buildUserMessage(errorType, attempt, maxAttempts),
                    nextRetryInSeconds = secondsLeft
                )

                while (remainingMs > 0L) {
                    val stepMs = minOf(1_000L, remainingMs)
                    delay(stepMs)
                    if (!isActive) return@launch
                    remainingMs -= stepMs
                    secondsLeft = ((remainingMs + 999L) / 1_000L).toInt()
                    _state.value = _state.value.copy(nextRetryInSeconds = secondsLeft)
                }

                if (!isActive) return@launch

                Timber.d("StreamRetryManager: attempt $attempt/$maxAttempts for error=$errorType")

                if (!isNetworkAvailable) {
                    _state.value = _state.value.copy(
                        userMessage = resolveString(R.string.retry_waiting_for_network),
                        nextRetryInSeconds = 0
                    )
                    waitForNetworkProvider?.invoke() ?: waitForNetwork()
                    if (!isActive) return@launch
                }

                _state.value = _state.value.copy(nextRetryInSeconds = 0)
                val succeeded = onRetry()
                if (!isActive) return@launch

                if (succeeded) {
                    _state.value = RetryState()
                    unregisterConnectivityCallback()
                    Timber.d("StreamRetryManager: attempt $attempt/$maxAttempts confirmed playback")
                    return@launch
                }
            }

            Timber.w("StreamRetryManager: all $maxAttempts attempts exhausted")
            _state.value = RetryState(
                isRetrying = false,
                attempt = maxAttempts,
                maxAttempts = maxAttempts,
                errorType = errorType,
                userMessage = resolveString(retryExhaustedMessageRes(errorType))
            )
            onExhausted(errorType)
        }
    }

    /**
     * Cancel any ongoing retry and reset state.
     */
    fun cancel() {
        retryJob?.cancel()
        retryJob = null
        _state.value = RetryState()
        unregisterConnectivityCallback()
    }

    /**
     * Mark retry as successful (e.g. playback resumed).
     */
    fun onPlaybackSuccess() {
        if (_state.value.isRetrying) {
            retryJob?.cancel()
            retryJob = null
            _state.value = RetryState()
            unregisterConnectivityCallback()
            Timber.d("StreamRetryManager: playback success, retry cancelled")
        }
    }

    private fun resolveString(resId: Int, vararg args: Any): String {
        stringProvider?.let { return it(resId, args) }
        val ctx = context ?: return ""
        return if (args.isEmpty()) ctx.getString(resId) else ctx.getString(resId, *args)
    }

    /**
     * Suspend until network connectivity is available.
     */
    private suspend fun waitForNetwork() {
        if (isNetworkAvailable) return
        val cm = connectivityManager ?: return

        val completable = CompletableDeferred<Unit>()
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                Timber.d("StreamRetryManager: network became available")
                completable.complete(Unit)
            }
        }
        connectivityCallback = callback

        try {
            cm.registerNetworkCallback(request, callback)
            withTimeoutOrNull(60_000L) { completable.await() }
        } finally {
            unregisterConnectivityCallback()
        }
    }

    private fun unregisterConnectivityCallback() {
        val cm = connectivityManager ?: run {
            connectivityCallback = null
            return
        }
        connectivityCallback?.let {
            try { cm.unregisterNetworkCallback(it) } catch (_: Exception) {}
            connectivityCallback = null
        }
    }

    fun release() {
        scope.cancel()
        unregisterConnectivityCallback()
    }
}

internal const val RETRY_MAX_ATTEMPTS = 3
internal const val CONNECTION_LIMIT_MIN_RETRY_DELAY_MS = 5_000L

internal fun computeRetryDelayMs(
    attempt: Int,
    errorType: StreamErrorType,
    jitterFraction: Double = 0.0
): Long {
    val baseMs = when (attempt) {
        1 -> 1_000L
        2 -> 3_000L
        else -> 8_000L
    }
    val effectiveBase = if (errorType == StreamErrorType.CONNECTION_LIMIT) {
        maxOf(baseMs, CONNECTION_LIMIT_MIN_RETRY_DELAY_MS)
    } else {
        baseMs
    }
    val clampedJitter = jitterFraction.coerceIn(-0.2, 0.2)
    val jittered = (effectiveBase * (1.0 + clampedJitter)).toLong()
    val minFloor = if (errorType == StreamErrorType.CONNECTION_LIMIT) {
        CONNECTION_LIMIT_MIN_RETRY_DELAY_MS
    } else {
        800L
    }
    return maxOf(jittered, minFloor)
}

internal fun streamErrorTypeFor(failure: PlaybackFailure): StreamErrorType = when (failure) {
    PlaybackFailure.ConnectionLimit -> StreamErrorType.CONNECTION_LIMIT
    PlaybackFailure.Network,
    PlaybackFailure.Timeout,
    PlaybackFailure.ServerError,
    PlaybackFailure.NotFound -> StreamErrorType.STREAM_OFFLINE
    PlaybackFailure.Decoder,
    PlaybackFailure.UnsupportedFormat,
    PlaybackFailure.UnsupportedSource,
    PlaybackFailure.Authorization,
    PlaybackFailure.SurfaceLost -> StreamErrorType.PLAYBACK_ERROR
    PlaybackFailure.Unknown -> StreamErrorType.UNKNOWN
}

internal fun retryAttemptMessageRes(errorType: StreamErrorType): Int = when (errorType) {
    StreamErrorType.NO_INTERNET -> R.string.retry_no_internet_attempt
    StreamErrorType.STREAM_OFFLINE -> R.string.retry_stream_offline_attempt
    StreamErrorType.PLAYBACK_ERROR -> R.string.retry_playback_error_attempt
    StreamErrorType.CONNECTION_LIMIT -> R.string.retry_connection_limit_attempt
    StreamErrorType.UNKNOWN -> R.string.retry_unknown_attempt
}

internal fun retryExhaustedMessageRes(errorType: StreamErrorType): Int = when (errorType) {
    StreamErrorType.NO_INTERNET -> R.string.retry_no_internet_exhausted
    StreamErrorType.STREAM_OFFLINE -> R.string.retry_stream_offline_exhausted
    StreamErrorType.CONNECTION_LIMIT -> R.string.retry_connection_limit_exhausted
    StreamErrorType.PLAYBACK_ERROR,
    StreamErrorType.UNKNOWN -> R.string.retry_playback_error_exhausted
}
