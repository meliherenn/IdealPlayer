package com.idealplayer.app.ui.mobile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.idealplayer.app.R
import com.idealplayer.app.core.designsystem.theme.A2Spacing
import com.idealplayer.app.ui.components.a2.A2StatusSurface
import com.idealplayer.app.ui.components.a2.A2StatusType
import com.idealplayer.app.ui.details.DetailScreen
import com.idealplayer.app.ui.home.HomeScreen
import com.idealplayer.app.ui.guide.TvGuideScreen
import com.idealplayer.app.ui.live.LiveTvScreen
import com.idealplayer.app.ui.movies.MoviesScreen
import com.idealplayer.app.ui.navigation.Routes
import com.idealplayer.app.ui.onboarding.OnboardingScreen
import com.idealplayer.app.ui.player.PlayerScreen
import com.idealplayer.app.ui.search.SearchScreen
import com.idealplayer.app.ui.series.SeriesScreen
import com.idealplayer.app.ui.settings.SettingsScreen

@Composable
fun MobilePlaylistScreen(
    onPlaylistSelected: () -> Unit,
    onActivePlaylistLost: () -> Unit
) {
    OnboardingScreen(
        isTv = false,
        onPlaylistSelected = onPlaylistSelected,
        onActivePlaylistLost = onActivePlaylistLost
    )
}

@Composable
fun MobileHomeScreen(
    onNavigate: (String) -> Unit,
    onContentClick: (Long, String) -> Unit,
    onPlayContent: (String, String, Long, String, Long) -> Unit,
    onOpenLiveTvGroup: () -> Unit = { onNavigate(Routes.LIVE_TV) }
) {
    HomeScreen(
        isTv = false,
        onNavigate = onNavigate,
        onContentClick = onContentClick,
        onPlayContent = onPlayContent,
        onOpenLiveTvGroup = onOpenLiveTvGroup
    )
}

// ─── Tablet Split-View Live TV ────────────────────────────────────────────────
/** What a live screen of the given size shows. */
internal enum class LiveTvLayout { LIST, SPLIT, FULLSCREEN }

/**
 * Tablets show the list beside the player when both have room. In portrait a channel that is
 * already playing takes the whole screen instead of stopping. Phones never play inline.
 * The size must be that of the whole window: one that shrinks and grows with the navigation rail
 * would make the layout flip back and forth.
 */
internal fun hasRoomForListAndPlayer(windowWidthDp: Float, windowHeightDp: Float, isTablet: Boolean): Boolean =
    isTablet && windowWidthDp >= SPLIT_MIN_WIDTH_DP && windowWidthDp > windowHeightDp

internal fun resolveLiveTvLayout(
    hasRoomForBoth: Boolean,
    isPlayingInline: Boolean,
    wantsFullscreen: Boolean
): LiveTvLayout = when {
    isPlayingInline && (wantsFullscreen || !hasRoomForBoth) -> LiveTvLayout.FULLSCREEN
    hasRoomForBoth -> LiveTvLayout.SPLIT
    else -> LiveTvLayout.LIST
}

// 840 dp of content plus the 80 dp navigation rail.
private const val SPLIT_MIN_WIDTH_DP = 920f

