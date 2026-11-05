package com.idealplayer.app.ui.components

internal data class QuickCategoryItem(val category: String?, val key: String)

/** All is a nullable identity, independent of any translated or provider-supplied label. */
internal fun quickCategoryItems(categories: List<String>): List<QuickCategoryItem> = buildList {
    add(QuickCategoryItem(null, "quick:all"))
    val occurrences = mutableMapOf<String, Int>()
    categories.take(5).forEach { category ->
        val occurrence = occurrences[category] ?: 0
        occurrences[category] = occurrence + 1
        add(QuickCategoryItem(category, "quick:category:$occurrence:$category"))
    }
}
