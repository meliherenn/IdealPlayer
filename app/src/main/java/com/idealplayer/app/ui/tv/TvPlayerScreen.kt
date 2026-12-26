package com.idealplayer.app.ui.tv

import com.idealplayer.app.BuildConfig
import com.idealplayer.app.core.common.CompositionMetrics
import android.app.Activity
import android.content.ClipData
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.focused
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.idealplayer.app.ui.player.PlayerLifecycleEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.idealplayer.app.R
import com.idealplayer.app.ui.player.displayFailure
import com.idealplayer.app.ui.player.playbackFailureText
import kotlinx.coroutines.launch
import com.idealplayer.app.core.common.StringUtils
import com.idealplayer.app.core.designsystem.theme.IdealPlayerColors
import com.idealplayer.app.core.model.Channel
import com.idealplayer.app.core.player.PlaybackState
import com.idealplayer.app.core.player.FrameRateMatchingMode
import com.idealplayer.app.core.player.PlaybackProfile
import com.idealplayer.app.core.player.resolveRelativeSeekPosition

import com.idealplayer.app.ui.player.FailedSwitchNoticeEffect
import com.idealplayer.app.ui.player.LiveEpgRefreshEffect
import com.idealplayer.app.ui.player.PlayerShellMode
import com.idealplayer.app.ui.player.controlsAutoHideMs
import com.idealplayer.app.ui.player.SharedVideoSlot
import com.idealplayer.app.ui.player.SharedVideoSlotPriority
import com.idealplayer.app.ui.player.PlayerSurfaceHostState
import com.idealplayer.app.ui.player.PlayerViewModel
import com.idealplayer.app.ui.player.playbackPresentationStates
import com.idealplayer.app.ui.player.withoutPlaybackProgress
import timber.log.Timber

