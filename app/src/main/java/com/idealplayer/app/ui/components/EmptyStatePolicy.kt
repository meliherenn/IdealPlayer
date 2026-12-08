package com.idealplayer.app.ui.components

import com.idealplayer.app.core.model.VirtualLiveGroups

internal enum class LiveEmptyReason {
    SEARCH_NO_RESULTS,
    FAVORITES_EMPTY,
    RECENT_EMPTY,
    CATEGORY_EMPTY,
    NO_CHANNELS
}

internal enum class VodEmptyReason {
    CATEGORY_EMPTY,
    NO_ITEMS
}

internal fun resolveLiveEmptyReason(
    query: String,
    selectedGroup: String?
): LiveEmptyReason = when {
    query.isNotBlank() -> LiveEmptyReason.SEARCH_NO_RESULTS
    selectedGroup == VirtualLiveGroups.FAVORITES -> LiveEmptyReason.FAVORITES_EMPTY
    selectedGroup == VirtualLiveGroups.RECENT -> LiveEmptyReason.RECENT_EMPTY
    !selectedGroup.isNullOrBlank() -> LiveEmptyReason.CATEGORY_EMPTY
    else -> LiveEmptyReason.NO_CHANNELS
}

internal fun resolveVodEmptyReason(selectedCategory: String?): VodEmptyReason =
    if (!selectedCategory.isNullOrBlank()) VodEmptyReason.CATEGORY_EMPTY else VodEmptyReason.NO_ITEMS

/**
 * Prevents status surfaces such as [EmptyScreen] from visually repeating the exact same text
 * for both title and body message.
 */
internal fun deduplicateStatusMessage(title: String, message: String): String {
    val cleanTitle = title.trim()
    val cleanMessage = message.trim()
    return if (cleanMessage.isEmpty() || cleanMessage.equals(cleanTitle, ignoreCase = true)) {
        ""
    } else {
        cleanMessage
    }
}
