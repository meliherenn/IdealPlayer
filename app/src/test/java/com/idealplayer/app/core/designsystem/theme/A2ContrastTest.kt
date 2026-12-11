package com.idealplayer.app.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class A2ContrastTest {

    @Test
    fun `primary button white text on PrimaryAction meets WCAG AA 4_5 to 1`() {
        val ratio = contrastRatio(IdealPlayerColors.TextOnPrimary, IdealPlayerColors.PrimaryAction)
        assertThat(ratio).isAtLeast(4.5)
    }

    @Test
    fun `primary pressed button white text meets WCAG AA 4_5 to 1`() {
        val ratio = contrastRatio(IdealPlayerColors.TextOnPrimary, IdealPlayerColors.PrimaryPressed)
        assertThat(ratio).isAtLeast(4.5)
    }

    @Test
    fun `selected tab and chip TextPrimary label on SurfaceSelected meets WCAG AA 4_5 to 1`() {
        val ratio = contrastRatio(IdealPlayerColors.TextPrimary, IdealPlayerColors.SurfaceSelected)
        assertThat(ratio).isAtLeast(4.5)
    }

    @Test
    fun `live and focus accent stays Primary red while action fill uses darker AA red`() {
        assertThat(IdealPlayerColors.Primary).isEqualTo(Color(0xFFFF1744))
        assertThat(IdealPlayerColors.FocusBorder).isEqualTo(IdealPlayerColors.Primary)
        assertThat(IdealPlayerColors.PrimaryAction).isEqualTo(Color(0xFFE11D48))
    }

    @Test
    fun `core surface text tokens meet WCAG AA 4_5 to 1`() {
        assertThat(contrastRatio(IdealPlayerColors.TextPrimary, IdealPlayerColors.Background)).isAtLeast(4.5)
        assertThat(contrastRatio(IdealPlayerColors.TextPrimary, IdealPlayerColors.Surface)).isAtLeast(4.5)
        assertThat(contrastRatio(IdealPlayerColors.TextPrimary, IdealPlayerColors.SurfaceElevated)).isAtLeast(4.5)
        assertThat(contrastRatio(IdealPlayerColors.TextSecondary, IdealPlayerColors.Surface)).isAtLeast(4.5)
        assertThat(contrastRatio(IdealPlayerColors.TextTertiary, IdealPlayerColors.CardBackground)).isAtLeast(4.5)
    }

    private fun contrastRatio(foreground: Color, background: Color): Double {
        val l1 = relativeLuminance(foreground)
        val l2 = relativeLuminance(background)
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(color: Color): Double {
        fun linearize(channel: Float): Double {
            val c = channel.toDouble()
            return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * linearize(color.red) +
            0.7152 * linearize(color.green) +
            0.0722 * linearize(color.blue)
    }
}
