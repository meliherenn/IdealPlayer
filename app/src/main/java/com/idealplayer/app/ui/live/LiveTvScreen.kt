package com.idealplayer.app.ui.live

import com.idealplayer.app.ui.components.tvRememberedScrollFocus
import android.app.Activity
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.focused
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.idealplayer.app.ui.catalog.CatalogListUiState
import com.idealplayer.app.ui.catalog.CatalogScrollResetEffect
import com.idealplayer.app.ui.catalog.catalogListUiState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.idealplayer.app.core.designsystem.theme.IdealPlayerColors
import com.idealplayer.app.core.designsystem.theme.LocalIdealPlayerDimens
import com.idealplayer.app.core.designsystem.theme.A2Motion
import com.idealplayer.app.core.designsystem.theme.A2Shape
import com.idealplayer.app.core.designsystem.theme.A2Spacing
import com.idealplayer.app.core.model.CatchupWindow
import com.idealplayer.app.core.model.Channel
import com.idealplayer.app.core.model.ContentType
import com.idealplayer.app.core.model.PlaylistType
import com.idealplayer.app.core.model.VirtualLiveGroups
import com.idealplayer.app.core.player.FrameRateMatchingMode
import com.idealplayer.app.core.player.PlaybackProfile
import com.idealplayer.app.core.player.PlaybackState
import com.idealplayer.app.ui.components.*
import com.idealplayer.app.ui.components.a2.A2ActionButton
import com.idealplayer.app.ui.components.a2.A2ActionVariant
import com.idealplayer.app.ui.components.a2.A2Dialog
import com.idealplayer.app.ui.components.a2.A2DialogShell
import com.idealplayer.app.ui.navigation.PlaybackDestination
import com.idealplayer.app.ui.navigation.Routes
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import com.idealplayer.app.ui.player.PlayerLifecycleEffect
import com.idealplayer.app.ui.player.PlayerShellMode
import com.idealplayer.app.ui.player.SharedVideoSlot
import com.idealplayer.app.ui.player.SharedVideoSlotPriority
import com.idealplayer.app.ui.player.PlayerSurfaceHostState
import com.idealplayer.app.ui.player.PlayerViewModel
import com.idealplayer.app.ui.player.playbackPresentationStates
import com.idealplayer.app.ui.player.withoutPlaybackProgress
import kotlinx.coroutines.flow.*
import androidx.compose.ui.res.stringResource
import com.idealplayer.app.R
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import com.idealplayer.app.BuildConfig
import com.idealplayer.app.core.common.CompositionMetrics
import com.idealplayer.app.core.common.LiveFocusMetrics
import com.idealplayer.app.core.common.LiveNavigationProbe

data class LiveTvState(
    val channels: List<Channel> = emptyList(),
    val mobileChannels: List<Channel> = emptyList(),
    val groups: List<String> = emptyList(),
    val mobileGroups: List<String> = emptyList(),
    val groupCounts: Map<String, Int> = emptyMap(),
    val selectedGroup: String? = null,
    val isLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    val canLoadMore: Boolean = false,
    val loadFailed: Boolean = false,
    val totalCount: Int = 0,
    val query: String = "",
    val epgPrograms: Map<Long, com.idealplayer.app.data.parser.EpgProgram> = emptyMap(),
    val playlistType: PlaylistType? = null,
    val contextMenuChannel: Channel? = null,
    val catchupPickerChannel: Channel? = null,
    val catchupPrograms: List<com.idealplayer.app.data.parser.EpgProgram> = emptyList(),
    val isLoadingCatchupPrograms: Boolean = false
)

/** Inputs of [com.idealplayer.app.data.parser.epgLookupKeysForChannel] plus row identity. */
internal data class VisibleEpgKey(
    val playlistId: Long,
    val id: Long,
    val epgChannelId: String,
    val name: String,
    val streamId: Int
) {
    constructor(channel: Channel) : this(
        channel.playlistId, channel.id, channel.epgChannelId, channel.name, channel.streamId
    )
}

@Composable
fun LiveTvScreen(
    isTv: Boolean,
    onNavigate: (String) -> Unit,
    onPlayChannel: (String, String, Long, String?) -> Unit,
    onPlayCatchup: (PlaybackDestination) -> Unit = {},
    /** The channel playing next to the list, marked in it; null when nothing plays here. */
    playingChannelId: Long? = null,
    viewModel: LiveTvViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var isDrawerExpanded by remember { mutableStateOf(false) }

    if (isTv) {
        IdealPlayerDrawer(
            isExpanded = isDrawerExpanded,
            selectedRoute = Routes.LIVE_TV,
            isTv = true,
            onToggle = { isDrawerExpanded = !isDrawerExpanded },
            onNavigate = onNavigate
        ) {
            TvLiveTvContent(state, viewModel, onPlayChannel, onNavigate, onPlayCatchup)
        }
    } else {
        MobileLiveTvContent(state, viewModel, onPlayChannel, onNavigate, onPlayCatchup, playingChannelId)
    }
}

