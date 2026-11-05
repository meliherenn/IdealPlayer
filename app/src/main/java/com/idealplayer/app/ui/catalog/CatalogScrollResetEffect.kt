package com.idealplayer.app.ui.catalog

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/** React to ViewModel selection changes, without resetting restored navigation scroll state. */
@Composable
internal fun CatalogScrollResetEffect(
    category: String?,
    query: String = "",
    sortOption: CatalogSortOption? = null,
    resetScroll: () -> Unit
) {
    var previousCategory by rememberSaveable { mutableStateOf(category) }
    var previousQuery by rememberSaveable { mutableStateOf(query) }
    var previousSort by rememberSaveable { mutableStateOf(sortOption?.name) }

    LaunchedEffect(category, query, sortOption) {
        if (category != previousCategory || query != previousQuery || sortOption?.name != previousSort) {
            resetScroll()
            previousCategory = category
            previousQuery = query
            previousSort = sortOption?.name
        }
    }
}
