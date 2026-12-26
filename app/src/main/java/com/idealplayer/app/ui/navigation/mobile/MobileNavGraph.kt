package com.idealplayer.app.ui.navigation.mobile

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import com.idealplayer.app.ui.components.MobileScaffoldLayout
import com.idealplayer.app.ui.favorites.FavoritesScreen
import com.idealplayer.app.ui.mobile.MobileDetailScreen
import com.idealplayer.app.ui.mobile.MobileHomeScreen
import com.idealplayer.app.ui.mobile.MobileLiveTvScreen
import com.idealplayer.app.ui.mobile.MobileTvGuideScreen
import com.idealplayer.app.ui.mobile.MobileMoviesScreen
import com.idealplayer.app.ui.mobile.MobilePlayerScreen
import com.idealplayer.app.ui.mobile.MobilePlaylistScreen
import com.idealplayer.app.ui.mobile.MobileSearchScreen
import com.idealplayer.app.ui.mobile.MobileSeriesScreen
import com.idealplayer.app.ui.mobile.MobileSettingsScreen
import com.idealplayer.app.ui.navigation.Routes
import com.idealplayer.app.ui.navigation.openHomeForNewPlaylist
import com.idealplayer.app.ui.navigation.openPlaylists
import com.idealplayer.app.ui.navigation.resetToPlaylists
import com.idealplayer.app.core.model.VirtualLiveGroups
import com.idealplayer.app.ui.navigation.startup.StartupRoute

private const val MOBILE_STARTUP = "mobile_startup"