@Composable
@OptIn(ExperimentalComposeUiApi::class)
private fun TvLiveTvContent(
    state: LiveTvState,
    viewModel: LiveTvViewModel,
    onPlayChannel: (String, String, Long, String?) -> Unit,
    onNavigate: (String) -> Unit,
    onPlayCatchup: (PlaybackDestination) -> Unit
) {
    val navigationProbeId = if (BuildConfig.COMPOSITION_METRICS_ENABLED) remember {
        LiveNavigationProbe.allocateLive()
    } else 0
    if (BuildConfig.COMPOSITION_METRICS_ENABLED) {
        DisposableEffect(navigationProbeId) {
            LiveNavigationProbe.attachLive(navigationProbeId)
            onDispose { LiveNavigationProbe.detachLive(navigationProbeId) }
        }
    }
    val compositionCpu = if (BuildConfig.COMPOSITION_METRICS_ENABLED) CompositionMetrics.beginCpu() else 0L
    if (BuildConfig.COMPOSITION_METRICS_ENABLED) SideEffect { CompositionMetrics.count("live.root.commits") }
    val dimens = LocalIdealPlayerDimens.current
    val allCategoryLabel = stringResource(R.string.category_all)
    val favoritesCategoryLabel = stringResource(R.string.live_group_favorites)
    val recentCategoryLabel = stringResource(R.string.live_group_recent)
    val displayCategories = remember(state.groups, allCategoryLabel, favoritesCategoryLabel, recentCategoryLabel) {
        val virtual = state.groups.filter(VirtualLiveGroups::isVirtual)
        val provider = state.groups.filterNot(VirtualLiveGroups::isVirtual)
        virtual.map { group ->
            val label = when (group) {
                VirtualLiveGroups.FAVORITES -> favoritesCategoryLabel
                VirtualLiveGroups.RECENT -> recentCategoryLabel
                else -> group
            }
            TvCategoryRailItem(
                id = tvCategoryLazyKey("live", group),
                title = label,
                group = group
            )
        } + TvCategoryRailItem(
            id = tvCategoryLazyKey("live", null),
            title = allCategoryLabel,
            group = null
        ) + provider.map { group ->
            TvCategoryRailItem(
                id = tvCategoryLazyKey("live", group),
                title = group,
                group = group
            )
        }
    }
    val initialCategoryFocusRequester = remember { FocusRequester() }
    var hasRequestedInitialFocus by remember { mutableStateOf(false) }
    val query = state.query
    var previewChannelId by rememberSaveable { mutableStateOf<Long?>(null) }
    var previewChannelIndex by rememberSaveable { mutableIntStateOf(-1) }
    val inlinePlayerViewModel: PlayerViewModel = hiltViewModel(key = "tv-live-inline-preview")
    // Capture the saved anchor once without making normal focus writes invalidate the root.
    val initialFocusAnchor = remember {
        Snapshot.withoutReadObservation {
            // Saved UI state wins (process recreation / drawer restore). After Back popped the
            // destination there is none, so fall back to the process-scoped browse position.
            // A full-screen player that was zapped returns its current channel: focus that one.
            val returnedChannelId = inlinePlayerViewModel.returnedLiveChannelId()
            if (returnedChannelId != null && returnedChannelId != previewChannelId) returnedChannelId to -1
            else if (previewChannelId != null) previewChannelId to previewChannelIndex
            else viewModel.rememberedFocus()
        }
    }
    val initialFocusScope = remember { state.selectedGroup to state.query }
    val searchFocusRequester = remember { FocusRequester() }
    val previewFocusRequester = remember { FocusRequester() }
    val context = LocalContext.current
    val activity = context as? Activity
    val keyboardController = LocalSoftwareKeyboardController.current
    var activeInlineChannel by remember { mutableStateOf(inlinePlayerViewModel.session.value.currentChannel) }
    var contextMenuReturnChannelId by remember { mutableStateOf<Long?>(null) }

    // After zapping in full screen the player hands its *current* channel back. Adopt it so the
    // preview keeps that playback (switchLiveChannel resumes the handed-off stream) instead of
    // restarting the channel this screen opened.
    LaunchedEffect(inlinePlayerViewModel) {
        val returnedId = inlinePlayerViewModel.returnedLiveChannelId() ?: return@LaunchedEffect
        if (returnedId == activeInlineChannel?.id) return@LaunchedEffect
        val channel = viewModel.channelForReturn(returnedId) ?: return@LaunchedEffect
        previewChannelId = channel.id
        activeInlineChannel = channel
    }

    if (activeInlineChannel != null) {
        PlayerLifecycleEffect(inlinePlayerViewModel, activity, isTv = true)
    }

    LaunchedEffect(activeInlineChannel?.id, activeInlineChannel?.streamUrl) {
        val channel = activeInlineChannel ?: return@LaunchedEffect
        inlinePlayerViewModel.init(
            url = channel.streamUrl,
            title = channel.name,
            startPos = 0L,
            contentId = channel.id,
            contentType = "LIVE",
            groupContext = state.selectedGroup ?: channel.groupTitle
        )
    }

    Row(modifier = Modifier.fillMaxSize().onPreviewKeyEvent { event ->
        // Real input takes priority over an asynchronous initial restore. Never consume it.
        if (!hasRequestedInitialFocus && event.type == KeyEventType.KeyDown) hasRequestedInitialFocus = true
        false
    }) {
        val bodyCpu = if (BuildConfig.COMPOSITION_METRICS_ENABLED) CompositionMetrics.beginCpu() else 0L
        if (BuildConfig.COMPOSITION_METRICS_ENABLED) SideEffect { CompositionMetrics.count("live.body.commits") }
        val display = state.channels
        // Row handlers capture only the values they use. EPG snapshots must not replace
        // every visible row's focus/key/click lambdas through the whole screen state.
        val lastChannelIndex = display.lastIndex
        val canLoadMore = state.canLoadMore
        val loadFailed = state.loadFailed
        val selectedGroup = state.selectedGroup
        // Focus moves write previewChannelId at every D-pad step. Keep the derived preview out
        // of this scope: reading it here recomposed the whole screen body (rail, search, every
        // composed row) per step. Rows and the preview pane read it in their own scopes.
        val previewChannelState = remember(display) {
            derivedStateOf {
                activeInlineChannel
                    ?: display.firstOrNull { it.id == previewChannelId }
                    ?: display.firstOrNull()
            }
        }

        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        CatalogScrollResetEffect(state.selectedGroup, query = state.query) {
            listState.requestScrollToItem(0)
        }
        val contentState = catalogListUiState(display.size, state.isLoading, state.loadFailed)
        val channelKeys = remember(display) { display.map { it.id } }
        val channelFocus = rememberTvLazyListFocus(listState, channelKeys)
        LaunchedEffect(state.contextMenuChannel, state.catchupPickerChannel) {
            if (state.contextMenuChannel == null && state.catchupPickerChannel == null) {
                val returnId = contextMenuReturnChannelId ?: return@LaunchedEffect
                contextMenuReturnChannelId = null
                withFrameNanos { }
                val focused = runCatching {
                    channelFocus.requester(returnId)?.requestFocus() == true
                }.getOrDefault(false)
                if (!focused) channelFocus.navigator.moveTo(returnId)
            }
        }
        if (BuildConfig.COMPOSITION_METRICS_ENABLED) {
            SideEffect {
                val previewChannel = previewChannelState.value
                LiveNavigationProbe.committed(navigationProbeId, activeInlineChannel?.id, previewChannel?.id,
                    channelKeys.filter { it == activeInlineChannel?.id || it == previewChannel?.id }.take(2))
            }
            val groupIndex = state.selectedGroup?.let(state.groups::indexOf) ?: -1
            LaunchedEffect(navigationProbeId, listState, channelKeys, state.totalCount, groupIndex) {
                snapshotFlow {
                    LiveNavigationProbe.Viewport(listState.firstVisibleItemIndex,
                        listState.firstVisibleItemScrollOffset,
                        listState.layoutInfo.visibleItemsInfo.firstOrNull()?.key as? Long, previewChannelId)
                }.collect { value ->
                    LiveNavigationProbe.viewport(navigationProbeId, value, channelKeys.size, state.totalCount, groupIndex)
                }
            }
            LaunchedEffect(navigationProbeId, inlinePlayerViewModel) {
                inlinePlayerViewModel.session.map { it.currentChannel?.id }.distinctUntilChanged().collect {
                    LiveNavigationProbe.session(navigationProbeId, it)
                }
            }
        }
        fun focusChannelsFromSearch() {
            keyboardController?.hide()
            val layout = listState.layoutInfo
            val visibleKey = layout.visibleItemsInfo.firstOrNull {
                it.offset >= layout.viewportStartOffset && it.key in channelKeys
            }?.key as? Long
            val target = visibleKey ?: channelKeys.firstOrNull()
            if (target != null) {
                val focused = runCatching {
                    channelFocus.requester(target)?.requestFocus() == true
                }.getOrDefault(false)
                if (!focused) channelFocus.navigator.moveTo(target)
            }
        }
        LaunchedEffect(listState, display, state.canLoadMore, state.isLoadingMore, state.loadFailed) {
            snapshotFlow { listState.layoutInfo.visibleItemsInfo.map { it.index } }
                .distinctUntilChanged().collect { indices ->
                    viewModel.loadEpgForVisibleChannels(indices.mapNotNull(display::getOrNull))
                    if ((indices.lastOrNull() ?: -1) >= display.size - 12 && state.canLoadMore && !state.loadFailed) {
                        viewModel.loadMore()
                    }
                }
        }

        // Restore the channel after returning from fullscreen. EPG/page updates must not
        // steal focus from the search field or category rail during normal navigation.
        LaunchedEffect(hasRequestedInitialFocus, state.isLoading, state.isLoadingMore,
            state.canLoadMore, state.loadFailed, channelKeys, state.selectedGroup, state.query) {
            if (!hasRequestedInitialFocus) {
                val action = initialChannelFocusAction(
                    target = initialFocusAnchor.first, targetIndex = initialFocusAnchor.second,
                    keys = channelKeys, totalCount = state.totalCount, loading = state.isLoading,
                    loadingMore = state.isLoadingMore, canLoadMore = state.canLoadMore,
                    loadFailed = state.loadFailed, scopeChanged = initialFocusScope != (state.selectedGroup to state.query)
                )
                if (BuildConfig.COMPOSITION_METRICS_ENABLED) {
                    android.util.Log.d("IdealRestoreProbe", "key=${initialFocusAnchor.first ?: 0L} index=${initialFocusAnchor.second} loaded=${channelKeys.size} total=${state.totalCount} loading=${state.isLoading} more=${state.isLoadingMore} action=$action")
                }
                when (action) {
                    InitialChannelFocusAction.WAIT -> Unit
                    InitialChannelFocusAction.WAIT_FOR_CATALOG -> {
                        // The pager emits an empty state before its owner/first page is ready.
                        // Keep a usable rail focus, but leave the saved target pending. Real input
                        // cancels it through the parent key handler, even for an empty catalogue.
                        withFrameNanos { }
                        initialCategoryFocusRequester.requestFocusSafely()
                    }
                    InitialChannelFocusAction.LOAD_MORE -> viewModel.loadMore()
                    InitialChannelFocusAction.CANCEL -> hasRequestedInitialFocus = true
                    InitialChannelFocusAction.REQUEST_TARGET, InitialChannelFocusAction.FALLBACK -> {
                        val restored = action == InitialChannelFocusAction.REQUEST_TARGET &&
                            initialFocusAnchor.first?.let { channelFocus.navigator.focusItem(it) } == true
                        if (!restored) {
                            withFrameNanos { }
                            initialCategoryFocusRequester.requestFocusSafely()
                        }
                        hasRequestedInitialFocus = true
                    }
                }
            }
        }

        TvCategoryPanel {
            itemsIndexed(displayCategories, key = { _, category -> category.id }) { index, category ->
                TvRailCategoryItem(
                    name = category.title,
                    isSelected = state.selectedGroup == category.group,
                    modifier = Modifier
                        .then(if (index == 0) Modifier.focusRequester(initialCategoryFocusRequester) else Modifier)
                        .focusProperties {
                            // Both rails are lazy and retain scroll state. Default spatial search
                            // selects a visible channel; an explicit index-zero requester can be
                            // detached after the channel list has scrolled.
                            if (contentState.blocksContentFocus) right = FocusRequester.Cancel
                            // Prevent wrap-around: block UP on first item, DOWN on last item
                            if (index == 0) up = FocusRequester.Cancel
                            if (index == displayCategories.lastIndex) down = FocusRequester.Cancel
                        },
                    onClick = { viewModel.selectGroup(category.group) }
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = 24.dp, top = 32.dp, end = 48.dp, bottom = 48.dp)
        ) {
            Text(
                text = stringResource(R.string.live_tv),
                style = MaterialTheme.typography.headlineLarge,
                color = IdealPlayerColors.TextPrimary
            )
            Spacer(Modifier.height(24.dp))
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(min = 420.dp, max = 500.dp)
                        .fillMaxHeight()
                        .clip(A2Shape.large)
                        .background(IdealPlayerColors.Surface)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TvLiveSearchField(
                        initialQuery = query,
                        onQueryChange = viewModel::search,
                        onSearch = ::focusChannelsFromSearch,
                        modifier = Modifier.fillMaxWidth().focusRequester(searchFocusRequester)
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown ||
                                    event.nativeKeyEvent.keyCode != AndroidKeyEvent.KEYCODE_DPAD_DOWN
                                ) return@onPreviewKeyEvent false

                                // Prefer a visible row so returning from search retains the viewport.
                                focusChannelsFromSearch()
                                // Empty/loading results keep focus in search, never a detached row.
                                true
                            }
                    )
                    if (contentState == CatalogListUiState.Loading) {
                        LoadingScreen(Modifier.weight(1f))
                    } else if (contentState == CatalogListUiState.Failed) {
                        com.idealplayer.app.ui.catalog.CatalogPageRetry(viewModel::retryPage)
                    } else if (contentState == CatalogListUiState.Empty) {
                        LiveChannelEmptyState(
                            query = state.query,
                            selectedGroup = state.selectedGroup,
                            isTv = true,
                            onClearSearch = { viewModel.search("") },
                            onShowAll = { viewModel.selectGroup(null) },
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().tvRememberedScrollFocus(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(vertical = 2.dp)
                        ) {
                            itemsIndexed(display, key = { _, channel -> channel.id }) { index, channel ->
                                val rowSelected by remember(channel.id, previewChannelState) {
                                    derivedStateOf {
                                        activeInlineChannel?.id == channel.id ||
                                            previewChannelState.value?.id == channel.id
                                    }
                                }
                                val confirmKeyTracker = remember(channel.id) { TvRowConfirmKeyTracker() }
                                val openChannelClick = {
                                    if (activeInlineChannel?.id == channel.id) {
                                        inlinePlayerViewModel.prepareSeamlessHandoff()
                                        onPlayChannel(
                                            channel.streamUrl,
                                            channel.name,
                                            channel.id,
                                            selectedGroup ?: channel.groupTitle
                                        )
                                    } else {
                                        activeInlineChannel = channel
                                    }
                                }
                                ChannelListItem(
                                    channel = channel,
                                    isTv = true,
                                    selected = rowSelected,
                                    epgProgram = state.epgPrograms[channel.id],
                                    modifier = Modifier.tvLazyItemFocus(channelFocus, channel.id)
                                        .focusProperties {
                                            left = FocusRequester.Default
                                            right = previewFocusRequester
                                            if (index == 0) up = searchFocusRequester
                                            if (index == lastChannelIndex && !canLoadMore && !loadFailed) down = FocusRequester.Cancel
                                        }
                                        .onPreviewKeyEvent { keyEvent ->
                                            val isKeyDown = keyEvent.type == KeyEventType.KeyDown
                                            val isKeyUp = keyEvent.type == KeyEventType.KeyUp
                                            if (isKeyDown || isKeyUp) {
                                                when (
                                                    confirmKeyTracker.onKeyEvent(
                                                        keyCode = keyEvent.nativeKeyEvent.keyCode,
                                                        isKeyDown = isKeyDown,
                                                        repeatCount = keyEvent.nativeKeyEvent.repeatCount,
                                                        isLongPress = keyEvent.nativeKeyEvent.isLongPress
                                                    )
                                                ) {
                                                    TvConfirmKeyResult.CLICK -> {
                                                        openChannelClick()
                                                        return@onPreviewKeyEvent true
                                                    }
                                                    TvConfirmKeyResult.LONG_PRESS -> {
                                                        contextMenuReturnChannelId = channel.id
                                                        viewModel.openChannelContextMenu(channel)
                                                        return@onPreviewKeyEvent true
                                                    }
                                                    TvConfirmKeyResult.CONSUMED -> return@onPreviewKeyEvent true
                                                    TvConfirmKeyResult.IGNORED -> Unit
                                                }
                                            }
                                            if (!isKeyDown) return@onPreviewKeyEvent false
                                            when (keyEvent.nativeKeyEvent.keyCode) {
                                                AndroidKeyEvent.KEYCODE_PROG_YELLOW,
                                                AndroidKeyEvent.KEYCODE_BOOKMARK -> {
                                                    if (keyEvent.nativeKeyEvent.repeatCount == 0) viewModel.toggleFavorite(channel)
                                                    true
                                                }
                                                AndroidKeyEvent.KEYCODE_PAGE_UP,
                                                AndroidKeyEvent.KEYCODE_CHANNEL_UP,
                                                AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> {
                                                    channelFocus.navigator.moveBy(channel.id, -10)
                                                    true
                                                }
                                                AndroidKeyEvent.KEYCODE_PAGE_DOWN,
                                                AndroidKeyEvent.KEYCODE_CHANNEL_DOWN,
                                                AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                                                    channelFocus.navigator.moveBy(channel.id, 10)
                                                    if (index + 10 >= lastChannelIndex && canLoadMore && !loadFailed) {
                                                        viewModel.loadMore()
                                                    }
                                                    true
                                                }
                                                else -> false
                                            }
                                        },
                                    onFocused = {
                                        previewChannelId = channel.id
                                        previewChannelIndex = index
                                        hasRequestedInitialFocus = true
                                        viewModel.rememberFocusedChannel(channel.id, index)
                                    },
                                    onFocusLost = confirmKeyTracker::reset,
                                    onClick = openChannelClick,
                                    onLongClick = {
                                        contextMenuReturnChannelId = channel.id
                                        viewModel.openChannelContextMenu(channel)
                                    },
                                    onFavoriteToggle = { viewModel.toggleFavorite(channel) }
                                )
                            }
                            if (state.loadFailed) {
                                item(key = "live-page-retry") {
                                    com.idealplayer.app.ui.catalog.CatalogPageRetry(viewModel::retryPage)
                                }
                            }
                        }
                    }
                }
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) { IsolatedRecomposeScope {
                val previewChannel = previewChannelState.value
                TvChannelPreview(
                    channel = previewChannel,
                    epgProgram = previewChannel?.let { state.epgPrograms[it.id] },
                    isInlinePlaying = activeInlineChannel != null && activeInlineChannel?.id == previewChannel?.id,
                    inlinePlayerViewModel = inlinePlayerViewModel,
                    previewFocusRequester = previewFocusRequester,
                    onReturnToChannels = {
                        val target = previewChannelId?.takeIf { it in channelKeys } ?: channelKeys.firstOrNull()
                        if (target != null) channelFocus.navigator.moveTo(target)
                        else initialCategoryFocusRequester.requestFocusSafely()
                    },
                    onExpandFullscreen = {
                        val channel = previewChannelState.value ?: return@TvChannelPreview
                        if (activeInlineChannel?.id == channel.id) {
                            inlinePlayerViewModel.prepareSeamlessHandoff()
                        }
                        onPlayChannel(
                            channel.streamUrl,
                            channel.name,
                            channel.id,
                            state.selectedGroup ?: channel.groupTitle
                        )
                    },
                    modifier = Modifier.fillMaxSize()
                )
                } }
            }
        }
        if (BuildConfig.COMPOSITION_METRICS_ENABLED) CompositionMetrics.endCpu("live.body", bodyCpu)
    }
    state.contextMenuChannel?.let { menuChannel ->
        ChannelContextMenuDialog(
            channel = menuChannel,
            actions = viewModel.channelActions(menuChannel),
            onAction = { action ->
                when (action) {
                    ChannelContextAction.TOGGLE_FAVORITE -> {
                        viewModel.toggleFavorite(menuChannel)
                        viewModel.dismissChannelContextMenu()
                    }
                    ChannelContextAction.OPEN_GUIDE -> {
                        contextMenuReturnChannelId = null
                        viewModel.dismissChannelContextMenu()
                        onNavigate(Routes.TV_GUIDE)
                    }
                    ChannelContextAction.OPEN_CATCHUP -> {
                        viewModel.openCatchupPicker(menuChannel)
                    }
                }
            },
            onDismiss = viewModel::dismissChannelContextMenu
        )
    }
    state.catchupPickerChannel?.let { catchupChannel ->
        ChannelCatchupPickerDialog(
            channel = catchupChannel,
            programs = state.catchupPrograms,
            isLoading = state.isLoadingCatchupPrograms,
            onSelectProgram = { program ->
                val window = runCatching { CatchupWindow(program.startTime, program.endTime) }.getOrNull()
                if (window != null) {
                    contextMenuReturnChannelId = null
                    viewModel.dismissChannelContextMenu()
                    onPlayCatchup(
                        PlaybackDestination(
                            contentId = catchupChannel.id,
                            contentType = ContentType.LIVE,
                            catchup = window
                        )
                    )
                }
            },
            onOpenGuide = {
                contextMenuReturnChannelId = null
                viewModel.dismissChannelContextMenu()
                onNavigate(Routes.TV_GUIDE)
            },
            onDismiss = viewModel::dismissChannelContextMenu
        )
    }
    if (BuildConfig.COMPOSITION_METRICS_ENABLED) CompositionMetrics.endCpu("live.root", compositionCpu)
}

