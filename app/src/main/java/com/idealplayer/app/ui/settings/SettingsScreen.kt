package com.idealplayer.app.ui.settings

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.os.LocaleListCompat
import androidx.appcompat.app.AppCompatDelegate
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.idealplayer.app.BuildConfig
import com.idealplayer.app.R
import com.idealplayer.app.core.datastore.AppSettings
import com.idealplayer.app.core.designsystem.theme.IdealPlayerColors
import com.idealplayer.app.core.designsystem.theme.LocalIdealPlayerDimens
import com.idealplayer.app.core.designsystem.theme.A2Shape
import com.idealplayer.app.core.designsystem.theme.A2Spacing
import com.idealplayer.app.core.model.CatalogSyncFailure
import com.idealplayer.app.core.model.CatalogSyncProgress
import com.idealplayer.app.ui.catalog.catalogSyncErrorRes

import com.idealplayer.app.core.player.AspectRatioMode
import com.idealplayer.app.core.player.LiveLatencyMode
import com.idealplayer.app.core.player.LiveStreamFormat
import com.idealplayer.app.core.player.VideoQualityMode
import com.idealplayer.app.core.catchup.CatchupTimeMode
import com.idealplayer.app.ui.components.*
import com.idealplayer.app.ui.components.a2.A2ActionButton
import com.idealplayer.app.ui.components.a2.A2ActionVariant
import com.idealplayer.app.ui.components.a2.A2BooleanSettingRow
import com.idealplayer.app.ui.components.a2.A2DialogShell
import com.idealplayer.app.ui.components.a2.A2Dialog
import com.idealplayer.app.ui.navigation.Routes
import kotlinx.coroutines.flow.*

internal const val ACCOUNT_REFRESH_MAX_AGE_MS = 15 * 60_000L

data class CatalogRefreshUiState(
    val isRefreshing: Boolean = false,
    val progress: CatalogSyncProgress? = null,
    val failed: Boolean = false,
    val failure: CatalogSyncFailure? = null,
    /** The refresh worked, but films or series kept their previous content. */
    val isPartial: Boolean = false
)

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// ViewModel
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// Screen entry point
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

@Composable
fun SettingsScreen(
    isTv: Boolean,
    onNavigate: (String) -> Unit,
    onBackToOnboarding: () -> Unit,
    onPlaylistDeleted: () -> Unit = onBackToOnboarding,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    var isDrawerExpanded by remember { mutableStateOf(false) }

    if (isTv) {
        IdealPlayerDrawer(
            isExpanded = isDrawerExpanded,
            selectedRoute = Routes.SETTINGS,
            isTv = true,
            onToggle = { isDrawerExpanded = !isDrawerExpanded },
            onNavigate = { route ->
                if (route == "exit") onBackToOnboarding()
                else onNavigate(route)
            }
        ) {
            SettingsContent(
                settings = settings,
                viewModel = viewModel,
                isTv = true,
                onBackToOnboarding = onBackToOnboarding,
                onPlaylistDeleted = onPlaylistDeleted
            )
        }
    } else {
        SettingsContent(
            settings = settings,
            viewModel = viewModel,
            isTv = false,
            onBackToOnboarding = onBackToOnboarding,
            onPlaylistDeleted = onPlaylistDeleted
        )
    }
}

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// Language helpers
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

private data class LanguageOption(val code: String, val labelResId: Int)

private val appLanguages = listOf(
    LanguageOption("system", R.string.language_system),
    LanguageOption("tr", R.string.language_turkish),
    LanguageOption("en", R.string.language_english)
)

@Composable
private fun langLabel(code: String, options: List<LanguageOption>): String {
    val resId = options.find { it.code == code }?.labelResId ?: return code
    return stringResource(resId)
}

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// Main content
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

