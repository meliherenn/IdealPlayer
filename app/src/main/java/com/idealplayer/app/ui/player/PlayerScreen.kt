package com.idealplayer.app.ui.player

import android.app.Activity
import android.content.ClipData
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.idealplayer.app.R
import com.idealplayer.app.ui.components.rememberClockTimeFormat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.idealplayer.app.core.common.StringUtils
import com.idealplayer.app.core.designsystem.theme.A2Shape
import com.idealplayer.app.core.designsystem.theme.A2Spacing
import com.idealplayer.app.core.designsystem.theme.IdealPlayerColors
import com.idealplayer.app.core.designsystem.theme.LocalIdealPlayerDimens
import com.idealplayer.app.core.model.*
import com.idealplayer.app.core.player.*
import com.idealplayer.app.ui.components.a2.A2ActionVariant
import com.idealplayer.app.ui.components.a2.A2IconButton
import com.idealplayer.app.ui.components.a2.A2PlayerControlButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(
    url: String,
    title: String,
    contentId: Long,
    contentType: String,
    startPosition: Long,
    groupContext: String,
    onBack: () -> Unit,
    catchupStart: Long = 0,
    catchupEnd: Long = 0,
    /** Set only where the player shares the screen with a list, to use the whole screen and back. */
    onToggleFullscreen: (() -> Unit)? = null,
    isFullscreen: Boolean = false,
    onLiveChannelChanged: (Long) -> Unit = {},
    viewModel: PlayerViewModel = hiltViewModel()
) {
    // The root only reacts to playback metadata. The moving position lives in this raw State,
    // which is read inside derivedStateOf/snapshotFlow/overlay lambdas, never the root body.
    val rawPlayerState = viewModel.state.collectAsStateWithLifecycle()
    val presentationStates = remember(viewModel) { viewModel.state.playbackPresentationStates() }
    val initialPlayerState = remember(viewModel) { viewModel.state.value.withoutPlaybackProgress() }
    val playerState by presentationStates.collectAsStateWithLifecycle(initialValue = initialPlayerState)
    val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()
    val playerReady by viewModel.playerReady.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    val liveChannelSwitch by viewModel.liveChannelSwitch.collectAsStateWithLifecycle()
    val retryState by viewModel.retryState.collectAsStateWithLifecycle()
    val sleepTimerState by viewModel.sleepTimerState.collectAsStateWithLifecycle()
    val currentEpgProgram by viewModel.currentEpgProgram.collectAsStateWithLifecycle()
    val nextEpgProgram by viewModel.nextEpgProgram.collectAsStateWithLifecycle()
    val channelListEpgPrograms by viewModel.channelListEpgPrograms.collectAsStateWithLifecycle()
    var controlsVisible by rememberSaveable { mutableStateOf(true) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPosition by remember { mutableLongStateOf(0L) }
    var pendingSeekPosition by remember { mutableStateOf<Long?>(null) }
    var sheetState by remember { mutableStateOf(PlayerSheetState()) }
    val showSettingsSheet = sheetState.activeSheet == PlayerModalSheet.SETTINGS
    val showChannelSheet = sheetState.activeSheet == PlayerModalSheet.CHANNELS
    val openSheet: (PlayerModalSheet, String?) -> Unit = { sheet, section ->
        sheetState = sheetState.open(
            sheet = sheet,
            settingsSection = section,
            animateTransition = true
        )
    }
    // Screen lock — mobile only
    var isScreenLocked by remember { mutableStateOf(false) }
    // Context and activity must be declared before PiP and AudioManager references
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val clipboardScope = rememberCoroutineScope()
    val diagnosticsCopiedMessage = stringResource(R.string.playback_diagnostics_copied)
    val activity = context as? Activity
    // PiP — read from activity
    val isPipMode by (activity as? com.idealplayer.app.MainActivity)?.isPipMode?.collectAsStateWithLifecycle(false)
        ?: remember { mutableStateOf(false) }
    // Volume/brightness drag gesture state
    val audioManager = remember {
        context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
    }
    val maxVolume = remember { audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC) }
    var isDragging by remember { mutableStateOf(false) }
    var dragType by remember { mutableStateOf<MobilePlayerGestureTarget?>(null) }
    var dragValue by remember { mutableFloatStateOf(0f) }  // 0..1 for display
    var dragContinuousValue by remember { mutableFloatStateOf(0f) }
    var lastAppliedVolume by remember { mutableIntStateOf(-1) }
    var showDragIndicator by remember { mutableStateOf(false) }
    val playPauseFocusRequester = remember { FocusRequester() }

    val displayTitle = session.title.ifBlank { title }
    val isLivePlayback = (contentType == ContentType.LIVE.name || session.currentChannel != null) && !session.isCatchup &&
        // Until the session is loaded the route decides; after "go live" the session does.
        !(catchupStart != 0L && session.currentChannel == null)
    val isSeriesPlayback = contentType == ContentType.SERIES.name || session.currentEpisode != null
    val liveLabel = stringResource(R.string.player_content_live)
    val overlaySubtitle = when {
        isLivePlayback -> listOfNotNull(
            session.currentChannel?.groupTitle?.takeIf { it.isNotBlank() },
            session.liveGroup.takeIf { it.isNotBlank() && !VirtualLiveGroups.isVirtual(it) },
            liveLabel
        ).distinct().joinToString(" • ")
        isSeriesPlayback && session.currentEpisode != null -> episodeLabel(session.currentEpisode!!)
        else -> listOfNotNull(
            videoResolutionBadge(playerState.videoWidth, playerState.videoHeight)
                .ifBlank { playerState.currentVideoResolution }
                .takeIf { it.isNotBlank() },
            playerState.currentVideoCodec.takeIf { it.isNotBlank() },
            playerState.currentVideoFps.takeIf { it.isNotBlank() }
        ).joinToString(" • ")
    }
    val isChannelSwitching = liveChannelSwitch.isSwitching
    val liveChannelAnchorId = liveChannelSwitch.targetChannelId ?: session.currentChannel?.id ?: contentId
    val previousLiveChannel = remember(session.availableChannels, liveChannelAnchorId) {
        adjacentLiveChannel(session.availableChannels, liveChannelAnchorId, -1)
    }
    val nextLiveChannel = remember(session.availableChannels, liveChannelAnchorId) {
        adjacentLiveChannel(session.availableChannels, liveChannelAnchorId, 1)
    }
    val showSwitchingOverlay = isChannelSwitching && !playerState.isPlaybackConfirmed
    val showBufferingOverlay = playerState.playbackState == PlaybackState.BUFFERING &&
        !playerState.isPlaybackConfirmed
    // Cancel hides the card for this next episode only; the following episode offers its own.
    var upNextDismissedForId by rememberSaveable { mutableStateOf<Long?>(null) }
    val showUpNext by remember(isSeriesPlayback, session.nextEpisode, showSettingsSheet) {
        derivedStateOf {
        val progressState = rawPlayerState.value
            !showSettingsSheet &&
            isSeriesPlayback &&
            session.nextEpisode != null &&
            session.nextEpisode?.id != upNextDismissedForId &&
            (
                progressState.playbackState == PlaybackState.ENDED ||
                    (
                        progressState.duration > 0L &&
                            progressState.currentPosition > 30_000L &&
                            (progressState.duration - progressState.currentPosition) <= 45_000L
                    )
            )
        }
    }

    LaunchedEffect(url, contentId, isLivePlayback, settings.startFullscreenLive) {
        controlsVisible = !(isLivePlayback && settings.startFullscreenLive)
        isScrubbing = false
        scrubPosition = 0L
        pendingSeekPosition = null
    }

    LaunchedEffect(Unit) {
        snapshotFlow { Triple(rawPlayerState.value.currentPosition, isScrubbing, pendingSeekPosition) }
            .collect { (position, scrubbing, pending) ->
                if (!scrubbing) {
                    if (pending == null) {
                        scrubPosition = position
                    } else if (abs(position - pending) <= 1_500L) {
                        pendingSeekPosition = null
                        scrubPosition = position
                    } else {
                        // Hold the committed target until the engine confirms its discontinuity. This
                        // prevents the progress poller from briefly painting the pre-seek position.
                        scrubPosition = pending
                    }
                }
            }
    }

    // Manual fullscreen/rotation toggle on phones (works even with system rotation lock enabled)
    val configuration = LocalConfiguration.current
    val isPhoneDevice = configuration.smallestScreenWidthDp < 600
    val isCurrentlyLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val previousOrientation = remember(activity) {
        activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    var orientationOverride by rememberSaveable { mutableStateOf(MobileOrientationOverride.UNSPECIFIED) }

    LaunchedEffect(activity, isPhoneDevice, orientationOverride) {
        if (isPhoneDevice && activity != null && orientationOverride != MobileOrientationOverride.UNSPECIFIED) {
            activity.requestedOrientation = MobilePlayerOrientationPolicy.activityOrientationFor(
                override = orientationOverride,
                previousOrientation = previousOrientation
            )
        }
    }
    DisposableEffect(activity, isPhoneDevice) {
        onDispose {
            if (isPhoneDevice && activity != null) {
                activity.requestedOrientation = previousOrientation
            }
        }
    }

    val playbackActive = remember(playerState.playbackState, isChannelSwitching) {
        playerState.playbackState == PlaybackState.PLAYING ||
            playerState.playbackState == PlaybackState.BUFFERING ||
            isChannelSwitching
    }

    // Leaving the app enters PiP only while something is playing; a paused film or an error card
    // has nothing to show in a floating window.
    DisposableEffect(activity, playbackActive) {
        (activity as? com.idealplayer.app.MainActivity)?.isPlayerScreenActive = playbackActive
        onDispose {
            (activity as? com.idealplayer.app.MainActivity)?.isPlayerScreenActive = false
        }
    }

    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    // KEEP SCREEN ON — prevents screen from turning off during playback
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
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

    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    // IMMERSIVE MODE — hides system bars during video playback
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    val insetsController = remember(activity) {
        activity?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView)
        }
    }

    // The activity already draws edge to edge; only the bars and the brightness are ours to undo.
    DisposableEffect(activity) {
        onDispose {
            insetsController?.show(WindowInsetsCompat.Type.systemBars())
            activity?.window?.let { window ->
                window.attributes = window.attributes.apply {
                    screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                }
            }
        }
    }

    LaunchedEffect(insetsController, playbackActive, controlsVisible, sheetState.hasOpenSheet) {
        insetsController?.let { controller ->
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (playbackActive) {
                controller.hide(WindowInsetsCompat.Type.statusBars())
                if (controlsVisible || sheetState.hasOpenSheet) {
                    controller.show(WindowInsetsCompat.Type.navigationBars())
                } else {
                    controller.hide(WindowInsetsCompat.Type.navigationBars())
                }
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Keep fullscreen sticky when playback state changes
    DisposableEffect(insetsController) {
        insetsController?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose {
            insetsController?.let { controller ->
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    PlayerLifecycleEffect(viewModel, activity, isTv = false)


    // Initialize player
    LaunchedEffect(url, title, contentId, contentType, startPosition, groupContext, catchupStart, catchupEnd) {
        viewModel.init(url, title, startPosition, contentId, contentType, groupContext, catchupStart, catchupEnd)
    }

    // Load EPG when channel changes
    val currentChannel = session.currentChannel
    LiveEpgRefreshEffect(viewModel, currentChannel)
    FailedSwitchNoticeEffect(viewModel)

    LaunchedEffect(liveChannelSwitch.errorMessage) {
        if (!liveChannelSwitch.errorMessage.isNullOrBlank()) {
            controlsVisible = true
        }
    }

    LaunchedEffect(showChannelSheet, session.availableChannels) {
        if (showChannelSheet && session.availableChannels.isNotEmpty()) {
            viewModel.loadEpgForChannels(session.availableChannels)
        }
    }

    // Auto-hide controls
    val autoHideMs = controlsAutoHideMs(settings.controllerAutoHideMs)
    LaunchedEffect(controlsVisible, playerState.isPlaying, isScrubbing, autoHideMs) {
        if (autoHideMs != null && controlsVisible && playerState.isPlaying && !isScrubbing) {
            delay(autoHideMs)
            controlsVisible = false
        }
    }

    val playingChannelId = session.currentChannel?.id
    LaunchedEffect(playingChannelId) {
        playingChannelId?.let(onLiveChannelChanged)
    }
    val leavePlayer: () -> Unit = {
        if (isFullscreen && onToggleFullscreen != null) onToggleFullscreen() else viewModel.exitPlayer(onBack)
    }

    // Handle back — optimized: navigate FIRST, release async
    BackHandler {
        when {
            isScreenLocked -> {
                isScreenLocked = false
                controlsVisible = true
            }
            sheetState.hasOpenSheet -> {
                sheetState = sheetState.requestDismiss(animate = true)
            }
            else -> leavePlayer()
        }
    }

    Box(Modifier.fillMaxSize()) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .playerSheetBackgroundHidden(sheetState.hasOpenSheet)
    ) {
        PlayerSurfaceHost(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(PLAYER_SURFACE_Z_INDEX),
            playerEngine = viewModel.playerManager.getEngine(),
            playerState = playerState,
            surfaceState = PlayerSurfaceHostState(
                playerReady = playerReady,
                playbackActive = playbackActive,
                shellMode = PlayerShellMode.MOBILE,
                playbackProfile = if (isLivePlayback) PlaybackProfile.LIVE else PlaybackProfile.VOD,
                frameRateMatchingMode = FrameRateMatchingMode.entries.firstOrNull {
                    it.name == settings.frameRateMatchingMode
                } ?: FrameRateMatchingMode.AUTO,
                useSystemCaptionStyle = settings.defaultSubtitleLanguage == "system",
                captionTextSizeSp = settings.subtitleSize.toFloat(),
                captionForegroundColor = settings.subtitleColor.toInt(),
                captionBackgroundColor = settings.subtitleBackground.toInt()
            ),
            onSurfaceBoundsChanged = { bounds ->
                (activity as? com.idealplayer.app.MainActivity)?.updatePipSourceRect(bounds)
            },
            placeholder = {
                CircularProgressIndicator(
                    color = IdealPlayerColors.Primary,
                    modifier = Modifier.size(40.dp).align(Alignment.Center)
                )
            }
        )

        // Keep mobile gestures above AndroidView/SurfaceView player implementations so the video
        // surface cannot consume the first tap that should reveal controls. Playback chrome and
        // the lock overlay are composed after this layer and therefore remain the topmost targets.
        val toggleControlsLabel = stringResource(
            if (controlsVisible) R.string.player_hide_controls else R.string.player_show_controls
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .zIndex(PLAYER_GESTURE_Z_INDEX)
                // pointerInput alone is invisible to TalkBack and switch access.
                .semantics {
                    contentDescription = toggleControlsLabel
                    role = Role.Button
                    onClick(label = toggleControlsLabel) {
                        controlsVisible = !controlsVisible
                        true
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { if (!isDragging) controlsVisible = !controlsVisible },
                        onDoubleTap = { offset ->
                            if (isDragging) return@detectTapGestures
                            val screenWidth = size.width
                            if (offset.x < screenWidth / 3) viewModel.seekBackward()
                            else if (offset.x > screenWidth * 2 / 3) viewModel.seekForward()
                            else viewModel.togglePlayPause()
                            controlsVisible = true
                        }
                    )
                }
                .pointerInput(maxVolume) {
                    detectDragGestures(
                        onDragStart = { offset: androidx.compose.ui.geometry.Offset ->
                            dragType = MobilePlayerGesturePolicy.targetFor(
                                startX = offset.x,
                                width = size.width.toFloat()
                            )
                            isDragging = true
                            showDragIndicator = true
                            dragValue = when (dragType) {
                                MobilePlayerGestureTarget.BRIGHTNESS -> {
                                    val lp = activity?.window?.attributes
                                    // Negative means "use the system setting", so start from that.
                                    lp?.screenBrightness?.takeIf { it >= 0f }
                                        ?: MobilePlayerGesturePolicy.systemBrightnessFraction(
                                            android.provider.Settings.System.getInt(
                                                context.contentResolver,
                                                android.provider.Settings.System.SCREEN_BRIGHTNESS,
                                                -1
                                            )
                                        )
                                }
                                else -> audioManager.getStreamVolume(
                                    android.media.AudioManager.STREAM_MUSIC
                                ).toFloat() / maxVolume.toFloat()
                            }
                            dragContinuousValue = dragValue
                            lastAppliedVolume = audioManager.getStreamVolume(
                                android.media.AudioManager.STREAM_MUSIC
                            )
                        },
                        onDragEnd = {
                            isDragging = false
                            dragType = null
                        },
                        onDragCancel = {
                            isDragging = false
                            dragType = null
                        },
                        onDrag = { _: androidx.compose.ui.input.pointer.PointerInputChange,
                                   dragAmount: androidx.compose.ui.geometry.Offset ->
                            when (dragType) {
                                MobilePlayerGestureTarget.BRIGHTNESS -> {
                                    val win = activity?.window ?: return@detectDragGestures
                                    val lp = win.attributes
                                    val baseBrightness = lp.screenBrightness
                                        .takeIf { it >= 0f }
                                        ?: dragContinuousValue
                                            .takeIf { it > 0f }
                                        ?: 0.5f
                                    val newBrightness = MobilePlayerGesturePolicy.adjustedFraction(
                                        currentFraction = baseBrightness,
                                        dragDeltaY = dragAmount.y,
                                        height = size.height.toFloat(),
                                        minimum = 0.01f
                                    )
                                    lp.screenBrightness = newBrightness
                                    win.attributes = lp
                                    dragValue = newBrightness
                                    dragContinuousValue = newBrightness
                                }
                                MobilePlayerGestureTarget.VOLUME -> {
                                    val newVolumeFraction = MobilePlayerGesturePolicy.adjustedFraction(
                                        currentFraction = dragContinuousValue,
                                        dragDeltaY = dragAmount.y,
                                        height = size.height.toFloat()
                                    )
                                    val newVolume = (newVolumeFraction * maxVolume.toFloat())
                                        .roundToInt()
                                        .coerceIn(0, maxVolume)
                                    if (newVolume != lastAppliedVolume) {
                                        audioManager.setStreamVolume(
                                            android.media.AudioManager.STREAM_MUSIC,
                                            newVolume,
                                            0
                                        )
                                        lastAppliedVolume = newVolume
                                    }
                                    dragContinuousValue = newVolumeFraction
                                    dragValue = newVolumeFraction
                                }
                                null -> Unit
                            }
                        }
                    )
                }
        )

        // Buffering indicator
        if (showBufferingOverlay) {
            CircularProgressIndicator(
                color = IdealPlayerColors.Primary,
                modifier = Modifier.size(48.dp).align(Alignment.Center)
            )
        }

        // ─── Brightness / Volume drag indicator ─────────────────────────────────
        if (showDragIndicator && dragType != null) {
            LaunchedEffect(isDragging) {
                if (!isDragging) {
                    delay(1500)
                    showDragIndicator = false
                }
            }
            val isLeft = dragType == MobilePlayerGestureTarget.BRIGHTNESS
            Box(
                modifier = Modifier
                    .align(if (isLeft) Alignment.CenterStart else Alignment.CenterEnd)
                    .padding(horizontal = 32.dp)
                    .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (isLeft) Icons.Filled.Brightness6 else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = "${(dragValue * 100).toInt()}%",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge
                    )
                    LinearProgressIndicator(
                        progress = { dragValue },
                        modifier = Modifier.width(60.dp).height(3.dp),
                        color = IdealPlayerColors.Primary,
                        trackColor = Color.White.copy(alpha = 0.25f)
                    )
                }
            }
        }

        // ─── Sleep Timer badge (top-right, always visible when active) ──────────
        if (sleepTimerState.isActive) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = 72.dp, top = 8.dp)
                    .clickable { openSheet(PlayerModalSheet.SLEEP_TIMER, null) },
                shape = RoundedCornerShape(8.dp),
                color = if (sleepTimerState.isLastMinute)
                    Color(0xFFFFB300).copy(alpha = 0.92f)
                else
                    Color.Black.copy(alpha = 0.6f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        Icons.Filled.Bedtime,
                        contentDescription = stringResource(R.string.player_sleep_timer),
                        tint = if (sleepTimerState.isLastMinute) Color.Black else Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = sleepTimerState.remainingFormatted,
                        color = if (sleepTimerState.isLastMinute) Color.Black else Color.White,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }

        // Error state — with StreamRetryManager auto-retry countdown
        val showPlaybackError =
            (playerState.playbackState == PlaybackState.ERROR || !liveChannelSwitch.errorMessage.isNullOrBlank()) &&
                !isChannelSwitching
        val canOpenChannelsFromError = isLivePlayback && session.availableChannels.isNotEmpty()
        if (showPlaybackError) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.75f)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 360.dp)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (retryState.isRetrying) {
                        // Auto-retry in progress
                        CircularProgressIndicator(
                            color = IdealPlayerColors.Primary,
                            modifier = Modifier.size(36.dp),
                            strokeWidth = 3.dp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = retryState.userMessage,
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        if (retryState.nextRetryInSeconds > 0) {
                            Text(
                                text = "${retryState.nextRetryInSeconds}s",
                                color = IdealPlayerColors.Primary,
                                style = MaterialTheme.typography.headlineMedium
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.retryCurrent(manual = true)
                                },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = Color.White
                                ),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.4f))
                            ) {
                                Text(stringResource(R.string.player_retry_now))
                            }
                            if (canOpenChannelsFromError) {
                                OutlinedButton(
                                    onClick = { openSheet(PlayerModalSheet.CHANNELS, null) },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f))
                                ) {
                                    Text(stringResource(R.string.player_open_channel_list))
                                }
                            }
                        }
                    } else {
                        // Manual retry controls
                        Icon(
                            Icons.Filled.Error,
                            contentDescription = null,
                            tint = IdealPlayerColors.Error,
                            modifier = Modifier.size(44.dp)
                        )
                        val failureText = if (!liveChannelSwitch.errorMessage.isNullOrBlank()) {
                            playbackFailureText(liveChannelSwitch.failure, liveChannelSwitch.targetTitle)
                        } else {
                            playbackFailureText(playerState.displayFailure())
                        }
                        val displayError = retryState.userMessage.ifBlank { failureText }
                        Text(
                            text = displayError,
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.retryCurrent(manual = true)
                                },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                            ) {
                                Text(stringResource(R.string.retry))
                            }
                            if (canOpenChannelsFromError) {
                                OutlinedButton(
                                    onClick = { openSheet(PlayerModalSheet.CHANNELS, null) },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f))
                                ) {
                                    Text(stringResource(R.string.player_open_channel_list))
                                }
                            }
                        }
                    }
                }
            }
        }



        AnimatedVisibility(
            visible = showSwitchingOverlay,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(220)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.82f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = IdealPlayerColors.Primary, modifier = Modifier.size(40.dp))
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.player_switching_channel),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White
                    )
                    if (liveChannelSwitch.targetTitle.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = liveChannelSwitch.targetTitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showUpNext,
            enter = fadeIn(tween(200)) + slideInVertically(tween(200)) { it / 3 },
            exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(horizontal = 16.dp, vertical = 96.dp)
        ) {
            val nextEpisode = session.nextEpisode
            if (nextEpisode != null) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color.Black.copy(alpha = 0.72f),
                    tonalElevation = 6.dp
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 320.dp)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.up_next),
                            style = MaterialTheme.typography.labelMedium,
                            color = IdealPlayerColors.Primary
                        )
                        Text(
                            text = episodeLabel(nextEpisode),
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    controlsVisible = false
                                    viewModel.playNextEpisode()
                                },
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = IdealPlayerColors.Primary,
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(Icons.Filled.SkipNext, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.next_episode),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    upNextDismissedForId = nextEpisode.id
                                    viewModel.cancelAutoPlayNext()
                                },
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f))
                            ) {
                                Text(stringResource(R.string.cancel), maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }

        // A2 touch overlay — Mobile and Tablet share behavior but use native Figma geometry.
        AnimatedVisibility(
            visible = controlsVisible && !isPipMode &&
                (!isChannelSwitching || isLivePlayback),
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(300))
        ) {
            val overlayPlayerState = rawPlayerState.value
            val displayedPosition = if (isScrubbing || pendingSeekPosition != null) {
                scrubPosition
            } else {
                overlayPlayerState.currentPosition
            }.coerceIn(0L, overlayPlayerState.duration.coerceAtLeast(0L))

            A2TouchPlaybackOverlay(
                title = displayTitle,
                subtitle = overlaySubtitle,
                isLivePlayback = isLivePlayback,
                isSeriesPlayback = isSeriesPlayback,
                playerState = overlayPlayerState,
                seekBackwardSeconds = (settings.seekBackwardMs / 1_000L).coerceAtLeast(1L),
                seekForwardSeconds = (settings.seekForwardMs / 1_000L).coerceAtLeast(1L),
                currentEpgProgram = currentEpgProgram,
                nextEpgProgram = nextEpgProgram,
                positionMillis = displayedPosition,
                previousContentEnabled = when {
                    isLivePlayback -> previousLiveChannel != null
                    isSeriesPlayback -> session.previousEpisode != null
                    else -> false
                },
                nextContentEnabled = when {
                    isLivePlayback -> nextLiveChannel != null
                    isSeriesPlayback -> session.nextEpisode != null
                    else -> false
                },
                onBack = leavePlayer,
                onToggleFullscreen = onToggleFullscreen,
                isFullscreen = isFullscreen,
                onPreviousContent = {
                    when {
                        isLivePlayback -> viewModel.playPreviousChannel()
                        isSeriesPlayback -> viewModel.playPreviousEpisode()
                    }
                },
                onSeekBackward = { viewModel.seekBackward() },
                onPlayPause = { viewModel.togglePlayPause() },
                onSeekForward = { viewModel.seekForward() },
                onNextContent = {
                    when {
                        isLivePlayback -> viewModel.playNextChannel()
                        isSeriesPlayback -> viewModel.playNextEpisode()
                    }
                },
                onScrub = { target ->
                    isScrubbing = true
                    pendingSeekPosition = null
                    scrubPosition = target.coerceIn(0L, playerState.duration)
                },
                onScrubFinished = {
                    if (isScrubbing) {
                        val target = scrubPosition.coerceIn(0L, playerState.duration)
                        isScrubbing = false
                        pendingSeekPosition = target
                        viewModel.seekTo(target)
                    }
                },
                isCatchup = session.isCatchup,
                onGoLive = {
                    if (session.isCatchup) {
                        session.currentChannel?.let { viewModel.playChannel(it) }
                    } else if (playerState.duration > 0L && playerState.isSeekable) {
                        viewModel.seekTo(playerState.duration)
                    } else {
                        viewModel.retryCurrent(manual = true)
                    }
                },
                onOpenAudio = { openSheet(PlayerModalSheet.SETTINGS, "audio") },
                onOpenSubtitles = { openSheet(PlayerModalSheet.SETTINGS, "subtitle") },
                onOpenQuality = { openSheet(PlayerModalSheet.SETTINGS, "quality") },
                onOpenAspectRatio = { openSheet(PlayerModalSheet.SETTINGS, "aspect") },
                onOpenSpeed = { openSheet(PlayerModalSheet.SETTINGS, "speed") },
                onOpenOptions = { openSheet(PlayerModalSheet.SETTINGS, null) },
                hasAvailableChannels = session.availableChannels.isNotEmpty(),
                onOpenChannels = { openSheet(PlayerModalSheet.CHANNELS, null) },
                hasSeasonEpisodes = session.seasonEpisodes.isNotEmpty(),
                onOpenEpisodes = { openSheet(PlayerModalSheet.EPISODES, null) },
                hasLastChannel = isLivePlayback && session.lastWatchedChannel != null,
                onLastChannel = {
                    viewModel.playLastChannel()
                },
                showOrientationToggle = isPhoneDevice,
                isLandscape = isCurrentlyLandscape,
                onToggleOrientation = {
                    orientationOverride = MobilePlayerOrientationPolicy.toggle(
                        currentOverride = orientationOverride,
                        isCurrentlyLandscape = isCurrentlyLandscape
                    )
                },
                onLock = {
                    isScreenLocked = true
                    controlsVisible = false
                }
            )
        }

    }

    // ─── Screen Lock Overlay ────────────────────────────────────────────────────
    // Sits above all content, blocks all touches when active
    if (isScreenLocked) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Transparent),
            contentAlignment = Alignment.TopEnd
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                event.changes.forEach { it.consume() }
                            }
                        }
                    }
            )

            // Persistent unlock button — only interactive element
            Surface(
                shape = RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp),
                color = Color.Black.copy(alpha = 0.6f),
                modifier = Modifier.padding(top = 0.dp, end = 16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clickable(role = Role.Button) { isScreenLocked = false; controlsVisible = true }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.LockOpen,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.player_unlock_screen),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
    // ─── Mutually exclusive modal bottom sheets ──────────────────────────────────
    when (sheetState.activeSheet) {
        PlayerModalSheet.SLEEP_TIMER -> {
            PlayerBottomSheet(
                title = stringResource(R.string.player_sleep_timer),
                onDismissRequest = { sheetState = sheetState.onActiveSheetDismissed() },
                tonalElevation = 8.dp,
                dismissRequested = sheetState.isDismissing
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 32.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.Bedtime, contentDescription = null, tint = IdealPlayerColors.Primary)
                        Text(
                            stringResource(R.string.player_sleep_timer),
                            style = MaterialTheme.typography.titleMedium,
                            color = IdealPlayerColors.TextPrimary
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    viewModel.sleepTimer.availableOptions.forEach { minutes ->
                        val isSelected = sleepTimerState.isActive && sleepTimerState.selectedMinutes == minutes
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isSelected) IdealPlayerColors.SurfaceSelected
                                    else Color.Transparent
                                )
                                .clickable {
                                    viewModel.setSleepTimer(minutes)
                                    sheetState = sheetState.requestDismiss(animate = true)
                                }
                                .padding(horizontal = 12.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                pluralStringResource(R.plurals.player_minutes, minutes, minutes),
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (isSelected) IdealPlayerColors.Secondary else IdealPlayerColors.TextPrimary
                            )
                            if (isSelected) {
                                Text(
                                    sleepTimerState.remainingFormatted,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = IdealPlayerColors.Secondary
                                )
                            }
                        }
                    }
                    if (sleepTimerState.isActive) {
                        Spacer(Modifier.height(8.dp))
                        HorizontalDivider(color = IdealPlayerColors.DividerColor)
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    viewModel.cancelSleepTimer()
                                    sheetState = sheetState.requestDismiss(animate = true)
                                }
                                .padding(horizontal = 12.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Filled.TimerOff, contentDescription = null, tint = IdealPlayerColors.Error, modifier = Modifier.size(20.dp))
                            Text(
                                stringResource(R.string.player_cancel_sleep_timer),
                                style = MaterialTheme.typography.bodyLarge,
                                color = IdealPlayerColors.Error
                            )
                        }
                    }
                }
            }
        }

        PlayerModalSheet.CHANNELS -> {
            ChannelSwitchSheet(
                channels = session.availableChannels,
                currentChannelId = liveChannelSwitch.targetChannelId ?: session.currentChannel?.id ?: contentId,
                epgPrograms = channelListEpgPrograms,
                dismissRequested = sheetState.isDismissing,
                onDismiss = { sheetState = sheetState.onActiveSheetDismissed() },
                onChannelSelected = { channel ->
                    sheetState = sheetState.requestDismiss(animate = false)
                    controlsVisible = false
                    viewModel.playChannel(channel)
                }
            )
        }

        PlayerModalSheet.SETTINGS -> {
            PlayerSettingsSheet(
                playerState = playerState,
                diagnostics = diagnostics,
                initialSection = sheetState.settingsInitialSection,
                isLivePlayback = isLivePlayback,
                sleepTimerRemaining = sleepTimerState.remainingFormatted.takeIf {
                    sleepTimerState.isActive
                },
                dismissRequested = sheetState.isDismissing,
                onDismiss = { sheetState = sheetState.onActiveSheetDismissed() },
                onOpenChannels = { openSheet(PlayerModalSheet.CHANNELS, null) },
                onOpenSleepTimer = { openSheet(PlayerModalSheet.SLEEP_TIMER, null) },
                onLockScreen = {
                    sheetState = sheetState.requestDismiss(animate = false)
                    isScreenLocked = true
                    controlsVisible = false
                },
                onSetAspectRatio = { viewModel.setAspectRatio(it) },
                onSetSpeed = { viewModel.setSpeed(it) },
                onSetQualityMode = { viewModel.setVideoQualityMode(it) },
                onSelectVideoTrack = { viewModel.selectVideoTrack(it) },
                onSelectAudio = { viewModel.selectAudio(it) },
                onSelectSubtitle = { viewModel.selectSubtitle(it) },
                onDisableSubtitles = { viewModel.disableSubtitles() },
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
                    Toast.makeText(context, diagnosticsCopiedMessage, Toast.LENGTH_SHORT).show()
                }
            )
        }

        PlayerModalSheet.EPISODES -> {
            if (session.seasonEpisodes.isNotEmpty()) {
                val currentEpisodeId = session.currentEpisode?.id ?: contentId
                PlayerBottomSheet(
                    title = stringResource(R.string.episodes),
                    onDismissRequest = { sheetState = sheetState.onActiveSheetDismissed() },
                    tonalElevation = 8.dp,
                    dismissRequested = sheetState.isDismissing
                ) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .padding(horizontal = 20.dp)
                            .padding(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(
                            items = session.seasonEpisodes,
                            key = { it.id }
                        ) { episode ->
                            val isCurrent = episode.id == currentEpisodeId
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        sheetState = sheetState.requestDismiss(animate = false)
                                        controlsVisible = false
                                        viewModel.selectEpisode(episode)
                                    },
                                shape = RoundedCornerShape(12.dp),
                                color = if (isCurrent) {
                                    IdealPlayerColors.Primary.copy(alpha = 0.18f)
                                } else {
                                    IdealPlayerColors.CardBackground
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (isCurrent) IdealPlayerColors.Primary else IdealPlayerColors.CardBorder
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = episodeLabel(episode),
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = if (isCurrent) IdealPlayerColors.Primary else IdealPlayerColors.TextPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (episode.durationMinutes > 0) {
                                            Text(
                                                text = com.idealplayer.app.ui.components.runtimeLabel(episode.durationMinutes),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = IdealPlayerColors.TextSecondary
                                            )
                                        }
                                    }
                                    if (isCurrent) {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = null,
                                            tint = IdealPlayerColors.Primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        null -> Unit
    }
    }
}

private const val PLAYER_SURFACE_Z_INDEX = -2f
private const val PLAYER_GESTURE_Z_INDEX = -1f

/**
 * A2 touch player chrome shared by Mobile and Tablet. Playback state and commands stay owned by
 * [PlayerViewModel]; this composable only maps the approved Figma geometry to callbacks.
 */
@Composable
private fun A2TouchPlaybackOverlay(
    title: String,
    subtitle: String,
    isLivePlayback: Boolean,
    isSeriesPlayback: Boolean,
    playerState: PlayerState,
    seekBackwardSeconds: Long,
    seekForwardSeconds: Long,
    currentEpgProgram: com.idealplayer.app.data.parser.EpgProgram?,
    nextEpgProgram: com.idealplayer.app.data.parser.EpgProgram?,
    positionMillis: Long,
    previousContentEnabled: Boolean,
    nextContentEnabled: Boolean,
    onBack: () -> Unit,
    onPreviousContent: () -> Unit,
    onSeekBackward: () -> Unit,
    onPlayPause: () -> Unit,
    onSeekForward: () -> Unit,
    onNextContent: () -> Unit,
    onScrub: (Long) -> Unit,
    onScrubFinished: () -> Unit,
    isCatchup: Boolean,
    onGoLive: () -> Unit,
    onOpenAudio: () -> Unit,
    onOpenSubtitles: () -> Unit,
    onOpenQuality: () -> Unit,
    onOpenAspectRatio: () -> Unit,
    onOpenSpeed: () -> Unit,
    onOpenOptions: () -> Unit,
    hasAvailableChannels: Boolean = false,
    onOpenChannels: () -> Unit = {},
    hasSeasonEpisodes: Boolean = false,
    onOpenEpisodes: () -> Unit = {},
    hasLastChannel: Boolean = false,
    onLastChannel: () -> Unit = {},
    showOrientationToggle: Boolean = false,
    isLandscape: Boolean = false,
    onToggleOrientation: () -> Unit = {},
    onToggleFullscreen: (() -> Unit)? = null,
    isFullscreen: Boolean = false,
    onLock: () -> Unit
) {
    val dimens = LocalIdealPlayerDimens.current

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        IdealPlayerColors.Background.copy(alpha = 0.94f),
                        Color.Transparent,
                        Color.Transparent,
                        IdealPlayerColors.Background.copy(alpha = 0.98f)
                    )
                )
            )
    ) {
        val isTablet = maxWidth >= 600.dp
        val useExpandedTransportLayout = MobilePlayerLayoutPolicy.usesExpandedTransport(
            maxWidth.value
        )
        val showTopBarChannelList = MobilePlayerLayoutPolicy.showsTopBarChannelListAction(
            widthDp = maxWidth.value,
            isLandscape = isLandscape,
            isLivePlayback = isLivePlayback,
            hasAvailableChannels = hasAvailableChannels
        )
        val showTopBarOptions = MobilePlayerLayoutPolicy.showsTopBarOptionsAction(
            widthDp = maxWidth.value
        )
        val edgePadding = if (isTablet) 32.dp else 16.dp

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = edgePadding, end = edgePadding, top = if (isTablet) 16.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            A2IconButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.player_back),
                onClick = onBack,
                variant = A2ActionVariant.Ghost,
                size = 48.dp,
                iconSize = if (isTablet) 32.dp else 28.dp
            )
            Spacer(Modifier.width(if (isTablet) 12.dp else 4.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = IdealPlayerColors.TextPrimary,
                    style = if (isTablet) MaterialTheme.typography.headlineSmall else
                        MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        color = if (isLivePlayback) IdealPlayerColors.Primary else IdealPlayerColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (isLivePlayback && hasLastChannel) {
                A2IconButton(
                    icon = Icons.Filled.History,
                    contentDescription = stringResource(R.string.player_last_channel_description),
                    onClick = onLastChannel,
                    variant = A2ActionVariant.Ghost,
                    size = 48.dp,
                    iconSize = if (isTablet) 28.dp else 24.dp
                )
            }
            if (showTopBarChannelList) {
                A2IconButton(
                    icon = Icons.AutoMirrored.Filled.List,
                    contentDescription = stringResource(R.string.channel_list),
                    onClick = onOpenChannels,
                    variant = A2ActionVariant.Ghost,
                    size = 48.dp,
                    iconSize = if (isTablet) 28.dp else 24.dp
                )
            }
            if (showOrientationToggle) {
                A2IconButton(
                    icon = Icons.Filled.ScreenRotation,
                    contentDescription = stringResource(
                        if (isLandscape) R.string.player_rotate_portrait else R.string.player_rotate_landscape
                    ),
                    onClick = onToggleOrientation,
                    variant = A2ActionVariant.Ghost,
                    size = 48.dp,
                    iconSize = 24.dp
                )
            }
            if (onToggleFullscreen != null) {
                A2IconButton(
                    icon = if (isFullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                    contentDescription = stringResource(
                        if (isFullscreen) R.string.player_fullscreen_exit else R.string.player_fullscreen_enter
                    ),
                    onClick = onToggleFullscreen,
                    variant = A2ActionVariant.Ghost,
                    size = 48.dp,
                    iconSize = 28.dp
                )
            }
            if (showTopBarOptions) {
                A2IconButton(
                    icon = Icons.Filled.Tune,
                    contentDescription = stringResource(R.string.player_options),
                    onClick = onOpenOptions,
                    variant = A2ActionVariant.Ghost,
                    size = 48.dp,
                    iconSize = if (isTablet) 28.dp else 24.dp
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    if (isTablet) Color.Transparent else IdealPlayerColors.Background.copy(alpha = 0.96f)
                )
                .navigationBarsPadding()
                .padding(
                    horizontal = edgePadding,
                    vertical = if (isTablet) 20.dp else 12.dp
                ),
            verticalArrangement = Arrangement.spacedBy(if (isTablet) 16.dp else 8.dp)
        ) {
            if (isLivePlayback && currentEpgProgram != null) {
                EpgMiniStrip(
                    currentProgram = currentEpgProgram,
                    nextProgram = nextEpgProgram
                )
            }

            val mediaDuration = playerState.duration.coerceAtLeast(0L)
            val epgDuration = currentEpgProgram?.durationMs?.coerceAtLeast(0L) ?: 0L
            val timelineDuration = mediaDuration.takeIf { it > 0L } ?: epgDuration
            val timelinePosition = if (mediaDuration > 0L) {
                positionMillis.coerceIn(0L, mediaDuration)
            } else {
                currentEpgProgram?.let { program ->
                    (System.currentTimeMillis() - program.startTime).coerceIn(0L, epgDuration)
                } ?: 0L
            }
            val canScrub = mediaDuration > 0L && playerState.isSeekable

            if (timelineDuration > 0L) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(A2Spacing.sm)
                ) {
                    A2TouchPlayerTimeline(
                        positionMillis = timelinePosition,
                        durationMillis = timelineDuration,
                        bufferedPositionMillis = playerState.bufferedPosition,
                        enabled = canScrub,
                        tablet = isTablet,
                        onScrub = onScrub,
                        onScrubFinished = onScrubFinished,
                        modifier = Modifier.weight(1f)
                    )
                    if (isCatchup || (isLivePlayback && canScrub)) {
                        A2CompactPlayerAction(
                            icon = Icons.Filled.KeyboardDoubleArrowRight,
                            label = stringResource(R.string.player_go_live),
                            onClick = onGoLive,
                            tablet = isTablet
                        )
                    }
                }
            }

            if (useExpandedTransportLayout) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    A2TouchTransportRow(
                        isLivePlayback = isLivePlayback,
                        isSeriesPlayback = isSeriesPlayback,
                        isPlaying = playerState.isPlaying,
                        seekable = playerState.isSeekable,
                        previousContentEnabled = previousContentEnabled,
                        nextContentEnabled = nextContentEnabled,
                        seekBackwardSeconds = seekBackwardSeconds,
                        seekForwardSeconds = seekForwardSeconds,
                        onPreviousContent = onPreviousContent,
                        onSeekBackward = onSeekBackward,
                        onPlayPause = onPlayPause,
                        onSeekForward = onSeekForward,
                        onNextContent = onNextContent
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(A2Spacing.sm)) {
                        if (isSeriesPlayback && hasSeasonEpisodes) {
                            A2PlayerControlButton(
                                Icons.AutoMirrored.Filled.List,
                                stringResource(R.string.episodes),
                                onOpenEpisodes
                            )
                        }
                        A2PlayerControlButton(
                            Icons.Filled.Audiotrack,
                            stringResource(R.string.setting_audio_track),
                            onOpenAudio
                        )
                        A2PlayerControlButton(
                            Icons.Filled.Subtitles,
                            stringResource(R.string.setting_subtitles),
                            onOpenSubtitles
                        )
                        A2PlayerControlButton(
                            Icons.Filled.HighQuality,
                            stringResource(R.string.setting_video_quality),
                            onOpenQuality
                        )
                        A2PlayerControlButton(
                            Icons.Filled.AspectRatio,
                            stringResource(R.string.setting_display_mode),
                            onOpenAspectRatio
                        )
                        A2PlayerControlButton(
                            Icons.Filled.Speed,
                            stringResource(R.string.setting_playback_speed),
                            onOpenSpeed
                        )
                        A2PlayerControlButton(
                            Icons.Filled.Lock,
                            stringResource(R.string.player_lock_screen),
                            onLock
                        )
                    }
                }
            } else {
                A2TouchTransportRow(
                    isLivePlayback = isLivePlayback,
                    isSeriesPlayback = isSeriesPlayback,
                    isPlaying = playerState.isPlaying,
                    seekable = playerState.isSeekable,
                    previousContentEnabled = previousContentEnabled,
                    nextContentEnabled = nextContentEnabled,
                    seekBackwardSeconds = seekBackwardSeconds,
                    seekForwardSeconds = seekForwardSeconds,
                    onPreviousContent = onPreviousContent,
                    onSeekBackward = onSeekBackward,
                    onPlayPause = onPlayPause,
                    onSeekForward = onSeekForward,
                    onNextContent = onNextContent,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(
                        A2Spacing.sm,
                        Alignment.CenterHorizontally
                    )
                ) {
                    if (isSeriesPlayback && hasSeasonEpisodes) {
                        A2PlayerControlButton(
                            Icons.AutoMirrored.Filled.List,
                            stringResource(R.string.episodes),
                            onOpenEpisodes
                        )
                    }
                    A2PlayerControlButton(
                        Icons.Filled.Audiotrack,
                        stringResource(R.string.setting_audio_track),
                        onOpenAudio
                    )
                    A2PlayerControlButton(
                        Icons.Filled.Subtitles,
                        stringResource(R.string.setting_subtitles),
                        onOpenSubtitles
                    )
                    A2PlayerControlButton(
                        Icons.Filled.HighQuality,
                        stringResource(R.string.setting_video_quality),
                        onOpenQuality
                    )
                    A2PlayerControlButton(
                        Icons.Filled.Tune,
                        stringResource(R.string.player_options),
                        onOpenOptions
                    )
                }
            }
        }
    }
}