@Composable
private fun MobileLiveTvContent(
    state: LiveTvState,
    viewModel: LiveTvViewModel,
    onPlayChannel: (String, String, Long, String?) -> Unit,
    onNavigate: (String) -> Unit,
    onPlayCatchup: (PlaybackDestination) -> Unit,
    playingChannelId: Long?
) {
    val dimens = LocalIdealPlayerDimens.current
    var showCategorySheet by remember { mutableStateOf(false) }
    var recentGroups by remember { mutableStateOf(listOf<String>()) }
    var pinnedGroups by remember { mutableStateOf(listOf<String>()) }
    val query = state.query
    val mobileGroups = state.mobileGroups
    val favoritesCategoryLabel = stringResource(R.string.live_group_favorites)
    val recentCategoryLabel = stringResource(R.string.live_group_recent)
    val labelForCategory: (String) -> String = remember(favoritesCategoryLabel, recentCategoryLabel) {
        { group ->
            when (group) {
                VirtualLiveGroups.FAVORITES -> favoritesCategoryLabel
                VirtualLiveGroups.RECENT -> recentCategoryLabel
                else -> group
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(IdealPlayerColors.Background)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().height(64.dp),
            color = IdealPlayerColors.Surface,
            shape = RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = dimens.screenPadding),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.live_tv),
                        style = MaterialTheme.typography.titleLarge,
                        color = IdealPlayerColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    state.selectedGroup?.let { activeGroup ->
                        Text(
                            text = labelForCategory(activeGroup),
                            style = MaterialTheme.typography.labelMedium,
                            color = IdealPlayerColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = { onNavigate(Routes.TV_GUIDE) },
                    modifier = Modifier.size(dimens.touchTargetMin)
                ) {
                    Icon(
                        Icons.Filled.DateRange,
                        contentDescription = stringResource(R.string.tv_guide),
                        tint = IdealPlayerColors.TextSecondary
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        LiveSearchField(
            query = query,
            onQueryChange = viewModel::search,
            isTv = false,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = dimens.screenPadding)
        )
        Spacer(Modifier.height(8.dp))

        QuickCategoryBar(
            categories = mobileGroups,
            selectedCategory = state.selectedGroup,
            recentCategories = recentGroups,
            onCategorySelected = { group ->
                viewModel.selectGroup(group)
                if (group != null && !VirtualLiveGroups.isVirtual(group) && group !in recentGroups) {
                    recentGroups = (listOf(group) + recentGroups).take(10)
                }
            },
            onBrowseAll = { showCategorySheet = true },
            labelForCategory = labelForCategory
        )

        Spacer(modifier = Modifier.height(8.dp))

        val display = state.mobileChannels

        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        CatalogScrollResetEffect(state.selectedGroup, query = state.query) {
            listState.requestScrollToItem(0)
        }
        LaunchedEffect(listState, display, state.canLoadMore, state.isLoadingMore, state.loadFailed) {
            snapshotFlow { listState.layoutInfo.visibleItemsInfo.map { it.index } }
                .distinctUntilChanged().collect { indices ->
                    viewModel.loadEpgForVisibleChannels(indices.mapNotNull(display::getOrNull))
                    if ((indices.lastOrNull() ?: -1) >= display.size - 12 && state.canLoadMore && !state.loadFailed) {
                        viewModel.loadMore()
                    }
                }
        }

        if (state.isLoading && display.isEmpty()) {
            ChannelListLoadingPlaceholder()
        } else if (state.loadFailed && display.isEmpty()) {
            com.idealplayer.app.ui.catalog.CatalogPageRetry(viewModel::retryPage)
        } else if (display.isEmpty()) {
            LiveChannelEmptyState(
                query = state.query,
                selectedGroup = state.selectedGroup,
                isTv = false,
                onClearSearch = { viewModel.search("") },
                onShowAll = { viewModel.selectGroup(null) }
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = dimens.screenPadding, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(display, key = { it.id }) { channel ->
                    ChannelListItem(
                        channel = channel,
                        isTv = false,
                        selected = channel.id == playingChannelId,
                        epgProgram = state.epgPrograms[channel.id],
                        onClick = { onPlayChannel(channel.streamUrl, channel.name, channel.id, state.selectedGroup) },
                        onLongClick = { viewModel.openChannelContextMenu(channel) },
                        onFavoriteToggle = { viewModel.toggleFavorite(channel) }
                    )
                }
                if (state.loadFailed) {
                    item(key = "live-page-retry") {
                        com.idealplayer.app.ui.catalog.CatalogPageRetry(viewModel::retryPage)
                    }
                }
            }
        }
    }

    CategoryBottomSheet(
        isVisible = showCategorySheet,
        categories = mobileGroups,
        categoryCounts = state.groupCounts,
        selectedCategory = state.selectedGroup,
        recentCategories = recentGroups,
        pinnedCategories = pinnedGroups,
        onCategorySelected = { group ->
            viewModel.selectGroup(group)
            if (group != null && !VirtualLiveGroups.isVirtual(group) && group !in recentGroups) {
                recentGroups = (listOf(group) + recentGroups).take(10)
            }
        },
        onDismiss = { showCategorySheet = false },
        onTogglePin = { g ->
            pinnedGroups = if (g in pinnedGroups) pinnedGroups - g else pinnedGroups + g
        },
        labelForCategory = labelForCategory
    )

    state.contextMenuChannel?.let { menuChannel ->
        ChannelContextMenuDialog(
            channel = menuChannel,
            actions = viewModel.channelActions(menuChannel),
            onAction = { action ->
                when (action) {
                    ChannelContextAction.TOGGLE_FAVORITE -> {
                        viewModel.toggleFavorite(menuChannel)
                        viewModel.dismissChannelContextMenu()
                    }
                    ChannelContextAction.OPEN_GUIDE -> {
                        viewModel.dismissChannelContextMenu()
                        onNavigate(Routes.TV_GUIDE)
                    }
                    ChannelContextAction.OPEN_CATCHUP -> {
                        viewModel.openCatchupPicker(menuChannel)
                    }
                }
            },
            onDismiss = viewModel::dismissChannelContextMenu
        )
    }
    state.catchupPickerChannel?.let { catchupChannel ->
        ChannelCatchupPickerDialog(
            channel = catchupChannel,
            programs = state.catchupPrograms,
            isLoading = state.isLoadingCatchupPrograms,
            onSelectProgram = { program ->
                val window = runCatching { CatchupWindow(program.startTime, program.endTime) }.getOrNull()
                if (window != null) {
                    viewModel.dismissChannelContextMenu()
                    onPlayCatchup(
                        PlaybackDestination(
                            contentId = catchupChannel.id,
                            contentType = ContentType.LIVE,
                            catchup = window
                        )
                    )
                }
            },
            onOpenGuide = {
                viewModel.dismissChannelContextMenu()
                onNavigate(Routes.TV_GUIDE)
            },
            onDismiss = viewModel::dismissChannelContextMenu
        )
    }
}

private data class ProcessedLiveTvContent(
    val groups: List<String>,
    val mobileGroups: List<String>,
    val mobileChannels: List<Channel>,
    val groupCounts: Map<String, Int>
)

@Composable
private fun ChannelListLoadingPlaceholder() {
    val dimens = LocalIdealPlayerDimens.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = dimens.screenPadding, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(8) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(IdealPlayerColors.CardBackground)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ShimmerBox(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    ShimmerBox(
                        modifier = Modifier
                            .fillMaxWidth(0.55f)
                            .height(16.dp)
                            .clip(RoundedCornerShape(6.dp))
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    ShimmerBox(
                        modifier = Modifier
                            .fillMaxWidth(0.3f)
                            .height(12.dp)
                            .clip(RoundedCornerShape(6.dp))
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                ShimmerBox(modifier = Modifier.size(24.dp).clip(CircleShape))
            }
        }
    }
}

@Composable
private fun LiveSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    isTv: Boolean,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        // The field adds 16 dp above and below the text, which has to fit at every font size.
        modifier = modifier.height(maxOf(if (isTv) 56.dp else 48.dp, 32.dp + with(LocalDensity.current) { 20.sp.toDp() })),
        singleLine = true,
        textStyle = if (isTv) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
        placeholder = {
            Text(
                text = stringResource(R.string.live_search_hint),
                color = IdealPlayerColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = {
            Icon(
                Icons.Filled.Search,
                contentDescription = null,
                tint = IdealPlayerColors.TextSecondary,
                modifier = Modifier.size(if (isTv) 24.dp else 20.dp)
            )
        },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(if (isTv) 56.dp else 48.dp)
                ) {
                    Icon(
                        Icons.Filled.Clear,
                        contentDescription = stringResource(R.string.action_clear_search),
                        tint = IdealPlayerColors.TextSecondary
                    )
                }
            }
        } else {
            null
        },
        shape = A2Shape.medium,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = IdealPlayerColors.TextPrimary,
            unfocusedTextColor = IdealPlayerColors.TextPrimary,
            cursorColor = IdealPlayerColors.Primary,
            focusedContainerColor = IdealPlayerColors.CardBackground,
            unfocusedContainerColor = IdealPlayerColors.CardBackground,
            focusedBorderColor = IdealPlayerColors.FocusBorder,
            unfocusedBorderColor = IdealPlayerColors.CardBorder
        )
    )
}

