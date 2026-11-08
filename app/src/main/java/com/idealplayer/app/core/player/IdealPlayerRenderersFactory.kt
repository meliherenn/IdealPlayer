package com.idealplayer.app.core.player

import android.content.Context
import android.os.Build
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import timber.log.Timber

@OptIn(UnstableApi::class)
internal class IdealPlayerRenderersFactory(
    context: Context,
    preferHardwareVideoDecoding: Boolean,
    private val preferFfmpegAudioDecoding: Boolean = false,
    private val surfaceSwapPolicy: SurfaceSwapPolicy? = null
) : DefaultRenderersFactory(context) {

    private val preferSoftwareVideoDecoding =
        shouldPreferSoftwareVideoDecoding(preferHardwareVideoDecoding)

    init {
        setEnableDecoderFallback(true)
        setExtensionRendererMode(
            if (preferFfmpegAudioDecoding) EXTENSION_RENDERER_MODE_PREFER
            else EXTENSION_RENDERER_MODE_ON
        )
        setMediaCodecSelector(
            PreferredDecoderSelector(
                preferSoftwareVideoDecoding = preferSoftwareVideoDecoding
            )
        )
    }

    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>
    ) {
        // Keep video rendering strictly on platform MediaCodec renderers so extension mode
        // changes never activate experimental software video extensions ahead of hardware codecs.
        val policy = surfaceSwapPolicy
        if (policy == null) {
            super.buildVideoRenderers(
                context, EXTENSION_RENDERER_MODE_OFF, mediaCodecSelector, enableDecoderFallback,
                eventHandler, eventListener, allowedVideoJoiningTimeMs, out
            )
            return
        }
        val defaults = ArrayList<Renderer>()
        super.buildVideoRenderers(
            context, EXTENSION_RENDERER_MODE_OFF, mediaCodecSelector, enableDecoderFallback,
            eventHandler, eventListener, allowedVideoJoiningTimeMs, defaults
        )
        defaults.forEach { renderer ->
            out += if (renderer.javaClass == MediaCodecVideoRenderer::class.java) {
                SurfaceSwapAwareVideoRenderer(
                    MediaCodecVideoRenderer.Builder(context)
                        .setCodecAdapterFactory(codecAdapterFactory)
                        .setMediaCodecSelector(mediaCodecSelector)
                        .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
                        .setEnableDecoderFallback(enableDecoderFallback)
                        .setEventHandler(eventHandler)
                        .setEventListener(eventListener)
                        .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY),
                    policy
                )
            } else {
                renderer
            }
        }
    }

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>
    ) {
        val initialSize = out.size
        super.buildAudioRenderers(
            context,
            EXTENSION_RENDERER_MODE_OFF,
            mediaCodecSelector,
            enableDecoderFallback,
            audioSink,
            eventHandler,
            eventListener,
            out
        )

        if (extensionRendererMode == EXTENSION_RENDERER_MODE_OFF) {
            return
        }

        try {
            val ffmpegRenderer = FfmpegAudioRenderer(eventHandler, eventListener, audioSink)
            if (preferFfmpegAudioDecoding || extensionRendererMode == EXTENSION_RENDERER_MODE_PREFER) {
                out.add(initialSize, ffmpegRenderer)
                Timber.d("Media3 FFmpeg audio renderer prepended for preferred codec compatibility")
            } else {
                out += ffmpegRenderer
                Timber.d("Media3 FFmpeg audio renderer appended for codec fallback")
            }
        } catch (throwable: Throwable) {
            Timber.w("FFmpeg audio renderer unavailable: %s", throwable.javaClass.simpleName)
        }
    }

    private fun shouldPreferSoftwareVideoDecoding(preferHardwareVideoDecoding: Boolean): Boolean {
        if (!preferHardwareVideoDecoding) {
            return true
        }

        val fingerprint = Build.FINGERPRINT.lowercase()
        val model = Build.MODEL.lowercase()
        val manufacturer = Build.MANUFACTURER.lowercase()
        val hardware = Build.HARDWARE.lowercase()
        val product = Build.PRODUCT.lowercase()

        val isEmulator = fingerprint.contains("generic") ||
            fingerprint.contains("emulator") ||
            fingerprint.contains("sdk_gphone") ||
            model.contains("android sdk built for x86") ||
            model.contains("emulator") ||
            manufacturer.contains("genymotion") ||
            hardware.contains("goldfish") ||
            hardware.contains("ranchu") ||
            product.contains("sdk") ||
            product.contains("emulator")

        if (isEmulator) {
            Timber.w(
                "Emulator environment detected; preferring software video decoders to avoid green output"
            )
        }

        return isEmulator
    }
}

/** Media3 asks once per codec instance, so a policy change applies from the next codec. */
@OptIn(UnstableApi::class)
private class SurfaceSwapAwareVideoRenderer(
    builder: MediaCodecVideoRenderer.Builder,
    private val policy: SurfaceSwapPolicy
) : MediaCodecVideoRenderer(builder) {
    override fun codecNeedsSetOutputSurfaceWorkaround(name: String): Boolean =
        (policy.reinitForCurrentStream && isAmlogicVideoCodec(name)) ||
            super.codecNeedsSetOutputSurfaceWorkaround(name)
}

@OptIn(UnstableApi::class)
private class PreferredDecoderSelector(
    private val preferSoftwareVideoDecoding: Boolean
) : MediaCodecSelector {

    override fun getDecoderInfos(
        mimeType: String,
        requiresSecureDecoder: Boolean,
        requiresTunnelingDecoder: Boolean
    ): List<MediaCodecInfo> {
        val decoderInfos = MediaCodecUtil.getDecoderInfos(
            mimeType,
            requiresSecureDecoder,
            requiresTunnelingDecoder
        ).filterNot {
            isUnsafePlatformDecoder(mimeType, it.name, Build.DEVICE, Build.VERSION.SDK_INT)
        }
        if (!mimeType.startsWith("video/") || decoderInfos.size < 2) {
            return decoderInfos
        }

        val ordered = if (preferSoftwareVideoDecoding) {
            decoderInfos.sortedWith(
                compareByDescending<MediaCodecInfo> { it.softwareOnly }
                    .thenBy { isKnownProblematicVideoDecoder(it) }
                    .thenByDescending { it.hardwareAccelerated }
                    .thenBy { it.name }
            )
        } else {
            decoderInfos.sortedWith(
                compareBy<MediaCodecInfo> { isKnownProblematicVideoDecoder(it) }
                    .thenByDescending { it.hardwareAccelerated && !it.softwareOnly }
                    .thenBy { it.softwareOnly }
                    .thenBy { it.name }
            )
        }

        Timber.d(
            "Video decoder order for %s: %s",
            mimeType,
            ordered.joinToString { it.name }
        )
        return ordered
    }

    private fun isKnownProblematicVideoDecoder(decoderInfo: MediaCodecInfo): Boolean {
        val name = decoderInfo.name.lowercase()
        return name.contains("goldfish") || name.contains("c2.goldfish")
    }
}
