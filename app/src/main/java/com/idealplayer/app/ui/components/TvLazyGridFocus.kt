package com.idealplayer.app.ui.components

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos

/** Reuse the stable-key navigator; grid layout must expose the card before requesting focus. */
@Composable
internal fun <K : Any> rememberTvLazyGridFocus(
    state: LazyGridState,
    keys: List<K>
): TvLazyFocusRegistry<K> {
    val currentKeys = rememberUpdatedState(keys)
    val scope = rememberCoroutineScope()
    return remember(state, scope) {
        lateinit var registry: TvLazyFocusRegistry<K>
        registry = TvLazyFocusRegistry(TvLazyListFocus(
            scope = scope,
            keys = { currentKeys.value },
            scrollTo = { state.scrollToItem(it) },
            awaitLayout = { withFrameNanos { } },
            requestFocus = { key ->
                // A pinned old card may still have a requester after a sort/layout change.
                state.layoutInfo.visibleItemsInfo.any { it.key == key } &&
                    runCatching { registry.requester(key)?.requestFocus() == true }.getOrDefault(false)
            }
        ))
        registry
    }
}
