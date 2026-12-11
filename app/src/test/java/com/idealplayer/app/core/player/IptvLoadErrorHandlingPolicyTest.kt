package com.idealplayer.app.core.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.google.common.truth.Truth.assertThat
import io.mockk.mockk
import java.io.IOException
import java.net.SocketTimeoutException
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class IptvLoadErrorHandlingPolicyTest {

    private fun httpLoadErrorInfo(
        responseCode: Int,
        errorCount: Int,
        headers: Map<String, List<String>> = emptyMap()
    ): LoadErrorHandlingPolicy.LoadErrorInfo {
        val exception = HttpDataSource.InvalidResponseCodeException(
            responseCode,
            "HTTP $responseCode",
            null,
            headers,
            DataSpec(Uri.parse("https://provider.example/live/user/pass/101.ts")),
            ByteArray(0)
        )
        return LoadErrorHandlingPolicy.LoadErrorInfo(
            mockk(relaxed = true),
            mockk(relaxed = true),
            exception,
            errorCount
        )
    }

    @Test
    fun `permanent HTTP rejections never retry`() {
        val policy = IptvLoadErrorHandlingPolicy(isLive = true)
        listOf(401, 403, 404, 410).forEach { status ->
            assertThat(policy.getRetryDelayMsFor(httpLoadErrorInfo(status, errorCount = 1)))
                .isEqualTo(C.TIME_UNSET)
            assertThat(policy.getRetryDelayMsFor(httpLoadErrorInfo(status, errorCount = 2)))
                .isEqualTo(C.TIME_UNSET)
        }
    }

    @Test
    fun `transient 406 429 and 503 back off at 1_5s then 3s and then stop`() {
        val policy = IptvLoadErrorHandlingPolicy(isLive = true)
        listOf(406, 429, 503).forEach { status ->
            assertThat(policy.getRetryDelayMsFor(httpLoadErrorInfo(status, errorCount = 1)))
                .isEqualTo(1_500L)
            assertThat(policy.getRetryDelayMsFor(httpLoadErrorInfo(status, errorCount = 2)))
                .isEqualTo(3_000L)
            assertThat(policy.getRetryDelayMsFor(httpLoadErrorInfo(status, errorCount = 3)))
                .isEqualTo(C.TIME_UNSET)
        }
    }

    @Test
    fun `retry-after header is honored within bounded cap for 429 and 503`() {
        val policy = IptvLoadErrorHandlingPolicy(isLive = true)
        val shortRetryAfter = httpLoadErrorInfo(429, errorCount = 1, headers = mapOf("Retry-After" to listOf("4")))
        assertThat(policy.getRetryDelayMsFor(shortRetryAfter)).isEqualTo(4_000L)

        val cappedRetryAfter = httpLoadErrorInfo(503, errorCount = 1, headers = mapOf("retry-after" to listOf("30")))
        assertThat(policy.getRetryDelayMsFor(cappedRetryAfter)).isEqualTo(5_000L)

        val exhausted = httpLoadErrorInfo(503, errorCount = 3, headers = mapOf("Retry-After" to listOf("2")))
        assertThat(policy.getRetryDelayMsFor(exhausted)).isEqualTo(C.TIME_UNSET)
    }

    @Test
    fun `wrapped HTTP exception in cause chain is still classified`() {
        val policy = IptvLoadErrorHandlingPolicy(isLive = false)
        val inner = HttpDataSource.InvalidResponseCodeException(
            403,
            "Forbidden",
            null,
            emptyMap(),
            DataSpec(Uri.parse("https://provider.example/movie/1.mp4")),
            ByteArray(0)
        )
        val wrapped = IOException("wrapper", inner)
        val info = LoadErrorHandlingPolicy.LoadErrorInfo(
            mockk(relaxed = true),
            mockk(relaxed = true),
            wrapped,
            1
        )
        assertThat(policy.getRetryDelayMsFor(info)).isEqualTo(C.TIME_UNSET)
    }

    @Test
    fun `non-special IO errors delegate to Media3 default policy`() {
        val policy = IptvLoadErrorHandlingPolicy(isLive = true)
        val defaultPolicy = DefaultLoadErrorHandlingPolicy(IptvLoadErrorHandlingPolicy.LIVE_MIN_LOADABLE_RETRY_COUNT)

        val timeoutInfo = LoadErrorHandlingPolicy.LoadErrorInfo(
            mockk(relaxed = true),
            mockk(relaxed = true),
            SocketTimeoutException("read timed out"),
            2
        )
        assertThat(policy.getRetryDelayMsFor(timeoutInfo))
            .isEqualTo(defaultPolicy.getRetryDelayMsFor(timeoutInfo))

        val http500Info = httpLoadErrorInfo(500, errorCount = 2)
        assertThat(policy.getRetryDelayMsFor(http500Info))
            .isEqualTo(defaultPolicy.getRetryDelayMsFor(http500Info))
    }

    @Test
    fun `minimum retry counts match live and vod profiles`() {
        val livePolicy = IptvLoadErrorHandlingPolicy(isLive = true)
        val vodPolicy = IptvLoadErrorHandlingPolicy(isLive = false)
        assertThat(livePolicy.getMinimumLoadableRetryCount(C.DATA_TYPE_MEDIA)).isEqualTo(4)
        assertThat(vodPolicy.getMinimumLoadableRetryCount(C.DATA_TYPE_MEDIA)).isEqualTo(3)
    }
}