@Composable
private fun A2TouchTransportRow(
    isLivePlayback: Boolean,
    isSeriesPlayback: Boolean,
    isPlaying: Boolean,
    seekable: Boolean,
    previousContentEnabled: Boolean,
    nextContentEnabled: Boolean,
    seekBackwardSeconds: Long,
    seekForwardSeconds: Long,
    onPreviousContent: () -> Unit,
    onSeekBackward: () -> Unit,
    onPlayPause: () -> Unit,
    onSeekForward: () -> Unit,
    onNextContent: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(A2Spacing.sm, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        A2PlayerControlButton(
            icon = Icons.Filled.SkipPrevious,
            contentDescription = stringResource(
                if (isLivePlayback) R.string.previous_channel else R.string.previous_episode
            ),
            onClick = onPreviousContent,
            enabled = previousContentEnabled && (isLivePlayback || isSeriesPlayback)
        )
        A2PlayerControlButton(
            icon = Icons.Filled.Replay10,
            contentDescription = pluralStringResource(R.plurals.seek_backward_short, seekBackwardSeconds.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt(), seekBackwardSeconds),
            onClick = onSeekBackward,
            enabled = seekable
        )
        A2PlayerControlButton(
            icon = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
            contentDescription = stringResource(
                if (isPlaying) R.string.action_pause else R.string.action_play
            ),
            onClick = onPlayPause,
            stateDescription = stringResource(
                if (isPlaying) R.string.player_playing_feedback else R.string.player_paused_feedback
            )
        )
        A2PlayerControlButton(
            icon = Icons.Filled.Forward10,
            contentDescription = pluralStringResource(R.plurals.seek_forward_short, seekForwardSeconds.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt(), seekForwardSeconds),
            onClick = onSeekForward,
            enabled = seekable
        )
        A2PlayerControlButton(
            icon = Icons.Filled.SkipNext,
            contentDescription = stringResource(
                if (isLivePlayback) R.string.next_channel else R.string.next_episode
            ),
            onClick = onNextContent,
            enabled = nextContentEnabled && (isLivePlayback || isSeriesPlayback)
        )
    }
}

