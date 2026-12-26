package com.idealplayer.app.ui.navigation

import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PlaylistNavigationTest {

    @Test
    fun `a new playlist opens Home on phones, which have no continue watching screen`() {
        assertOpensHome(Routes.TV_TOP_LEVEL_DESTINATIONS - Routes.CONTINUE_WATCHING)
    }

    @Test
    fun `a new playlist opens Home on TV`() {
        assertOpensHome(Routes.TV_TOP_LEVEL_DESTINATIONS)
    }

    private fun assertOpensHome(routes: Set<String>) {
        val controller = NavHostController(ApplicationProvider.getApplicationContext()).apply {
            navigatorProvider.addNavigator(ComposeNavigator())
            graph = createGraph(startDestination = Routes.PLAYLISTS) {
                routes.forEach { route -> composable(route) { } }
            }
        }

        controller.openHomeForNewPlaylist()

        assertThat(controller.currentDestination?.route).isEqualTo(Routes.HOME)
        assertThat(controller.previousBackStackEntry).isNull()
    }
}
