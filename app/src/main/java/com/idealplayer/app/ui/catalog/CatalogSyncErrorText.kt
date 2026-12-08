package com.idealplayer.app.ui.catalog

import androidx.annotation.StringRes
import com.idealplayer.app.R
import com.idealplayer.app.core.model.CatalogSyncFailure

@StringRes
internal fun catalogSyncErrorRes(
    failure: CatalogSyncFailure,
    hasExistingContent: Boolean
): Int = when (failure) {
    CatalogSyncFailure.SIZE_LIMIT -> if (hasExistingContent) {
        R.string.catalog_sync_failed_size_limit
    } else {
        R.string.catalog_sync_initial_failed_size_limit
    }

    CatalogSyncFailure.UNKNOWN -> if (hasExistingContent) {
        R.string.catalog_sync_failed
    } else {
        R.string.catalog_sync_initial_failed
    }
}
