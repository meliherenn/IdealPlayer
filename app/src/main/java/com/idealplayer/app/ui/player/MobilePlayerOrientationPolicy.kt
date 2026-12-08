package com.idealplayer.app.ui.player

import android.content.pm.ActivityInfo

internal enum class MobileOrientationOverride {
    UNSPECIFIED,
    LANDSCAPE,
    PORTRAIT
}

/**
 * Pure policy for manual mobile player orientation toggling.
 * Uses SENSOR_LANDSCAPE / PORTRAIT so users with rotation lock enabled can still rotate to
 * fullscreen landscape, and restores the previous Activity orientation on exit.
 */
internal object MobilePlayerOrientationPolicy {
    fun toggle(
        currentOverride: MobileOrientationOverride,
        isCurrentlyLandscape: Boolean
    ): MobileOrientationOverride = when (currentOverride) {
        MobileOrientationOverride.LANDSCAPE -> MobileOrientationOverride.PORTRAIT
        MobileOrientationOverride.PORTRAIT -> MobileOrientationOverride.LANDSCAPE
        MobileOrientationOverride.UNSPECIFIED ->
            if (isCurrentlyLandscape) MobileOrientationOverride.PORTRAIT else MobileOrientationOverride.LANDSCAPE
    }

    fun activityOrientationFor(
        override: MobileOrientationOverride,
        previousOrientation: Int
    ): Int = when (override) {
        MobileOrientationOverride.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        MobileOrientationOverride.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        MobileOrientationOverride.UNSPECIFIED -> previousOrientation
    }
}
