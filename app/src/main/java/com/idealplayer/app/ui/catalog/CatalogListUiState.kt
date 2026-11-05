package com.idealplayer.app.ui.catalog

internal enum class CatalogListUiState {
    Loading, Empty, Content, Failed;

    // Loading may still expose search/sort controls; failures expose a retry action.
    val blocksContentFocus: Boolean get() = this == Empty
}

internal fun catalogListUiState(
    itemCount: Int,
    isLoading: Boolean,
    loadFailed: Boolean
): CatalogListUiState = when {
    itemCount > 0 -> CatalogListUiState.Content
    isLoading -> CatalogListUiState.Loading
    loadFailed -> CatalogListUiState.Failed
    else -> CatalogListUiState.Empty
}