@Composable
fun MobileNavGraph(
    navController: NavHostController,
    modifier: Modifier = Modifier
) {
    val currentBackStack by navController.currentBackStackEntryAsState()
    val currentRoute = currentBackStack?.destination?.route ?: MOBILE_STARTUP
    val isTablet = LocalConfiguration.current.smallestScreenWidthDp >= 600
    val shellRoutes = if (isTablet) Routes.TABLET_MAIN_TABS else Routes.MOBILE_MAIN_TABS
    var isLiveFullscreen by remember { mutableStateOf(false) }
    val showNavigationShell = currentRoute in shellRoutes &&
        !(currentRoute == Routes.LIVE_TV && isLiveFullscreen)
    // Measured here because it does not change when the navigation rail comes and goes, and
    // because configuration values can lag a rotation on older Android versions.
    val configuration = LocalConfiguration.current
    var windowSize by remember {
        mutableStateOf(DpSize(configuration.screenWidthDp.dp, configuration.screenHeightDp.dp))
    }
    val density = LocalDensity.current

    val navigateToTopLevel: (String) -> Unit = { route ->
        if (route == Routes.EXIT) {
            navController.openPlaylists()
        } else {
            navController.navigate(route) {
                popUpTo(Routes.HOME) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    // One NavHost at one place in the tree. Moving it in and out of the scaffold recreated every
    // screen, so lists jumped back to the top after opening a detail page.
    MobileScaffoldLayout(
        selectedRoute = currentRoute,
        onNavigate = navigateToTopLevel,
        modifier = Modifier.onSizeChanged { size ->
            windowSize = with(density) { DpSize(size.width.toDp(), size.height.toDp()) }
        },
        showNavigation = showNavigationShell
    ) { paddingValues ->
        MobileNavHostContent(
            navController = navController,
            modifier = modifier.padding(paddingValues),
            onNavigate = navigateToTopLevel,
            windowSize = windowSize,
            onLiveFullscreenChange = { isLiveFullscreen = it }
        )
    }
}

@Composable
private fun MobileNavHostContent(
    navController: NavHostController,
    modifier: Modifier,
    onNavigate: (String) -> Unit,
    windowSize: DpSize,
    onLiveFullscreenChange: (Boolean) -> Unit
) {
    NavHost(
        navController = navController,
        startDestination = MOBILE_STARTUP,
        modifier = modifier
    ) {
        composable(MOBILE_STARTUP) {
            StartupRoute(
                onReady = { route ->
                    navController.navigate(route) {
                        popUpTo(MOBILE_STARTUP) { inclusive = true }
                    }
                }
            )
        }

        composable(Routes.PLAYLISTS) {
            MobilePlaylistScreen(
                onPlaylistSelected = navController::openHomeForNewPlaylist,
                onActivePlaylistLost = {
                    // Without a list there is nothing to go back to.
                    if (navController.previousBackStackEntry != null) navController.resetToPlaylists()
                }
            )
        }

        composable(Routes.HOME) {
            MobileHomeScreen(
                onNavigate = onNavigate,
                onContentClick = { id, type ->
                    navController.navigate(Routes.detail(id, type))
                },
                onPlayContent = { _, _, id, type, startPos ->
                    navController.navigate(Routes.player(id, type, startPos))
                },
                onOpenLiveTvGroup = {
                    // A Home group or "all channels" pick must win over the Live TV state saved by tab navigation;
                    // restoreState = false alone leaves that older saved stack to be restored by the next tab tap.
                    navController.clearBackStack(Routes.LIVE_TV)
                    navController.navigate(Routes.LIVE_TV) {
                        popUpTo(Routes.HOME) { saveState = true }
                        launchSingleTop = true
                        restoreState = false
                    }
                }
            )
        }

        composable(Routes.LIVE_TV) {
            MobileLiveTvScreen(
                onNavigate = onNavigate,
                onPlayChannel = { _, _, id, group ->
                    navController.navigate(Routes.player(id, "LIVE", group = group))
                },
                windowSize = windowSize,
                onPlayCatchup = { destination ->
                    navController.navigate(Routes.player(destination))
                },
                onFullscreenChange = onLiveFullscreenChange
            )
        }

        composable(Routes.TV_GUIDE) {
            MobileTvGuideScreen(
                onNavigate = onNavigate,
                onPlayChannel = { destination ->
                    navController.navigate(Routes.player(destination))
                }
            )
        }

        composable(Routes.MOVIES) {
            MobileMoviesScreen(
                onNavigate = onNavigate,
                onMovieClick = { id ->
                    navController.navigate(Routes.detail(id, "MOVIE"))
                }
            )
        }

        composable(Routes.SERIES) {
            MobileSeriesScreen(
                onNavigate = onNavigate,
                onSeriesClick = { id ->
                    navController.navigate(Routes.detail(id, "SERIES"))
                }
            )
        }

        composable(Routes.SEARCH) {
            MobileSearchScreen(
                onNavigate = onNavigate,
                onContentClick = { id, type ->
                    navController.navigate(Routes.detail(id, type))
                },
                onPlayContent = { _, _, id, type ->
                    navController.navigate(Routes.player(id, type))
                }
            )
        }

        composable(Routes.FAVORITES) {
            FavoritesScreen(
                onMovieClick = { id ->
                    navController.navigate(Routes.detail(id, "MOVIE"))
                },
                onSeriesClick = { id ->
                    navController.navigate(Routes.detail(id, "SERIES"))
                },
                onPlayChannel = { _, _, id, _ ->
                    navController.navigate(Routes.player(id, "LIVE", group = VirtualLiveGroups.FAVORITES))
                },
                onBrowseLiveTv = { onNavigate(Routes.LIVE_TV) }
            )
        }

        composable(Routes.SETTINGS) {
            MobileSettingsScreen(
                onNavigate = onNavigate,
                onBackToPlaylists = navController::openPlaylists,
                onPlaylistDeleted = navController::resetToPlaylists
            )
        }

        composable(
            route = Routes.DETAIL,
            arguments = listOf(
                navArgument("contentId") { type = NavType.LongType },
                navArgument("contentType") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            MobileDetailScreen(
                contentId = backStackEntry.arguments?.getLong("contentId") ?: 0L,
                contentType = backStackEntry.arguments?.getString("contentType").orEmpty(),
                onBack = { navController.popBackStack() },
                onPlay = { _, _, id, type, startPos ->
                    navController.navigate(Routes.player(id, type, startPos))
                }
            )
        }

        composable(
            route = Routes.PLAYER,
            arguments = listOf(
                navArgument("contentId") { type = NavType.LongType },
                navArgument("contentType") { type = NavType.StringType },
                navArgument("startPos") { type = NavType.LongType; defaultValue = 0L },
                navArgument("catchupStart") { type = NavType.LongType; defaultValue = 0L },
                navArgument("catchupEnd") { type = NavType.LongType; defaultValue = 0L },
                navArgument("group") { type = NavType.StringType; defaultValue = "" }
            )
        ) { backStackEntry ->
            MobilePlayerScreen(
                url = "",
                title = "",
                contentId = backStackEntry.arguments?.getLong("contentId") ?: 0L,
                contentType = backStackEntry.arguments?.getString("contentType").orEmpty(),
                startPosition = backStackEntry.arguments?.getLong("startPos") ?: 0L,
                catchupStart = backStackEntry.arguments?.getLong("catchupStart") ?: 0L,
                catchupEnd = backStackEntry.arguments?.getLong("catchupEnd") ?: 0L,
                groupContext = backStackEntry.arguments?.getString("group").orEmpty(),
                onBack = { navController.popBackStack() }
            )
        }
    }
}
