package com.idealplayer.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.unit.Constraints
import com.idealplayer.app.core.player.ExoPlayerEngine
import com.idealplayer.app.core.player.PlayerEngine
import com.idealplayer.app.core.player.PlayerState
import kotlin.math.roundToInt

/**
 * One video surface for a whole navigation graph.
 *
 * On Android TV the live preview and the full-screen player used to own separate SurfaceViews,
 * so opening a channel full screen moved the decoder to another surface. Amlogic decoders
 * (Mi TV Stick 4K) intermittently freeze on that move. Here the graph draws a single
 * [PlayerSurfaceHost] underneath its screens, and screens only declare *where* video goes with
 * [SharedVideoSlot]. The slot clears its area so the layer below shows through; enlarging the
 * preview only resizes the same SurfaceView and the decoder never changes surface.
 *
 * The clear also erases anything else the layer drew there, so ExoPlayer subtitles are drawn
 * by the slot itself ([ExoSubtitleOverlay]); VLC burns subtitles into the video frame.
 */
@Stable
class SharedVideoLayerState {
    private val slots = mutableStateListOf<SharedVideoSlotSpec>()

    /** The slot that currently shows video: highest priority, latest registered on ties. */
    internal val activeSlot: SharedVideoSlotSpec?
        get() = selectActiveSlot(slots)

    /** Keeps the renderer alive while any slot for the same engine is ready. */
    internal fun isEngineReady(engine: PlayerEngine): Boolean =
        slots.any { it.playerEngine === engine && it.surfaceState.playerReady }

    internal fun upsert(spec: SharedVideoSlotSpec) {
        val index = slots.indexOfFirst { it.token === spec.token }
        if (index < 0) slots += spec else if (slots[index] != spec) slots[index] = spec
    }

    internal fun remove(token: Any) {
        slots.removeAll { it.token === token }
    }
}

internal data class SharedVideoSlotSpec(
    val token: Any,
    val priority: Int,
    val boundsInWindow: Rect?,
    val playerEngine: PlayerEngine?,
    val playerState: PlayerState,
    val surfaceState: PlayerSurfaceHostState
)

internal fun selectActiveSlot(slots: List<SharedVideoSlotSpec>): SharedVideoSlotSpec? {
    var best: SharedVideoSlotSpec? = null
    for (slot in slots) {
        if (slot.playerEngine == null) continue
        if (best == null || slot.priority >= best.priority) best = slot
    }
    return best
}

val LocalSharedVideoLayer = staticCompositionLocalOf<SharedVideoLayerState?> { null }

/** Priorities for [SharedVideoSlot]: a full-screen player wins over an inline preview. */
object SharedVideoSlotPriority {
    const val PREVIEW = 0
    const val FULLSCREEN = 1
}

/**
 * Draws the shared video surface. Place it first (underneath) in a full-window Box that also
 * holds the navigation host.
 */
@Composable
fun SharedVideoLayer(state: SharedVideoLayerState, modifier: Modifier = Modifier) {
    var layerOrigin by remember { mutableStateOf(Offset.Zero) }
    // Last known bounds survive the frame in which a newly composed slot is not measured yet,
    // so the renderer is never removed (and its SurfaceView destroyed) mid-transition.
    var lastBounds by remember { mutableStateOf<Rect?>(null) }
    val active = state.activeSlot
    val engine = active?.playerEngine
    active?.boundsInWindow?.let { if (it != lastBounds) lastBounds = it }
    val bounds = lastBounds

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { layerOrigin = it.positionInWindow() }
    ) {
        if (active == null || engine == null || bounds == null || !state.isEngineReady(engine)) {
            return@Box
        }
        PlayerSurfaceHost(
            modifier = Modifier
                .slotBounds(bounds, layerOrigin)
                .background(Color.Black),
            playerEngine = engine,
            playerState = active.playerState,
            surfaceState = active.surfaceState.copy(playerReady = true),
            // Subtitles are drawn by the active slot, above the area it clears.
            renderSubtitles = false
        )
    }
}

private fun Modifier.slotBounds(bounds: Rect, origin: Offset): Modifier = layout { measurable, _ ->
    val width = bounds.width.roundToInt().coerceAtLeast(0)
    val height = bounds.height.roundToInt().coerceAtLeast(0)
    val placeable = measurable.measure(Constraints.fixed(width, height))
    layout(width, height) {
        placeable.place(
            (bounds.left - origin.x).roundToInt(),
            (bounds.top - origin.y).roundToInt()
        )
    }
}

/**
 * Declares where video is shown. Inside a [SharedVideoLayer] graph this reserves the area and
 * makes it transparent; elsewhere it falls back to an ordinary [PlayerSurfaceHost].
 */
@Composable
fun SharedVideoSlot(
    modifier: Modifier = Modifier,
    priority: Int,
    playerEngine: PlayerEngine?,
    playerState: PlayerState,
    surfaceState: PlayerSurfaceHostState,
    placeholder: @Composable (() -> Unit)? = null
) {
    val layer = LocalSharedVideoLayer.current
    if (layer == null) {
        PlayerSurfaceHost(
            modifier = modifier,
            playerEngine = playerEngine,
            playerState = playerState,
            surfaceState = surfaceState,
            placeholder = placeholder
        )
        return
    }

    val token = remember { Any() }
    var bounds by remember { mutableStateOf<Rect?>(null) }
    SideEffect {
        layer.upsert(
            SharedVideoSlotSpec(token, priority, bounds, playerEngine, playerState, surfaceState)
        )
    }
    DisposableEffect(layer, token) {
        onDispose { layer.remove(token) }
    }
    val showsVideo = surfaceState.playerReady && playerEngine != null &&
        layer.activeSlot?.token === token
    Box(
        modifier = modifier
            .onGloballyPositioned { bounds = it.boundsInWindow() }
            .drawBehind {
                if (showsVideo) {
                    // Punch through everything drawn below so the shared surface shows.
                    drawRect(Color.Black, blendMode = BlendMode.Clear)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (!surfaceState.playerReady || playerEngine == null) {
            placeholder?.invoke()
        } else if (showsVideo && playerEngine is ExoPlayerEngine) {
            ExoSubtitleOverlay(playerEngine, playerState, surfaceState)
        }
    }
}
