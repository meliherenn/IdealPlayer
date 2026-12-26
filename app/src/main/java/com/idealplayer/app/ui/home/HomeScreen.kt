package com.idealplayer.app.ui.home

import android.widget.Toast
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.blur
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.idealplayer.app.BuildConfig
import com.idealplayer.app.R
import com.idealplayer.app.core.common.HomeFocusMetrics
import com.idealplayer.app.core.common.StringUtils
import com.idealplayer.app.core.designsystem.theme.A2Motion
import com.idealplayer.app.core.designsystem.theme.IdealPlayerColors
import com.idealplayer.app.core.designsystem.theme.LocalIdealPlayerDimens
import com.idealplayer.app.core.model.Channel
import com.idealplayer.app.core.model.ContentType
import com.idealplayer.app.core.model.Movie
import com.idealplayer.app.core.model.Series
import com.idealplayer.app.core.model.WatchHistoryItem
import com.idealplayer.app.data.parser.EpgProgram
import com.idealplayer.app.ui.components.ArtworkDecodeClass
import com.idealplayer.app.ui.components.ArtworkFallbackStyle
import com.idealplayer.app.ui.components.FocusCallbackDelivery
import com.idealplayer.app.ui.components.GradientButton
import com.idealplayer.app.ui.components.IdealPlayerDrawer
import com.idealplayer.app.ui.components.IdealPlayerOutlinedButton
import com.idealplayer.app.ui.components.LoadingScreen
import com.idealplayer.app.ui.components.PosterImage
import com.idealplayer.app.ui.components.SectionHeader
import com.idealplayer.app.ui.components.ShimmerBox
import com.idealplayer.app.ui.components.a2.A2ActionButton
import com.idealplayer.app.ui.components.a2.A2ActionVariant
import com.idealplayer.app.ui.components.a2.A2ContentCard
import com.idealplayer.app.ui.components.a2.A2ContentCardKind
import com.idealplayer.app.ui.components.a2.A2StatusSurface
import com.idealplayer.app.ui.components.a2.A2StatusType
import com.idealplayer.app.ui.components.rememberClockTimeFormat
import com.idealplayer.app.ui.components.rememberTvFocusVisualState
import com.idealplayer.app.ui.components.tvRememberedScrollFocus
import com.idealplayer.app.ui.navigation.Routes
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.util.Date

@Composable
fun HomeScreen(
    isTv: Boolean,
    onNavigate: (String) -> Unit,
    onContentClick: (Long, String) -> Unit,
    onPlayContent: (String, String, Long, String, Long) -> Unit,
    onOpenLiveTvGroup: () -> Unit = { onNavigate(Routes.LIVE_TV) },
    viewModel: HomeViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val expiryNotice by viewModel.expiryNotice.collectAsStateWithLifecycle()
    val noticeContext = LocalContext.current
    val expiryMessage = expiryNotice?.let { daysLeft ->
        if (daysLeft <= 0L) {
            stringResource(R.string.account_expired_warning)
        } else {
            pluralStringResource(R.plurals.account_expiry_warning, daysLeft.toInt(), daysLeft.toInt())
        }
    }
    LaunchedEffect(expiryMessage) {
        val message = expiryMessage ?: return@LaunchedEffect
        Toast.makeText(noticeContext, message, Toast.LENGTH_LONG).show()
        viewModel.consumeExpiryNotice()
    }

    val openLiveGroup: (String?) -> Unit = { groupName ->
        viewModel.openLiveGroup(groupName)
        onOpenLiveTvGroup()
    }

    if (isTv) {
        IdealPlayerDrawer(
            isExpanded = false,
            selectedRoute = Routes.HOME,
            isTv = true,
            onToggle = {},
            onNavigate = onNavigate
        ) {
            if (BuildConfig.COMPOSITION_METRICS_ENABLED) {
                HomeFocusMetricsObserver(viewModel.focusedContent)
            }
            TvHomeContent(
                state = state,
                isLoading = state.isLoading,
                onNavigate = onNavigate,
                onOpenLiveGroup = openLiveGroup,
                onContentClick = onContentClick,
                onPlayContent = onPlayContent,
                onMoviePosterError = viewModel::repairMovieArtwork,
                onFocusChange = viewModel::selectContent,
                focusedContent = viewModel.focusedContent
            )
        }
    } else {
        if (state.isLoading) {
            LoadingScreen()
        } else {
            MobileHomeContent(
                state = state,
                onNavigate = onNavigate,
                onOpenLiveGroup = openLiveGroup,
                onContentClick = onContentClick,
                onPlayContent = onPlayContent,
                onMoviePosterError = viewModel::repairMovieArtwork
            )
        }
    }
}

@Composable
private fun HomeFocusMetricsObserver(focusedContent: StateFlow<Any?>) {
    val current by focusedContent.collectAsStateWithLifecycle()
    SideEffect { HomeFocusMetrics.applied(current) }
}

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// TV Home — rail-based landscape layout
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