@Composable
private fun SettingsContent(
    settings: AppSettings,
    viewModel: SettingsViewModel,
    isTv: Boolean,
    onBackToOnboarding: () -> Unit,
    onPlaylistDeleted: () -> Unit
) {
    val dimens = LocalIdealPlayerDimens.current
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val activePlaylist by viewModel.activePlaylist.collectAsStateWithLifecycle()
    val catalogRefresh by viewModel.catalogRefresh.collectAsStateWithLifecycle()
    val providerAccount by viewModel.providerAccount.collectAsStateWithLifecycle()
    val accountRefreshFailed by viewModel.accountRefreshFailed.collectAsStateWithLifecycle()
    val categoryEditorType by viewModel.categoryEditorType.collectAsStateWithLifecycle()
    val categoryEditorEntries by viewModel.categoryEditorEntries.collectAsStateWithLifecycle()
    val categoryEditorFocusRequester = remember { FocusRequester() }
    var wasCategoryEditorVisible by remember { mutableStateOf(false) }
    var showExitDialog by remember { mutableStateOf(false) }
    val parentalGate: ParentalGateViewModel = hiltViewModel()
    val isDeletingPlaylist by viewModel.isDeletingPlaylist.collectAsStateWithLifecycle()
    var showClearHistoryDialog by remember { mutableStateOf(false) }
    var selectedTvGroup by rememberSaveable { mutableStateOf(TvSettingsGroup.PLAYER) }
    val initialFocusRequester = remember { FocusRequester() }
    val clearHistoryFocusRequester = remember { FocusRequester() }
    val exitPlaylistFocusRequester = remember { FocusRequester() }
    val clearDialogCancelFocusRequester = remember { FocusRequester() }
    val exitDialogCancelFocusRequester = remember { FocusRequester() }
    var hasRequestedInitialFocus by remember { mutableStateOf(false) }
    var wasClearHistoryDialogVisible by remember { mutableStateOf(false) }
    var wasExitDialogVisible by remember { mutableStateOf(false) }

    LaunchedEffect(isTv, selectedTvGroup) {
        if (isTv) {
            scrollState.scrollTo(0)
        }
    }

    LaunchedEffect(isTv) {
        if (isTv && !hasRequestedInitialFocus) {
            withFrameNanos { }
            runCatching { initialFocusRequester.requestFocus() }
            hasRequestedInitialFocus = true
        }
    }

    LaunchedEffect(isTv, showClearHistoryDialog) {
        if (!isTv) return@LaunchedEffect
        when {
            showClearHistoryDialog -> {
                wasClearHistoryDialogVisible = true
                withFrameNanos { }
                runCatching { clearDialogCancelFocusRequester.requestFocus() }
            }

            wasClearHistoryDialogVisible -> {
                withFrameNanos { }
                runCatching { clearHistoryFocusRequester.requestFocus() }
                wasClearHistoryDialogVisible = false
            }
        }
    }

    LaunchedEffect(isTv, showExitDialog) {
        if (!isTv) return@LaunchedEffect
        when {
            showExitDialog -> {
                wasExitDialogVisible = true
                withFrameNanos { }
                runCatching { exitDialogCancelFocusRequester.requestFocus() }
            }

            wasExitDialogVisible -> {
                withFrameNanos { }
                runCatching { exitPlaylistFocusRequester.requestFocus() }
                wasExitDialogVisible = false
            }
        }
    }

    val showSection: (TvSettingsGroup) -> Boolean = { group -> !isTv || selectedTvGroup == group }

    Row(modifier = Modifier.fillMaxSize()) {
        if (isTv) {
            TvSettingsGroupRail(
                selectedGroup = selectedTvGroup,
                initialFocusRequester = initialFocusRequester,
                onSelectGroup = { selectedTvGroup = it }
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .then(if (!isTv) Modifier.statusBarsPadding().navigationBarsPadding() else Modifier)
                .verticalScroll(scrollState)
                .padding(horizontal = dimens.screenPadding, vertical = dimens.screenPadding)
                .then(if (isTv) Modifier.widthIn(max = 920.dp) else Modifier)
        ) {
            if (!isTv) {
                Text(stringResource(R.string.nav_settings), style = MaterialTheme.typography.headlineMedium, color = IdealPlayerColors.TextPrimary)
                Spacer(modifier = Modifier.height(20.dp))
            }


        // ══════════════════════════════════════════════
        // A) PLAYER
        // ══════════════════════════════════════════════
        if (showSection(TvSettingsGroup.PLAYER)) {
        SettingsSection(
            icon = Icons.Filled.PlayCircle,
            title = stringResource(R.string.settings_player),
            isTv = isTv
        ) {
            // Player Engine
            SettingsDropdown(
                label = stringResource(R.string.setting_player_engine),
                value = if (settings.playerEngine.uppercase() == "EXOPLAYER") "Media3 (ExoPlayer)" else "VLC Player",
                options = listOf("Media3 (ExoPlayer)", "VLC Player"),
                isTv = isTv,
                onSelect = { label ->
                    val engine = if (label.contains("ExoPlayer")) "EXOPLAYER" else "VLC"
                    viewModel.updatePlayerEngine(engine)
                }
            )

            // Display mode
            val displayModes = AspectRatioMode.entries.map { it.name to stringResource(aspectRatioModeLabelRes(it)) }
            SettingsDropdown(
                label = stringResource(R.string.setting_display_mode),
                value = stringResource(displayModeLabelRes(settings.defaultDisplayMode)),
                options = displayModes.map { it.second },
                isTv = isTv,
                onSelect = { label ->
                    val mode = displayModes.find { it.second == label }?.first ?: AspectRatioMode.FIT.name
                    viewModel.updateDisplayMode(mode)
                }
            )

            // Playback speed
            val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
            SettingsDropdown(
                label = stringResource(R.string.setting_playback_speed),
                value = "${settings.defaultPlaybackSpeed}x",
                options = speeds.map { "${it}x" },
                isTv = isTv,
                onSelect = { label ->
                    val speed = label.removeSuffix("x").toFloatOrNull() ?: 1f
                    viewModel.updateDefaultSpeed(speed)
                }
            )

            val seekStepOptions = SEEK_STEP_OPTIONS_MS.map { ms ->
                ms to stringResource(R.string.setting_seek_step_seconds, (ms / 1_000L).toInt())
            }
            val currentSeekForward = nearestSeekStepMs(settings.seekForwardMs)
            SettingsDropdown(
                label = stringResource(R.string.setting_seek_forward_step),
                value = seekStepOptions.first { it.first == currentSeekForward }.second,
                options = seekStepOptions.map { it.second },
                isTv = isTv,
                onSelect = { label ->
                    seekStepOptions.firstOrNull { it.second == label }?.first?.let(viewModel::updateSeekForward)
                }
            )

            val currentSeekBackward = nearestSeekStepMs(settings.seekBackwardMs)
            SettingsDropdown(
                label = stringResource(R.string.setting_seek_backward_step),
                value = seekStepOptions.first { it.first == currentSeekBackward }.second,
                options = seekStepOptions.map { it.second },
                isTv = isTv,
                onSelect = { label ->
                    seekStepOptions.firstOrNull { it.second == label }?.first?.let(viewModel::updateSeekBackward)
                }
            )

            SettingsSwitch(
                label = stringResource(R.string.settings_auto_resume),
                checked = settings.autoResumePlayback,
                isTv = isTv,
                onCheckedChange = { viewModel.updateAutoResume(it) }
            )
            SettingsSwitch(
                label = stringResource(R.string.settings_continue_watching),
                checked = settings.continueWatching,
                isTv = isTv,
                onCheckedChange = { viewModel.updateContinueWatching(it) }
            )
            if (isTv && settings.continueWatching) {
                SettingsSwitch(
                    label = stringResource(R.string.settings_watch_next),
                    checked = settings.watchNextEnabled,
                    isTv = isTv,
                    onCheckedChange = { viewModel.updateWatchNextEnabled(it) }
                )
            }
            SettingsSwitch(
                label = stringResource(R.string.settings_auto_play_next),
                checked = settings.autoPlayNextEpisode,
                isTv = isTv,
                onCheckedChange = { viewModel.updateAutoPlayNext(it) }
            )

            Spacer(modifier = Modifier.height(8.dp))

            SettingsActionButton(
                icon = Icons.Filled.Delete,
                label = stringResource(R.string.action_clear_watch_history),
                isDanger = true,
                isTv = isTv,
                focusRequester = if (isTv) clearHistoryFocusRequester else null,
                onClick = { showClearHistoryDialog = true }
            )
        }
        if (!isTv) Spacer(modifier = Modifier.height(16.dp))
        }

        // ══════════════════════════════════════════════
        // B) AUDIO & SUBTITLES
        // ══════════════════════════════════════════════
        if (showSection(TvSettingsGroup.AUDIO_SUBTITLES)) {
        SettingsSection(
            icon = Icons.Filled.Subtitles,
            title = stringResource(R.string.settings_audio_subtitle),
            isTv = isTv
        ) {
            val subtitleLangs = listOf("off", "tr", "en", "de", "fr", "ar", "system").map { code ->
                code to (trackLanguageLabelRes(code)?.let { stringResource(it) } ?: code)
            }
            SettingsDropdown(
                label = stringResource(R.string.setting_subtitles),
                value = trackLanguageLabelRes(settings.defaultSubtitleLanguage)?.let { stringResource(it) }
                    ?: settings.defaultSubtitleLanguage,
                options = subtitleLangs.map { it.second },
                isTv = isTv,
                onSelect = { label ->
                    val code = subtitleLangs.find { it.second == label }?.first ?: "off"
                    viewModel.updateSubtitleLang(code)
                }
            )

            val subtitleSizes = listOf(
                14 to stringResource(R.string.subtitle_size_small),
                18 to stringResource(R.string.subtitle_size_normal),
                24 to stringResource(R.string.subtitle_size_large),
                30 to stringResource(R.string.subtitle_size_extra_large)
            )
            val currentSubtitleSize = nearestSubtitleSize(settings.subtitleSize)
            SettingsDropdown(
                label = stringResource(R.string.setting_subtitle_size),
                value = subtitleSizes.first { it.first == currentSubtitleSize }.second,
                options = subtitleSizes.map { it.second },
                isTv = isTv,
                onSelect = { label ->
                    subtitleSizes.firstOrNull { it.second == label }?.first?.let(viewModel::updateSubtitleSize)
                }
            )

            val audioLangs = listOf("system", "tr", "en", "de", "fr", "ar").map { code ->
                code to (trackLanguageLabelRes(code)?.let { stringResource(it) } ?: code)
            }
            SettingsDropdown(
                label = stringResource(R.string.setting_audio_track),
                value = trackLanguageLabelRes(settings.defaultAudioLanguage)?.let { stringResource(it) }
                    ?: settings.defaultAudioLanguage,
                options = audioLangs.map { it.second },
                isTv = isTv,
                onSelect = { label ->
                    val code = audioLangs.find { it.second == label }?.first ?: "system"
                    viewModel.updateAudioLang(code)
                }
            )

            SettingsSwitch(
                label = stringResource(R.string.settings_auto_enable_subtitles),
                checked = settings.autoEnableSubtitles,
                isTv = isTv,
                onCheckedChange = { viewModel.updateAutoEnableSubtitles(it) }
            )
            SettingsSwitch(
                label = stringResource(R.string.settings_remember_track),
                checked = settings.rememberTrackPerContent,
                isTv = isTv,
                onCheckedChange = { viewModel.updateRememberTrack(it) }
            )
        }
        if (!isTv) Spacer(modifier = Modifier.height(16.dp))
        }

        // ══════════════════════════════════════════════
        // C) VIDEO QUALITY
        // ══════════════════════════════════════════════
        if (showSection(TvSettingsGroup.VIDEO_QUALITY)) {
        SettingsSection(
            icon = Icons.Filled.HighQuality,
            title = stringResource(R.string.settings_video_quality),
            isTv = isTv
        ) {
            val qualityModes = VideoQualityMode.entries.map { it.name to stringResource(videoQualityModeLabelRes(it)) }
            SettingsDropdown(
                label = stringResource(R.string.setting_video_quality),
                value = stringResource(videoQualityLabelRes(settings.videoQualityMode)),
                options = qualityModes.map { it.second },
                isTv = isTv,
                onSelect = { label ->
                    val mode = qualityModes.find { it.second == label }?.first ?: VideoQualityMode.AUTO.name
                    viewModel.updateQualityMode(mode)
                }
            )

            val frameRateModes = listOf(
                "AUTO" to stringResource(R.string.frame_rate_matching_auto),
                "OFF" to stringResource(R.string.frame_rate_matching_off),
                "ALWAYS" to stringResource(R.string.frame_rate_matching_always)
            )
            SettingsDropdown(
                label = stringResource(R.string.setting_frame_rate_matching),
                value = frameRateModes.firstOrNull {
                    it.first == settings.frameRateMatchingMode
                }?.second ?: frameRateModes.first().second,
                options = frameRateModes.map { it.second },
                isTv = isTv,
                onSelect = { label ->
                    val mode = frameRateModes.firstOrNull { it.second == label }?.first ?: "AUTO"
                    viewModel.updateFrameRateMatchingMode(mode)
                }
            )

            SettingsSwitch(
                label = stringResource(R.string.settings_prefer_hw_decoding),
                checked = settings.preferHwDecoding,
                isTv = isTv,
                onCheckedChange = { viewModel.updatePreferHw(it) }
            )
            SettingsSwitch(
                label = stringResource(R.string.settings_allow_quality_fallback),
                checked = settings.allowQualityFallback,
                isTv = isTv,
                onCheckedChange = { viewModel.updateAllowFallback(it) }
            )
            SettingsSwitch(
                label = stringResource(R.string.settings_auto_player_fallback),
                checked = settings.autoPlayerFallback,
                isTv = isTv,
                onCheckedChange = { viewModel.updateAutoPlayerFallback(it) }
            )
        }
        if (!isTv) Spacer(modifier = Modifier.height(16.dp))
        }

        // ══════════════════════════════════════════════
        // D) LIVE TV
        // ══════════════════════════════════════════════
        if (showSection(TvSettingsGroup.LIVE_TV)) {
        SettingsSection(
            icon = Icons.Filled.LiveTv,
            title = stringResource(R.string.settings_live_tv),
            isTv = isTv
        ) {
            val latencyModes = LiveLatencyMode.entries.map { it.name to stringResource(liveLatencyModeLabelRes(it)) }
            SettingsDropdown(
                label = stringResource(R.string.settings_live_latency),
                value = stringResource(liveLatencyLabelRes(settings.liveLatencyMode)),
                options = latencyModes.map { it.second },
                isTv = isTv,
                onSelect = { label ->
                    val mode = latencyModes.find { it.second == label }?.first ?: LiveLatencyMode.BALANCED.name
                    viewModel.updateLiveMode(mode)
                }
            )

            val streamFormats = LiveStreamFormat.entries.map { it.name to stringResource(liveStreamFormatLabelRes(it)) }
            SettingsDropdown(
                label = stringResource(R.string.settings_live_stream_format),
                value = stringResource(liveStreamFormatLabelRes(settings.preferredLiveStreamFormat)),
                options = streamFormats.map { it.second },
                isTv = isTv,
                onSelect = { label ->
                    val format = streamFormats.find { it.second == label }?.first ?: LiveStreamFormat.AUTO.name
                    viewModel.updateLiveStreamFormat(format)
                }
            )

            val catchupModes = listOf(
                CatchupTimeMode.UTC to stringResource(R.string.catchup_time_utc),
                CatchupTimeMode.SERVER to stringResource(R.string.catchup_time_server),
                CatchupTimeMode.MANUAL to stringResource(R.string.catchup_time_manual)
            )
            val catchupMode = CatchupTimeMode.from(settings.catchupTimeMode)
            SettingsDropdown(
                label = stringResource(R.string.setting_catchup_time),
                value = catchupModes.first { it.first == catchupMode }.second,
                options = catchupModes.map { it.second },
                isTv = isTv,
                onSelect = { label ->
                    catchupModes.firstOrNull { it.second == label }?.first?.let(viewModel::updateCatchupTimeMode)
                }
            )
            if (catchupMode == CatchupTimeMode.MANUAL) {
                val offsets = CATCHUP_OFFSET_CHOICES_MINUTES.map { it to formatUtcOffset(it) }
                SettingsDropdown(
                    label = stringResource(R.string.setting_catchup_offset),
                    value = formatUtcOffset(settings.catchupOffsetMinutes),
                    options = offsets.map { it.second },
                    isTv = isTv,
                    onSelect = { label ->
                        offsets.firstOrNull { it.second == label }?.first?.let(viewModel::updateCatchupOffsetMinutes)
                    }
                )
            }
            Text(
                stringResource(R.string.setting_catchup_time_description),
                style = MaterialTheme.typography.bodySmall,
                color = IdealPlayerColors.TextTertiary,
                modifier = Modifier.padding(horizontal = A2Spacing.sm, vertical = A2Spacing.xs)
            )

            SettingsSwitch(
                label = stringResource(R.string.settings_live_reconnect),
                checked = settings.liveReconnectOnFailure,
                isTv = isTv,
                onCheckedChange = { viewModel.updateLiveReconnect(it) }
            )
            SettingsSwitch(
                label = stringResource(R.string.settings_remember_channel),
                checked = settings.rememberLastChannel,
                isTv = isTv,
                onCheckedChange = { viewModel.updateRememberChannel(it) }
            )
            SettingsSwitch(
                label = stringResource(R.string.settings_start_fullscreen),
                checked = settings.startFullscreenLive,
                isTv = isTv,
                onCheckedChange = { viewModel.updateStartFullscreen(it) }
            )
        }
        if (!isTv) Spacer(modifier = Modifier.height(16.dp))
        }

        // ══════════════════════════════════════════════
        // CATEGORIES (hide / reorder)
        // ══════════════════════════════════════════════
        if (showSection(TvSettingsGroup.CATEGORIES)) {
        SettingsSection(
            icon = Icons.Filled.Category,
            title = stringResource(R.string.settings_categories_title),
            isTv = isTv
        ) {
            Text(
                stringResource(R.string.settings_categories_description),
                style = MaterialTheme.typography.bodySmall,
                color = IdealPlayerColors.TextTertiary,
                modifier = Modifier.padding(horizontal = A2Spacing.sm, vertical = A2Spacing.xs)
            )
            SettingsActionButton(
                icon = Icons.Filled.Reorder,
                label = stringResource(R.string.settings_categories_edit),
                isTv = isTv,
                focusRequester = if (isTv) categoryEditorFocusRequester else null,
                onClick = { viewModel.openCategoryEditor() }
            )
        }
        if (!isTv) Spacer(modifier = Modifier.height(16.dp))
        }

        // ══════════════════════════════════════════════
        // E) PARENTAL CONTROL
        // ══════════════════════════════════════════════
        if (showSection(TvSettingsGroup.PARENTAL)) {
        SettingsSection(
            icon = Icons.Filled.FamilyRestroom,
            title = stringResource(R.string.settings_parental_control),
            isTv = isTv
        ) {
            ParentalControlSection(
                isTv = isTv
            )
        }
        if (!isTv) Spacer(modifier = Modifier.height(16.dp))
        }

        // ══════════════════════════════════════════════
        // F) PLAYLIST / ACCOUNT
        // ══════════════════════════════════════════════
        if (showSection(TvSettingsGroup.PLAYLIST_ACCOUNT)) {
        SettingsSection(
            icon = Icons.AutoMirrored.Filled.PlaylistPlay,
            title = stringResource(R.string.settings_playlist_account),
            isTv = isTv
        ) {
            // Current playlist info
            activePlaylist?.let { playlist ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier.size(40.dp).clip(CircleShape)
                            .background(IdealPlayerColors.Primary.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.AccountCircle, contentDescription = null,
                            tint = IdealPlayerColors.Primary, modifier = Modifier.size(24.dp))
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(playlist.name, style = MaterialTheme.typography.bodyLarge, color = IdealPlayerColors.TextPrimary)
                        Text(
                            stringResource(
                                when (playlist.type) {
                                    com.idealplayer.app.core.model.PlaylistType.XTREAM_CODES -> R.string.a2_playlist_type_xtream
                                    com.idealplayer.app.core.model.PlaylistType.M3U_URL -> R.string.a2_playlist_type_m3u_url
                                    com.idealplayer.app.core.model.PlaylistType.M3U_FILE -> R.string.a2_playlist_type_local_file
                                }
                            ),
                            style = MaterialTheme.typography.bodySmall, color = IdealPlayerColors.TextTertiary
                        )
                    }
                }
                HorizontalDivider(color = IdealPlayerColors.DividerColor, modifier = Modifier.padding(vertical = 4.dp))
            }

            providerAccount?.let { account ->
                ProviderAccountPanel(account = account, refreshFailed = accountRefreshFailed)
                SettingsActionButton(
                    icon = Icons.Filled.ManageAccounts,
                    label = stringResource(R.string.account_refresh),
                    isTv = isTv,
                    onClick = { viewModel.refreshAccount() }
                )
                HorizontalDivider(color = IdealPlayerColors.DividerColor, modifier = Modifier.padding(vertical = 4.dp))
            }

            SettingsActionButton(
                icon = Icons.Filled.Refresh,
                label = stringResource(R.string.action_refresh_playlist),
                isTv = isTv,
                onClick = { viewModel.refreshPlaylist() }
            )

            if (catalogRefresh.failed) {
                Text(
                    text = stringResource(
                        catalogSyncErrorRes(
                            failure = catalogRefresh.failure ?: CatalogSyncFailure.UNKNOWN,
                            hasExistingContent = true
                        )
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = IdealPlayerColors.Error,
                    modifier = Modifier.padding(horizontal = A2Spacing.sm, vertical = A2Spacing.xs)
                )
            }

            if (catalogRefresh.isPartial) {
                Text(
                    text = stringResource(R.string.catalog_sync_partial),
                    style = MaterialTheme.typography.bodyMedium,
                    color = IdealPlayerColors.TextSecondary,
                    modifier = Modifier.padding(horizontal = A2Spacing.sm, vertical = A2Spacing.xs)
                )
            }

            SettingsActionButton(
                icon = Icons.Filled.SwapHoriz,
                label = stringResource(R.string.action_switch_playlist),
                isTv = isTv,
                onClick = onBackToOnboarding
            )

            SettingsSwitch(
                label = stringResource(R.string.open_last_playlist),
                checked = settings.openLastPlaylist,
                isTv = isTv,
                onCheckedChange = { viewModel.updateOpenLastPlaylist(it) }
            )

            Spacer(modifier = Modifier.height(8.dp))

            SettingsActionButton(
                icon = Icons.Filled.Delete,
                label = stringResource(R.string.settings_delete_playlist),
                isDanger = true,
                isTv = isTv,
                focusRequester = if (isTv) exitPlaylistFocusRequester else null,
                onClick = { parentalGate.run { showExitDialog = true } }
            )
        }
        if (!isTv) Spacer(modifier = Modifier.height(16.dp))
        }

        // ══════════════════════════════════════════════
        // G) APP / GENERAL
        // ══════════════════════════════════════════════
        if (showSection(TvSettingsGroup.GENERAL)) {
        SettingsSection(
            icon = Icons.Filled.Info,
            title = stringResource(R.string.settings_app_general),
            isTv = isTv
        ) {
            val localizedAppLangs = appLanguages.map { it.code to stringResource(it.labelResId) }
            SettingsDropdown(
                label = stringResource(R.string.settings_app_language),
                value = langLabel(settings.appLanguage, appLanguages),
                options = localizedAppLangs.map { it.second },
                isTv = isTv,
                onSelect = { label ->
                    val langCode = localizedAppLangs.find { it.second == label }?.first ?: "system"
                    viewModel.updateAppLanguage(langCode)
                    
                    val localeList = if (langCode == "system") {
                        LocaleListCompat.getEmptyLocaleList()
                    } else {
                        LocaleListCompat.forLanguageTags(langCode)
                    }
                    AppCompatDelegate.setApplicationLocales(localeList)
                }
            )
            Spacer(modifier = Modifier.height(8.dp))
            SettingsInfoRow(stringResource(R.string.app_version), "IdealPlayer v${BuildConfig.VERSION_NAME}")

            Spacer(modifier = Modifier.height(8.dp))
            AboutActions(isTv = isTv)

            Spacer(modifier = Modifier.height(8.dp))
            if (BuildConfig.TMDB_API_KEY.isNotBlank()) {
                Text(
                    stringResource(R.string.tmdb_attribution),
                    style = MaterialTheme.typography.bodySmall,
                    color = IdealPlayerColors.TextTertiary,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
            Text(stringResource(R.string.disclaimer), style = MaterialTheme.typography.labelSmall, color = IdealPlayerColors.TextTertiary)
            Text(stringResource(R.string.disclaimer_text),
                style = MaterialTheme.typography.bodySmall, color = IdealPlayerColors.TextTertiary,
                modifier = Modifier.padding(top = 2.dp))
        }
        }

        Spacer(modifier = Modifier.height(32.dp))
        }
    }

    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    // Delete playlist confirm dialog
    // ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
    ParentalGateDialog(parentalGate)
    if (isDeletingPlaylist) {
        A2Dialog(onDismissRequest = {}) {
            A2DialogShell(
                title = stringResource(R.string.settings_deleting_playlist),
                modifier = Modifier.padding(A2Spacing.md),
                content = {
                    Spacer(Modifier.height(A2Spacing.md))
                    CircularProgressIndicator(color = IdealPlayerColors.Primary)
                }
            )
        }
    }
    SettingsConfirmationDialog(
        visible = showExitDialog,
        title = stringResource(R.string.settings_delete_playlist),
        message = stringResource(R.string.settings_exit_playlist_confirm_message),
        confirmLabel = stringResource(R.string.settings_delete_playlist),
        dismissLabel = stringResource(R.string.cancel),
        dismissFocusRequester = exitDialogCancelFocusRequester,
        onDismiss = { showExitDialog = false },
        onConfirm = {
            showExitDialog = false
            viewModel.deleteActivePlaylist(onPlaylistDeleted)
        }
    )

    SettingsConfirmationDialog(
        visible = showClearHistoryDialog,
        title = stringResource(R.string.action_clear_watch_history),
        message = stringResource(R.string.clear_watch_history_confirm_message),
        confirmLabel = stringResource(R.string.confirm),
        dismissLabel = stringResource(R.string.cancel),
        dismissFocusRequester = clearDialogCancelFocusRequester,
        onDismiss = { showClearHistoryDialog = false },
        onConfirm = {
            showClearHistoryDialog = false
            viewModel.clearWatchHistory()
        }
    )

    categoryEditorType?.let { type ->
        CategoryEditorDialog(
            isTv = isTv,
            type = type,
            entries = categoryEditorEntries,
            onSelectType = viewModel::openCategoryEditor,
            onToggleHidden = viewModel::setCategoryHidden,
            onMove = viewModel::moveCategory,
            onReset = viewModel::resetCategories,
            onDismiss = viewModel::closeCategoryEditor
        )
    }
    LaunchedEffect(isTv, categoryEditorType) {
        if (!isTv) return@LaunchedEffect
        if (categoryEditorType != null) {
            wasCategoryEditorVisible = true
        } else if (wasCategoryEditorVisible) {
            withFrameNanos { }
            runCatching { categoryEditorFocusRequester.requestFocus() }
            wasCategoryEditorVisible = false
        }
    }

    if (catalogRefresh.isRefreshing) {
        CatalogSyncDialog(
            progress = catalogRefresh.progress,
            onCancel = viewModel::cancelCatalogRefresh
        )
    }
}

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// TV settings group rail
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

@Composable
@OptIn(ExperimentalComposeUiApi::class)
private fun TvSettingsGroupRail(
    selectedGroup: TvSettingsGroup,
    initialFocusRequester: FocusRequester,
    onSelectGroup: (TvSettingsGroup) -> Unit
) {
    val groups = remember { TvSettingsGroup.entries }
    TvCategoryPanel {
        items(groups.size, key = { index -> groups[index].name }) { index ->
            val group = groups[index]
            val title = when (group) {
                TvSettingsGroup.PLAYER -> stringResource(R.string.settings_player)
                TvSettingsGroup.AUDIO_SUBTITLES -> stringResource(R.string.settings_audio_subtitle)
                TvSettingsGroup.VIDEO_QUALITY -> stringResource(R.string.settings_video_quality)
                TvSettingsGroup.LIVE_TV -> stringResource(R.string.settings_live_tv)
                TvSettingsGroup.CATEGORIES -> stringResource(R.string.settings_categories_title)
                TvSettingsGroup.PARENTAL -> stringResource(R.string.settings_parental_control)
                TvSettingsGroup.PLAYLIST_ACCOUNT -> stringResource(R.string.settings_playlist_account)
                TvSettingsGroup.GENERAL -> stringResource(R.string.settings_app_general)
            }
            TvRailCategoryItem(
                name = title,
                isSelected = selectedGroup == group,
                modifier = Modifier
                    .then(if (index == 0) Modifier.focusRequester(initialFocusRequester) else Modifier)
                    .focusProperties {
                        if (index == 0) up = FocusRequester.Cancel
                        if (index == groups.lastIndex) down = FocusRequester.Cancel
                    }
                    .onFocusChanged { if (it.isFocused && selectedGroup != group) onSelectGroup(group) },
                onClick = { onSelectGroup(group) }
            )
        }
    }
}

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// Reusable settings composables
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

@Composable
private fun SettingsSection(
    icon: ImageVector,
    title: String,
    isTv: Boolean,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(IdealPlayerColors.Surface, A2Shape.large)
            .border(1.dp, IdealPlayerColors.CardBorder, A2Shape.large)
            .padding(if (isTv) A2Spacing.xl else A2Spacing.lg)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = IdealPlayerColors.Secondary, modifier = Modifier.size(24.dp))
            Spacer(modifier = Modifier.width(A2Spacing.sm))
            Text(title, style = MaterialTheme.typography.titleLarge, color = IdealPlayerColors.TextPrimary)
        }
        Spacer(modifier = Modifier.height(A2Spacing.md))
        content()
    }
}

