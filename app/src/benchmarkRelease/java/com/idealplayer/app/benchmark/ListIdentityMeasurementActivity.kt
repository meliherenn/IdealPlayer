package com.idealplayer.app.benchmark

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.idealplayer.app.BuildConfig
import com.idealplayer.app.R
import com.idealplayer.app.core.designsystem.theme.IdealPlayerColors
import com.idealplayer.app.core.designsystem.theme.IdealPlayerTheme
import com.idealplayer.app.core.player.PlaybackDiagnostics
import com.idealplayer.app.core.player.PlayerState
import com.idealplayer.app.core.player.QualityOption
import com.idealplayer.app.core.player.TrackInfo
import com.idealplayer.app.ui.components.QuickCategoryBar
import com.idealplayer.app.ui.details.SeasonSelector
import com.idealplayer.app.ui.player.PlayerSettingsContent
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Synthetic data updates around actual UI components; does not instantiate a player engine. */
class ListIdentityMeasurementActivity : ComponentActivity() {
    private var scenario by mutableStateOf("season")
    private var revision by mutableIntStateOf(0)
    private var selected by mutableIntStateOf(-1)
    private var callbacks by mutableIntStateOf(0)
    private val reports = Channel<String>(Channel.CONFLATED)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        check(packageName == "com.idealplayer.app.r5benchmark" && BuildConfig.COMPOSITION_METRICS_ENABLED)
        readCommand(intent)
        lifecycleScope.launch(Dispatchers.IO) {
            val output = File(getExternalFilesDir(null), "list-identity.json")
            val temporary = File(output.parentFile, "list-identity.tmp")
            for (payload in reports) {
                temporary.writeText(payload)
                check(temporary.renameTo(output))
            }
        }
        setContent {
            IdealPlayerTheme(isTv = true) {
                val focus = LocalFocusManager.current
                LaunchedEffect(scenario) {
                    repeat(4) {
                        withFrameNanos { }
                        if (focus.moveFocus(FocusDirection.Next)) return@LaunchedEffect
                    }
                }
                Box(Modifier.fillMaxSize().background(IdealPlayerColors.Background).padding(24.dp)) {
                    val ids = if (revision == 0) listOf(10, 20, 30) else listOf(5, 10, 20, 30)
                    when (scenario) {
                        "season" -> SeasonSelector(
                            seasons = if (revision == 0) (2..8).toList() else (1..8).toList(),
                            selected = selected.takeIf { it >= 0 } ?: 3, isTv = true,
                            onSelect = ::select
                        )
                        "quick", "collision" -> {
                            val all = getString(R.string.category_all)
                            val categories = if (scenario == "collision") listOf(all, "Synthetic category 20")
                                else ids.map { "Synthetic category $it" }
                            QuickCategoryBar(
                                categories = categories,
                                selectedCategory = when (selected) {
                                    70 -> all
                                    in 1..69 -> "Synthetic category $selected"
                                    else -> null
                                },
                                recentCategories = emptyList(), onBrowseAll = {},
                                onCategorySelected = { category ->
                                    select(when (category) {
                                        null -> 0
                                        all -> 70
                                        else -> category.substringAfterLast(' ').toInt()
                                    })
                                }
                            )
                        }
                        else -> PlayerSettingsContent(
                            playerState = PlayerState(
                                audioTracks = ids.map { TrackInfo(it, "Synthetic audio $it", isSelected = it == 20) },
                                subtitleTracks = ids.map { TrackInfo(it, "Synthetic subtitle $it", isSelected = it == 20) },
                                availableQualities = ids.map { QualityOption(it, "Synthetic quality $it", isSelected = it == 20) }
                            ),
                            diagnostics = PlaybackDiagnostics(), isTv = true, isLivePlayback = false,
                            sleepTimerRemaining = null, activeSection = scenario, onSectionChange = {},
                            onOpenChannels = {}, onOpenSleepTimer = {}, onLockScreen = {},
                            onSetAspectRatio = { select(100 + it.ordinal) },
                            onSetSpeed = { select((it * 100).toInt()) }, onSetQualityMode = {},
                            onSelectVideoTrack = ::select, onSelectAudio = ::select,
                            onSelectSubtitle = ::select, onDisableSubtitles = { select(0) },
                            onCopyDiagnostics = {}
                        )
                    }
                }
                // Read in composition so callback-only settings changes publish a fresh report.
                val reportedSelection = selected
                val reportedCallbacks = callbacks
                SideEffect {
                    reports.trySend(JSONObject().put("case", scenario).put("revision", revision)
                        .put("selected", reportedSelection).put("callbacks", reportedCallbacks)
                        .put("activity", System.identityHashCode(this@ListIdentityMeasurementActivity)).toString())
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readCommand(intent)
    }

    private fun readCommand(command: Intent) {
        scenario = command.getStringExtra("case") ?: "season"
        check(scenario in setOf("season", "quick", "collision", "audio", "subtitle", "quality", "aspect", "speed"))
        revision = command.getIntExtra("revision", 0).also { check(it in 0..1) }
    }

    private fun select(value: Int) { selected = value; callbacks++ }
}
