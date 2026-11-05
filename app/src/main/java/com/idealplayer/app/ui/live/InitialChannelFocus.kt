package com.idealplayer.app.ui.live

/** Presentation-only plan for restoring a stable channel key across paged initial loading. */
internal enum class InitialChannelFocusAction { WAIT, WAIT_FOR_CATALOG, LOAD_MORE, REQUEST_TARGET, FALLBACK, CANCEL }

internal fun initialChannelFocusAction(
    target: Long?,
    targetIndex: Int,
    keys: List<Long>,
    totalCount: Int,
    loading: Boolean,
    loadingMore: Boolean,
    canLoadMore: Boolean,
    loadFailed: Boolean,
    scopeChanged: Boolean
): InitialChannelFocusAction = when {
    scopeChanged -> InitialChannelFocusAction.CANCEL
    loading -> InitialChannelFocusAction.WAIT
    target == null -> InitialChannelFocusAction.FALLBACK
    target in keys -> InitialChannelFocusAction.REQUEST_TARGET
    keys.isEmpty() && totalCount == 0 && targetIndex >= 0 && !loadFailed -> InitialChannelFocusAction.WAIT_FOR_CATALOG
    loadFailed || !canLoadMore || targetIndex !in (keys.size until totalCount) -> InitialChannelFocusAction.FALLBACK
    loadingMore -> InitialChannelFocusAction.WAIT
    else -> InitialChannelFocusAction.LOAD_MORE
}