@Composable
private fun TvHomeContent(
    state: HomeState,
    isLoading: Boolean,
    onNavigate: (String) -> Unit,
    onOpenLiveGroup: (String?) -> Unit,
    onContentClick: (Long, String) -> Unit,
    onPlayContent: (String, String, Long, String, Long) -> Unit,
    onMoviePosterError: (Long) -> Unit,
    onFocusChange: (Any?) -> Unit,
    focusedContent: StateFlow<Any?>
) {
    val dimens = LocalIdealPlayerDimens.current
    val layout = remember(state) { buildHomeLayout(state) }
    val hasLoadedContent = remember(state) {
        state.continueWatching.isNotEmpty() ||
            state.favoriteChannels.isNotEmpty() ||
            state.recentChannels.isNotEmpty() ||
            state.previewChannels.isNotEmpty() ||
            state.channelGroups.isNotEmpty() ||
            state.latestMovies.isNotEmpty() ||
            state.allMovies.isNotEmpty() ||
            state.latestSeries.isNotEmpty() ||
            state.allSeries.isNotEmpty() ||
            state.favoriteMovies.isNotEmpty() ||
            state.favoriteSeries.isNotEmpty()
    }
    val initialContentFocusRequester = remember { FocusRequester() }
    val contentFocusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    // Saveable: survives a trip to Detail/Player and back, so re-entry restores the last focused
    // card instead of re-targeting the hero (which may be scrolled out and not composed).
    var hasRequestedInitialContentFocus by rememberSaveable(state.playlist?.id) { mutableStateOf(false) }
    // Plain remember: true once per entry into composition, false after focus was placed, so later
    // flow updates never pull focus back.
    var entryFocusPending by remember(state.playlist?.id) { mutableStateOf(true) }
    val initialContentFocusKey = remember(layout, isLoading) {
        if (isLoading) null else resolveInitialTvFocusKey(layout)
    }

    // The collapsed drawer deliberately does not take entry focus. Give each populated TV
    // home state one stable content target, but never re-request it for later flow updates.
    LaunchedEffect(initialContentFocusKey, state.playlist?.id) {
        if (initialContentFocusKey != null && entryFocusPending) {
            // Rows that load first keep their place when the hero is inserted above them, which
            // leaves the hero off screen and out of reach for the focus request below.
            if (!hasRequestedInitialContentFocus) listState.scrollToItem(0)
            repeat(6) {
                withFrameNanos { }
                val requester = if (hasRequestedInitialContentFocus) {
                    // Returning to Home: entering the list lets its focus restorer pick the saved card.
                    contentFocusRequester
                } else {
                    initialContentFocusRequester
                }
                val focused = runCatching { requester.requestFocus() }.getOrDefault(false)
                if (focused) {
                    hasRequestedInitialContentFocus = true
                    entryFocusPending = false
                    return@LaunchedEffect
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(IdealPlayerColors.Background)) {
        TvFocusAmbientBackdrop(focusedContent = focusedContent, modifier = Modifier.fillMaxSize())
        LazyColumn(
            modifier = Modifier.fillMaxSize()
                .focusRequester(contentFocusRequester)
                .tvRememberedScrollFocus(),
            state = listState,
            contentPadding = PaddingValues(top = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            when {
                isLoading && !hasLoadedContent -> {
                    item(key = "tv-home-loading") {
                        TvHomeLoadingState()
                    }
                }

                !isLoading && layout.isEmpty -> {
                    item(key = "tv-home-empty") {
                        HomeEmptyState(
                            hasPlaylist = state.playlist != null,
                            isTv = true,
                            actionFocusRequester = if (initialContentFocusKey == HomeFocusKeys.EMPTY_ACTION) {
                                initialContentFocusRequester
                            } else {
                                null
                            },
                            onManagePlaylists = { onNavigate(Routes.PLAYLISTS) }
                        )
                    }
                }

                else -> {
                    layout.hero?.let { hero ->
                        item(key = "tv-home-hero") {
                            TvHeroBanner(
                                hero = hero,
                                initialFocusRequester = if (initialContentFocusKey == HomeFocusKeys.HERO) {
                                    initialContentFocusRequester
                                } else {
                                    null
                                },
                                onPlay = onPlayContent,
                                onDetail = onContentClick,
                                onOpenGuide = { onNavigate(Routes.TV_GUIDE) }
                            )
                        }
                    }

                    renderHomeSections(
                        sections = layout.sections,
                        nowPlaying = state.nowPlaying,
                        isTv = true,
                        horizontalPad = dimens.screenPadding,
                        initialFocusKey = initialContentFocusKey,
                        initialFocusRequester = initialContentFocusRequester,
                        onOpenLiveTv = { onOpenLiveGroup(null) },
                        onOpenGuide = { onNavigate(Routes.TV_GUIDE) },
                        onOpenLiveGroup = { group -> onOpenLiveGroup(group) },
                        onContentClick = onContentClick,
                        onPlayContent = onPlayContent,
                        onMoviePosterError = onMoviePosterError,
                        onFocusChange = onFocusChange
                    )

                    item(key = "tv-home-footer-space") {
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}

/**
 * Full-screen artwork of the focused movie or series, dimmed behind the rails (TV only).
 * It collects focus itself so browsing recomposes this layer, never the whole home (TV-03).
 */
@Composable
private fun TvFocusAmbientBackdrop(
    focusedContent: StateFlow<Any?>,
    modifier: Modifier = Modifier
) {
    var art by remember { mutableStateOf<HomeAmbientArt?>(null) }
    LaunchedEffect(focusedContent) {
        focusedContent
            .map(::homeAmbientArt)
            .distinctUntilChanged()
            .collectLatest { next ->
                // A fast D-pad sweep across a rail should not decode every backdrop on the way.
                delay(HOME_AMBIENT_SETTLE_MS)
                art = next
            }
    }
    Crossfade(
        targetState = art,
        animationSpec = tween(HOME_AMBIENT_FADE_MS),
        label = "homeAmbientBackdrop",
        modifier = modifier
    ) { target ->
        if (target == null) return@Crossfade
        Box(modifier = Modifier.fillMaxSize()) {
            PosterImage(
                url = target.url,
                contentDescription = "",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    // A portrait poster stretched to 16:9 only works as soft colour, not as a picture.
                    .then(if (target.isPoster) Modifier.blur(28.dp) else Modifier)
                    .graphicsLayer { alpha = if (target.isPoster) 0.30f else 0.42f }
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0f to IdealPlayerColors.Background,
                            0.42f to IdealPlayerColors.Background.copy(alpha = 0.80f),
                            1f to IdealPlayerColors.Background.copy(alpha = 0.18f)
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.5f to Color.Transparent,
                            1f to IdealPlayerColors.Background
                        )
                    )
            )
        }
    }
}

private const val HOME_AMBIENT_SETTLE_MS = 280L
private const val HOME_AMBIENT_FADE_MS = 450

@Composable
private fun TvHomeLoadingState() {
    val dimens = LocalIdealPlayerDimens.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = dimens.screenPadding, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text(
            text = stringResource(R.string.nav_home),
            style = MaterialTheme.typography.headlineMedium,
            color = IdealPlayerColors.TextPrimary
        )
        LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth(0.42f)
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = IdealPlayerColors.Primary,
            trackColor = IdealPlayerColors.SurfaceVariant
        )
        repeat(2) {
            ShimmerBox(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp)
                    .clip(RoundedCornerShape(22.dp))
            )
        }
    }
}

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// Mobile Home — lazy adaptive vertical layout
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

@Composable
private fun MobileHomeContent(
    state: HomeState,
    onNavigate: (String) -> Unit,
    onOpenLiveGroup: (String?) -> Unit,
    onContentClick: (Long, String) -> Unit,
    onPlayContent: (String, String, Long, String, Long) -> Unit,
    onMoviePosterError: (Long) -> Unit
) {
    val dimens = LocalIdealPlayerDimens.current
    val config = LocalConfiguration.current
    val isTablet = config.smallestScreenWidthDp >= 600
    val windowSize = LocalWindowInfo.current.containerSize
    val isLandscape = windowSize.width > windowSize.height
    val layout = remember(state) { buildHomeLayout(state) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(IdealPlayerColors.Background),
        contentPadding = PaddingValues(bottom = dimens.contentPadding + 12.dp),
        verticalArrangement = Arrangement.spacedBy(dimens.sectionSpacing)
    ) {
        item(key = "mobile-home-topbar") {
            MobileHomeTopBar(
                isTablet = isTablet,
                onSearch = { onNavigate(Routes.SEARCH) },
                onSettings = { onNavigate(Routes.SETTINGS) }
            )
        }

        if (layout.isEmpty) {
            item(key = "mobile-home-empty") {
                HomeEmptyState(
                    hasPlaylist = state.playlist != null,
                    isTv = false,
                    actionFocusRequester = null,
                    onManagePlaylists = { onNavigate(Routes.PLAYLISTS) }
                )
            }
        } else {
            layout.hero?.let { hero ->
                item(key = "mobile-home-hero") {
                    AdaptiveHomeHero(
                        hero = hero,
                        isTablet = isTablet,
                        isLandscape = isLandscape,
                        onPlay = onPlayContent,
                        onDetail = onContentClick,
                        onOpenGuide = { onNavigate(Routes.TV_GUIDE) }
                    )
                }
            }

            renderHomeSections(
                sections = layout.sections,
                nowPlaying = state.nowPlaying,
                isTv = false,
                horizontalPad = dimens.screenPadding,
                initialFocusKey = null,
                initialFocusRequester = null,
                onOpenLiveTv = { onOpenLiveGroup(null) },
                onOpenGuide = { onNavigate(Routes.TV_GUIDE) },
                onOpenLiveGroup = { group -> onOpenLiveGroup(group) },
                onContentClick = onContentClick,
                onPlayContent = onPlayContent,
                onMoviePosterError = onMoviePosterError,
                onFocusChange = {}
            )
        }
    }
}

private fun LazyListScope.renderHomeSections(
    sections: List<HomeSection>,
    nowPlaying: Map<Long, EpgProgram>,
    isTv: Boolean,
    horizontalPad: Dp,
    initialFocusKey: String?,
    initialFocusRequester: FocusRequester?,
    onOpenLiveTv: () -> Unit,
    onOpenGuide: () -> Unit,
    onOpenLiveGroup: (String) -> Unit,
    onContentClick: (Long, String) -> Unit,
    onPlayContent: (String, String, Long, String, Long) -> Unit,
    onMoviePosterError: (Long) -> Unit,
    onFocusChange: (Any?) -> Unit
) {
    val prefix = if (isTv) "tv" else "mobile"
    sections.forEach { section ->
        when (section) {
            is HomeSection.LiveEntry -> {
                item(key = "$prefix-${section.key}") {
                    HomeLiveEntryRow(
                        channelCount = section.channelCount,
                        isTv = isTv,
                        primaryFocusRequester = if (initialFocusKey == HomeFocusKeys.LIVE_ENTRY_PRIMARY) {
                            initialFocusRequester
                        } else {
                            null
                        },
                        onOpenLiveTv = onOpenLiveTv,
                        onOpenGuide = onOpenGuide
                    )
                }
            }

            is HomeSection.ContinueWatching -> {
                item(key = "$prefix-${section.key}") {
                    ContentRail(
                        title = stringResource(R.string.section_continue_watching),
                        horizontalPad = horizontalPad,
                        isTv = isTv
                    ) {
                        items(
                            items = section.items,
                            key = { "${it.contentType.name}-${it.id}" }
                        ) { item ->
                            val itemKey = HomeFocusKeys.continueWatching(item)
                            ContinueWatchingCard(
                                item = item,
                                isTv = isTv,
                                modifier = focusModifierIfMatches(itemKey, initialFocusKey, initialFocusRequester),
                                onClick = {
                                    onPlayContent(
                                        item.streamUrl,
                                        item.title,
                                        item.contentId,
                                        item.contentType.name,
                                        item.position
                                    )
                                },
                                onFocus = { onFocusChange(item) }
                            )
                        }
                    }
                }
            }

            is HomeSection.UpNext -> {
                item(key = "$prefix-${section.key}") {
                    ContentRail(
                        title = stringResource(R.string.section_up_next),
                        horizontalPad = horizontalPad,
                        isTv = isTv
                    ) {
                        items(
                            items = section.items,
                            key = { "up-next-${it.contentId}" }
                        ) { item ->
                            val itemKey = HomeFocusKeys.upNext(item)
                            ContinueWatchingCard(
                                item = item,
                                isTv = isTv,
                                upNext = true,
                                modifier = focusModifierIfMatches(itemKey, initialFocusKey, initialFocusRequester),
                                onClick = {
                                    onPlayContent(
                                        item.streamUrl,
                                        item.title,
                                        item.contentId,
                                        item.contentType.name,
                                        0L
                                    )
                                },
                                onFocus = { onFocusChange(item) }
                            )
                        }
                    }
                }
            }

            is HomeSection.FavoriteChannels -> {
                item(key = "$prefix-${section.key}") {
                    ContentRail(
                        title = stringResource(R.string.section_favorite_channels),
                        horizontalPad = horizontalPad,
                        isTv = isTv
                    ) {
                        items(section.channels, key = { "fav-${it.id}" }) { channel ->
                            val itemKey = HomeFocusKeys.favoriteChannel(channel)
                            HomeChannelTile(
                                channel = channel,
                                currentProgram = nowPlaying[channel.id],
                                isTv = isTv,
                                modifier = focusModifierIfMatches(itemKey, initialFocusKey, initialFocusRequester),
                                onClick = { onPlayContent(channel.streamUrl, channel.name, channel.id, "LIVE", 0L) },
                                onFocus = { onFocusChange(channel) }
                            )
                        }
                    }
                }
            }

            is HomeSection.RecentChannels -> {
                item(key = "$prefix-${section.key}") {
                    ContentRail(
                        title = stringResource(R.string.section_recent_channels),
                        horizontalPad = horizontalPad,
                        isTv = isTv
                    ) {
                        items(section.channels, key = Channel::id) { channel ->
                            val itemKey = HomeFocusKeys.recentChannel(channel)
                            HomeChannelTile(
                                channel = channel,
                                currentProgram = nowPlaying[channel.id],
                                isTv = isTv,
                                modifier = focusModifierIfMatches(itemKey, initialFocusKey, initialFocusRequester),
                                onClick = { onPlayContent(channel.streamUrl, channel.name, channel.id, "LIVE", 0L) },
                                onFocus = { onFocusChange(channel) }
                            )
                        }
                    }
                }
            }

            is HomeSection.LiveChannels -> {
                item(key = "$prefix-${section.key}") {
                    ContentRail(
                        title = stringResource(R.string.section_live_channels),
                        horizontalPad = horizontalPad,
                        isTv = isTv
                    ) {
                        items(section.channels, key = { "live-${it.id}" }) { channel ->
                            val itemKey = HomeFocusKeys.liveChannel(channel)
                            HomeChannelTile(
                                channel = channel,
                                currentProgram = nowPlaying[channel.id],
                                isTv = isTv,
                                modifier = focusModifierIfMatches(itemKey, initialFocusKey, initialFocusRequester),
                                onClick = { onPlayContent(channel.streamUrl, channel.name, channel.id, "LIVE", 0L) },
                                onFocus = { onFocusChange(channel) }
                            )
                        }
                    }
                }
            }

            is HomeSection.ChannelGroups -> {
                item(key = "$prefix-${section.key}") {
                    ContentRail(
                        title = stringResource(R.string.section_channel_groups),
                        horizontalPad = horizontalPad,
                        isTv = isTv
                    ) {
                        items(section.groups, key = ChannelGroupEntry::name) { group ->
                            val itemKey = HomeFocusKeys.channelGroup(group.name)
                            HomeChannelGroupChip(
                                group = group,
                                isTv = isTv,
                                modifier = focusModifierIfMatches(itemKey, initialFocusKey, initialFocusRequester),
                                onClick = { onOpenLiveGroup(group.name) }
                            )
                        }
                    }
                }
            }

            is HomeSection.LatestMovies -> {
                item(key = "$prefix-${section.key}") {
                    ContentRail(
                        title = stringResource(R.string.section_latest_movies),
                        horizontalPad = horizontalPad,
                        isTv = isTv
                    ) {
                        items(section.movies, key = Movie::id) { movie ->
                            val itemKey = HomeFocusKeys.movie(movie)
                            HomePosterMediaCard(
                                title = movie.name,
                                posterUrl = movie.posterUrl.ifBlank { movie.backdropUrl },
                                year = movie.year,
                                genre = movie.genre,
                                isSeries = false,
                                isTv = isTv,
                                modifier = focusModifierIfMatches(itemKey, initialFocusKey, initialFocusRequester),
                                onArtworkError = { onMoviePosterError(movie.id) },
                                onFocus = { onFocusChange(movie) },
                                onClick = { onContentClick(movie.id, "MOVIE") }
                            )
                        }
                    }
                }
            }

            is HomeSection.LatestSeries -> {
                item(key = "$prefix-${section.key}") {
                    ContentRail(
                        title = stringResource(R.string.section_latest_series),
                        horizontalPad = horizontalPad,
                        isTv = isTv
                    ) {
                        items(section.series, key = Series::id) { series ->
                            val itemKey = HomeFocusKeys.series(series)
                            HomePosterMediaCard(
                                title = series.name,
                                posterUrl = series.posterUrl.ifBlank { series.backdropUrl },
                                year = series.year,
                                genre = series.genre,
                                isSeries = true,
                                isTv = isTv,
                                modifier = focusModifierIfMatches(itemKey, initialFocusKey, initialFocusRequester),
                                onFocus = { onFocusChange(series) },
                                onClick = { onContentClick(series.id, "SERIES") }
                            )
                        }
                    }
                }
            }

            is HomeSection.FavoriteVod -> {
                item(key = "$prefix-${section.key}") {
                    ContentRail(
                        title = stringResource(R.string.section_favorite_vod),
                        horizontalPad = horizontalPad,
                        isTv = isTv
                    ) {
                        items(section.items, key = HomeVodFavorite::key) { fav ->
                            val itemKey = HomeFocusKeys.favoriteVod(fav)
                            when (fav) {
                                is HomeVodFavorite.FavoriteMovie -> {
                                    HomePosterMediaCard(
                                        title = fav.movie.name,
                                        posterUrl = fav.movie.posterUrl.ifBlank { fav.movie.backdropUrl },
                                        year = fav.movie.year,
                                        genre = fav.movie.genre,
                                        isSeries = false,
                                        isTv = isTv,
                                        modifier = focusModifierIfMatches(itemKey, initialFocusKey, initialFocusRequester),
                                        onArtworkError = { onMoviePosterError(fav.movie.id) },
                                        onFocus = { onFocusChange(fav.movie) },
                                        onClick = { onContentClick(fav.movie.id, "MOVIE") }
                                    )
                                }

                                is HomeVodFavorite.FavoriteSeries -> {
                                    HomePosterMediaCard(
                                        title = fav.series.name,
                                        posterUrl = fav.series.posterUrl.ifBlank { fav.series.backdropUrl },
                                        year = fav.series.year,
                                        genre = fav.series.genre,
                                        isSeries = true,
                                        isTv = isTv,
                                        modifier = focusModifierIfMatches(itemKey, initialFocusKey, initialFocusRequester),
                                        onFocus = { onFocusChange(fav.series) },
                                        onClick = { onContentClick(fav.series.id, "SERIES") }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun focusModifierIfMatches(
    itemKey: String,
    initialFocusKey: String?,
    requester: FocusRequester?
): Modifier = if (requester != null && initialFocusKey == itemKey) {
    Modifier.focusRequester(requester)
} else {
    Modifier
}

@Composable
private fun MobileHomeTopBar(
    isTablet: Boolean,
    onSearch: () -> Unit,
    onSettings: () -> Unit
) {
    val dimens = LocalIdealPlayerDimens.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .padding(horizontal = dimens.screenPadding, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            painter = painterResource(R.mipmap.ic_launcher_foreground),
            contentDescription = stringResource(R.string.app_name),
            modifier = Modifier.size(if (isTablet) 56.dp else 48.dp)
        )
        Spacer(Modifier.weight(1f))
        OutlinedButton(
            onClick = onSearch,
            modifier = Modifier
                .width(if (isTablet) 360.dp else 128.dp)
                .height(48.dp),
            shape = RoundedCornerShape(22.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = IdealPlayerColors.TextSecondary),
            border = BorderStroke(1.dp, IdealPlayerColors.CardBorder),
            contentPadding = PaddingValues(horizontal = 14.dp)
        ) {
            Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (isTablet) stringResource(R.string.search_hint) else stringResource(R.string.search),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium
            )
        }
        Spacer(Modifier.width(12.dp))
        Surface(
            onClick = onSettings,
            modifier = Modifier.size(48.dp),
            shape = RoundedCornerShape(22.dp),
            color = IdealPlayerColors.SurfaceElevated,
            border = BorderStroke(1.dp, IdealPlayerColors.CardBorder)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Filled.Settings,
                    contentDescription = stringResource(R.string.settings),
                    tint = IdealPlayerColors.TextPrimary,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

@Composable
private fun HomeEmptyState(
    hasPlaylist: Boolean,
    isTv: Boolean,
    actionFocusRequester: FocusRequester?,
    onManagePlaylists: () -> Unit
) {
    val dimens = LocalIdealPlayerDimens.current
    val title = stringResource(
        if (hasPlaylist) R.string.home_empty_catalog_title else R.string.home_empty_no_playlist_title
    )
    val message = stringResource(
        if (hasPlaylist) R.string.home_empty_catalog_message else R.string.home_empty_no_playlist_message
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = dimens.screenPadding,
                vertical = if (isTv) 48.dp else 32.dp
            ),
        contentAlignment = Alignment.Center
    ) {
        A2StatusSurface(
            type = A2StatusType.Empty,
            title = title,
            message = message,
            actionLabel = stringResource(R.string.playlists),
            onAction = onManagePlaylists,
            actionModifier = if (actionFocusRequester != null) {
                Modifier.focusRequester(actionFocusRequester)
            } else {
                Modifier
            },
            modifier = Modifier
                .fillMaxWidth(if (isTv) 0.72f else 1f)
                .widthIn(max = 560.dp)
        )
    }
}

@Composable
private fun HomeLiveEntryRow(
    channelCount: Int,
    isTv: Boolean,
    primaryFocusRequester: FocusRequester?,
    onOpenLiveTv: () -> Unit,
    onOpenGuide: () -> Unit
) {
    val dimens = LocalIdealPlayerDimens.current
    val liveLabel = pluralStringResource(R.plurals.home_live_tv_channels, channelCount, channelCount)
    val guideLabel = stringResource(R.string.tv_guide)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = dimens.screenPadding),
        horizontalArrangement = Arrangement.spacedBy(if (isTv) 16.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        A2ActionButton(
            text = liveLabel,
            onClick = onOpenLiveTv,
            variant = A2ActionVariant.Primary,
            icon = Icons.Filled.LiveTv,
            contentDescription = liveLabel,
            modifier = (if (isTv) Modifier else Modifier.weight(1.35f))
                .then(if (primaryFocusRequester != null) Modifier.focusRequester(primaryFocusRequester) else Modifier)
        )
        A2ActionButton(
            text = guideLabel,
            onClick = onOpenGuide,
            variant = A2ActionVariant.Secondary,
            icon = Icons.Filled.DateRange,
            contentDescription = guideLabel,
            modifier = if (isTv) Modifier else Modifier.weight(1f)
        )
    }
}

@Composable
private fun HomeChannelGroupChip(
    group: ChannelGroupEntry,
    isTv: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dimens = LocalIdealPlayerDimens.current
    val interactionSource = remember(group.name) { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val tvFocusState = if (isTv) {
        rememberTvFocusVisualState(
            isFocused = isFocused,
            defaultSurface = IdealPlayerColors.SurfaceVariant,
            selectedSurface = IdealPlayerColors.SurfaceSelected,
            focusedSurface = IdealPlayerColors.SurfaceFocus,
            selectedFocusedSurface = IdealPlayerColors.SurfaceFocus
        )
    } else null
    val shape = RoundedCornerShape(999.dp)
    val containerColor by animateColorAsState(
        targetValue = tvFocusState?.backgroundColor
            ?: if (isFocused) IdealPlayerColors.SurfaceElevated else IdealPlayerColors.SurfaceVariant,
        animationSpec = tween(A2Motion.FastMillis),
        label = "homeGroupChipContainer"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            isTv && isFocused -> tvFocusState?.borderColor ?: IdealPlayerColors.FocusBorder
            isFocused -> IdealPlayerColors.FocusBorder
            else -> IdealPlayerColors.CardBorder
        },
        animationSpec = tween(A2Motion.FastMillis),
        label = "homeGroupChipBorder"
    )
    val scale by animateFloatAsState(
        targetValue = tvFocusState?.scale ?: 1f,
        animationSpec = tween(A2Motion.FastMillis),
        label = "homeGroupChipScale"
    )
    val borderWidth = if (isTv && isFocused) dimens.focusBorderWidth else 1.dp
    val label = "${group.name} · ${group.count}"

    Row(
        modifier = modifier
            .defaultMinSize(minHeight = dimens.touchTargetMin)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(containerColor)
            .border(borderWidth, borderColor, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = if (isTv) null else LocalIndication.current,
                role = Role.Button,
                onClick = onClick
            )
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = label
            }
            .padding(
                horizontal = if (isTv) 20.dp else 14.dp,
                vertical = if (isTv) 12.dp else 10.dp
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = group.name,
            style = if (isTv) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelLarge,
            color = IdealPlayerColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = group.count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = IdealPlayerColors.TextSecondary,
            maxLines = 1
        )
    }
}

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// Hero Banner — shared priority across TV & Mobile
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

@Composable
private fun TvHeroBanner(
    hero: HomeHero,
    initialFocusRequester: FocusRequester?,
    onPlay: (String, String, Long, String, Long) -> Unit,
    onDetail: (Long, String) -> Unit,
    onOpenGuide: () -> Unit
) {
    val dimens = LocalIdealPlayerDimens.current

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(284.dp)
            .background(IdealPlayerColors.CardBackground)
    ) {
        HeroBackgroundArtwork(
            hero = hero,
            isTv = true,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0f to IdealPlayerColors.Background.copy(alpha = 0.98f),
                        0.58f to IdealPlayerColors.Background.copy(alpha = 0.78f),
                        1f to Color.Transparent
                    )
                )
        )
        HeroCopy(
            hero = hero,
            initialFocusRequester = initialFocusRequester,
            onPlay = onPlay,
            onDetail = onDetail,
            onOpenGuide = onOpenGuide,
            isTv = true,
            showPlot = true,
            modifier = Modifier
                .fillMaxHeight()
                .widthIn(max = 760.dp)
                .padding(start = dimens.screenPadding, top = 24.dp, bottom = 16.dp)
        )
    }
}

@Composable
private fun AdaptiveHomeHero(
    hero: HomeHero,
    isTablet: Boolean,
    isLandscape: Boolean,
    onPlay: (String, String, Long, String, Long) -> Unit,
    onDetail: (Long, String) -> Unit,
    onOpenGuide: () -> Unit
) {
    val dimens = LocalIdealPlayerDimens.current
    val expandedLayout = isTablet || isLandscape
    val onHeroClick: () -> Unit = {
        when (hero) {
            is HomeHero.ContinueWatching -> onPlay(
                hero.item.streamUrl,
                hero.item.title,
                hero.item.contentId,
                hero.item.contentType.name,
                hero.item.position
            )
            is HomeHero.FeaturedMovie -> onPlay(
                hero.movie.streamUrl,
                hero.movie.name,
                hero.movie.id,
                "MOVIE",
                hero.movie.resumePosition
            )
            is HomeHero.FeaturedSeries -> onDetail(hero.series.id, "SERIES")
            is HomeHero.RecentChannel -> onPlay(
                hero.channel.streamUrl,
                hero.channel.name,
                hero.channel.id,
                "LIVE",
                0L
            )
        }
    }

    Surface(
        onClick = onHeroClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = dimens.screenPadding),
        shape = RoundedCornerShape(16.dp),
        color = IdealPlayerColors.CardBackground,
        border = BorderStroke(1.dp, IdealPlayerColors.CardBorder)
    ) {
        if (expandedLayout) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (isTablet) 280.dp else 224.dp)
            ) {
                HeroCopy(
                    hero = hero,
                    onPlay = onPlay,
                    onDetail = onDetail,
                    onOpenGuide = onOpenGuide,
                    isTv = false,
                    showPlot = isTablet,
                    modifier = Modifier
                        .weight(0.46f)
                        .fillMaxHeight()
                        .padding(if (isTablet) 24.dp else 16.dp)
                )
                Box(modifier = Modifier.weight(0.54f).fillMaxHeight()) {
                    HeroBackgroundArtwork(
                        hero = hero,
                        isTv = false,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(IdealPlayerColors.CardBackground, Color.Transparent)
                                )
                            )
                    )
                }
            }
        } else {
            // Let content size the card height above a minimum so long titles and larger
            // font scales never clip buttons on narrow portrait screens (M-04).
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 188.dp)
            ) {
                HeroBackgroundArtwork(
                    hero = hero,
                    isTv = false,
                    modifier = Modifier.matchParentSize()
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.horizontalGradient(
                                0f to IdealPlayerColors.Background.copy(alpha = 0.96f),
                                0.72f to IdealPlayerColors.Background.copy(alpha = 0.56f),
                                1f to IdealPlayerColors.Background.copy(alpha = 0.18f)
                            )
                        )
                )
                HeroCopy(
                    hero = hero,
                    onPlay = onPlay,
                    onDetail = onDetail,
                    onOpenGuide = onOpenGuide,
                    isTv = false,
                    showPlot = false,
                    modifier = Modifier
                        .fillMaxWidth(0.84f)
                        .padding(16.dp)
                )
            }
        }
    }
}