@Composable
private fun SettingsDropdown(
    label: String,
    value: String,
    options: List<String>,
    isTv: Boolean,
    focusRequester: FocusRequester? = null,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var isFocused by remember { mutableStateOf(false) }
    val localFocusRequester = remember { FocusRequester() }
    val triggerFocusRequester = focusRequester ?: localFocusRequester
    val optionFocusRequesters = remember(options) {
        options.associateWith { FocusRequester() }
    }
    var wasExpanded by remember { mutableStateOf(false) }
    val dimens = LocalIdealPlayerDimens.current
    val scale = if (isTv && isFocused) 1.035f else 1f

    LaunchedEffect(isTv, expanded) {
        if (!isTv) return@LaunchedEffect
        when {
            expanded -> {
                wasExpanded = true
                withFrameNanos { }
                val selectedRequester = optionFocusRequesters[value]
                    ?: options.firstOrNull()?.let(optionFocusRequesters::get)
                runCatching { selectedRequester?.requestFocus() }
            }

            wasExpanded -> {
                withFrameNanos { }
                runCatching { triggerFocusRequester.requestFocus() }
                wasExpanded = false
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = dimens.touchTargetMin)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .then(if (isTv) Modifier.focusRequester(triggerFocusRequester) else Modifier)
                    .onFocusChanged { isFocused = it.isFocused },
                border = BorderStroke(
                    width = if (isFocused) dimens.focusBorderWidth else if (expanded) 2.dp else 1.dp,
                    color = when {
                        isFocused -> IdealPlayerColors.FocusBorder
                        expanded -> IdealPlayerColors.SelectedBorder
                        else -> IdealPlayerColors.CardBorder
                    }
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = IdealPlayerColors.TextPrimary,
                    containerColor = if (expanded) IdealPlayerColors.SurfaceSelected else IdealPlayerColors.SurfaceVariant
                ),
                shape = A2Shape.medium
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = IdealPlayerColors.TextSecondary)
                    Text(value, style = MaterialTheme.typography.bodyLarge, color = IdealPlayerColors.TextPrimary)
                }
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.size(dimens.iconSize))
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.background(IdealPlayerColors.SurfaceElevated)
            ) {
                options.forEach { option ->
                    A2ActionButton(
                        text = option,
                        onClick = { onSelect(option); expanded = false },
                        selected = option == value,
                        variant = A2ActionVariant.Ghost,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (isTv) {
                                    optionFocusRequesters[option]
                                        ?.let { Modifier.focusRequester(it) }
                                        ?: Modifier
                                } else {
                                    Modifier
                                }
                            )
                    )
                }
            }
    }
}