@Composable
private fun A2TouchPlayerTimeline(
    positionMillis: Long,
    durationMillis: Long,
    bufferedPositionMillis: Long,
    enabled: Boolean,
    tablet: Boolean,
    onScrub: (Long) -> Unit,
    onScrubFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val safeDuration = durationMillis.coerceAtLeast(1L)
    val safePosition = positionMillis.coerceIn(0L, safeDuration)
    val playedFraction = (safePosition.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    val bufferedFraction = (bufferedPositionMillis.toFloat() / safeDuration.toFloat())
        .coerceIn(playedFraction, 1f)
    val trackHeight = if (tablet) 6.dp else 4.dp
    val touchHeight = if (tablet) 34.dp else 28.dp

    Column(
        // At least the usual height; the time labels below the bar need more at large font sizes.
        modifier = modifier.heightIn(min = if (tablet) 64.dp else 48.dp),
        verticalArrangement = Arrangement.Center
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(touchHeight),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(trackHeight)
                    .clip(A2Shape.full)
                    .background(IdealPlayerColors.CardBorder)
            )
            if (bufferedFraction > 0f) {
                Box(
                    Modifier
                        .width(maxWidth * bufferedFraction)
                        .height(trackHeight)
                        .clip(A2Shape.full)
                        .background(IdealPlayerColors.TextTertiary.copy(alpha = 0.38f))
                )
            }
            if (playedFraction > 0f) {
                Box(
                    Modifier
                        .width(maxWidth * playedFraction)
                        .height(trackHeight)
                        .clip(A2Shape.full)
                        .background(IdealPlayerColors.Primary)
                )
                Box(
                    Modifier
                        .offset(x = (maxWidth - 4.dp) * playedFraction)
                        .width(4.dp)
                        .height(trackHeight)
                        .background(IdealPlayerColors.TextPrimary)
                )
            }
            Slider(
                value = playedFraction,
                onValueChange = { fraction ->
                    onScrub((safeDuration * fraction.coerceIn(0f, 1f)).toLong())
                },
                onValueChangeFinished = onScrubFinished,
                enabled = enabled,
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = Color.Transparent,
                    activeTrackColor = Color.Transparent,
                    inactiveTrackColor = Color.Transparent,
                    disabledThumbColor = Color.Transparent,
                    disabledActiveTrackColor = Color.Transparent,
                    disabledInactiveTrackColor = Color.Transparent
                ),
                modifier = Modifier.fillMaxSize()
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                StringUtils.formatDuration(safePosition),
                style = MaterialTheme.typography.bodySmall,
                color = IdealPlayerColors.TextSecondary
            )
            Text(
                StringUtils.formatDuration(safeDuration),
                style = MaterialTheme.typography.bodySmall,
                color = IdealPlayerColors.TextSecondary
            )
        }
    }
}