@Composable
private fun HeroBackgroundArtwork(
    hero: HomeHero,
    isTv: Boolean,
    modifier: Modifier = Modifier
) {
    when (hero) {
        is HomeHero.ContinueWatching -> {
            PosterImage(
                url = hero.item.posterUrl,
                contentDescription = hero.item.seriesName.ifBlank { hero.item.title },
                contentScale = ContentScale.Crop,
                decodeClass = ArtworkDecodeClass.Backdrop,
                modifier = modifier
            )
        }

        is HomeHero.FeaturedMovie -> {
            PosterImage(
                url = hero.movie.backdropUrl,
                contentDescription = hero.movie.name,
                contentScale = ContentScale.Crop,
                decodeClass = ArtworkDecodeClass.Backdrop,
                modifier = modifier
            )
        }

        is HomeHero.FeaturedSeries -> {
            PosterImage(
                url = hero.series.backdropUrl,
                contentDescription = hero.series.name,
                contentScale = ContentScale.Crop,
                decodeClass = ArtworkDecodeClass.Backdrop,
                modifier = modifier
            )
        }

        is HomeHero.RecentChannel -> {
            Box(
                modifier = modifier.background(IdealPlayerColors.SurfaceElevated),
                contentAlignment = Alignment.CenterEnd
            ) {
                Box(
                    modifier = Modifier
                        .padding(end = if (isTv) 88.dp else 20.dp)
                        .size(if (isTv) 168.dp else 96.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(IdealPlayerColors.CardBackground)
                        .padding(if (isTv) 18.dp else 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    PosterImage(
                        url = hero.channel.logoUrl,
                        contentDescription = hero.channel.name,
                        contentScale = ContentScale.Fit,
                        fallbackStyle = ArtworkFallbackStyle.Channel,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroCopy(
    hero: HomeHero,
    onPlay: (String, String, Long, String, Long) -> Unit,
    onDetail: (Long, String) -> Unit,
    onOpenGuide: () -> Unit,
    isTv: Boolean,
    showPlot: Boolean,
    modifier: Modifier = Modifier,
    initialFocusRequester: FocusRequester? = null
) {
    val timeFormat = rememberClockTimeFormat()
    val badgeText = when (hero) {
        is HomeHero.ContinueWatching -> stringResource(
            if (hero.isUpNext) R.string.home_hero_up_next_badge else R.string.home_hero_continue_badge
        )
        is HomeHero.FeaturedMovie,
        is HomeHero.FeaturedSeries -> stringResource(R.string.home_hero_new_badge)
        is HomeHero.RecentChannel -> stringResource(R.string.home_hero_last_channel_badge)
    }
    val title = when (hero) {
        is HomeHero.ContinueWatching -> hero.item.seriesName.ifBlank { hero.item.title }
        is HomeHero.FeaturedMovie -> hero.movie.name
        is HomeHero.FeaturedSeries -> hero.series.name
        is HomeHero.RecentChannel -> hero.channel.name
    }
    val subtitleLine = when (hero) {
        is HomeHero.ContinueWatching -> {
            val base = continueWatchingSubtitle(hero.item)
            val minsLeft = if (hero.isUpNext) null else remainingMinutes(hero.item.position, hero.item.totalDuration)
            val leftLabel = minsLeft?.let { pluralStringResource(R.plurals.home_minutes_left, it, it) }
            listOfNotNull(base.takeIf(String::isNotBlank), leftLabel).joinToString(" • ")
        }
        is HomeHero.FeaturedMovie -> {
            listOfNotNull(
                hero.movie.genre.takeIf(String::isNotBlank)?.take(30),
                hero.movie.year.takeIf { it > 0 }?.toString()
            ).joinToString(" • ")
        }
        is HomeHero.FeaturedSeries -> {
            listOfNotNull(
                hero.series.genre.takeIf(String::isNotBlank)?.take(30),
                hero.series.year.takeIf { it > 0 }?.toString()
            ).joinToString(" • ")
        }
        is HomeHero.RecentChannel -> {
            val program = hero.currentProgram
            if (program != null) {
                val range = "${timeFormat.format(Date(program.startTime))}–${timeFormat.format(Date(program.endTime))}"
                "${stringResource(R.string.epg_current_program_format, program.title)} • $range"
            } else {
                hero.channel.groupTitle
            }
        }
    }
    val plot = when (hero) {
        is HomeHero.FeaturedMovie -> hero.movie.plot
        is HomeHero.FeaturedSeries -> hero.series.plot
        else -> ""
    }
    val progress = when (hero) {
        is HomeHero.ContinueWatching -> if (hero.isUpNext) null else hero.item.progress.coerceIn(0f, 1f)
        is HomeHero.RecentChannel -> epgProgramProgress(hero.currentProgram)
        else -> null
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            color = IdealPlayerColors.Primary,
            shape = RoundedCornerShape(if (isTv) 10.dp else 8.dp)
        ) {
            Text(
                text = badgeText,
                style = if (isTv) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall,
                color = IdealPlayerColors.TextOnPrimary,
                modifier = Modifier.padding(
                    horizontal = if (isTv) 12.dp else 8.dp,
                    vertical = if (isTv) 6.dp else 3.dp
                )
            )
        }
        Spacer(modifier = Modifier.height(if (isTv) 8.dp else 6.dp))
        Text(
            text = title,
            style = if (isTv) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineSmall,
            color = IdealPlayerColors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (subtitleLine.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitleLine,
                style = MaterialTheme.typography.bodySmall,
                color = IdealPlayerColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (showPlot && plot.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = plot,
                style = MaterialTheme.typography.bodySmall,
                color = IdealPlayerColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (progress != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(if (isTv) 0.56f else 0.85f)
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(IdealPlayerColors.CardBorder)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .background(IdealPlayerColors.Primary)
                )
            }
        }
        Spacer(modifier = Modifier.height(if (isTv) 16.dp else 12.dp))
        // Wraps the second button to its own line when large text leaves no room beside the first.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (hero) {
                is HomeHero.ContinueWatching -> {
                    GradientButton(
                        text = stringResource(if (hero.isUpNext) R.string.action_play else R.string.action_resume),
                        icon = Icons.Filled.PlayArrow,
                        isTv = isTv,
                        focusRequester = initialFocusRequester,
                        onClick = {
                            onPlay(
                                hero.item.streamUrl,
                                hero.item.title,
                                hero.item.contentId,
                                hero.item.contentType.name,
                                hero.item.position
                            )
                        }
                    )
                    val detailTarget = hero.item.detailTarget()
                    if (detailTarget != null) {
                        IdealPlayerOutlinedButton(
                            text = stringResource(R.string.action_details),
                            icon = Icons.Filled.Info,
                            isTv = isTv,
                            onClick = { onDetail(detailTarget.first, detailTarget.second) }
                        )
                    }
                }

                is HomeHero.FeaturedMovie -> {
                    GradientButton(
                        text = stringResource(
                            if (hero.movie.resumePosition > 0L) R.string.action_resume else R.string.action_play
                        ),
                        icon = Icons.Filled.PlayArrow,
                        isTv = isTv,
                        focusRequester = initialFocusRequester,
                        onClick = {
                            onPlay(
                                hero.movie.streamUrl,
                                hero.movie.name,
                                hero.movie.id,
                                "MOVIE",
                                hero.movie.resumePosition
                            )
                        }
                    )
                    IdealPlayerOutlinedButton(
                        text = stringResource(R.string.action_details),
                        icon = Icons.Filled.Info,
                        isTv = isTv,
                        onClick = { onDetail(hero.movie.id, "MOVIE") }
                    )
                }

                is HomeHero.FeaturedSeries -> {
                    GradientButton(
                        text = stringResource(R.string.action_details),
                        icon = Icons.Filled.Info,
                        isTv = isTv,
                        focusRequester = initialFocusRequester,
                        onClick = { onDetail(hero.series.id, "SERIES") }
                    )
                }

                is HomeHero.RecentChannel -> {
                    GradientButton(
                        text = stringResource(R.string.action_play),
                        icon = Icons.Filled.PlayArrow,
                        isTv = isTv,
                        focusRequester = initialFocusRequester,
                        onClick = {
                            onPlay(
                                hero.channel.streamUrl,
                                hero.channel.name,
                                hero.channel.id,
                                "LIVE",
                                0L
                            )
                        }
                    )
                    IdealPlayerOutlinedButton(
                        text = stringResource(R.string.tv_guide),
                        icon = Icons.Filled.DateRange,
                        isTv = isTv,
                        onClick = onOpenGuide
                    )
                }
            }
        }
    }
}

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// Shared card & rail composables
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

@Composable
private fun HomePosterMediaCard(
    title: String,
    posterUrl: String,
    year: Int,
    genre: String,
    isSeries: Boolean,
    isTv: Boolean,
    modifier: Modifier = Modifier,
    onArtworkError: () -> Unit = {},
    onFocus: () -> Unit = {},
    onClick: () -> Unit
) {
    val dimens = LocalIdealPlayerDimens.current
    val cardModifier = if (isTv) {
        modifier.onFocusChanged { if (it.hasFocus) onFocus() }
    } else {
        modifier.width(if (dimens.cardWidth >= 200.dp) 148.dp else 112.dp)
    }
    A2ContentCard(
        kind = if (isSeries) A2ContentCardKind.Series else A2ContentCardKind.Movie,
        title = title,
        subtitle = genre.takeIf(String::isNotBlank),
        metadata = year.takeIf { it > 0 }?.toString(),
        badgeText = null,
        modifier = cardModifier,
        onClick = onClick,
        artworkContentDescription = title,
        artwork = {
            PosterImage(
                url = posterUrl,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                sizeToLayout = true,
                onError = onArtworkError,
                modifier = Modifier.fillMaxSize()
            )
        }
    )
}

@Composable
private fun ContentRail(
    title: String,
    horizontalPad: Dp,
    isTv: Boolean = false,
    itemContent: LazyListScope.() -> Unit
) {
    val dimens = LocalIdealPlayerDimens.current
    Column(modifier = Modifier.fillMaxWidth()) {
        // SectionHeader adds 16.dp horizontal padding internally; offset so the heading
        // aligns flush with the LazyRow's leading card edge on both mobile and TV (TV-18).
        SectionHeader(
            title = title,
            modifier = Modifier.padding(horizontal = (horizontalPad - 16.dp).coerceAtLeast(0.dp))
        )
        LazyRow(
            modifier = if (isTv) Modifier.tvRememberedScrollFocus() else Modifier.focusGroup(),
            contentPadding = PaddingValues(horizontal = horizontalPad),
            horizontalArrangement = Arrangement.spacedBy(dimens.cardSpacing),
            content = itemContent
        )
    }
}

@Composable
private fun ContinueWatchingCard(
    item: WatchHistoryItem,
    isTv: Boolean,
    onClick: () -> Unit,
    upNext: Boolean = false,
    onFocus: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dimens = LocalIdealPlayerDimens.current
    val interactionSource = remember(item.id, item.contentId, item.contentType) { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val focusIdentity = Triple(item.id, item.contentId, item.contentType)
    val tvFocusDelivery = if (isTv) {
        remember { FocusCallbackDelivery<Triple<Long, Long, ContentType>>() }
    } else null
    LaunchedEffect(isFocused, item.id, item.contentId, item.contentType) {
        if (isFocused && tvFocusDelivery != null) {
            val delivered = tvFocusDelivery.onIdentityObserved(focusIdentity, onFocus)
            if (BuildConfig.COMPOSITION_METRICS_ENABLED && delivered) {
                HomeFocusMetrics.delivered("history", item.id)
            }
        }
    }
    val width = when {
        isTv -> 272.dp
        dimens.cardWidth >= 200.dp -> 248.dp
        else -> 220.dp
    }
    val title = remember(item) { item.seriesName.ifBlank { item.title } }
    val subtitle = remember(item) { continueWatchingSubtitle(item) }
    // Up Next cards have not been started: show the runtime instead of a position.
    val progressLabel = remember(item, upNext) {
        if (upNext) upNextRuntimeLabel(item) else continueWatchingProgressLabel(item)
    }
    val progress = item.progress.coerceIn(0f, 1f)

    val tvFocusState = if (isTv) {
        rememberTvFocusVisualState(
            isFocused = isFocused,
            defaultSurface = IdealPlayerColors.CardBackground,
            selectedSurface = IdealPlayerColors.CardBackground,
            focusedSurface = IdealPlayerColors.SurfaceFocus,
            selectedFocusedSurface = IdealPlayerColors.SurfaceFocus
        )
    } else null

    val scale by animateFloatAsState(
        targetValue = tvFocusState?.scale ?: if (isFocused) A2Motion.FocusScale else 1f,
        animationSpec = tween(A2Motion.StandardMillis),
        label = "continueWatchingScale"
    )
    val borderWidth by animateDpAsState(
        targetValue = if (isFocused) dimens.focusBorderWidth else 1.dp,
        animationSpec = tween(A2Motion.StandardMillis),
        label = "continueWatchingBorder"
    )
    val backgroundColor by animateColorAsState(
        targetValue = tvFocusState?.backgroundColor ?: if (isFocused) IdealPlayerColors.SurfaceVariant else IdealPlayerColors.CardBackground,
        animationSpec = tween(A2Motion.StandardMillis),
        label = "continueWatchingBackground"
    )
    val borderColor = if (isFocused) {
        tvFocusState?.borderColor ?: IdealPlayerColors.FocusBorder
    } else {
        IdealPlayerColors.CardBorder
    }

    Column(
        modifier = modifier
            .width(width)
            .then(
                if (tvFocusDelivery != null) {
                    Modifier.onFocusChanged {
                        if (BuildConfig.COMPOSITION_METRICS_ENABLED) {
                            HomeFocusMetrics.focusChanged("history", item.id, it.isFocused)
                        }
                        val delivered = tvFocusDelivery.onFocusChanged(it.isFocused, focusIdentity, onFocus)
                        if (BuildConfig.COMPOSITION_METRICS_ENABLED && delivered) {
                            HomeFocusMetrics.delivered("history", item.id)
                        }
                    }
                } else Modifier
            )
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(dimens.borderRadius))
            .background(backgroundColor)
            .border(
                width = borderWidth,
                color = borderColor,
                shape = RoundedCornerShape(dimens.borderRadius)
            )
            .clickable(
                interactionSource = interactionSource,
                indication = if (isTv) null else LocalIndication.current,
                onClick = onClick
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
        ) {
            PosterImage(
                url = item.posterUrl,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.1f),
                                Color.Black.copy(alpha = 0.72f)
                            )
                        )
                    )
            )
            if (item.contentType == ContentType.SERIES && item.seasonNumber > 0) {
                Surface(
                    modifier = Modifier.padding(8.dp).align(Alignment.TopStart),
                    shape = RoundedCornerShape(999.dp),
                    color = Color.Black.copy(alpha = 0.55f)
                ) {
                    Text(
                        text = "S${item.seasonNumber}:E${item.episodeNumber}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Surface(
                modifier = Modifier.padding(8.dp).align(Alignment.BottomStart),
                shape = RoundedCornerShape(999.dp),
                color = IdealPlayerColors.Primary.copy(alpha = 0.92f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(if (upNext) R.string.action_up_next else R.string.action_resume),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }
            }
            if (!upNext) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .align(Alignment.BottomCenter)
                        .background(IdealPlayerColors.SurfaceVariant)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .background(IdealPlayerColors.Primary)
                    )
                }
            }
        }
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = IdealPlayerColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = IdealPlayerColors.TextTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = progressLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = IdealPlayerColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!upNext) {
                    Text(
                        text = "${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = IdealPlayerColors.Primary
                    )
                }
            }
        }
    }
}

