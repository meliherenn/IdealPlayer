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

    CatalogSyncFailure.ACCESS_DENIED -> if (hasExistingContent) {
        R.string.catalog_sync_failed_access_denied
    } else {
        R.string.catalog_sync_initial_failed_access_denied
    }

    CatalogSyncFailure.ACCOUNT_INACTIVE -> if (hasExistingContent) {
        R.string.catalog_sync_failed_account_inactive
    } else {
        R.string.catalog_sync_initial_failed_account_inactive
    }

    CatalogSyncFailure.UNREACHABLE -> if (hasExistingContent) {
        R.string.catalog_sync_failed_unreachable
    } else {
        R.string.catalog_sync_initial_failed_unreachable
    }

    CatalogSyncFailure.INVALID_SOURCE -> if (hasExistingContent) {
        R.string.catalog_sync_failed_invalid_source
    } else {
        R.string.catalog_sync_initial_failed_invalid_source
    }

    CatalogSyncFailure.UNKNOWN -> if (hasExistingContent) {
        R.string.catalog_sync_failed
    } else {
        R.string.catalog_sync_initial_failed
    }
}
