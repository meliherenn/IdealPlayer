package com.idealplayer.app.core.common

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import coil.Coil
import coil.EventListener
import coil.decode.DecodeResult
import coil.decode.Decoder
import coil.request.ImageRequest
import coil.request.Options
import coil.request.SuccessResult
import coil.size.Dimension
import coil.size.Size
import org.json.JSONArray
import org.json.JSONObject

/** Numeric-only diagnostics, installed only in the opt-in benchmark variant. No model/key/URL is retained. */
internal object ArtworkMetrics {
    class CardLayout {
        @Volatile var width = 0
        @Volatile var height = 0
    }

    @Volatile private var enabled = false
    private val samples = mutableListOf<JSONObject>()
    private var errors = 0
    private var cancelled = 0

    @Synchronized fun reset() {
        samples.clear()
        errors = 0
        cancelled = 0
        enabled = true
    }

    val factory = EventListener.Factory { request ->
        val layout = request.tags.tag(CardLayout::class.java)
        if (!enabled || layout == null) EventListener.NONE else object : EventListener {
            private var width = 0
            private var height = 0
            private var decodeStart = 0L
            private var decodeNs = 0L
            override fun resolveSizeEnd(request: ImageRequest, size: Size) {
                width = (size.width as? Dimension.Pixels)?.px ?: 0
                height = (size.height as? Dimension.Pixels)?.px ?: 0
            }
            override fun decodeStart(request: ImageRequest, decoder: Decoder, options: Options) {
                decodeStart = System.nanoTime()
            }
            override fun decodeEnd(request: ImageRequest, decoder: Decoder, options: Options, result: DecodeResult?) {
                decodeNs = System.nanoTime() - decodeStart
            }
            override fun onSuccess(request: ImageRequest, result: SuccessResult) {
                val bitmap = (result.drawable as? BitmapDrawable)?.bitmap ?: return
                val sample = JSONObject()
                    .put("request_width", width).put("request_height", height)
                    .put("layout_width", layout.width).put("layout_height", layout.height)
                    .put("bitmap_width", bitmap.width).put("bitmap_height", bitmap.height)
                    .put("allocation_bytes", bitmap.allocationByteCount)
                    .put("bitmap_identity", System.identityHashCode(bitmap))
                    .put("config", bitmap.config?.name).put("data_source", result.dataSource.name)
                    .put("sampled", result.isSampled).put("decode_ns", decodeNs)
                synchronized(this@ArtworkMetrics) { if (samples.size < 4_096) samples.add(sample) }
            }
            override fun onError(request: ImageRequest, result: coil.request.ErrorResult) {
                synchronized(this@ArtworkMetrics) { errors++ }
            }
            override fun onCancel(request: ImageRequest) {
                synchronized(this@ArtworkMetrics) { cancelled++ }
            }
        }
    }

    @Synchronized fun snapshot(context: Context): JSONObject {
        val cache = Coil.imageLoader(context).memoryCache
        val manager = context.getSystemService(android.app.ActivityManager::class.java)
        return JSONObject().put("samples", JSONArray(samples.toList()))
            .put("errors", errors).put("cancelled", cancelled)
            .put("cache_bytes", cache?.size ?: 0).put("cache_max_bytes", cache?.maxSize ?: 0)
            .put("cache_entries", cache?.keys?.size ?: 0)
            .put("memory_class_mb", manager?.memoryClass ?: 0)
            .put("low_ram", manager?.isLowRamDevice == true)
    }
}