private fun continueWatchingSubtitle(item: WatchHistoryItem): String {
    return when {
        item.contentType == ContentType.SERIES && item.seasonNumber > 0 -> {
            val episodeLabel = "S${item.seasonNumber}:E${item.episodeNumber}"
            if (item.title.isNotBlank() && item.title != item.seriesName) {
                "$episodeLabel • ${item.title}"
            } else {
                episodeLabel
            }
        }
        // Movies show their title as the card title already (seriesName is blank); don't repeat it.
        item.seriesName.isNotBlank() && item.title.isNotBlank() && item.title != item.seriesName -> item.title
        else -> ""
    }
}

private fun upNextRuntimeLabel(item: WatchHistoryItem): String =
    if (item.totalDuration > 0L) StringUtils.formatDuration(item.totalDuration) else ""

private fun continueWatchingProgressLabel(item: WatchHistoryItem): String {
    return if (item.totalDuration > 0L) {
        "${StringUtils.formatDuration(item.position)} / ${StringUtils.formatDuration(item.totalDuration)}"
    } else if (item.position > 0L) {
        StringUtils.formatDuration(item.position)
    } else {
        ""
    }
}

@Composable
private fun HomeChannelTile(
    channel: Channel,
    currentProgram: EpgProgram?,
    isTv: Boolean,
    onClick: () -> Unit,
    onFocus: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dimens = LocalIdealPlayerDimens.current
    val interactionSource = remember(channel.id) { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val progress = epgProgramProgress(currentProgram)
    val tvFocusState = if (isTv) {
        rememberTvFocusVisualState(
            isFocused = isFocused,
            defaultSurface = IdealPlayerColors.CardBackground,
            selectedSurface = IdealPlayerColors.CardBackground,
            focusedSurface = IdealPlayerColors.SurfaceFocus,
            selectedFocusedSurface = IdealPlayerColors.SurfaceFocus
        )
    } else null

    val scale by animateFloatAsState(
        targetValue = tvFocusState?.scale ?: 1f,
        animationSpec = tween(A2Motion.StandardMillis),
        label = "channelTileScale"
    )
    val borderWidth by animateDpAsState(
        targetValue = if (isFocused) dimens.focusBorderWidth else 1.dp,
        animationSpec = tween(A2Motion.StandardMillis),
        label = "channelTileBorderWidth"
    )
    val backgroundColor by animateColorAsState(
        targetValue = tvFocusState?.backgroundColor ?: IdealPlayerColors.CardBackground,
        animationSpec = tween(A2Motion.StandardMillis),
        label = "channelTileBackground"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) {
            tvFocusState?.borderColor ?: IdealPlayerColors.FocusBorder
        } else {
            IdealPlayerColors.CardBorder
        },
        animationSpec = tween(A2Motion.StandardMillis),
        label = "channelTileBorderColor"
    )
    val width = when {
        isTv -> 188.dp
        dimens.cardWidth >= 200.dp -> 148.dp
        else -> 124.dp
    }
    val secondaryLine = currentProgram?.title?.takeIf(String::isNotBlank)
        ?: channel.groupTitle.takeIf(String::isNotBlank)
        ?: ""
    val accessibilityLabel = if (secondaryLine.isNotBlank()) {
        "${channel.name}, $secondaryLine"
    } else {
        channel.name
    }

    Column(
        modifier = modifier
            .width(width)
            .then(
                if (isTv) {
                    Modifier.onFocusChanged {
                        if (BuildConfig.COMPOSITION_METRICS_ENABLED) {
                            HomeFocusMetrics.focusChanged("channel", channel.id, it.isFocused)
                        }
                        if (it.isFocused) {
                            onFocus()
                            if (BuildConfig.COMPOSITION_METRICS_ENABLED) {
                                HomeFocusMetrics.delivered("channel", channel.id)
                            }
                        }
                    }
                } else {
                    Modifier
                }
            )
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(dimens.borderRadius))
            .background(backgroundColor)
            .border(
                width = borderWidth,
                color = borderColor,
                shape = RoundedCornerShape(dimens.borderRadius)
            )
            .clickable(
                interactionSource = interactionSource,
                indication = if (isTv) null else LocalIndication.current,
                role = Role.Button,
                onClick = onClick
            )
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = accessibilityLabel
            }
            .padding(8.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(IdealPlayerColors.SurfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            PosterImage(
                url = channel.logoUrl,
                contentDescription = channel.name,
                contentScale = ContentScale.Fit,
                fallbackStyle = ArtworkFallbackStyle.Channel,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(if (isTv) 18.dp else 14.dp)
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = channel.name,
            style = if (isTv) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
            color = IdealPlayerColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = secondaryLine,
            style = MaterialTheme.typography.bodySmall,
            color = if (currentProgram != null) IdealPlayerColors.TextSecondary else IdealPlayerColors.TextTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(6.dp))
        if (progress != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(IdealPlayerColors.CardBorder)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .fillMaxHeight()
                        .background(IdealPlayerColors.Primary)
                )
            }
        } else {
            // Reserve uniform card height for TV 2D focus navigation without showing a bar.
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}
