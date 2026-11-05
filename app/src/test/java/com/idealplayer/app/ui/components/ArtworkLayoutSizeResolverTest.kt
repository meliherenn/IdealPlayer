package com.idealplayer.app.ui.components

import androidx.compose.ui.unit.IntSize
import coil.size.Size
import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.designsystem.theme.A2Motion
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ArtworkLayoutSizeResolverTest {
    private val maximum = artworkDecodeBounds(true, ArtworkDecodeClass.Card)

    @Test fun waitsForPositiveMeasuredSizeInsteadOfDecodingAtTheCeiling() = runTest {
        val resolver = ArtworkLayoutSizeResolver(maximum, A2Motion.FocusScale)
        val waiting = async { resolver.size() }
        runCurrent()
        assertThat(waiting.isCompleted).isFalse()
        resolver.updateSize(IntSize(0, 325))
        runCurrent()
        assertThat(waiting.isCompleted).isFalse()
        resolver.updateSize(IntSize(229, 325))
        assertThat(waiting.await()).isEqualTo(Size(238, 337))
    }

    @Test fun measuredPixelsIncludeFocusHeadroomAndKeepExistingCeilings() {
        for ((width, height) in listOf(229 to 325, 230 to 325, 500 to 806, 2_000 to 2_000)) {
            val bounds = requireNotNull(artworkDecodeBoundsForLayout(width, height, maximum, A2Motion.FocusScale))
            assertThat(bounds.widthPx).isAtMost(maximum.widthPx)
            assertThat(bounds.heightPx).isAtMost(maximum.heightPx)
            if (width * A2Motion.FocusScale <= maximum.widthPx) {
                assertThat(bounds.widthPx.toFloat()).isAtLeast(width * A2Motion.FocusScale)
            }
            if (height * A2Motion.FocusScale <= maximum.heightPx) {
                assertThat(bounds.heightPx.toFloat()).isAtLeast(height * A2Motion.FocusScale)
            }
        }
    }

    @Test fun subsequentRequestsResolveTheLatestLayoutAndNeverAnOriginalSizeSentinel() = runTest {
        val resolver = ArtworkLayoutSizeResolver(maximum, A2Motion.FocusScale)
        resolver.updateSize(IntSize(229, 325))
        assertThat(resolver.size()).isEqualTo(Size(238, 337))
        resolver.updateSize(IntSize(1, 1))
        assertThat(resolver.size()).isEqualTo(Size(2, 2))
        resolver.updateSize(IntSize(2_000, 2_000))
        assertThat(resolver.size()).isEqualTo(Size(maximum.widthPx, maximum.heightPx))
    }
}
