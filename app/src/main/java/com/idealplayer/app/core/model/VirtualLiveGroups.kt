package com.idealplayer.app.core.model

import com.idealplayer.app.core.common.StringUtils

/**
 * Sentinel identifiers and pure helpers for virtual Live TV groups shown ahead of provider categories.
 * Prefixed with a non-printable control marker so they never collide with provider-supplied group names.
 */
object VirtualLiveGroups {
    const val FAVORITES = "\u0001virtual:favorites"
    const val RECENT = "\u0001virtual:recent"

    fun isVirtual(group: String?): Boolean = group == FAVORITES || group == RECENT

    /**
     * Prepends non-empty virtual groups ahead of [providerGroups], omitting any empty virtual group.
     */
    fun prependVirtualGroups(
        providerGroups: List<String>,
        favoriteCount: Int,
        recentCount: Int
    ): List<String> = buildList {
        if (favoriteCount > 0) add(FAVORITES)
        if (recentCount > 0) add(RECENT)
        addAll(providerGroups)
    }

    /**
     * Prepends non-empty virtual group counts ahead of [providerCounts] while preserving order.
     */
    fun prependVirtualGroupCounts(
        providerCounts: Map<String, Int>,
        favoriteCount: Int,
        recentCount: Int
    ): Map<String, Int> = linkedMapOf<String, Int>().apply {
        if (favoriteCount > 0) put(FAVORITES, favoriteCount)
        if (recentCount > 0) put(RECENT, recentCount)
        putAll(providerCounts)
    }

    /**
     * Filters [channels] by [query] using Turkish-aware accent/case-insensitive matching.
     */
    fun filterChannels(channels: List<Channel>, query: String): List<Channel> {
        val needle = StringUtils.searchKey(query)
        if (needle.isEmpty()) return channels
        return channels.filter { channel ->
            StringUtils.searchKey(channel.name).contains(needle)
        }
    }
}
