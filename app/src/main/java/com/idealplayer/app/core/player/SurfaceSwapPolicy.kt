package com.idealplayer.app.core.player

/**
 * Decides per stream whether an Amlogic video codec is re-created instead of being moved to a
 * new surface with MediaCodec.setOutputSurface.
 *
 * Measured on a Mi TV Stick 4K (c2.amlogic.avc.decoder, Android 14): one 1080 broadcast channel
 * froze in 4-5 of 8 preview-to-fullscreen swaps, others never did. Re-creating the codec costs a
 * wait for the next keyframe: 0.1-0.2 s on that channel, but seconds on channels with a 10 s GOP.
 * So setOutputSurface stays the default and a stream switches to re-creation only after it has
 * frozen once after a swap. Kept in memory only; keys are stream URLs and may carry credentials.
 */
internal class SurfaceSwapPolicy {
    private val frozenStreams = LinkedHashSet<String>()

    /** Read on the playback thread when a video codec is created. */
    @Volatile
    var reinitForCurrentStream: Boolean = false
        private set

    @Synchronized
    fun onStreamStarted(streamKey: String) {
        reinitForCurrentStream = streamKey in frozenStreams
    }

    @Synchronized
    fun onFreezeAfterSwap(streamKey: String) {
        frozenStreams.remove(streamKey)
        frozenStreams.add(streamKey)
        while (frozenStreams.size > MAX_REMEMBERED_STREAMS) {
            frozenStreams.remove(frozenStreams.first())
        }
        reinitForCurrentStream = true
    }

    private companion object {
        const val MAX_REMEMBERED_STREAMS = 64
    }
}

internal fun isAmlogicVideoCodec(decoderName: String): Boolean {
    val name = decoderName.lowercase(java.util.Locale.ROOT)
    return name.startsWith("c2.amlogic.") || name.startsWith("omx.amlogic.")
}
