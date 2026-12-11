package com.idealplayer.app.ui.components.a2

import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.designsystem.theme.IdealPlayerColors
import com.idealplayer.app.core.designsystem.theme.MobileDimens
import com.idealplayer.app.core.designsystem.theme.TvDimens
import org.junit.Test

class A2ActionsTest {

    @Test
    fun `touch secondary button uses neutral 1dp outline when unfocused and unselected`() {
        val border = resolveA2ActionBorder(
            variant = A2ActionVariant.Secondary,
            focused = false,
            selected = false,
            isTv = false,
            focusBorderWidth = MobileDimens.focusBorderWidth
        )

        assertThat(border.color).isEqualTo(IdealPlayerColors.GlassBorder)
        assertThat(border.color).isNotEqualTo(IdealPlayerColors.Secondary)
        assertThat(border.width).isEqualTo(1.dp)
    }

    @Test
    fun `touch selected secondary button avoids loud 2dp blue ring while keeping subtle tint border`() {
        val border = resolveA2ActionBorder(
            variant = A2ActionVariant.Secondary,
            focused = false,
            selected = true,
            isTv = false,
            focusBorderWidth = MobileDimens.focusBorderWidth
        )

        assertThat(border.color).isEqualTo(IdealPlayerColors.SelectedBorder.copy(alpha = 0.45f))
        assertThat(border.width).isEqualTo(1.dp)
    }

    @Test
    fun `focused button keeps platform focus ring on both TV and keyboard navigation`() {
        val tvFocused = resolveA2ActionBorder(
            variant = A2ActionVariant.Secondary,
            focused = true,
            selected = false,
            isTv = true,
            focusBorderWidth = TvDimens.focusBorderWidth
        )
        val mobileKeyboardFocused = resolveA2ActionBorder(
            variant = A2ActionVariant.Secondary,
            focused = true,
            selected = false,
            isTv = false,
            focusBorderWidth = MobileDimens.focusBorderWidth
        )

        assertThat(tvFocused.color).isEqualTo(IdealPlayerColors.FocusBorder)
        assertThat(tvFocused.width).isEqualTo(TvDimens.focusBorderWidth)
        assertThat(mobileKeyboardFocused.color).isEqualTo(IdealPlayerColors.FocusBorder)
        assertThat(mobileKeyboardFocused.width).isEqualTo(MobileDimens.focusBorderWidth)
    }

    @Test
    fun `focused primary button uses a white ring that stays visible on the red fill`() {
        val tvFocused = resolveA2ActionBorder(
            variant = A2ActionVariant.Primary,
            focused = true,
            selected = false,
            isTv = true,
            focusBorderWidth = TvDimens.focusBorderWidth
        )

        assertThat(tvFocused.color).isEqualTo(IdealPlayerColors.FocusBorderOnAccent)
        assertThat(tvFocused.color).isNotEqualTo(IdealPlayerColors.PrimaryAction)
        assertThat(tvFocused.width).isEqualTo(TvDimens.focusBorderWidth)
    }

    @Test
    fun `TV selected state preserves 2dp SelectedBorder when unfocused`() {
        val tvSelected = resolveA2ActionBorder(
            variant = A2ActionVariant.Secondary,
            focused = false,
            selected = true,
            isTv = true,
            focusBorderWidth = TvDimens.focusBorderWidth
        )

        assertThat(tvSelected.color).isEqualTo(IdealPlayerColors.SelectedBorder)
        assertThat(tvSelected.width).isEqualTo(2.dp)
    }
}