@Composable
private fun TvChannelPreview(
    channel: Channel?,
    epgProgram: com.idealplayer.app.data.parser.EpgProgram?,
    modifier: Modifier = Modifier,
    isInlinePlaying: Boolean = false,
    inlinePlayerViewModel: PlayerViewModel,
    onExpandFullscreen: () -> Unit = {},
    previewFocusRequester: FocusRequester? = null,
    onReturnToChannels: (() -> Unit)? = null
) {
    if (BuildConfig.COMPOSITION_METRICS_ENABLED) SideEffect {
        CompositionMetrics.count("live.preview.commits")
        LiveFocusMetrics.previewApplied(channel?.id)
    }
    if (channel == null) {
        EmptyScreen(
            title = stringResource(R.string.empty_live_preview_title),
            message = stringResource(R.string.empty_live_preview_message),
            modifier = modifier
        )
        return
    }

    val presentationStates = remember(inlinePlayerViewModel) {
        inlinePlayerViewModel.state.playbackPresentationStates()
    }
    val initialPlayerState = remember(inlinePlayerViewModel) {
        inlinePlayerViewModel.state.value.withoutPlaybackProgress()
    }
    val inlinePlayerState by presentationStates.collectAsStateWithLifecycle(
        initialValue = initialPlayerState
    )
    val inlinePlayerReady by inlinePlayerViewModel.playerReady.collectAsStateWithLifecycle()
    var previewFocused by remember { mutableStateOf(false) }
    val expandLabel = stringResource(R.string.player_expand_fullscreen)
    val playbackActive = isInlinePlaying && (
        inlinePlayerState.playbackState == PlaybackState.PLAYING ||
            inlinePlayerState.playbackState == PlaybackState.PAUSED ||
            inlinePlayerState.playbackState == PlaybackState.BUFFERING
        )

    Surface(
        modifier = modifier,
        shape = A2Shape.large,
        color = IdealPlayerColors.CardBackground,
        border = BorderStroke(1.dp, IdealPlayerColors.CardBorder)
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
            Box(
                modifier = Modifier
                    .then(previewFocusRequester?.let { Modifier.focusRequester(it) } ?: Modifier)
                    .focusProperties {
                        up = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                        down = FocusRequester.Cancel
                    }
                    .onPreviewKeyEvent { event ->
                        if (onReturnToChannels != null && event.type == KeyEventType.KeyDown &&
                            event.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_DPAD_LEFT
                        ) {
                            onReturnToChannels()
                            true
                        } else false
                    }
                    .onFocusChanged { previewFocused = it.isFocused }
                    .semantics { contentDescription = "${channel.name}, $expandLabel" }
                    .border(
                        if (previewFocused) 3.dp else 0.dp,
                        if (previewFocused) IdealPlayerColors.FocusBorder else Color.Transparent,
                        A2Shape.large
                    )
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(A2Shape.large)
                    .background(
                        if (isInlinePlaying) {
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                listOf(Color.Black, Color.Black)
                            )
                        } else {
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                listOf(IdealPlayerColors.SurfaceElevated, IdealPlayerColors.SurfaceSelected)
                            )
                        }
                    )
                    .clickable(onClick = onExpandFullscreen),
                contentAlignment = Alignment.Center
            ) {
                if (isInlinePlaying) {
                    SharedVideoSlot(
                        modifier = Modifier.fillMaxSize(),
                        priority = SharedVideoSlotPriority.PREVIEW,
                        playerEngine = inlinePlayerViewModel.playerManager.getEngine(),
                        playerState = inlinePlayerState,
                        surfaceState = PlayerSurfaceHostState(
                            playerReady = inlinePlayerReady,
                            playbackActive = playbackActive,
                            shellMode = PlayerShellMode.TV,
                            playbackProfile = PlaybackProfile.LIVE,
                            frameRateMatchingMode = FrameRateMatchingMode.OFF
                        ),
                        placeholder = {
                            CircularProgressIndicator(color = IdealPlayerColors.Primary)
                        }
                    )
                } else {
                    PosterImage(
                        url = channel.logoUrl,
                        contentDescription = channel.name,
                        contentScale = ContentScale.Fit,
                        fallbackStyle = ArtworkFallbackStyle.Channel,
                        modifier = Modifier.fillMaxSize().padding(72.dp)
                    )
                }
                Surface(
                    modifier = Modifier.align(Alignment.TopStart).padding(16.dp),
                    shape = A2Shape.small,
                    color = IdealPlayerColors.Primary
                ) {
                    Text(
                        text = stringResource(R.string.player_content_live),
                        color = IdealPlayerColors.TextOnPrimary,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = epgProgram?.title ?: channel.name,
                style = MaterialTheme.typography.headlineMedium,
                color = IdealPlayerColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
            Text(
                // Without EPG the title above already is the channel name; don't repeat it here.
                text = listOfNotNull(
                    channel.name.takeIf { epgProgram != null },
                    channel.groupTitle.takeIf(String::isNotBlank)
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodyLarge,
                color = IdealPlayerColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            epgProgram?.let { program ->
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { program.progressFraction },
                    drawStopIndicator = {},
                    gapSize = 0.dp,
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                    color = IdealPlayerColors.Primary,
                    trackColor = IdealPlayerColors.CardBorder
                )
            }
        }
    }
}

@Composable
@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
private fun ChannelListItem(
    channel: Channel,
    isTv: Boolean,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    epgProgram: com.idealplayer.app.data.parser.EpgProgram? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onFavoriteToggle: () -> Unit,
    onFocused: () -> Unit = {},
    onFocusLost: () -> Unit = {}
) {
    if (BuildConfig.COMPOSITION_METRICS_ENABLED && isTv) SideEffect { CompositionMetrics.count("live.row.${channel.id}.commits") }
    val rowCpu = if (BuildConfig.COMPOSITION_METRICS_ENABLED && isTv) LiveFocusMetrics.beginCpu() else 0L
    if (BuildConfig.COMPOSITION_METRICS_ENABLED && isTv) LiveFocusMetrics.calibrateClock()
    val interactionSource = remember(channel.id) {
        androidx.compose.foundation.interaction.MutableInteractionSource()
    }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val tvFocusDelivery = if (isTv) remember { FocusCallbackDelivery<Long>() } else null
    val itemShape = RoundedCornerShape(12.dp)
    LaunchedEffect(isFocused, channel.id) {
        if (isFocused) {
            // Mobile keeps effect delivery. On TV the gain is delivered inline; this
            // effect retains the existing refresh if the focused channel identity changes.
            val delivered = if (tvFocusDelivery == null) {
                onFocused()
                true
            } else tvFocusDelivery.onIdentityObserved(channel.id, onFocused)
            if (BuildConfig.COMPOSITION_METRICS_ENABLED && isTv && delivered) LiveFocusMetrics.delivered(channel.id)
        }
    }

    val targetBackgroundColor = when {
        isTv && isFocused -> IdealPlayerColors.SurfaceFocus
        isTv && selected -> IdealPlayerColors.SurfaceSelected
        else -> IdealPlayerColors.CardBackground
    }
    val backgroundColor = animateColorAsState(
        targetBackgroundColor,
        tween(A2Motion.FastMillis),
        label = "channelBg"
    )

    val textCpu = if (BuildConfig.COMPOSITION_METRICS_ENABLED && isTv) LiveFocusMetrics.beginCpu() else 0L
    val targetContentColor = IdealPlayerColors.TextPrimary
    val animatedContentColor = if (isTv) null else animateColorAsState(
        targetContentColor,
        tween(A2Motion.FastMillis),
        label = "channelText"
    )

    val targetSecondaryColor = if (isTv) IdealPlayerColors.TextSecondary else IdealPlayerColors.TextTertiary
    val animatedSecondaryContentColor = if (isTv) null else animateColorAsState(
        targetSecondaryColor,
        tween(A2Motion.FastMillis),
        label = "channelSecondaryText"
    )
    if (BuildConfig.COMPOSITION_METRICS_ENABLED && isTv) LiveFocusMetrics.textCpu(channel.id, textCpu)

    val targetScale = if (isTv && isFocused) A2Motion.FocusScale else 1f
    val scale by animateFloatAsState(
        targetScale,
        tween(A2Motion.StandardMillis),
        label = "channelScale"
    )
    if (BuildConfig.COMPOSITION_METRICS_ENABLED && isTv) SideEffect {
        // Read inside the effect, outside a composition/draw observation scope.
        LiveFocusMetrics.appearance(
            channel.id, backgroundColor.value.value.toLong(),
            (animatedContentColor?.value ?: targetContentColor).value.toLong(),
            (animatedSecondaryContentColor?.value ?: targetSecondaryColor).value.toLong(), scale
        )
    }

    val isSelectedRow = selected
    val favoriteActionLabel = stringResource(
        if (channel.isFavorite) R.string.remove_from_favorites else R.string.add_to_favorites
    )
    val contextMenuActionLabel = stringResource(R.string.channel_context_menu_open)
    val borderWidth = when {
        isTv && isFocused -> 4.dp
        isTv && selected -> 2.dp
        else -> 1.dp
    }
    val borderColor = when {
        isTv && isFocused -> IdealPlayerColors.FocusBorder
        isTv && selected -> IdealPlayerColors.SelectedBorder
        else -> IdealPlayerColors.CardBorder
    }

    Row(
        modifier = modifier
            .then(if (tvFocusDelivery != null) {
                Modifier.onFocusChanged {
                    if (BuildConfig.COMPOSITION_METRICS_ENABLED) LiveFocusMetrics.focusChanged(channel.id, it.isFocused)
                    if (!it.isFocused) onFocusLost()
                    val delivered = tvFocusDelivery.onFocusChanged(it.isFocused, channel.id, onFocused)
                    if (BuildConfig.COMPOSITION_METRICS_ENABLED && delivered) LiveFocusMetrics.delivered(channel.id)
                }
            } else Modifier)
            .fillMaxWidth()
            .heightIn(min = if (isTv) 96.dp else 72.dp)
            .zIndex(if (isFocused) 1f else 0f)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                this.shape = itemShape
                clip = false
            }
            .clip(itemShape)
            .then(if (isTv) {
                // Color animation only changes paint. Keep the same rounded outline
                // and read the changing color in draw, without recomposing the row.
                Modifier.drawWithCache {
                    val outline = itemShape.createOutline(size, layoutDirection, this)
                    onDrawBehind { drawOutline(outline, backgroundColor.value) }
                }
            } else Modifier.background(backgroundColor.value, itemShape))
            .border(borderWidth, borderColor, itemShape)
            .then(
                if (isTv) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = onClick
                    )
                } else {
                    Modifier.combinedClickable(
                        interactionSource = interactionSource,
                        indication = androidx.compose.foundation.LocalIndication.current,
                        onClick = onClick,
                        onLongClick = onLongClick
                    )
                }
            )
            .then(if (isTv) {
                // Any enabled accessibility service (TV launchers often run one) makes Compose
                // walk the semantics tree after every focus/scroll change. Expose each TV row as
                // one node instead of logo/texts/progress/icon-button/icon children.
                Modifier.clearAndSetSemantics {
                    contentDescription = listOfNotNull(
                        channel.channelNumber?.takeIf { it > 0 }?.toString(),
                        channel.name,
                        epgProgram?.title
                    ).joinToString(", ")
                    role = Role.Button
                    focused = isFocused
                    // `selected`/`onClick` are also parameter names here; target the receiver.
                    this.selected = isSelectedRow
                    this.onClick(label = null) { onClick(); true }
                    customActions = buildList {
                        add(CustomAccessibilityAction(favoriteActionLabel) { onFavoriteToggle(); true })
                        if (onLongClick != null) {
                            add(CustomAccessibilityAction(contextMenuActionLabel) { onLongClick(); true })
                        }
                    }
                }
            } else Modifier)
            .padding(horizontal = if (isTv) 16.dp else 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PosterImage(
            url = channel.logoUrl,
            contentDescription = channel.name,
            contentScale = ContentScale.Fit,
            fallbackStyle = ArtworkFallbackStyle.Channel,
            modifier = Modifier
                .size(if (isTv) 60.dp else 44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (isTv && isFocused) IdealPlayerColors.Primary.copy(alpha = 0.14f) else IdealPlayerColors.Surface)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                channel.channelNumber?.takeIf { it > 0 }?.let { number ->
                    Text(
                        text = number.toString(),
                        style = if (isTv) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelMedium,
                        color = IdealPlayerColors.Primary,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        maxLines = 1
                    )
                }
                Text(
                    channel.name,
                    style = if (isTv) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                    color = animatedContentColor?.value ?: targetContentColor,
                    fontWeight = if (isTv) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
            if (!isTv) {
                Spacer(modifier = Modifier.height(2.dp))
            }
            Text(
                text = epgProgram?.title ?: stringResource(R.string.epg_no_data),
                style = if (isTv) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodySmall,
                color = animatedSecondaryContentColor?.value ?: targetSecondaryColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            epgProgram?.let { program ->
                Spacer(modifier = Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { program.progressFraction },
                    drawStopIndicator = {},
                    gapSize = 0.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (isTv) 4.dp else 3.dp)
                        .clip(CircleShape),
                    color = IdealPlayerColors.Primary,
                    trackColor = if (isTv && isFocused) IdealPlayerColors.CardBorder else IdealPlayerColors.Surface
                )
            }
        }
        IconButton(
            onClick = onFavoriteToggle,
            modifier = Modifier
                .size(if (isTv) 56.dp else 48.dp)
                .then(if (isTv) Modifier.focusProperties { canFocus = false } else Modifier)
        ) {
            Icon(
                imageVector = if (channel.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                contentDescription = stringResource(
                    if (channel.isFavorite) R.string.remove_from_favorites else R.string.add_to_favorites
                ),
                tint = if (channel.isFavorite) IdealPlayerColors.Primary else if (isTv && isFocused) IdealPlayerColors.TextSecondary else IdealPlayerColors.TextTertiary,
                modifier = Modifier.size(if (isTv) 28.dp else 22.dp)
            )
        }
        Icon(
            imageVector = Icons.Filled.PlayArrow,
            contentDescription = stringResource(R.string.action_play),
            tint = IdealPlayerColors.Primary,
            modifier = Modifier.size(if (isTv) 32.dp else 24.dp)
        )
    }
    if (BuildConfig.COMPOSITION_METRICS_ENABLED && isTv) LiveFocusMetrics.rowCpu(channel.id, rowCpu)
}

private data class TvCategoryRailItem(
    val id: String,
    val title: String,
    val group: String?
)

private fun FocusRequester.requestFocusSafely() {
    runCatching { requestFocus() }
}

/** Gives [content] its own restart scope so state it reads does not recompose the caller. */
@Composable
private fun IsolatedRecomposeScope(content: @Composable () -> Unit) {
    content()
}

@Composable
private fun LiveChannelEmptyState(
    query: String,
    selectedGroup: String?,
    isTv: Boolean,
    onClearSearch: () -> Unit,
    onShowAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    val reason = resolveLiveEmptyReason(query = query, selectedGroup = selectedGroup)
    val title = when (reason) {
        LiveEmptyReason.SEARCH_NO_RESULTS -> stringResource(R.string.empty_live_search_title)
        LiveEmptyReason.FAVORITES_EMPTY -> stringResource(R.string.empty_live_favorites_title)
        LiveEmptyReason.RECENT_EMPTY -> stringResource(R.string.empty_live_recent_title)
        LiveEmptyReason.CATEGORY_EMPTY -> stringResource(R.string.empty_live_category_title)
        LiveEmptyReason.NO_CHANNELS -> stringResource(R.string.empty_live_catalog_title)
    }
    val message = when (reason) {
        LiveEmptyReason.SEARCH_NO_RESULTS -> stringResource(R.string.empty_live_search_message)
        LiveEmptyReason.FAVORITES_EMPTY -> stringResource(
            if (isTv) R.string.empty_live_favorites_message_tv else R.string.empty_live_favorites_message
        )
        LiveEmptyReason.RECENT_EMPTY -> stringResource(R.string.empty_live_recent_message)
        LiveEmptyReason.CATEGORY_EMPTY -> stringResource(R.string.empty_live_category_message)
        LiveEmptyReason.NO_CHANNELS -> stringResource(R.string.empty_live_catalog_message)
    }
    val actionLabel = when (reason) {
        LiveEmptyReason.SEARCH_NO_RESULTS -> stringResource(R.string.empty_action_clear_search)
        LiveEmptyReason.FAVORITES_EMPTY,
        LiveEmptyReason.RECENT_EMPTY,
        LiveEmptyReason.CATEGORY_EMPTY -> stringResource(R.string.empty_action_show_all)
        LiveEmptyReason.NO_CHANNELS -> null
    }
    val onAction: (() -> Unit)? = when (reason) {
        LiveEmptyReason.SEARCH_NO_RESULTS -> onClearSearch
        LiveEmptyReason.FAVORITES_EMPTY,
        LiveEmptyReason.RECENT_EMPTY,
        LiveEmptyReason.CATEGORY_EMPTY -> onShowAll
        LiveEmptyReason.NO_CHANNELS -> null
    }
    EmptyScreen(
        title = title,
        message = message,
        actionLabel = actionLabel,
        onAction = onAction,
        modifier = modifier
    )
}

@Composable
private fun ChannelContextMenuDialog(
    channel: Channel,
    actions: List<ChannelContextAction>,
    onAction: (ChannelContextAction) -> Unit,
    onDismiss: () -> Unit
) {
    val firstFocusRequester = remember(channel.id) { FocusRequester() }
    val heldConfirmKeyGuard = remember(channel.id) { HeldConfirmKeyGuard() }
    A2Dialog(onDismissRequest = onDismiss) {
        LaunchedEffect(channel.id) {
            withFrameNanos { }
            runCatching { firstFocusRequester.requestFocus() }
        }
        A2DialogShell(
            title = channel.name,
            message = channel.groupTitle.takeIf(String::isNotBlank),
            stateDescription = stringResource(R.string.channel_context_menu_open),
            modifier = Modifier
                .padding(A2Spacing.md)
                .onPreviewKeyEvent { event ->
                    heldConfirmKeyGuard.shouldSwallow(
                        keyCode = event.nativeKeyEvent.keyCode,
                        isKeyDown = event.type == KeyEventType.KeyDown,
                        repeatCount = event.nativeKeyEvent.repeatCount
                    )
                },
            actions = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(A2Spacing.sm)
                ) {
                    actions.forEachIndexed { index, action ->
                        val (label, icon) = when (action) {
                            ChannelContextAction.TOGGLE_FAVORITE -> {
                                if (channel.isFavorite) {
                                    stringResource(R.string.remove_from_favorites) to Icons.Filled.Favorite
                                } else {
                                    stringResource(R.string.add_to_favorites) to Icons.Filled.FavoriteBorder
                                }
                            }
                            ChannelContextAction.OPEN_GUIDE -> {
                                stringResource(R.string.channel_action_open_guide) to Icons.Filled.DateRange
                            }
                            ChannelContextAction.OPEN_CATCHUP -> {
                                stringResource(R.string.channel_action_catchup) to Icons.Filled.History
                            }
                        }
                        A2ActionButton(
                            text = label,
                            onClick = { onAction(action) },
                            icon = icon,
                            variant = if (index == 0) A2ActionVariant.Primary else A2ActionVariant.Secondary,
                            contentDescription = "$label, ${channel.name}",
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(if (index == 0) Modifier.focusRequester(firstFocusRequester) else Modifier)
                        )
                    }
                    A2ActionButton(
                        text = stringResource(R.string.close),
                        onClick = onDismiss,
                        variant = A2ActionVariant.Ghost,
                        contentDescription = stringResource(R.string.close),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        )
    }
}

@Composable
private fun ChannelCatchupPickerDialog(
    channel: Channel,
    programs: List<com.idealplayer.app.data.parser.EpgProgram>,
    isLoading: Boolean,
    onSelectProgram: (com.idealplayer.app.data.parser.EpgProgram) -> Unit,
    onOpenGuide: () -> Unit,
    onDismiss: () -> Unit
) {
    val firstFocusRequester = remember(channel.id, isLoading, programs.size) { FocusRequester() }
    val timeFormat = remember { DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()) }
    A2Dialog(onDismissRequest = onDismiss) {
        LaunchedEffect(channel.id, isLoading, programs.size) {
            if (!isLoading) {
                withFrameNanos { }
                runCatching { firstFocusRequester.requestFocus() }
            }
        }
        A2DialogShell(
            title = stringResource(R.string.catchup_picker_title),
            message = channel.name,
            stateDescription = stringResource(R.string.catchup_picker_title),
            modifier = Modifier.padding(A2Spacing.md),
            content = {
                if (isLoading) {
                    Spacer(Modifier.height(A2Spacing.md))
                    CircularProgressIndicator(color = IdealPlayerColors.Primary)
                } else if (programs.isEmpty()) {
                    Spacer(Modifier.height(A2Spacing.sm))
                    Text(
                        text = stringResource(R.string.catchup_no_past_programs),
                        style = MaterialTheme.typography.bodyMedium,
                        color = IdealPlayerColors.TextSecondary
                    )
                }
            },
            actions = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(A2Spacing.sm)
                ) {
                    if (!isLoading && programs.isNotEmpty()) {
                        programs.forEachIndexed { index, program ->
                            val zone = ZoneId.systemDefault()
                            val startLabel = timeFormat.format(Instant.ofEpochMilli(program.startTime).atZone(zone))
                            val endLabel = timeFormat.format(Instant.ofEpochMilli(program.endTime).atZone(zone))
                            val rowLabel = "$startLabel-$endLabel · ${program.title}"
                            A2ActionButton(
                                text = rowLabel,
                                onClick = { onSelectProgram(program) },
                                icon = Icons.Filled.History,
                                variant = if (index == 0) A2ActionVariant.Primary else A2ActionVariant.Secondary,
                                contentDescription = "${stringResource(R.string.channel_action_catchup)}: $rowLabel",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (index == 0) Modifier.focusRequester(firstFocusRequester) else Modifier)
                            )
                        }
                    } else if (!isLoading) {
                        A2ActionButton(
                            text = stringResource(R.string.channel_action_open_guide),
                            onClick = onOpenGuide,
                            icon = Icons.Filled.DateRange,
                            variant = A2ActionVariant.Primary,
                            contentDescription = stringResource(R.string.channel_action_open_guide),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(firstFocusRequester)
                        )
                    }
                    A2ActionButton(
                        text = stringResource(R.string.close),
                        onClick = onDismiss,
                        variant = A2ActionVariant.Ghost,
                        contentDescription = stringResource(R.string.close),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        )
    }
}