@Composable
fun TvPlayerScreen(
    url: String,
    title: String,
    contentId: Long,
    contentType: String,
    startPosition: Long,
    groupContext: String,
    onBack: () -> Unit,
    onOpenSearch: (() -> Unit)? = null,
    catchupStart: Long = 0,
    catchupEnd: Long = 0,
    viewModel: PlayerViewModel = hiltViewModel()
) {
    val compositionCpu = if (BuildConfig.COMPOSITION_METRICS_ENABLED) CompositionMetrics.beginCpu() else 0L
    if (BuildConfig.COMPOSITION_METRICS_ENABLED) SideEffect { CompositionMetrics.count("tv.root.commits") }
    val presentationStates = remember(viewModel) { viewModel.state.playbackPresentationStates() }
    val initialPlayerState = remember(viewModel) { viewModel.state.value.withoutPlaybackProgress() }
    val playerState by presentationStates.collectAsStateWithLifecycle(
        initialValue = initialPlayerState
    )
    val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()
    val playerReady by viewModel.playerReady.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    val liveChannelSwitch by viewModel.liveChannelSwitch.collectAsStateWithLifecycle()
    val currentEpgProgram by viewModel.currentEpgProgram.collectAsStateWithLifecycle()
    val nextEpgProgram by viewModel.nextEpgProgram.collectAsStateWithLifecycle()
    val channelListEpgPrograms by viewModel.channelListEpgPrograms.collectAsStateWithLifecycle()
    val currentChannelEpgPrograms by viewModel.currentChannelEpgPrograms.collectAsStateWithLifecycle()
    val channelBrowserChannels by viewModel.channelBrowserChannels.collectAsStateWithLifecycle()
    val retryState by viewModel.retryState.collectAsStateWithLifecycle()
    val sleepTimerState by viewModel.sleepTimerState.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val resources = LocalResources.current
    val clipboard = LocalClipboard.current
    val clipboardScope = rememberCoroutineScope()
    val diagnosticsCopiedMessage = stringResource(R.string.playback_diagnostics_copied)
    val focusManager = LocalFocusManager.current
    val activity = context as? Activity
    val insetsController = remember(activity) {
        activity?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView)
        }
    }

    // The route still carries the catch-up window after "go live"; once loaded, the session decides.
    val isCatchup = session.isCatchup || (catchupStart != 0L && session.currentChannel == null)
    val playbackKind = if (isCatchup) TvPlaybackKind.MOVIE else resolveTvPlaybackKind(
        contentType = contentType,
        hasLiveChannel = session.currentChannel != null,
        hasEpisode = session.currentEpisode != null
    )
    val isLivePlayback = playbackKind == TvPlaybackKind.LIVE
    val isSeriesPlayback = playbackKind == TvPlaybackKind.SERIES
    // Up-next card: dismissed per next-episode id, so the following episode offers its own card.
    var upNextDismissedForId by rememberSaveable { mutableStateOf<Long?>(null) }
    var upNextVisible by remember { mutableStateOf(false) }
    val isChannelSwitching = liveChannelSwitch.isSwitching
    val liveChannelAnchorId = liveChannelSwitch.targetChannelId ?: session.currentChannel?.id ?: contentId
    val previousLiveChannel = remember(session.availableChannels, liveChannelAnchorId) {
        com.idealplayer.app.ui.player.adjacentLiveChannel(
            session.availableChannels,
            liveChannelAnchorId,
            -1
        )
    }
    val nextLiveChannel = remember(session.availableChannels, liveChannelAnchorId) {
        com.idealplayer.app.ui.player.adjacentLiveChannel(
            session.availableChannels,
            liveChannelAnchorId,
            1
        )
    }
    val showSwitchingOverlay = isChannelSwitching && !playerState.isPlaybackConfirmed
    val showBlockingPlaybackOverlay = !playerReady ||
        (playerState.playbackState == PlaybackState.BUFFERING && !playerState.isPlaybackConfirmed) ||
        showSwitchingOverlay
    val displayTitle = when (playbackKind) {
        TvPlaybackKind.SERIES -> session.series?.name?.takeIf(String::isNotBlank)
            ?: session.title.ifBlank { title }
        else -> session.title.ifBlank { title }
    }
    val displaySubtitle = when (playbackKind) {
        TvPlaybackKind.LIVE -> tvPlaybackSubtitle(
            isLivePlayback = true,
            isSeriesPlayback = false,
            sessionEpisode = null,
            currentChannel = session.currentChannel,
            liveGroup = session.liveGroup
        )
        TvPlaybackKind.SERIES -> tvPlaybackSubtitle(
            isLivePlayback = false,
            isSeriesPlayback = true,
            sessionEpisode = session.currentEpisode,
            currentChannel = null,
            liveGroup = ""
        )
        TvPlaybackKind.MOVIE -> tvMoviePlaybackSubtitle(session.movie)
    }
    val playbackActive = playerState.playbackState == PlaybackState.PLAYING ||
        playerState.playbackState == PlaybackState.BUFFERING ||
        isChannelSwitching
    val utilityActions = remember(
        playbackKind,
        isCatchup,
        session.availableChannels.isNotEmpty(),
        session.lastWatchedChannel?.id,
        session.previousEpisode?.id,
        session.nextEpisode?.id,
        session.seasonEpisodes.isNotEmpty(),
        playerState.audioTracks.isNotEmpty(),
        playerState.subtitleTracks.isNotEmpty()
    ) {
        tvPlayerUtilityActions(
            playbackKind = playbackKind,
            hasChannels = session.availableChannels.isNotEmpty(),
            hasPreviousEpisode = session.previousEpisode != null,
            hasNextEpisode = session.nextEpisode != null,
            hasAudioTracks = playerState.audioTracks.isNotEmpty(),
            hasSubtitleTracks = playerState.subtitleTracks.isNotEmpty(),
            hasSeasonEpisodes = session.seasonEpisodes.isNotEmpty(),
            hasLastChannel = session.lastWatchedChannel != null,
            isCatchup = isCatchup
        )
    }
    val availableOverlayActions = remember(
        playbackKind,
        playerState.isSeekable,
        previousLiveChannel?.id,
        nextLiveChannel?.id,
        session.previousEpisode?.id,
        session.nextEpisode?.id,
        utilityActions
    ) {
        buildSet {
            add(TvOverlayAction.BACK)
            add(TvOverlayAction.PLAY_PAUSE)
            if (playbackKind == TvPlaybackKind.LIVE) {
                add(TvOverlayAction.GO_LIVE)
                if (previousLiveChannel != null) add(TvOverlayAction.MAIN_PREVIOUS)
                if (nextLiveChannel != null) add(TvOverlayAction.MAIN_NEXT)
                if (playerState.isSeekable) {
                    add(TvOverlayAction.SEEK_BACKWARD)
                    add(TvOverlayAction.SEEK_FORWARD)
                    add(TvOverlayAction.SEEK)
                }
            } else {
                if (playerState.isSeekable) {
                    add(TvOverlayAction.SEEK_BACKWARD)
                    add(TvOverlayAction.SEEK_FORWARD)
                    add(TvOverlayAction.SEEK)
                }
                if (playbackKind == TvPlaybackKind.SERIES) {
                    if (session.previousEpisode != null) add(TvOverlayAction.MAIN_PREVIOUS)
                    if (session.nextEpisode != null) add(TvOverlayAction.MAIN_NEXT)
                }
            }
            addAll(
                utilityActions.filterNot {
                    it == TvOverlayAction.PREVIOUS_EPISODE ||
                        it == TvOverlayAction.NEXT_EPISODE
                }
            )
        }
    }

    val rootFocusRequester = remember { FocusRequester() }
    val overlayActionRequesters = remember {
        TvOverlayAction.entries.associateWith { FocusRequester() }
    }

    var overlayVisible by rememberSaveable { mutableStateOf(true) }
    var activePanel by rememberSaveable { mutableStateOf(TvPlayerPanel.NONE) }
    var panelReturnTarget by rememberSaveable { mutableStateOf(TvPlayerPanel.NONE) }
    var panelOriginOverlayVisible by rememberSaveable { mutableStateOf(true) }
    var settingsPreferredFocusKey by rememberSaveable { mutableStateOf<String?>(null) }
    var channelPanelGroup by rememberSaveable { mutableStateOf<String?>(null) }
    val sessionPanelGroup = session.liveGroup
        .takeIf { it.isNotBlank() }
        ?: session.currentChannel?.groupTitle?.takeIf { it.isNotBlank() }
    val channelPanelChannels = channelBrowserChannels.ifEmpty {
        if (channelPanelGroup == sessionPanelGroup) {
            session.availableChannels
        } else {
            emptyList()
        }
    }
    val defaultOverlayAction = if (
        isLivePlayback && TvOverlayAction.CHANNELS in availableOverlayActions
    ) {
        TvOverlayAction.CHANNELS
    } else {
        TvOverlayAction.PLAY_PAUSE
    }
    var lastOverlayAction by rememberSaveable { mutableStateOf(defaultOverlayAction) }
    var requestedOverlayAction by rememberSaveable { mutableStateOf(defaultOverlayAction) }
    var currentOverlayAction by remember { mutableStateOf<TvOverlayAction?>(null) }
    var interactionVersion by remember { mutableIntStateOf(0) }
    var isExiting by rememberSaveable { mutableStateOf(false) }
    var channelNumberInput by remember { mutableStateOf("") }
    var transientZapAction by rememberSaveable { mutableStateOf<TvOverlayAction?>(null) }
    var transientZapTitle by rememberSaveable { mutableStateOf("") }
    var transientZapChannel by remember { mutableStateOf<Channel?>(null) }
    var transientZapVersion by remember { mutableIntStateOf(0) }
    var transientSeekPosition by remember { mutableStateOf<Long?>(null) }
    var transientPlaybackWillPlay by remember { mutableStateOf<Boolean?>(null) }
    // Some TV remotes report OK as ENTER. The KeyDown opens the overlay and moves focus to
    // its default action before the matching KeyUp arrives. If that release is allowed to
    // continue into the newly focused button, the same physical press also clicks Channels.
    // Keep ownership of the whole press until its release so OK only reveals the chrome.
    var consumeOverlayOpeningConfirmRelease by remember { mutableStateOf(false) }
    val showPlaybackError =
        (playerState.playbackState == PlaybackState.ERROR || !liveChannelSwitch.errorMessage.isNullOrBlank()) &&
            !isChannelSwitching &&
            !(
                isLivePlayback &&
                    activePanel in listOf(TvPlayerPanel.CHANNELS, TvPlayerPanel.CATEGORIES) &&
                    session.availableChannels.isNotEmpty()
                )

    fun registerInteraction() {
        interactionVersion += 1
    }

    fun releaseFocusBeforeStructureChange(reason: String) {
        runCatching { focusManager.clearFocus(force = true) }
            .onFailure { error ->
                Timber.tag(TV_PLAYER_LOG_TAG).w(
                    error,
                    "Unable to clear focus before %s",
                    reason
                )
            }
    }

    LaunchedEffect(url, contentId, isLivePlayback, settings.startFullscreenLive) {
        releaseFocusBeforeStructureChange("new playback session")
        overlayVisible = !(isLivePlayback && settings.startFullscreenLive)
        val defaultAction = if (
            isLivePlayback && TvOverlayAction.CHANNELS in availableOverlayActions
        ) {
            TvOverlayAction.CHANNELS
        } else {
            TvOverlayAction.PLAY_PAUSE
        }
        lastOverlayAction = defaultAction
        requestedOverlayAction = defaultAction
        currentOverlayAction = null
        panelReturnTarget = TvPlayerPanel.NONE
        panelOriginOverlayVisible = overlayVisible
        settingsPreferredFocusKey = null
        if (!overlayVisible) {
            activePanel = TvPlayerPanel.NONE
        }
        channelPanelGroup = groupContext.takeIf { it.isNotBlank() }
        transientZapAction = null
        transientZapTitle = ""
        transientSeekPosition = null
        transientPlaybackWillPlay = null
    }

    fun showOverlay(action: TvOverlayAction = lastOverlayAction) {
        Timber.tag(TV_PLAYER_LOG_TAG).d(
            "showOverlay action=%s panel=%s visible=%s",
            action,
            activePanel,
            overlayVisible
        )
        if (!overlayVisible && activePanel == TvPlayerPanel.NONE) {
            releaseFocusBeforeStructureChange("opening player overlay")
        }
        requestedOverlayAction = action
        overlayVisible = true
        registerInteraction()
    }

    fun hideOverlay() {
        Timber.tag(TV_PLAYER_LOG_TAG).d("hideOverlay panel=%s", activePanel)
        releaseFocusBeforeStructureChange("hiding player overlay")
        overlayVisible = false
        activePanel = TvPlayerPanel.NONE
        panelReturnTarget = TvPlayerPanel.NONE
        registerInteraction()
    }

    fun closePanel() {
        releaseFocusBeforeStructureChange("closing player panel $activePanel")
        val backTarget = tvPlayerPanelBackTarget(activePanel, panelReturnTarget)
        if (backTarget != TvPlayerPanel.NONE) {
            activePanel = backTarget
            if (backTarget == panelReturnTarget) {
                panelReturnTarget = TvPlayerPanel.NONE
            }
            overlayVisible = true
            registerInteraction()
        } else {
            activePanel = TvPlayerPanel.NONE
            if (panelOriginOverlayVisible) {
                showOverlay(lastOverlayAction)
            } else {
                overlayVisible = false
                registerInteraction()
            }
        }
    }

    fun showTransientZapFeedback(
        action: TvOverlayAction,
        title: String,
        channel: Channel? = null
    ) {
        transientZapAction = action
        transientZapTitle = title
        transientZapChannel = channel
        transientZapVersion += 1
        Timber.tag(TV_PLAYER_LOG_TAG).d(
            "showTransientZapFeedback action=%s title=%s",
            action,
            title
        )
    }

    fun clearTransientZapFeedback() {
        transientZapAction = null
        transientZapTitle = ""
        transientZapChannel = null
        transientSeekPosition = null
        transientPlaybackWillPlay = null
    }

    fun resolvedOverlayAction(action: TvOverlayAction): TvOverlayAction {
        return when {
            action in availableOverlayActions -> action
            lastOverlayAction in availableOverlayActions -> lastOverlayAction
            isLivePlayback && TvOverlayAction.CHANNELS in availableOverlayActions -> TvOverlayAction.CHANNELS
            else -> TvOverlayAction.PLAY_PAUSE
        }
    }

    fun exitPlayer() {
        if (isExiting) return
        isExiting = true
        hideOverlay()
        viewModel.exitPlayer(onBack)
    }

    fun handleBack(): Boolean {
        return when {
            channelNumberInput.isNotBlank() -> {
                channelNumberInput = ""
                true
            }

            showPlaybackError -> {
                // The error surface is modal. Hiding an underlying overlay leaves the error in
                // place and makes Back feel ignored; match its visible Cancel action instead.
                exitPlayer()
                true
            }

            activePanel != TvPlayerPanel.NONE -> {
                closePanel()
                true
            }

            overlayVisible -> {
                hideOverlay()
                true
            }

            else -> {
                exitPlayer()
                true
            }
        }
    }

    DisposableEffect(activity, playbackActive) {
        if (playbackActive) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    DisposableEffect(activity) {
        activity?.window?.let { window ->
            WindowCompat.setDecorFitsSystemWindows(window, false)
        }
        insetsController?.let { controller ->
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }

        onDispose {
            activity?.window?.let { window ->
                WindowCompat.setDecorFitsSystemWindows(window, true)
            }
            insetsController?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    LaunchedEffect(insetsController, overlayVisible, activePanel, playbackActive) {
        if (playbackActive) {
            insetsController?.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    PlayerLifecycleEffect(viewModel, activity, isTv = true)


    DisposableEffect(viewModel) {
        viewModel.configureTvPlayback(true)
        onDispose {
            viewModel.configureTvPlayback(false)
        }
    }

    LaunchedEffect(url, title, contentId, contentType, startPosition, groupContext, catchupStart, catchupEnd) {
        viewModel.init(url, title, startPosition, contentId, contentType, groupContext, catchupStart, catchupEnd)
    }

    val currentChannel = session.currentChannel
    LiveEpgRefreshEffect(viewModel, currentChannel)
    FailedSwitchNoticeEffect(viewModel)

    LaunchedEffect(activePanel, session.liveGroup, currentChannel?.groupTitle) {
        if (activePanel != TvPlayerPanel.CHANNELS && activePanel != TvPlayerPanel.CATEGORIES) {
            channelPanelGroup = session.liveGroup
                .takeIf { it.isNotBlank() }
                ?: currentChannel?.groupTitle?.takeIf { it.isNotBlank() }
        }
    }

    LaunchedEffect(availableOverlayActions, currentOverlayAction) {
        val targetAction = resolvedOverlayAction(requestedOverlayAction)
        if (requestedOverlayAction != targetAction) {
            requestedOverlayAction = targetAction
        }
        if (lastOverlayAction !in availableOverlayActions) {
            lastOverlayAction = targetAction
        }
        if (
            overlayVisible &&
            activePanel == TvPlayerPanel.NONE &&
            currentOverlayAction != null &&
            currentOverlayAction !in availableOverlayActions
        ) {
            currentOverlayAction = null
            requestedOverlayAction = targetAction
        }
    }

    LaunchedEffect(
        showPlaybackError,
        showBlockingPlaybackOverlay,
        overlayVisible,
        activePanel,
        requestedOverlayAction
    ) {
        val targetAction = resolvedOverlayAction(requestedOverlayAction)
        when {
            showPlaybackError -> Unit
            // Each panel owns and restores its own initial focus. Giving the blocking spinner
            // root focus first can steal the first D-pad event while a channel is still opening.
            activePanel != TvPlayerPanel.NONE -> Unit
            showBlockingPlaybackOverlay -> {
                rootFocusRequester.requestFocusWhenReady("player blocking surface")
            }
            overlayVisible -> {
                Timber.tag(TV_PLAYER_LOG_TAG).d(
                    "requestOverlayFocus action=%s panel=%s",
                    targetAction,
                    activePanel
                )
                val focused = overlayActionRequesters
                    .getValue(targetAction)
                    .requestFocusWhenReady("player overlay action $targetAction")
                if (!focused) {
                    val fallbackAction = defaultOverlayAction
                    if (fallbackAction != targetAction && fallbackAction in availableOverlayActions) {
                        requestedOverlayAction = fallbackAction
                    }
                }
            }
            else -> {
                rootFocusRequester.requestFocusWhenReady("player root surface")
            }
        }
    }

    val autoHideMs = controlsAutoHideMs(settings.controllerAutoHideMs)
    LaunchedEffect(
        overlayVisible,
        activePanel,
        interactionVersion,
        playerState.isPlaying,
        autoHideMs
    ) {
        if (autoHideMs != null && overlayVisible && activePanel == TvPlayerPanel.NONE && playerState.isPlaying) {
            kotlinx.coroutines.delay(autoHideMs)
            if (overlayVisible && activePanel == TvPlayerPanel.NONE && playerState.isPlaying) {
                hideOverlay()
            }
        }
    }

    LaunchedEffect(playerState.playbackState, isChannelSwitching) {
        if (
            playerState.playbackState == PlaybackState.ERROR &&
            !isChannelSwitching
        ) {
            showOverlay(TvOverlayAction.PLAY_PAUSE)
        }
    }

    // A finished film leaves a black, control-less picture; offer replay instead. While the
    // up-next card is on screen it owns OK and Back.
    LaunchedEffect(playerState.playbackState, upNextDismissedForId, session.nextEpisode?.id) {
        val upNextOffered = session.nextEpisode?.let { it.id != upNextDismissedForId } == true
        if (playerState.playbackState == PlaybackState.ENDED && !isLivePlayback && !upNextOffered) {
            showOverlay(TvOverlayAction.PLAY_PAUSE)
        }
    }

    LaunchedEffect(liveChannelSwitch.errorMessage) {
        if (!liveChannelSwitch.errorMessage.isNullOrBlank()) {
            clearTransientZapFeedback()
            if (activePanel != TvPlayerPanel.NONE) {
                releaseFocusBeforeStructureChange("showing playback error")
                activePanel = TvPlayerPanel.NONE
            }
            overlayVisible = false
            registerInteraction()
        }
    }

    // Playback position updates must not allocate and compare two channel-ID lists.
    // The selected panel list changes only when its source/group actually changes.
    LaunchedEffect(activePanel, channelPanelChannels) {
        if (activePanel == TvPlayerPanel.CHANNELS) {
            if (channelPanelChannels.isNotEmpty()) {
                viewModel.loadEpgForChannels(channelPanelChannels)
            }
        }
    }

    LaunchedEffect(activePanel, currentChannel?.id, currentChannel?.epgChannelId, currentChannel?.name) {
        if (activePanel == TvPlayerPanel.EPG) {
            viewModel.loadEpgProgramsForChannel(currentChannel)
        }
    }

    LaunchedEffect(transientZapVersion) {
        if (transientZapAction == null) return@LaunchedEffect
        val version = transientZapVersion
        val isLiveChannelZap = isLiveZapFeedbackAction(isLivePlayback, transientZapAction) &&
            transientZapChannel != null
        kotlinx.coroutines.delay(
            tvTransientFeedbackDurationMs(
                isLiveChannelZap = isLiveChannelZap,
                isSeekFeedback = transientSeekPosition != null
            )
        )
        if (transientZapVersion == version) {
            clearTransientZapFeedback()
        }
    }

    BackHandler(enabled = !isExiting, onBack = ::handleBack)

    // The current group wins; a number outside it still reaches the rest of the playlist.
    fun commitChannelNumber() {
        val number = channelNumberInput.toIntOrNull()
        channelNumberInput = ""
        if (number == null || number <= 0) return
        clipboardScope.launch {
            val target = resolveChannelByRemoteNumber(session.availableChannels, number)
                ?: resolveChannelByRemoteNumber(viewModel.allLiveChannels(), number)
            if (target == null) {
                Toast.makeText(
                    context,
                    resources.getString(R.string.player_channel_number_not_found, number),
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                viewModel.playChannel(target)
                hideOverlay()
                showTransientZapFeedback(TvOverlayAction.MAIN_NEXT, target.name, target)
            }
        }
    }

    // Channel number input timeout — navigate after 2 seconds
    LaunchedEffect(channelNumberInput) {
        if (channelNumberInput.isNotBlank() && isLivePlayback) {
            kotlinx.coroutines.delay(2000)
            commitChannelNumber()
        }
    }

    fun openRemotePanel(
        panel: TvPlayerPanel,
        action: TvOverlayAction = TvOverlayAction.SETTINGS,
        returnTarget: TvPlayerPanel = TvPlayerPanel.NONE,
        preferredSettingsKey: String? = null
    ): Boolean {
        clearTransientZapFeedback()
        channelNumberInput = ""
        if (activePanel != panel) {
            releaseFocusBeforeStructureChange("opening player panel $panel")
        }
        if (activePanel == TvPlayerPanel.NONE) {
            panelOriginOverlayVisible = overlayVisible
        }
        panelReturnTarget = returnTarget
        settingsPreferredFocusKey = preferredSettingsKey
        requestedOverlayAction = action
        overlayVisible = true
        activePanel = panel
        registerInteraction()
        return true
    }

    fun selectedLiveChannelGroup(): String? {
        return channelPanelGroup
            ?: session.liveGroup.takeIf { it.isNotBlank() }
            ?: session.currentChannel?.groupTitle?.takeIf { it.isNotBlank() }
    }

    fun openLiveChannelPanel(group: String? = selectedLiveChannelGroup()): Boolean {
        if (!isLivePlayback || session.availableChannels.isEmpty()) return false
        channelPanelGroup = group?.takeIf { it.isNotBlank() }
        viewModel.loadChannelBrowser(channelPanelGroup)
        return openRemotePanel(TvPlayerPanel.CHANNELS, TvOverlayAction.CHANNELS)
    }

    fun openLiveCategoryPanel(): Boolean {
        if (!isLivePlayback || session.liveGroups.isEmpty()) return false
        viewModel.refreshLiveGroups()
        return openRemotePanel(TvPlayerPanel.CATEGORIES, TvOverlayAction.CHANNELS)
    }

    fun selectLiveChannelGroup(group: String?) {
        releaseFocusBeforeStructureChange("switching channel category")
        channelPanelGroup = group?.takeIf { it.isNotBlank() }
        viewModel.loadChannelBrowser(channelPanelGroup)
        requestedOverlayAction = TvOverlayAction.CHANNELS
        overlayVisible = true
        activePanel = TvPlayerPanel.CHANNELS
        panelReturnTarget = TvPlayerPanel.NONE
        registerInteraction()
    }

    fun openLiveEpgPanel(): Boolean {
        if (!isLivePlayback && !session.isCatchup) return false
        viewModel.loadEpgProgramsForChannel(session.currentChannel)
        return openRemotePanel(TvPlayerPanel.EPG, TvOverlayAction.EPG)
    }

    fun handleRemoteLastChannel(): Boolean {
        if (!isLivePlayback || activePanel != TvPlayerPanel.NONE) return false
        registerInteraction()
        val target = session.lastWatchedChannel ?: return true
        showTransientZapFeedback(TvOverlayAction.LAST_CHANNEL, target.name, target)
        viewModel.playLastChannel()
        return true
    }

    fun handleRemotePlayPause(forcePlay: Boolean? = null): Boolean {
        registerInteraction()
        clearTransientZapFeedback()
        val willPlay = forcePlay ?: !playerState.isPlaying
        val shouldToggle = willPlay != playerState.isPlaying
        if (shouldToggle) {
            viewModel.togglePlayPause()
        }
        if (overlayVisible) {
            showOverlay(TvOverlayAction.PLAY_PAUSE)
        } else {
            transientPlaybackWillPlay = willPlay
            showTransientZapFeedback(TvOverlayAction.PLAY_PAUSE, displayTitle)
        }
        return true
    }

    fun seekVodWithoutInterruptingPlayback(
        deltaMs: Long,
        action: TvOverlayAction,
        revealOverlay: Boolean
    ): Boolean {
        // Read the live timeline at the event, never the progress-free chrome snapshot.
        val seekState = viewModel.state.value
        val duration = seekState.duration
        val basePosition = if (revealOverlay) {
            seekState.currentPosition
        } else {
            transientSeekPosition ?: seekState.currentPosition
        }
        val target = resolveRelativeSeekPosition(
            currentPosition = basePosition,
            deltaMs = deltaMs,
            duration = duration,
            isSeekable = seekState.isSeekable
        )
        if (target == null) {
            Timber.tag(TV_PLAYER_LOG_TAG).d("Ignoring TV seek without a finite seek window")
            return true
        }

        viewModel.seekTo(target)
        if (revealOverlay) {
            clearTransientZapFeedback()
            showOverlay(action)
        } else {
            transientSeekPosition = target
            showTransientZapFeedback(action, StringUtils.formatDuration(target))
        }
        return true
    }

    fun handleRemotePrevious(
        revealOverlayForVodSeek: Boolean = overlayVisible,
        seekStepMs: Long = settings.seekBackwardMs
    ): Boolean {
        if (activePanel != TvPlayerPanel.NONE) return false

        registerInteraction()
        if (isLivePlayback) {
            val targetChannel = previousLiveChannel
            Timber.tag(TV_PLAYER_LOG_TAG).d(
                "remote previous live current=%s target=%s switching=%s",
                session.currentChannel?.name,
                targetChannel?.name,
                isChannelSwitching
            )
            if (targetChannel != null) {
                // Name what is really being opened, not what the screen last computed.
                viewModel.playPreviousChannel()?.let {
                    showTransientZapFeedback(TvOverlayAction.MAIN_PREVIOUS, it.name, it)
                }
            } else if (overlayVisible) {
                clearTransientZapFeedback()
                showOverlay(TvOverlayAction.MAIN_PREVIOUS)
            }
        } else {
            seekVodWithoutInterruptingPlayback(
                deltaMs = -seekStepMs,
                action = TvOverlayAction.MAIN_PREVIOUS,
                revealOverlay = revealOverlayForVodSeek
            )
        }
        return true
    }

    fun handleRemoteNext(
        revealOverlayForVodSeek: Boolean = overlayVisible,
        seekStepMs: Long = settings.seekForwardMs
    ): Boolean {
        if (activePanel != TvPlayerPanel.NONE) return false

        registerInteraction()
        if (isLivePlayback) {
            val targetChannel = nextLiveChannel
            Timber.tag(TV_PLAYER_LOG_TAG).d(
                "remote next live current=%s target=%s switching=%s",
                session.currentChannel?.name,
                targetChannel?.name,
                isChannelSwitching
            )
            if (targetChannel != null) {
                viewModel.playNextChannel()?.let {
                    showTransientZapFeedback(TvOverlayAction.MAIN_NEXT, it.name, it)
                }
            } else if (overlayVisible) {
                clearTransientZapFeedback()
                showOverlay(TvOverlayAction.MAIN_NEXT)
            }
        } else {
            seekVodWithoutInterruptingPlayback(
                deltaMs = seekStepMs,
                action = TvOverlayAction.MAIN_NEXT,
                revealOverlay = revealOverlayForVodSeek
            )
        }
        return true
    }

    /** A dead or still opening channel must never trap the viewer: zapping stays available. */
    fun zapAwayFromUnavailableChannel(previous: Boolean): Boolean {
        if (overlayVisible) hideOverlay()
        return if (previous) handleRemotePrevious() else handleRemoteNext()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocusRequester)
            // Keep this focus target attached for the entire playback session. Toggling the
            // focusable node off while an overlay/panel child was focused left Compose with an
            // ActiveParent and no child, which caused the reported fatal D-pad crash.
            .focusable()
            .onPreviewKeyEvent { event ->
                if (isExiting) {
                    return@onPreviewKeyEvent true
                }
                val isConfirmKey =
                    event.key == Key.DirectionCenter || event.key == Key.Enter
                if (isConfirmKey && consumeOverlayOpeningConfirmRelease) {
                    if (event.type == KeyEventType.KeyUp) {
                        consumeOverlayOpeningConfirmRelease = false
                    }
                    // Also consume repeat KeyDown events while OK/Enter remains held.
                    return@onPreviewKeyEvent true
                }
                if (event.type != KeyEventType.KeyDown) {
                    return@onPreviewKeyEvent false
                }
                val isRepeatedKeyDown = event.nativeKeyEvent.repeatCount > 0

                when {
                    // Back and media/menu shortcuts are actions, not continuous navigation.
                    // Consume Android auto-repeat so holding one key cannot chain hide/exit or
                    // toggle playback twice. D-pad channel/seek navigation remains repeatable.
                    event.isTvBackKey() && isRepeatedKeyDown -> true

                    // The up-next card never holds focus; while it shows over a bare picture,
                    // OK starts the next episode and Back cancels the countdown.
                    upNextVisible && !overlayVisible && activePanel == TvPlayerPanel.NONE &&
                        event.isTvBackKey() -> {
                        upNextDismissedForId = session.nextEpisode?.id
                        viewModel.cancelAutoPlayNext()
                        true
                    }

                    upNextVisible && !overlayVisible && activePanel == TvPlayerPanel.NONE &&
                        isConfirmKey && !isRepeatedKeyDown -> {
                        viewModel.playNextEpisode()
                        true
                    }

                    event.isTvBackKey() -> handleBack()

                    event.isTvPlayPauseToggleKey() && isRepeatedKeyDown -> true

                    event.isTvPlayKey() && isRepeatedKeyDown -> true

                    event.isTvPauseKey() && isRepeatedKeyDown -> true

                    (event.isTvMenuKey() || event.isTvInfoKey() || event.isTvCaptionsKey() ||
                        event.isTvAudioTrackKey() || event.isTvLastChannelKey() ||
                        event.isTvGuideKey() || event.isTvSearchKey()) && isRepeatedKeyDown -> true

                    // OK confirms a typed channel number instead of waiting for the timeout.
                    isConfirmKey && channelNumberInput.isNotBlank() && isLivePlayback -> {
                        consumeOverlayOpeningConfirmRelease = true
                        commitChannelNumber()
                        true
                    }

                    (showPlaybackError || showBlockingPlaybackOverlay) &&
                        isLivePlayback && activePanel == TvPlayerPanel.NONE &&
                        (event.key == Key.DirectionUp || event.isTvPreviousShortcutKey()) ->
                        zapAwayFromUnavailableChannel(previous = true)

                    (showPlaybackError || showBlockingPlaybackOverlay) &&
                        isLivePlayback && activePanel == TvPlayerPanel.NONE &&
                        (event.key == Key.DirectionDown || event.isTvNextShortcutKey()) ->
                        zapAwayFromUnavailableChannel(previous = false)

                    // A visible error owns the interaction. Keep remote media shortcuts from
                    // changing the hidden player state while its Retry/Cancel actions own focus.
                    showPlaybackError && (
                        event.isTvPlayPauseToggleKey() ||
                            event.isTvPlayKey() ||
                            event.isTvPauseKey() ||
                            event.isTvPreviousShortcutKey() ||
                            event.isTvNextShortcutKey() ||
                            event.isTvMenuKey() ||
                            event.isTvInfoKey() ||
                            event.isTvCaptionsKey() ||
                            event.isTvAudioTrackKey() ||
                            event.isTvLastChannelKey() ||
                            event.isTvGuideKey() ||
                            event.isTvSearchKey()
                        ) -> true

                    // Let the error surface's focused Retry/Cancel controls receive D-pad and
                    // confirm events, but never run the player-root shortcuts behind it.
                    showPlaybackError && event.key in listOf(
                        Key.DirectionUp,
                        Key.DirectionDown,
                        Key.DirectionLeft,
                        Key.DirectionRight,
                        Key.DirectionCenter,
                        Key.Enter
                    ) -> false

                    // A live channel list or EPG may be opened while the current stream is still
                    // buffering. Only actions that have no visible target remain blocked here;
                    // left/right continue below and open their respective panels immediately.
                    showBlockingPlaybackOverlay &&
                        activePanel == TvPlayerPanel.NONE &&
                        event.key in listOf(
                        Key.DirectionUp,
                        Key.DirectionDown,
                        Key.DirectionCenter,
                        Key.Enter
                    ) -> true

                    event.isTvPlayPauseToggleKey() -> handleRemotePlayPause()

                    event.isTvPlayKey() -> handleRemotePlayPause(forcePlay = true)

                    event.isTvPauseKey() -> handleRemotePlayPause(forcePlay = false)

                    event.isTvPreviousShortcutKey() -> handleRemotePrevious(
                        seekStepMs = tvSeekStepForRepeat(
                            settings.seekBackwardMs,
                            event.nativeKeyEvent.repeatCount
                        )
                    )

                    event.isTvNextShortcutKey() -> handleRemoteNext(
                        seekStepMs = tvSeekStepForRepeat(
                            settings.seekForwardMs,
                            event.nativeKeyEvent.repeatCount
                        )
                    )

                    event.isTvMenuKey() && activePanel == TvPlayerPanel.NONE -> {
                        openRemotePanel(TvPlayerPanel.SETTINGS, TvOverlayAction.SETTINGS)
                    }

                    event.isTvInfoKey() -> {
                        openRemotePanel(TvPlayerPanel.STREAM_INFO, TvOverlayAction.SETTINGS)
                    }

                    event.isTvCaptionsKey() -> {
                        openRemotePanel(TvPlayerPanel.SUBTITLE, TvOverlayAction.SUBTITLE)
                    }

                    event.isTvAudioTrackKey() -> {
                        openRemotePanel(TvPlayerPanel.AUDIO, TvOverlayAction.AUDIO)
                    }

                    event.isTvLastChannelKey() -> {
                        handleRemoteLastChannel()
                    }

                    event.isTvGuideKey() -> {
                        openLiveEpgPanel()
                    }

                    event.isTvSearchKey() && onOpenSearch != null -> {
                        if (!isExiting) {
                            isExiting = true
                            viewModel.exitPlayer(onOpenSearch)
                        }
                        true
                    }

                    event.key == Key.DirectionCenter || event.key == Key.Enter -> {
                        if (!overlayVisible && activePanel == TvPlayerPanel.NONE) {
                            consumeOverlayOpeningConfirmRelease = true
                            clearTransientZapFeedback()
                            Timber.tag(TV_PLAYER_LOG_TAG).d("remote center opens overlay")
                            showOverlay(defaultOverlayAction)
                            true
                        } else {
                            false
                        }
                    }

                    event.key == Key.DirectionUp || event.key == Key.DirectionDown -> {
                        if (!overlayVisible && activePanel == TvPlayerPanel.NONE) {
                            clearTransientZapFeedback()
                            if (isLivePlayback) {
                                Timber.tag(TV_PLAYER_LOG_TAG).d("remote %s switches live channel", event.key)
                                if (event.key == Key.DirectionUp) {
                                    handleRemotePrevious()
                                } else {
                                    handleRemoteNext()
                                }
                            } else if (
                                event.key == Key.DirectionDown &&
                                playbackKind == TvPlaybackKind.SERIES &&
                                session.seasonEpisodes.isNotEmpty()
                            ) {
                                Timber.tag(TV_PLAYER_LOG_TAG).d("remote DOWN opens series episode carousel")
                                openRemotePanel(TvPlayerPanel.EPISODES, TvOverlayAction.EPISODES)
                                true
                            } else {
                                Timber.tag(TV_PLAYER_LOG_TAG).d("remote %s opens overlay", event.key)
                                showOverlay(TvOverlayAction.PLAY_PAUSE)
                                true
                            }
                        } else {
                            false
                        }
                    }

                    event.key == Key.DirectionLeft -> {
                        if (
                            tvPlayerPanelDirectionalAction(
                                isLivePlayback = isLivePlayback,
                                activePanel = activePanel,
                                direction = TvPlayerPanelDirection.LEFT
                            ) == TvPlayerPanelDirectionalAction.OPEN_CATEGORIES
                        ) {
                            // Consume the edge key even if the category list is temporarily
                            // empty. Otherwise Compose can try to move focus out of a panel that
                            // is being replaced by the channel LazyColumn.
                            openLiveCategoryPanel()
                            true
                        } else if (
                            (!overlayVisible || showBlockingPlaybackOverlay) &&
                            activePanel == TvPlayerPanel.NONE
                        ) {
                            when (
                                tvPlayerHiddenDirectionalAction(
                                    isLivePlayback = isLivePlayback,
                                    isSeekable = playerState.isSeekable,
                                    direction = TvPlayerPanelDirection.LEFT
                                )
                            ) {
                                TvPlayerHiddenDirectionalAction.OPEN_CHANNELS -> openLiveChannelPanel()
                                TvPlayerHiddenDirectionalAction.SEEK_BACKWARD ->
                                    handleRemotePrevious(
                                        revealOverlayForVodSeek = false,
                                        seekStepMs = tvSeekStepForRepeat(
                                            settings.seekBackwardMs,
                                            event.nativeKeyEvent.repeatCount
                                        )
                                    )
                                else -> true
                            }
                        } else {
                            false
                        }
                    }

                    event.key == Key.DirectionRight -> {
                        if (
                            tvPlayerPanelDirectionalAction(
                                isLivePlayback = isLivePlayback,
                                activePanel = activePanel,
                                direction = TvPlayerPanelDirection.RIGHT
                            ) == TvPlayerPanelDirectionalAction.OPEN_CHANNELS
                        ) {
                            // See the matching LEFT branch: this is the safety boundary for the
                            // reported right-D-pad escape/crash path.
                            openLiveChannelPanel(channelPanelGroup)
                            true
                        } else if (
                            (!overlayVisible || showBlockingPlaybackOverlay) &&
                            activePanel == TvPlayerPanel.NONE
                        ) {
                            when (
                                tvPlayerHiddenDirectionalAction(
                                    isLivePlayback = isLivePlayback,
                                    isSeekable = playerState.isSeekable,
                                    direction = TvPlayerPanelDirection.RIGHT
                                )
                            ) {
                                TvPlayerHiddenDirectionalAction.OPEN_EPG -> openLiveEpgPanel()
                                TvPlayerHiddenDirectionalAction.SEEK_FORWARD ->
                                    handleRemoteNext(
                                        revealOverlayForVodSeek = false,
                                        seekStepMs = tvSeekStepForRepeat(
                                            settings.seekForwardMs,
                                            event.nativeKeyEvent.repeatCount
                                        )
                                    )
                                else -> true
                            }
                        } else {
                            false
                        }
                    }

                    else -> {
                        // Digit keys for channel number input (TV remote)
                        if (isLivePlayback && activePanel == TvPlayerPanel.NONE && event.nativeKeyEvent.repeatCount == 0) {
                            val digit = event.tvRemoteDigit()
                            if (digit != null && channelNumberInput.length < 4) {
                                clearTransientZapFeedback()
                                channelNumberInput += digit
                                registerInteraction()
                                true
                            } else {
                                false
                            }
                        } else {
                            false
                        }
                    }
                }
            }
    ) {
        SharedVideoSlot(
            modifier = Modifier.fillMaxSize(),
            priority = SharedVideoSlotPriority.FULLSCREEN,
            playerEngine = viewModel.playerManager.getEngine(),
            playerState = playerState,
            surfaceState = PlayerSurfaceHostState(
                playerReady = playerReady,
                playbackActive = playbackActive,
                shellMode = PlayerShellMode.TV,
                playbackProfile = if (isLivePlayback) PlaybackProfile.LIVE else PlaybackProfile.VOD,
                frameRateMatchingMode = FrameRateMatchingMode.entries.firstOrNull {
                    it.name == settings.frameRateMatchingMode
                } ?: FrameRateMatchingMode.AUTO,
                useSystemCaptionStyle = settings.defaultSubtitleLanguage == "system",
                captionTextSizeSp = settings.subtitleSize.toFloat(),
                captionForegroundColor = settings.subtitleColor.toInt(),
                captionBackgroundColor = settings.subtitleBackground.toInt()
            )
        )

        if (
            shouldShowTvBlockingPlaybackOverlay(
                blocking = showBlockingPlaybackOverlay,
                activePanel = activePanel
            )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        if (showSwitchingOverlay || playerState.playbackState == PlaybackState.BUFFERING) {
                            Color.Black.copy(alpha = 0.18f)
                        } else {
                            Color.Transparent
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(54.dp),
                        color = IdealPlayerColors.Primary
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Text(
                        text = when {
                            showSwitchingOverlay -> liveChannelSwitch.targetTitle.ifBlank {
                                stringResource(R.string.channel_list)
                            }

                            retryState.isRetrying && retryState.userMessage.isNotBlank() -> retryState.userMessage

                            !playerReady -> stringResource(R.string.loading)
                            else -> stringResource(R.string.buffering)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                }
            }
        }

        val upNextEpisode = session.nextEpisode
        if (isSeriesPlayback && upNextEpisode != null && upNextDismissedForId != upNextEpisode.id) {
            TvUpNextCard(
                states = viewModel.state,
                nextEpisodeLabel = buildString {
                    append("S${upNextEpisode.seasonNumber}:E${upNextEpisode.episodeNumber}")
                    if (upNextEpisode.name.isNotBlank()) append(" • ").append(upNextEpisode.name)
                },
                autoPlay = settings.autoPlayNextEpisode,
                suppressed = showPlaybackError || overlayVisible || activePanel != TvPlayerPanel.NONE,
                onVisibleChange = { upNextVisible = it },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 56.dp, bottom = 64.dp)
            )
        } else if (upNextVisible) {
            SideEffect { upNextVisible = false }
        }

        if (showPlaybackError) {
            TvErrorState(
                message = if (!liveChannelSwitch.errorMessage.isNullOrBlank()) {
                    playbackFailureText(liveChannelSwitch.failure, liveChannelSwitch.targetTitle)
                } else {
                    playbackFailureText(playerState.displayFailure())
                },
                retryState = retryState,
                onRetry = {
                    showOverlay(TvOverlayAction.PLAY_PAUSE)
                    viewModel.retryCurrent(manual = true)
                },
                onOpenChannels = if (isLivePlayback && session.availableChannels.isNotEmpty()) {
                    {
                        clearTransientZapFeedback()
                        releaseFocusBeforeStructureChange("opening failed-channel browser")
                        requestedOverlayAction = TvOverlayAction.CHANNELS
                        overlayVisible = true
                        activePanel = TvPlayerPanel.CHANNELS
                        channelPanelGroup = session.liveGroup
                            .takeIf { it.isNotBlank() }
                            ?: session.currentChannel?.groupTitle?.takeIf { it.isNotBlank() }
                        viewModel.loadChannelBrowser(channelPanelGroup)
                        registerInteraction()
                    }
                } else {
                    null
                },
                onExit = ::exitPlayer
            )
        }

        AnimatedVisibility(
            visible = !showPlaybackError &&
                !showBlockingPlaybackOverlay &&
                overlayVisible &&
                activePanel == TvPlayerPanel.NONE,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            TvPlaybackOverlay(
                title = displayTitle,
                subtitle = displaySubtitle,
                playbackKind = playbackKind,
                utilityActions = utilityActions,
                playerStates = viewModel.state,
                isLivePlayback = isLivePlayback,
                isChannelSwitching = isChannelSwitching,
                currentEpgProgram = currentEpgProgram,
                nextEpgProgram = nextEpgProgram,
                hasPreviousContent = when (playbackKind) {
                    TvPlaybackKind.LIVE -> previousLiveChannel != null
                    TvPlaybackKind.SERIES -> session.previousEpisode != null
                    TvPlaybackKind.MOVIE -> false
                },
                hasNextContent = when (playbackKind) {
                    TvPlaybackKind.LIVE -> nextLiveChannel != null
                    TvPlaybackKind.SERIES -> session.nextEpisode != null
                    TvPlaybackKind.MOVIE -> false
                },
                sleepTimerRemainingMs = sleepTimerState.remainingMs.takeIf { sleepTimerState.isActive },
                overlayActionRequesters = overlayActionRequesters,
                onActionFocused = { action ->
                    currentOverlayAction = action
                    lastOverlayAction = action
                    requestedOverlayAction = action
                    registerInteraction()
                },
                seekBackwardMs = settings.seekBackwardMs,
                seekForwardMs = settings.seekForwardMs,
                onBack = ::exitPlayer,
                onPreviousContent = {
                    registerInteraction()
                    when (playbackKind) {
                        TvPlaybackKind.LIVE -> { viewModel.playPreviousChannel() }
                        TvPlaybackKind.SERIES -> viewModel.playPreviousEpisode()
                        TvPlaybackKind.MOVIE -> Unit
                    }
                },
                onSeekBackward = {
                    registerInteraction()
                    viewModel.seekBackward()
                },
                onPlayPause = {
                    registerInteraction()
                    viewModel.togglePlayPause()
                },
                onSeekTo = { position ->
                    registerInteraction()
                    viewModel.seekTo(position)
                },
                onGoLive = {
                    registerInteraction()
                    if (session.isCatchup) {
                        session.currentChannel?.let { viewModel.playChannel(it) }
                    } else if (playerState.duration > 0L && playerState.isSeekable) {
                        viewModel.seekTo(playerState.duration)
                    } else {
                        viewModel.retryCurrent(manual = true)
                    }
                },
                onSeekForward = {
                    registerInteraction()
                    viewModel.seekForward()
                },
                onNextContent = {
                    registerInteraction()
                    when (playbackKind) {
                        TvPlaybackKind.LIVE -> { viewModel.playNextChannel() }
                        TvPlaybackKind.SERIES -> viewModel.playNextEpisode()
                        TvPlaybackKind.MOVIE -> Unit
                    }
                },
                onOpenChannels = {
                    registerInteraction()
                    openLiveChannelPanel()
                },
                onLastChannel = {
                    handleRemoteLastChannel()
                },
                onOpenEpisodes = {
                    registerInteraction()
                    openRemotePanel(TvPlayerPanel.EPISODES, TvOverlayAction.EPISODES)
                },
                onOpenEpg = {
                    registerInteraction()
                    openLiveEpgPanel()
                },
                onOpenAudio = {
                    registerInteraction()
                    openRemotePanel(TvPlayerPanel.AUDIO, TvOverlayAction.AUDIO)
                },
                onOpenSubtitle = {
                    registerInteraction()
                    openRemotePanel(TvPlayerPanel.SUBTITLE, TvOverlayAction.SUBTITLE)
                },
                onOpenScreenMode = {
                    registerInteraction()
                    openRemotePanel(TvPlayerPanel.SCREEN_MODE, TvOverlayAction.SCREEN_MODE)
                },
                onOpenQuality = {
                    registerInteraction()
                    openRemotePanel(TvPlayerPanel.QUALITY, TvOverlayAction.SCREEN_MODE)
                },
                onOpenSettings = {
                    registerInteraction()
                    settingsPreferredFocusKey = null
                    openRemotePanel(TvPlayerPanel.SETTINGS, TvOverlayAction.SETTINGS)
                },
                onPreviousEpisode = {
                    registerInteraction()
                    viewModel.playPreviousEpisode()
                },
                onNextEpisode = {
                    registerInteraction()
                    viewModel.playNextEpisode()
                }
            )
        }

        if (
            !showPlaybackError &&
            activePanel != TvPlayerPanel.NONE
        ) {
            TvPlayerPanelHost(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(3f),
                activePanel = activePanel,
                playbackKind = playbackKind,
                hasParentPanel = panelReturnTarget != TvPlayerPanel.NONE,
                preferredSettingsKey = settingsPreferredFocusKey,
                playerStates = viewModel.state,
                diagnostics = diagnostics,
                supportsQualitySelection = tvSupportsQualitySelection(
                    engineName = diagnostics.engineName,
                    isAdaptiveStream = playerState.isAdaptiveStream,
                    availableQualityCount = playerState.availableQualities.count { it.index >= 0 }
                ),
                channels = channelPanelChannels,
                channelGroups = session.liveGroups,
                selectedChannelGroup = channelPanelGroup,
                currentChannelId = liveChannelSwitch.targetChannelId ?: session.currentChannel?.id ?: contentId,
                epgPrograms = channelListEpgPrograms,
                currentChannelTitle = session.currentChannel?.name ?: displayTitle,
                currentChannelEpgPrograms = currentChannelEpgPrograms.ifEmpty {
                    listOfNotNull(currentEpgProgram, nextEpgProgram)
                },
                channelSupportsCatchup = session.supportsCatchup,
                isCatchupPlayback = session.isCatchup,
                seasonEpisodes = session.seasonEpisodes,
                currentEpisodeId = session.currentEpisode?.id ?: contentId,
                seriesTitle = session.series?.name ?: displayTitle,
                sleepTimerActive = sleepTimerState.isActive,
                sleepTimerSelectedMinutes = sleepTimerState.selectedMinutes,
                sleepTimerRemainingMs = sleepTimerState.remainingMs,
                sleepTimerOptions = viewModel.sleepTimerOptions,
                onDismiss = ::closePanel,
                onSelectChannel = { channel ->
                    viewModel.playChannel(channel, fromBrowser = true)
                    hideOverlay()
                    showTransientZapFeedback(TvOverlayAction.MAIN_NEXT, channel.name, channel)
                },
                onSelectEpisode = { episode ->
                    viewModel.selectEpisode(episode)
                    hideOverlay()
                },
                onSelectChannelGroup = ::selectLiveChannelGroup,
                onSelectAudio = {
                    if (playerState.selectedAudioTrack != it) {
                        viewModel.selectAudio(it)
                    }
                },
                onSelectSubtitle = {
                    if (playerState.selectedSubtitleTrack != it) {
                        viewModel.selectSubtitle(it)
                    }
                },
                onDisableSubtitles = {
                    viewModel.disableSubtitles()
                },
                onSelectAspectRatio = {
                    if (playerState.aspectRatioMode != it) {
                        viewModel.setAspectRatio(it)
                    }
                    closePanel()
                },
                onSelectSpeed = {
                    viewModel.setSpeed(it)
                    closePanel()
                },
                onSelectQualityMode = {
                    viewModel.setVideoQualityMode(it)
                    closePanel()
                },
                onSelectVideoTrack = {
                    viewModel.selectVideoTrack(it)
                    closePanel()
                },
                onSelectSleepTimer = {
                    if (it == null) viewModel.cancelSleepTimer() else viewModel.setSleepTimer(it)
                    closePanel()
                },
                onOpenScreenModePanel = {
                    openRemotePanel(
                        TvPlayerPanel.SCREEN_MODE,
                        returnTarget = TvPlayerPanel.SETTINGS,
                        preferredSettingsKey = "settings:aspect-ratio"
                    )
                },
                onOpenQualityPanel = {
                    openRemotePanel(
                        TvPlayerPanel.QUALITY,
                        returnTarget = TvPlayerPanel.SETTINGS,
                        preferredSettingsKey = "settings:quality"
                    )
                },
                onOpenAudioPanel = {
                    openRemotePanel(
                        TvPlayerPanel.AUDIO,
                        returnTarget = TvPlayerPanel.SETTINGS,
                        preferredSettingsKey = "settings:audio"
                    )
                },
                onOpenSubtitlePanel = {
                    openRemotePanel(
                        TvPlayerPanel.SUBTITLE,
                        returnTarget = TvPlayerPanel.SETTINGS,
                        preferredSettingsKey = "settings:subtitle"
                    )
                },
                onOpenSpeedPanel = {
                    openRemotePanel(
                        TvPlayerPanel.SPEED,
                        returnTarget = TvPlayerPanel.SETTINGS,
                        preferredSettingsKey = "settings:speed"
                    )
                },
                onOpenSleepTimerPanel = {
                    openRemotePanel(
                        TvPlayerPanel.SLEEP_TIMER,
                        returnTarget = TvPlayerPanel.SETTINGS,
                        preferredSettingsKey = "settings:sleep-timer"
                    )
                },
                onOpenStreamInfoPanel = {
                    openRemotePanel(
                        TvPlayerPanel.STREAM_INFO,
                        returnTarget = TvPlayerPanel.SETTINGS,
                        preferredSettingsKey = "settings:stream-info"
                    )
                },
                onRetry = {
                    viewModel.retryCurrent(manual = true)
                    closePanel()
                },
                onCopyDiagnostics = {
                    clipboardScope.launch {
                        clipboard.setClipEntry(
                            ClipEntry(
                                ClipData.newPlainText(
                                    "IdealPlayer diagnostics",
                                    viewModel.buildDiagnosticsReport()
                                )
                            )
                        )
                    }
                    Toast.makeText(
                        context,
                        diagnosticsCopiedMessage,
                        Toast.LENGTH_SHORT
                    ).show()
                },
                onPlayCatchupProgram = { program ->
                    if (viewModel.playCatchupProgram(program)) {
                        hideOverlay()
                    }
                },
                onReturnToLive = {
                    session.currentChannel?.let { channel ->
                        viewModel.playChannel(channel)
                        hideOverlay()
                    }
                }
            )
        }

        // Channel number overlay
        AnimatedVisibility(
            visible = shouldShowTvChannelNumberOverlay(
                channelNumberInput = channelNumberInput,
                activePanel = activePanel
            ),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopEnd).padding(40.dp)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.85f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(2.dp, IdealPlayerColors.Primary)
            ) {
                val previewTarget = channelNumberInput.toIntOrNull()
                    ?.let { resolveChannelByRemoteNumber(session.availableChannels, it) }
                Column(
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = channelNumberInput,
                        style = MaterialTheme.typography.displayMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    if (previewTarget != null) {
                        Text(
                            text = previewTarget.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = IdealPlayerColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        val showZapBanner = shouldShowTvChannelZapBanner(
            isLivePlayback = isLivePlayback,
            hasZapChannel = transientZapChannel != null && isLiveZapFeedbackAction(isLivePlayback, transientZapAction),
            overlayVisible = overlayVisible,
            activePanel = activePanel,
            showPlaybackError = showPlaybackError
        )
        AnimatedVisibility(
            visible = showZapBanner,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 64.dp, vertical = 36.dp)
        ) {
            val zapChannel = transientZapChannel
            if (zapChannel != null) {
                val isCurrentSessionChannel = session.currentChannel?.id == zapChannel.id
                val bannerCurrentProgram = if (isCurrentSessionChannel) {
                    currentEpgProgram ?: channelListEpgPrograms[zapChannel.id]
                } else {
                    channelListEpgPrograms[zapChannel.id]
                }
                val bannerNextProgram = if (isCurrentSessionChannel) nextEpgProgram else null
                TvChannelZapBanner(
                    channel = zapChannel,
                    channelNumber = zapChannel.channelNumber,
                    currentProgram = bannerCurrentProgram,
                    nextProgram = bannerNextProgram
                )
            }
        }

        AnimatedVisibility(
            visible = transientZapAction != null && !showZapBanner && !overlayVisible && activePanel == TvPlayerPanel.NONE,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 72.dp)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.82f),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, IdealPlayerColors.Primary.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = when {
                            transientZapAction == TvOverlayAction.PLAY_PAUSE &&
                                transientPlaybackWillPlay == true -> Icons.Filled.PlayArrow
                            transientZapAction == TvOverlayAction.PLAY_PAUSE -> Icons.Filled.Pause
                            isLivePlayback && transientZapAction == TvOverlayAction.LAST_CHANNEL ->
                                Icons.Filled.History
                            isLivePlayback && transientZapAction == TvOverlayAction.MAIN_PREVIOUS ->
                                Icons.Filled.SkipPrevious
                            isLivePlayback -> Icons.Filled.SkipNext
                            transientZapAction == TvOverlayAction.MAIN_PREVIOUS -> Icons.Filled.Replay10
                            else -> Icons.Filled.Forward10
                        },
                        contentDescription = null,
                        tint = IdealPlayerColors.Primary
                    )
                    Column {
                        Text(
                            text = when {
                                transientZapAction == TvOverlayAction.PLAY_PAUSE &&
                                    transientPlaybackWillPlay == true ->
                                    stringResource(R.string.player_playing_feedback)
                                transientZapAction == TvOverlayAction.PLAY_PAUSE ->
                                    stringResource(R.string.player_paused_feedback)
                                isLivePlayback && transientZapAction == TvOverlayAction.LAST_CHANNEL ->
                                    stringResource(R.string.player_last_channel)
                                isLivePlayback && transientZapAction == TvOverlayAction.MAIN_PREVIOUS ->
                                    stringResource(R.string.previous_channel)
                                isLivePlayback -> stringResource(R.string.next_channel)
                                transientZapAction == TvOverlayAction.MAIN_PREVIOUS ->
                                    pluralStringResource(R.plurals.seek_backward_feedback, tvSeekStepSeconds(settings.seekBackwardMs).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), tvSeekStepSeconds(settings.seekBackwardMs))
                                else -> pluralStringResource(R.plurals.seek_forward_feedback, tvSeekStepSeconds(settings.seekForwardMs).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), tvSeekStepSeconds(settings.seekForwardMs))
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = IdealPlayerColors.TextSecondary
                        )
                        Text(
                            text = transientZapTitle.ifBlank { displayTitle },
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
    if (BuildConfig.COMPOSITION_METRICS_ENABLED) CompositionMetrics.endCpu("tv.root", compositionCpu)
}
