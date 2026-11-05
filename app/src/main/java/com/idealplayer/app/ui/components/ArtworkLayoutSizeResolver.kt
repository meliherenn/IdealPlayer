package com.idealplayer.app.ui.components

import androidx.compose.ui.unit.IntSize
import coil.size.Size
import coil.size.SizeResolver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlin.math.ceil

/** Wait for measured pixels without a speculative full-size decode or Compose state/recomposition. */
internal class ArtworkLayoutSizeResolver(
    private val maximum: ArtworkDecodeBounds,
    private val focusScale: Float
) : SizeResolver {
    private val bounds = MutableStateFlow<ArtworkDecodeBounds?>(null)

    fun updateSize(size: IntSize) {
        bounds.value = artworkDecodeBoundsForLayout(size.width, size.height, maximum, focusScale)
    }

    override suspend fun size(): Size = bounds.filterNotNull().first().let {
        Size(it.widthPx, it.heightPx)
    }
}

/** Keep the existing absolute ceilings and enough pixels for the card's focus transform. */
internal fun artworkDecodeBoundsForLayout(
    widthPx: Int,
    heightPx: Int,
    maximum: ArtworkDecodeBounds,
    focusScale: Float
): ArtworkDecodeBounds? {
    if (widthPx <= 0 || heightPx <= 0) return null
    return ArtworkDecodeBounds(
        ceil(widthPx.toDouble() * focusScale).toInt().coerceIn(1, maximum.widthPx),
        ceil(heightPx.toDouble() * focusScale).toInt().coerceIn(1, maximum.heightPx)
    )
}
