package com.idealplayer.app.ui.navigation

import androidx.navigation.NavController

/** Opens the lists on top of the current screen, so Back returns to the list in use. */
internal fun NavController.openPlaylists() {
    navigate(Routes.PLAYLISTS) { launchSingleTop = true }
}

/** After the list in use is gone, no earlier screen has anything to show. */
internal fun NavController.resetToPlaylists() {
    navigate(Routes.PLAYLISTS) { popUpTo(0) { inclusive = true } }
}

/** Starts over with the chosen list; saved tabs still hold categories of the previous one. */
internal fun NavController.openHomeForNewPlaylist() {
    // Phones have fewer top-level screens than TV, and clearing an unknown route throws.
    Routes.TV_TOP_LEVEL_DESTINATIONS
        .filter { graph.findNode(it) != null }
        .forEach { clearBackStack(it) }
    navigate(Routes.HOME) { popUpTo(0) { inclusive = true } }
}
