package com.idealplayer.app.ui.player

internal enum class PlayerModalSheet {
    SETTINGS,
    CHANNELS,
    SLEEP_TIMER,
    EPISODES
}

/**
 * Coordinates mutually exclusive player modal sheets so two sheets can never overlap,
 * and sequences animated sheet-to-sheet transitions (hide current sheet first, then open next).
 */
internal data class PlayerSheetState(
    val activeSheet: PlayerModalSheet? = null,
    val settingsInitialSection: String? = null,
    val pendingSheet: PlayerModalSheet? = null,
    val pendingSettingsSection: String? = null,
    val isDismissing: Boolean = false
) {
    val hasOpenSheet: Boolean
        get() = activeSheet != null

    fun open(
        sheet: PlayerModalSheet,
        settingsSection: String? = null,
        animateTransition: Boolean = true
    ): PlayerSheetState {
        if (activeSheet == null) {
            return PlayerSheetState(
                activeSheet = sheet,
                settingsInitialSection = if (sheet == PlayerModalSheet.SETTINGS) settingsSection else null
            )
        }
        if (activeSheet == sheet) {
            return copy(
                settingsInitialSection = if (sheet == PlayerModalSheet.SETTINGS) settingsSection else settingsInitialSection,
                pendingSheet = null,
                pendingSettingsSection = null,
                isDismissing = false
            )
        }
        return if (animateTransition) {
            copy(
                pendingSheet = sheet,
                pendingSettingsSection = if (sheet == PlayerModalSheet.SETTINGS) settingsSection else null,
                isDismissing = true
            )
        } else {
            PlayerSheetState(
                activeSheet = sheet,
                settingsInitialSection = if (sheet == PlayerModalSheet.SETTINGS) settingsSection else null
            )
        }
    }

    fun requestDismiss(animate: Boolean = false): PlayerSheetState {
        if (activeSheet == null) return PlayerSheetState()
        return if (animate) {
            copy(
                pendingSheet = null,
                pendingSettingsSection = null,
                isDismissing = true
            )
        } else {
            PlayerSheetState()
        }
    }

    fun onActiveSheetDismissed(): PlayerSheetState {
        val next = pendingSheet
        return if (next != null) {
            PlayerSheetState(
                activeSheet = next,
                settingsInitialSection = if (next == PlayerModalSheet.SETTINGS) pendingSettingsSection else null
            )
        } else {
            PlayerSheetState()
        }
    }
}