@Composable
private fun SettingsSwitch(
    label: String,
    checked: Boolean,
    isTv: Boolean = false,
    onCheckedChange: (Boolean) -> Unit
) {
    A2BooleanSettingRow(
        title = label,
        checked = checked,
        onCheckedChange = onCheckedChange,
        stateDescription = stringResource(if (checked) R.string.a2_state_on else R.string.a2_state_off),
        modifier = Modifier.padding(vertical = A2Spacing.xs)
    )
}

@Composable
private fun SettingsActionButton(
    icon: ImageVector,
    label: String,
    isDanger: Boolean = false,
    isTv: Boolean = false,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit
) {
    A2ActionButton(
        text = label,
        onClick = onClick,
        icon = icon,
        variant = if (isDanger) A2ActionVariant.Destructive else A2ActionVariant.Ghost,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .padding(vertical = A2Spacing.xs)
    )
}

@Composable
private fun SettingsInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(IdealPlayerColors.CardBackground, A2Shape.medium)
            .border(1.dp, IdealPlayerColors.CardBorder, A2Shape.medium)
            .padding(horizontal = A2Spacing.md, vertical = A2Spacing.sm),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = IdealPlayerColors.TextSecondary)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = IdealPlayerColors.TextPrimary)
    }
}

@Composable
private fun SettingsConfirmationDialog(
    visible: Boolean,
    title: String,
    message: String,
    confirmLabel: String,
    dismissLabel: String,
    dismissFocusRequester: FocusRequester,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    if (!visible) return

    A2Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        A2DialogShell(
            title = title,
            message = message,
            stateDescription = title,
            modifier = Modifier.padding(A2Spacing.md),
            actions = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(A2Spacing.sm)
                ) {
                    A2ActionButton(
                        text = dismissLabel,
                        onClick = onDismiss,
                        variant = A2ActionVariant.Ghost,
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(dismissFocusRequester)
                    )
                    A2ActionButton(
                        text = confirmLabel,
                        onClick = onConfirm,
                        variant = A2ActionVariant.Destructive,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        )
    }
}