@Composable
private fun A2CompactPlayerAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tablet: Boolean
) {
    Surface(
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .clickable(onClick = onClick),
        shape = A2Shape.medium,
        color = IdealPlayerColors.SurfaceElevated,
        border = BorderStroke(1.dp, IdealPlayerColors.CardBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (tablet) 16.dp else 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(if (tablet) 8.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = IdealPlayerColors.TextPrimary,
                modifier = Modifier.size(if (tablet) 28.dp else 20.dp)
            )
            Text(
                text = label,
                color = IdealPlayerColors.TextPrimary,
                style = if (tablet) MaterialTheme.typography.labelLarge else
                    MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
        }
    }
}

// ─── EPG Mini Strip ─────────────────────────────────────────────────────────────
@Composable
fun EpgMiniStrip(
    currentProgram: com.idealplayer.app.data.parser.EpgProgram?,
    nextProgram: com.idealplayer.app.data.parser.EpgProgram?
) {
    currentProgram ?: return
    val nowMs = System.currentTimeMillis()
    val progress = ((nowMs - currentProgram.startTime).toFloat() /
        (currentProgram.endTime - currentProgram.startTime).toFloat())
        .coerceIn(0f, 1f)
    val timeFmt = rememberClockTimeFormat()
    val startFmt = remember(currentProgram.startTime) { timeFmt.format(java.util.Date(currentProgram.startTime)) }
    val endFmt = remember(currentProgram.endTime) { timeFmt.format(java.util.Date(currentProgram.endTime)) }

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = IdealPlayerColors.Primary.copy(alpha = 0.85f),
                modifier = Modifier.padding(end = 6.dp)
            ) {
                Text(stringResource(R.string.player_content_live), style = MaterialTheme.typography.labelSmall, color = Color.White,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
            }
            Text(text = currentProgram.title, style = MaterialTheme.typography.labelMedium,
                color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(text = "$startFmt – $endFmt", style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.6f))
        }
        Spacer(Modifier.height(3.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(2.dp).clip(RoundedCornerShape(1.dp)),
            color = IdealPlayerColors.Primary,
            trackColor = Color.White.copy(alpha = 0.2f)
        )
        nextProgram?.let { next ->
            Spacer(Modifier.height(2.dp))
            Text(text = stringResource(R.string.player_next_program, next.title), style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.5f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ChannelSwitchEpgDetails(
    epgProgram: com.idealplayer.app.data.parser.EpgProgram?,
    primaryColor: Color,
    showProgress: Boolean
) {
    when {
        epgProgram != null -> {
            val progress = epgProgram.progressFraction
            val progressPercent = (progress * 100f).roundToInt().coerceIn(0, 100)
            val timeFormatter = rememberClockTimeFormat()
            val startTime = remember(epgProgram.startTime) {
                timeFormatter.format(java.util.Date(epgProgram.startTime))
            }
            val endTime = remember(epgProgram.endTime) {
                timeFormatter.format(java.util.Date(epgProgram.endTime))
            }

            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = stringResource(R.string.epg_current_program_format, epgProgram.title),
                style = MaterialTheme.typography.bodySmall,
                color = primaryColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(
                    R.string.epg_progress_percent_format,
                    startTime,
                    endTime,
                    progressPercent
                ),
                style = MaterialTheme.typography.labelSmall,
                color = primaryColor.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (showProgress) {
                Spacer(modifier = Modifier.height(5.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth(0.72f)
                        .height(2.dp)
                        .clip(RoundedCornerShape(1.dp)),
                    color = IdealPlayerColors.Primary,
                    trackColor = Color.White.copy(alpha = 0.14f)
                )
            }
        }

        else -> {
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.epg_no_data),
                style = MaterialTheme.typography.bodySmall,
                color = primaryColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// Player Settings Bottom Sheet
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

@Composable
private fun playerAspectRatioLabel(mode: AspectRatioMode): String = stringResource(
    when (mode) {
        AspectRatioMode.AUTO -> R.string.player_aspect_auto
        AspectRatioMode.FIT -> R.string.player_aspect_fit
        AspectRatioMode.FILL -> R.string.player_aspect_fill
        AspectRatioMode.ZOOM -> R.string.player_aspect_zoom
        AspectRatioMode.STRETCH -> R.string.player_aspect_stretch
        AspectRatioMode.ORIGINAL -> R.string.player_aspect_original
        AspectRatioMode.FORCE_16_9 -> R.string.player_aspect_16_9
        AspectRatioMode.FORCE_4_3 -> R.string.player_aspect_4_3
    }
)

@Composable
private fun playerQualityModeLabel(mode: VideoQualityMode): String = stringResource(
    when (mode) {
        VideoQualityMode.AUTO -> R.string.player_quality_auto
        VideoQualityMode.BEST -> R.string.player_quality_best
        VideoQualityMode.BALANCED -> R.string.player_quality_balanced
        VideoQualityMode.DATA_SAVER -> R.string.player_quality_data_saver
    }
)

@Composable
private fun playerPlaybackStateLabel(state: PlaybackState): String = stringResource(
    when (state) {
        PlaybackState.IDLE -> R.string.player_state_idle
        PlaybackState.BUFFERING -> R.string.player_state_buffering
        PlaybackState.PLAYING -> R.string.player_state_playing
        PlaybackState.PAUSED -> R.string.player_state_paused
        PlaybackState.ENDED -> R.string.player_state_ended
        PlaybackState.ERROR -> R.string.player_state_error
        PlaybackState.STOPPED -> R.string.player_state_stopped
    }
)

@OptIn(ExperimentalComposeUiApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerSettingsSheet(
    playerState: PlayerState,
    diagnostics: PlaybackDiagnostics,
    initialSection: String?,
    isLivePlayback: Boolean,
    sleepTimerRemaining: String?,
    onDismiss: () -> Unit,
    onOpenChannels: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onLockScreen: () -> Unit,
    onSetAspectRatio: (AspectRatioMode) -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetQualityMode: (VideoQualityMode) -> Unit,
    onSelectVideoTrack: (Int) -> Unit,
    onSelectAudio: (Int) -> Unit,
    onSelectSubtitle: (Int) -> Unit,
    onDisableSubtitles: () -> Unit,
    onCopyDiagnostics: () -> Unit,
    dismissRequested: Boolean = false
) {
    var activeSection by remember(initialSection) { mutableStateOf(initialSection) }


    PlayerBottomSheet(
        title = stringResource(R.string.nav_settings),
        onDismissRequest = onDismiss,
        dismissRequested = dismissRequested
    ) {
        PlayerSettingsContent(
            playerState = playerState,
            diagnostics = diagnostics,
            isLivePlayback = isLivePlayback,
            sleepTimerRemaining = sleepTimerRemaining,
            activeSection = activeSection,
            onSectionChange = { activeSection = it },
            onOpenChannels = onOpenChannels,
            onOpenSleepTimer = onOpenSleepTimer,
            onLockScreen = onLockScreen,
            onSetAspectRatio = onSetAspectRatio,
            onSetSpeed = onSetSpeed,
            onSetQualityMode = onSetQualityMode,
            onSelectVideoTrack = onSelectVideoTrack,
            onSelectAudio = onSelectAudio,
            onSelectSubtitle = onSelectSubtitle,
            onDisableSubtitles = onDisableSubtitles,
            onCopyDiagnostics = onCopyDiagnostics
        )
    }
}

@Composable
internal fun PlayerSettingsContent(
    playerState: PlayerState,
    diagnostics: PlaybackDiagnostics,
    isLivePlayback: Boolean,
    sleepTimerRemaining: String?,
    activeSection: String?,
    onSectionChange: (String?) -> Unit,
    onOpenChannels: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onLockScreen: () -> Unit,
    onSetAspectRatio: (AspectRatioMode) -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetQualityMode: (VideoQualityMode) -> Unit,
    onSelectVideoTrack: (Int) -> Unit,
    onSelectAudio: (Int) -> Unit,
    onSelectSubtitle: (Int) -> Unit,
    onDisableSubtitles: () -> Unit,
    onCopyDiagnostics: () -> Unit
) {
        val formattedAudioTracks = rememberFormattedTracks(
            tracks = playerState.audioTracks,
            kind = TrackKind.AUDIO
        )
        val formattedSubtitleTracks = rememberFormattedTracks(
            tracks = playerState.subtitleTracks,
            kind = TrackKind.SUBTITLE
        )
        LazyColumn(modifier = Modifier.fillMaxWidth()
            .fillMaxHeight(if (LocalConfiguration.current.screenHeightDp < 480) 1f else 0.7f)
            .testTag("player-settings-list")) {
          item {
            Text(stringResource(R.string.nav_settings), style = MaterialTheme.typography.headlineSmall, color = IdealPlayerColors.TextPrimary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
          }
            if (activeSection == null) {
                // Main settings menu
                    // Display Mode
                    item {
                        SettingsMenuItem(
                            icon = Icons.Filled.AspectRatio,
                            title = stringResource(R.string.setting_display_mode),
                            subtitle = playerAspectRatioLabel(playerState.aspectRatioMode),
                            onClick = { onSectionChange("aspect") }
                        )
                    }

                    // Video Quality
                    item {
                        SettingsMenuItem(
                            icon = Icons.Filled.HighQuality,
                            title = stringResource(R.string.setting_video_quality),
                            subtitle = if (playerState.availableQualities.isNotEmpty())
                                playerQualityModeLabel(playerState.videoQualityMode)
                            else stringResource(R.string.player_not_available),
                            onClick = { onSectionChange("quality") }
                        )
                    }

                    // Playback Speed
                    item {
                        SettingsMenuItem(
                            icon = Icons.Filled.Speed,
                            title = stringResource(R.string.setting_playback_speed),
                            subtitle = "${playerState.playbackSpeed}x",
                            onClick = { onSectionChange("speed") }
                        )
                    }

                    // Audio Track
                    if (formattedAudioTracks.isNotEmpty()) {
                        item {
                            val selectedAudio = formattedAudioTracks.find { it.track.isSelected }
                            SettingsMenuItem(
                                icon = Icons.Filled.Audiotrack,
                                title = stringResource(R.string.setting_audio_track),
                                subtitle = selectedAudio?.title
                                    ?: stringResource(R.string.player_default_track),
                                onClick = { onSectionChange("audio") }
                            )
                        }
                    }

                    // Subtitle Track
                    item {
                        val selectedSub = formattedSubtitleTracks.find { it.track.isSelected }
                        SettingsMenuItem(
                            icon = Icons.Filled.Subtitles,
                            title = stringResource(R.string.setting_subtitles),
                            subtitle = selectedSub?.title
                                ?: stringResource(R.string.player_subtitles_off),
                            onClick = { onSectionChange("subtitle") }
                        )
                    }

                    if (isLivePlayback) {
                        item {
                            SettingsMenuItem(
                                icon = Icons.AutoMirrored.Filled.List,
                                title = stringResource(R.string.channel_list),
                                subtitle = stringResource(R.string.channels),
                                onClick = onOpenChannels
                            )
                        }
                    }

                    item {
                        SettingsMenuItem(
                            icon = Icons.Filled.Bedtime,
                            title = stringResource(R.string.player_sleep_timer),
                            subtitle = sleepTimerRemaining
                                ?: stringResource(R.string.player_not_active),
                            onClick = onOpenSleepTimer
                        )
                    }

                    item {
                        SettingsMenuItem(
                            icon = Icons.Filled.Lock,
                            title = stringResource(R.string.player_lock_screen),
                            subtitle = stringResource(R.string.player_lock_screen_description),
                            onClick = onLockScreen
                        )
                    }

                    // Stream Info
                    item {
                        SettingsMenuItem(
                            icon = Icons.Filled.Info,
                            title = stringResource(R.string.setting_stream_info),
                            subtitle = if (playerState.currentVideoResolution.isNotBlank()) playerState.currentVideoResolution else "—",
                            onClick = { onSectionChange("info") }
                        )
                    }
            } else {
                // Section back button
              item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    var isBackFocused by remember { mutableStateOf(false) }
                    IconButton(
                        onClick = { onSectionChange(null) },
                        modifier = Modifier
                            .onFocusChanged { isBackFocused = it.isFocused }
                            .focusable()
                            .background(
                                if (isBackFocused) IdealPlayerColors.SurfaceFocus else Color.Transparent,
                                CircleShape
                            )
                            .border(
                                if (isBackFocused) LocalIdealPlayerDimens.current.focusBorderWidth else 0.dp,
                                if (isBackFocused) IdealPlayerColors.FocusBorder else Color.Transparent,
                                CircleShape
                            )
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.player_back),
                            tint = IdealPlayerColors.TextPrimary
                        )
                    }
                    Text(
                        when (activeSection) {
                            "aspect" -> stringResource(R.string.setting_display_mode)
                            "quality" -> stringResource(R.string.setting_video_quality)
                            "speed" -> stringResource(R.string.setting_playback_speed)
                            "audio" -> stringResource(R.string.setting_audio_track)
                            "subtitle" -> stringResource(R.string.setting_subtitles)
                            "info" -> stringResource(R.string.setting_stream_info)
                            else -> ""
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = IdealPlayerColors.TextPrimary
                    )
                }

                HorizontalDivider(color = IdealPlayerColors.DividerColor)
              }
                    when (activeSection) {
                        "aspect" -> {
                            items(AspectRatioMode.entries.toList()) { mode ->
                                SettingsOptionItem(
                                    label = playerAspectRatioLabel(mode),
                                    isSelected = playerState.aspectRatioMode == mode,
                                    onClick = { onSetAspectRatio(mode); onSectionChange(null) }
                                )
                            }
                        }
                        "quality" -> {
                            // Quality modes
                            items(VideoQualityMode.entries.toList()) { mode ->
                                SettingsOptionItem(
                                    label = playerQualityModeLabel(mode),
                                    isSelected = playerState.videoQualityMode == mode,
                                    onClick = { onSetQualityMode(mode); onSectionChange(null) }
                                )
                            }
                            // Specific resolutions
                            if (playerState.availableQualities.isNotEmpty()) {
                                item {
                                    HorizontalDivider(color = IdealPlayerColors.DividerColor, modifier = Modifier.padding(vertical = 8.dp))
                                    Text(stringResource(R.string.player_available_resolutions), style = MaterialTheme.typography.labelMedium,
                                        color = IdealPlayerColors.TextTertiary,
                                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                                }
                                items(playerState.availableQualities, key = { "quality-track:${it.index}" }) { q ->
                                    SettingsOptionItem(
                                        label = q.label,
                                        subtitle = if (q.bitrate > 0) "${q.bitrate / 1000} kbps" else null,
                                        isSelected = q.isSelected,
                                        onClick = { onSelectVideoTrack(q.index); onSectionChange(null) }
                                    )
                                }
                            }
                        }
                        "speed" -> {
                            items(listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)) { speed ->
                                SettingsOptionItem(
                                    label = "${speed}x",
                                    isSelected = playerState.playbackSpeed == speed,
                                    onClick = { onSetSpeed(speed); onSectionChange(null) }
                                )
                            }
                        }
                        "audio" -> {
                            items(formattedAudioTracks, key = { "audio-track:${it.track.index}" }) { item ->
                                SettingsOptionItem(
                                    label = item.title,
                                    subtitle = item.subtitle,
                                    isSelected = item.track.isSelected,
                                    onClick = { onSelectAudio(item.track.index); onSectionChange(null) }
                                )
                            }
                        }
                        "subtitle" -> {
                            item {
                                SettingsOptionItem(
                                    label = stringResource(R.string.player_subtitles_off),
                                    isSelected = playerState.selectedSubtitleTrack == -1,
                                    onClick = { onDisableSubtitles(); onSectionChange(null) }
                                )
                            }
                            items(formattedSubtitleTracks, key = { "subtitle-track:${it.track.index}" }) { item ->
                                SettingsOptionItem(
                                    label = item.title,
                                    subtitle = item.subtitle,
                                    isSelected = item.track.isSelected,
                                    onClick = { onSelectSubtitle(item.track.index); onSectionChange(null) }
                                )
                            }
                        }
                        "info" -> {
                            item {
                                Column(modifier = Modifier.padding(20.dp)) {
                                    StreamInfoRow(
                                        stringResource(R.string.player_info_resolution),
                                        videoResolutionBadge(
                                            playerState.videoWidth,
                                            playerState.videoHeight
                                        ).ifBlank { playerState.currentVideoResolution.ifBlank { "—" } }
                                    )
                                    StreamInfoRow(stringResource(R.string.player_info_engine), diagnostics.engineName)
                                    StreamInfoRow(
                                        stringResource(R.string.player_info_playback),
                                        playerPlaybackStateLabel(playerState.playbackState)
                                    )
                                    StreamInfoRow(
                                        stringResource(R.string.player_info_confirmed),
                                        stringResource(
                                            if (playerState.isPlaybackConfirmed) R.string.yes else R.string.no
                                        )
                                    )
                                    StreamInfoRow(stringResource(R.string.player_info_bitrate), playerState.currentVideoBitrate.ifBlank { "—" })
                                    StreamInfoRow(stringResource(R.string.player_info_codec), playerState.currentVideoCodec.ifBlank { "—" })
                                    StreamInfoRow(stringResource(R.string.player_info_fps), playerState.currentVideoFps.ifBlank { "—" })
                                    StreamInfoRow(
                                        stringResource(R.string.player_info_network_speed),
                                        formatNetworkSpeed(playerState.networkSpeedKbps).ifBlank { "—" }
                                    )
                                    StreamInfoRow(stringResource(R.string.player_info_video_size), if (playerState.videoWidth > 0) "${playerState.videoWidth}x${playerState.videoHeight}" else "—")
                                    StreamInfoRow(
                                        stringResource(R.string.player_info_adaptive),
                                        stringResource(if (playerState.isAdaptiveStream) R.string.yes else R.string.no)
                                    )
                                    StreamInfoRow(stringResource(R.string.setting_display_mode), playerAspectRatioLabel(playerState.aspectRatioMode))
                                    StreamInfoRow(stringResource(R.string.setting_video_quality), playerQualityModeLabel(playerState.videoQualityMode))
                                    StreamInfoRow(stringResource(R.string.setting_playback_speed), "${playerState.playbackSpeed}x")
                                    StreamInfoRow(
                                        stringResource(R.string.player_info_buffer),
                                        "${(playerState.bufferedPosition - playerState.currentPosition).coerceAtLeast(0L)} ms"
                                    )
                                    StreamInfoRow(stringResource(R.string.player_info_source), "${diagnostics.streamProtocol}:${diagnostics.streamHost}")
                                    StreamInfoRow(
                                        stringResource(R.string.player_info_request_headers),
                                        diagnostics.requestHeaderNames.sorted().joinToString().ifBlank {
                                            stringResource(R.string.player_none)
                                        }
                                    )
                                    StreamInfoRow(
                                        stringResource(R.string.player_info_recovery),
                                        when {
                                            diagnostics.recovery.isRecovering -> stringResource(R.string.player_recovery_in_progress)
                                            diagnostics.recovery.automaticFallbackUsed -> stringResource(R.string.player_recovery_vlc_used)
                                            else -> stringResource(R.string.player_recovery_not_used)
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Button(
                                        onClick = onCopyDiagnostics,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Filled.ContentCopy, contentDescription = null)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(stringResource(R.string.copy_playback_diagnostics))
                                    }
                                }
                            }
                        }
                    }
            }
        }
    }

@Composable
private fun SettingsMenuItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val shape = A2Shape.medium

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = A2Spacing.sm, vertical = 2.dp)
            .defaultMinSize(minHeight = 48.dp)
            .clip(shape)
            .background(if (isFocused) IdealPlayerColors.SurfaceFocus else Color.Transparent)
            .border(
                width = if (isFocused) LocalIdealPlayerDimens.current.focusBorderWidth else 0.dp,
                color = if (isFocused) IdealPlayerColors.FocusBorder else Color.Transparent,
                shape = shape
            )
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (isFocused) IdealPlayerColors.Primary else IdealPlayerColors.TextSecondary,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = IdealPlayerColors.TextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = IdealPlayerColors.TextSecondary)
        }
        Icon(
            Icons.Filled.ChevronRight,
            contentDescription = null,
            tint = IdealPlayerColors.TextTertiary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun SettingsOptionItem(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    subtitle: String? = null
) {
    var isFocused by remember { mutableStateOf(false) }
    val shape = A2Shape.medium

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = A2Spacing.sm, vertical = 2.dp)
            .defaultMinSize(minHeight = 48.dp)
            .clip(shape)
            .background(
                when {
                    isFocused -> IdealPlayerColors.SurfaceFocus
                    isSelected -> IdealPlayerColors.SurfaceSelected
                    else -> Color.Transparent
                }
            )
            .border(
                width = when {
                    isFocused -> LocalIdealPlayerDimens.current.focusBorderWidth
                    isSelected -> 2.dp
                    else -> 0.dp
                },
                color = when {
                    isFocused -> IdealPlayerColors.FocusBorder
                    isSelected -> IdealPlayerColors.SelectedBorder
                    else -> Color.Transparent
                },
                shape = shape
            )
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .semantics { selected = isSelected }
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isSelected) IdealPlayerColors.Secondary else IdealPlayerColors.TextPrimary
            )
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = IdealPlayerColors.TextSecondary)
            }
        }
        if (isSelected) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                tint = IdealPlayerColors.Secondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun StreamInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = IdealPlayerColors.TextTertiary)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = IdealPlayerColors.TextPrimary)
    }
}