@Composable
fun MobileLiveTvScreen(
    onNavigate: (String) -> Unit,
    onPlayChannel: (String, String, Long, String?) -> Unit,
    windowSize: DpSize,
    onPlayCatchup: (com.idealplayer.app.ui.navigation.PlaybackDestination) -> Unit = {},
    onFullscreenChange: (Boolean) -> Unit = {}
) {
    // Only ids are kept across process death; the address may contain account details and is
    // looked up again.
    var inlineChannelId by rememberSaveable { mutableStateOf<Long?>(null) }
    var inlineTitle by rememberSaveable { mutableStateOf("") }
    var inlineGroup by rememberSaveable { mutableStateOf("") }
    var wantsFullscreen by rememberSaveable { mutableStateOf(false) }
    var playingChannelId by remember { mutableStateOf<Long?>(null) }
    val listState = rememberSaveableStateHolder()

    val hasRoomForBoth = hasRoomForListAndPlayer(
        windowWidthDp = windowSize.width.value,
        windowHeightDp = windowSize.height.value,
        isTablet = LocalConfiguration.current.smallestScreenWidthDp >= 600
    )
    val layout = resolveLiveTvLayout(
        hasRoomForBoth = hasRoomForBoth,
        isPlayingInline = inlineChannelId != null,
        wantsFullscreen = wantsFullscreen
    )
    val currentOnFullscreenChange by rememberUpdatedState(onFullscreenChange)
    LaunchedEffect(layout) { currentOnFullscreenChange(layout == LiveTvLayout.FULLSCREEN) }
    DisposableEffect(Unit) { onDispose { currentOnFullscreenChange(false) } }

    Row(modifier = Modifier.fillMaxSize()) {
        if (layout != LiveTvLayout.FULLSCREEN) {
            Box(modifier = Modifier.weight(if (layout == LiveTvLayout.SPLIT) 0.35f else 1f)) {
                listState.SaveableStateProvider("live-list") {
                    LiveTvScreen(
                        isTv = false,
                        onNavigate = onNavigate,
                        onPlayChannel = { url, title, id, group ->
                            if (layout == LiveTvLayout.SPLIT) {
                                // Play beside the list instead of navigating away
                                inlineChannelId = id
                                inlineTitle = title
                                inlineGroup = group.orEmpty()
                            } else {
                                onPlayChannel(url, title, id, group)
                            }
                        },
                        onPlayCatchup = onPlayCatchup,
                        playingChannelId = playingChannelId.takeIf { inlineChannelId != null }
                    )
                }
            }
        }
        if (layout != LiveTvLayout.LIST) {
            // One place in the tree for both sizes, so changing the size never restarts playback.
            Box(modifier = Modifier.weight(0.65f)) {
                val channelId = inlineChannelId
                if (channelId != null) {
                    PlayerScreen(
                        url = "",
                        title = inlineTitle,
                        contentId = channelId,
                        contentType = "LIVE",
                        startPosition = 0L,
                        groupContext = inlineGroup,
                        onBack = {
                            inlineChannelId = null
                            playingChannelId = null
                            wantsFullscreen = false
                        },
                        onToggleFullscreen = if (hasRoomForBoth) {
                            { wantsFullscreen = !wantsFullscreen }
                        } else {
                            null
                        },
                        isFullscreen = layout == LiveTvLayout.FULLSCREEN,
                        onLiveChannelChanged = { playingChannelId = it }
                    )
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        A2StatusSurface(
                            type = A2StatusType.Empty,
                            title = stringResource(R.string.a2_tablet_live_empty_title),
                            message = stringResource(R.string.a2_tablet_live_empty_message),
                            modifier = Modifier
                                .padding(A2Spacing.lg)
                                .widthIn(max = 440.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MobileTvGuideScreen(
    onNavigate: (String) -> Unit,
    onPlayChannel: (com.idealplayer.app.ui.navigation.PlaybackDestination) -> Unit
) {
    TvGuideScreen(
        isTv = false,
        onNavigate = onNavigate,
        onPlayChannel = onPlayChannel
    )
}


@Composable
fun MobileMoviesScreen(
    onNavigate: (String) -> Unit,
    onMovieClick: (Long) -> Unit
) {
    MoviesScreen(
        isTv = false,
        onNavigate = onNavigate,
        onMovieClick = onMovieClick
    )
}

@Composable
fun MobileSeriesScreen(
    onNavigate: (String) -> Unit,
    onSeriesClick: (Long) -> Unit
) {
    SeriesScreen(
        isTv = false,
        onNavigate = onNavigate,
        onSeriesClick = onSeriesClick
    )
}

@Composable
fun MobileSearchScreen(
    onNavigate: (String) -> Unit,
    onContentClick: (Long, String) -> Unit,
    onPlayContent: (String, String, Long, String) -> Unit
) {
    SearchScreen(
        isTv = false,
        onNavigate = onNavigate,
        onContentClick = onContentClick,
        onPlayContent = onPlayContent
    )
}

@Composable
fun MobileSettingsScreen(
    onNavigate: (String) -> Unit,
    onBackToPlaylists: () -> Unit,
    onPlaylistDeleted: () -> Unit
) {
    SettingsScreen(
        isTv = false,
        onNavigate = onNavigate,
        onBackToOnboarding = onBackToPlaylists,
        onPlaylistDeleted = onPlaylistDeleted
    )
}

@Composable
fun MobileDetailScreen(
    contentId: Long,
    contentType: String,
    onBack: () -> Unit,
    onPlay: (String, String, Long, String, Long) -> Unit
) {
    DetailScreen(
        contentId = contentId,
        contentType = contentType,
        isTv = false,
        onBack = onBack,
        onPlay = onPlay
    )
}

@Composable
fun MobilePlayerScreen(
    url: String,
    title: String,
    contentId: Long,
    contentType: String,
    startPosition: Long,
    groupContext: String,
    onBack: () -> Unit,
    catchupStart: Long = 0,
    catchupEnd: Long = 0
) {
    PlayerScreen(
        url = url,
        title = title,
        contentId = contentId,
        contentType = contentType,
        startPosition = startPosition,
        groupContext = groupContext,
        onBack = onBack,
        catchupStart = catchupStart, catchupEnd = catchupEnd
    )
}
