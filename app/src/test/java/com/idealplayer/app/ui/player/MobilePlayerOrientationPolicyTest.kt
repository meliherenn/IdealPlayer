package com.idealplayer.app.ui.player

import android.content.pm.ActivityInfo
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MobilePlayerOrientationPolicyTest {

    @Test
    fun `toggle switches unspecified based on current orientation and flips explicit overrides`() {
        assertThat(
            MobilePlayerOrientationPolicy.toggle(MobileOrientationOverride.UNSPECIFIED, isCurrentlyLandscape = false)
        ).isEqualTo(MobileOrientationOverride.LANDSCAPE)
        assertThat(
            MobilePlayerOrientationPolicy.toggle(MobileOrientationOverride.UNSPECIFIED, isCurrentlyLandscape = true)
        ).isEqualTo(MobileOrientationOverride.PORTRAIT)
        assertThat(
            MobilePlayerOrientationPolicy.toggle(MobileOrientationOverride.LANDSCAPE, isCurrentlyLandscape = true)
        ).isEqualTo(MobileOrientationOverride.PORTRAIT)
        assertThat(
            MobilePlayerOrientationPolicy.toggle(MobileOrientationOverride.PORTRAIT, isCurrentlyLandscape = false)
        ).isEqualTo(MobileOrientationOverride.LANDSCAPE)
    }

    @Test
    fun `activityOrientationFor maps overrides to sensor landscape, portrait, and previous`() {
        assertThat(
            MobilePlayerOrientationPolicy.activityOrientationFor(
                MobileOrientationOverride.LANDSCAPE,
                previousOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            )
        ).isEqualTo(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
        assertThat(
            MobilePlayerOrientationPolicy.activityOrientationFor(
                MobileOrientationOverride.PORTRAIT,
                previousOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            )
        ).isEqualTo(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)
        assertThat(
            MobilePlayerOrientationPolicy.activityOrientationFor(
                MobileOrientationOverride.UNSPECIFIED,
                previousOrientation = ActivityInfo.SCREEN_ORIENTATION_USER
            )
        ).isEqualTo(ActivityInfo.SCREEN_ORIENTATION_USER)
    }
}