@Composable
private fun PlayerControlButton(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    size: Dp = 36.dp,
    isPrimary: Boolean = false,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val bgColor = when {
        isPrimary -> IdealPlayerColors.Primary
        isFocused -> Color.White.copy(alpha = 0.2f)
        else -> Color.Transparent
    }
    val borderMod = if (isFocused && !isPrimary) Modifier.border(2.dp, IdealPlayerColors.FocusBorder, CircleShape) else Modifier

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(CircleShape)
            .background(bgColor)
            .then(borderMod)
            .clickable(onClick = onClick)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .padding(if (isPrimary) 12.dp else 8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(size)
        )
        if (label != null) {
            Spacer(modifier = Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White)
        }
    }
}

private fun episodeLabel(episode: Episode): String {
    return buildString {
        append("S${episode.seasonNumber}E${episode.episodeNumber}")
        if (episode.name.isNotBlank()) {
            append(" • ")
            append(episode.name)
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun ChannelSwitchSheet(
    channels: List<Channel>,
    currentChannelId: Long,
    epgPrograms: Map<Long, com.idealplayer.app.data.parser.EpgProgram>,
    onDismiss: () -> Unit,
    onChannelSelected: (Channel) -> Unit,
    dismissRequested: Boolean = false
) {

    PlayerBottomSheet(
        title = stringResource(R.string.channel_list),
        onDismissRequest = onDismiss,
        dismissRequested = dismissRequested
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.78f)
        ) {
            Text(
                text = stringResource(R.string.channel_list),
                style = MaterialTheme.typography.headlineSmall,
                color = IdealPlayerColors.TextPrimary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
            )
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(channels, key = { it.id }) { channel ->
                    val isCurrent = channel.id == currentChannelId
                    val epgProgram = epgPrograms[channel.id]
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isCurrent) {
                            IdealPlayerColors.SurfaceSelected
                        } else {
                            IdealPlayerColors.SurfaceVariant
                        },
                        border = BorderStroke(
                            width = if (isCurrent) 1.dp else 0.dp,
                            color = if (isCurrent) IdealPlayerColors.SelectedBorder else Color.Transparent
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isCurrent) { onChannelSelected(channel) }
                            .alpha(if (!isCurrent) 1f else 0.72f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = channel.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = IdealPlayerColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                ChannelSwitchEpgDetails(
                                    epgProgram = epgProgram,
                                    primaryColor = IdealPlayerColors.TextTertiary,
                                    showProgress = true
                                )
                            }
                            if (isCurrent) {
                                Text(
                                    text = stringResource(R.string.now_playing),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = IdealPlayerColors.Secondary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    tint = IdealPlayerColors.Secondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
