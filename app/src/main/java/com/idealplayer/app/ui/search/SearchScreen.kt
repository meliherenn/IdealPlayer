package com.idealplayer.app.ui.search

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.idealplayer.app.core.designsystem.theme.IdealPlayerColors
import com.idealplayer.app.core.designsystem.theme.LocalIdealPlayerDimens
import com.idealplayer.app.core.model.*
import com.idealplayer.app.ui.components.*
import com.idealplayer.app.ui.components.a2.A2ActionButton
import com.idealplayer.app.ui.components.a2.A2ActionVariant
import com.idealplayer.app.ui.components.a2.A2BadgeTone
import com.idealplayer.app.ui.components.a2.A2ContentCard
import com.idealplayer.app.ui.components.a2.A2ContentCardKind
import com.idealplayer.app.ui.components.a2.A2SearchField
import com.idealplayer.app.ui.navigation.Routes
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.util.Locale
import androidx.compose.ui.res.stringResource
import com.idealplayer.app.R

internal const val MIN_SEARCH_QUERY_LENGTH = 1
internal const val MAX_COMBINED_SEARCH_RESULTS = 120

internal data class RankedSearchResult(
    val result: SearchResult,
    val score: Double
)

internal data class SearchRequest(
    val query: String,
    val filter: ContentType?,
    val playlistId: Long?
)

data class SearchState(
    val query: String = "",
    val contentTypeFilter: ContentType? = null,
    val results: List<SearchResult> = emptyList(),
    val isSearching: Boolean = false
)

@Composable
fun SearchScreen(
    isTv: Boolean,
    onNavigate: (String) -> Unit,
    onContentClick: (Long, String) -> Unit,
    onPlayContent: (String, String, Long, String) -> Unit,
    viewModel: SearchViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var isDrawerExpanded by remember { mutableStateOf(false) }

    if (isTv) {
        IdealPlayerDrawer(
            isExpanded = isDrawerExpanded,
            selectedRoute = Routes.SEARCH,
            isTv = true,
            onToggle = { isDrawerExpanded = !isDrawerExpanded },
            onNavigate = onNavigate
        ) {
            TvSearchContent(state, viewModel::updateQuery, viewModel::setFilter, onContentClick, onPlayContent)
        }
    } else {
        MobileSearchContent(state, viewModel::updateQuery, viewModel::setFilter, onContentClick, onPlayContent)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TvSearchContent(
    state: SearchState,
    onQueryChange: (String) -> Unit,
    onFilterChange: (ContentType?) -> Unit,
    onContentClick: (Long, String) -> Unit,
    onPlayContent: (String, String, Long, String) -> Unit
) {
    val dimens = LocalIdealPlayerDimens.current
    val context = LocalContext.current
    val searchFocusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var searchFieldFocused by remember { mutableStateOf(false) }
    val imeVisible = WindowInsets.isImeVisible
    val voiceSearchIntent = remember {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
    }
    val voiceSearchAvailable = remember(context, voiceSearchIntent) {
        voiceSearchIntent.resolveActivity(context.packageManager) != null
    }
    val voiceSearchLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                ?.takeIf(String::isNotBlank)
                ?.let(onQueryChange)
        }
        runCatching { searchFocusRequester.requestFocus() }
    }

    // First entry focuses the query field. Coming back from a result must not refocus the field
    // (that reopens the TV keyboard over the results); enter the grid so its restorer picks the
    // card the user opened.
    val resultsFocusRequester = remember { FocusRequester() }
    var hasEnteredSearch by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        val restored = hasEnteredSearch && state.results.isNotEmpty() &&
            runCatching { resultsFocusRequester.requestFocus() }.getOrDefault(false)
        if (!restored) runCatching { searchFocusRequester.requestFocus() }
        hasEnteredSearch = true
    }

    SearchResults(
        state, dimens.gridColumns, true, onContentClick, onPlayContent,
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(resultsFocusRequester)
            .tvRememberedScrollFocus()
            .padding(start = dimens.screenPadding, top = 40.dp, end = dimens.screenPadding)
    ) {
      Column {
        Text(
            text = stringResource(R.string.search),
            style = MaterialTheme.typography.headlineLarge,
            color = IdealPlayerColors.TextPrimary
        )
        Spacer(modifier = Modifier.height(16.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            A2SearchField(
                query = state.query,
                onQueryChange = onQueryChange,
                label = stringResource(R.string.search),
                placeholder = stringResource(R.string.search_hint),
                clearContentDescription = stringResource(R.string.action_clear_search),
                onSearch = {},
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .heightIn(min = dimens.touchTargetMin)
                    .focusRequester(searchFocusRequester)
                    .onFocusChanged { searchFieldFocused = it.isFocused }
                    .onPreviewKeyEvent { event ->
                        // A single-line editor consumes DOWN even after the TV IME closes.
                        // Intercept only its own navigation key; Clear and the IME retain input.
                        searchFieldFocused && !imeVisible && event.type == KeyEventType.KeyDown &&
                            event.key == Key.DirectionDown && focusManager.moveFocus(FocusDirection.Down)
                    }
            )
            A2ActionButton(
                text = stringResource(R.string.voice_search),
                icon = Icons.Filled.Mic,
                iconContentDescription = null,
                contentDescription = stringResource(R.string.voice_search_description),
                enabled = voiceSearchAvailable,
                variant = A2ActionVariant.Secondary,
                onClick = { voiceSearchLauncher.launch(voiceSearchIntent) }
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        SearchFilterChips(state, onFilterChange)
        Spacer(modifier = Modifier.height(20.dp))
      }
    }
}

@Composable
internal fun MobileSearchContent(
    state: SearchState,
    onQueryChange: (String) -> Unit,
    onFilterChange: (ContentType?) -> Unit,
    onContentClick: (Long, String) -> Unit,
    onPlayContent: (String, String, Long, String) -> Unit
) {
    val dimens = LocalIdealPlayerDimens.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val searchFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching {
            searchFocusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    SearchResults(state, dimens.gridColumns, false, onContentClick, onPlayContent,
        modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
      Column(modifier = Modifier.padding(top = dimens.screenPadding)) {
        Text(stringResource(R.string.search), style = MaterialTheme.typography.headlineMedium, color = IdealPlayerColors.TextPrimary,
            modifier = Modifier.fillMaxWidth())
        Spacer(modifier = Modifier.height(12.dp))

        A2SearchField(
            query = state.query,
            onQueryChange = onQueryChange,
            label = stringResource(R.string.search),
            placeholder = stringResource(R.string.search_hint),
            clearContentDescription = stringResource(R.string.action_clear_search),
            onSearch = { focusManager.clearFocus() },
            modifier = Modifier
                .widthIn(max = 872.dp)
                .fillMaxWidth()
                .heightIn(min = dimens.touchTargetMin)
                .focusRequester(searchFocusRequester),
        )
        Spacer(modifier = Modifier.height(10.dp))
        SearchFilterChips(state, onFilterChange)
        Spacer(modifier = Modifier.height(8.dp))
      }
    }
}

@Composable
private fun SearchFilterChips(
    state: SearchState,
    onFilterChange: (ContentType?) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyRow(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            A2ActionButton(
                text = stringResource(R.string.category_all),
                onClick = { onFilterChange(null) },
                variant = A2ActionVariant.Ghost,
                selected = state.contentTypeFilter == null
            )
        }
        item {
            A2ActionButton(
                text = stringResource(R.string.live_tv),
                onClick = { onFilterChange(ContentType.LIVE) },
                variant = A2ActionVariant.Ghost,
                selected = state.contentTypeFilter == ContentType.LIVE
            )
        }
        item {
            A2ActionButton(
                text = stringResource(R.string.movies),
                onClick = { onFilterChange(ContentType.MOVIE) },
                variant = A2ActionVariant.Ghost,
                selected = state.contentTypeFilter == ContentType.MOVIE
            )
        }
        item {
            A2ActionButton(
                text = stringResource(R.string.series),
                onClick = { onFilterChange(ContentType.SERIES) },
                variant = A2ActionVariant.Ghost,
                selected = state.contentTypeFilter == ContentType.SERIES
            )
        }
    }
}

@Composable
private fun SearchResults(
    state: SearchState,
    columns: Int,
    isTv: Boolean,
    onContentClick: (Long, String) -> Unit,
    onPlayContent: (String, String, Long, String) -> Unit,
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit
) {
    val dimens = LocalIdealPlayerDimens.current
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        modifier = modifier.testTag("search-results"),
        contentPadding = PaddingValues(
            horizontal = if (isTv) 0.dp else dimens.screenPadding,
            vertical = 8.dp
        ),
        horizontalArrangement = Arrangement.spacedBy(dimens.cardSpacing),
        verticalArrangement = Arrangement.spacedBy(dimens.cardSpacing)
    ) {
        item(key = "search-header", span = { GridItemSpan(maxLineSpan) }) { header() }
        if (state.isSearching && state.results.isNotEmpty()) {
          item(key = "search-progress", span = { GridItemSpan(maxLineSpan) }) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = IdealPlayerColors.Primary,
                trackColor = IdealPlayerColors.SurfaceVariant
            )
          }
        }
        if (state.results.isEmpty()) {
            item(key = "search-status", span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    if (state.isSearching) CircularProgressIndicator()
                    else Text(stringResource(if (state.query.isBlank()) R.string.search_hint else R.string.no_results),
                        color = IdealPlayerColors.TextSecondary)
                }
            }
        } else {
                    items(state.results, key = { "${it.contentType.name}-${it.id}" }) { result ->
                        val compactLandscape = !isTv && columns == 2
                        SearchResultCard(
                            result = result,
                            compactLandscape = compactLandscape,
                            modifier = when {
                                isTv -> Modifier
                                    .width(216.dp)
                                    .height(348.dp)
                                columns >= 4 -> Modifier
                                    .width(206.dp)
                                    .height(264.dp)
                                else -> Modifier
                                    .fillMaxWidth()
                                    .height(140.dp)
                            },
                            onClick = {
                                when (result.contentType) {
                                    ContentType.LIVE -> onPlayContent(result.streamUrl, result.title, result.id, "LIVE")
                                    else -> onContentClick(result.id, result.contentType.name)
                                }
                            }
                        )
                    }
        }
    }
}

@Composable
private fun SearchResultCard(
    result: SearchResult,
    compactLandscape: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val metadata = remember(result.year, result.rating) {
        buildList {
            if (result.year > 0) add(result.year.toString())
            if (result.rating > 0.0) add(String.format(Locale.US, "%.1f", result.rating))
        }.joinToString(" • ").takeIf { it.isNotBlank() }
    }
    val kind = when {
        compactLandscape -> A2ContentCardKind.Landscape
        result.contentType == ContentType.SERIES -> A2ContentCardKind.Series
        else -> A2ContentCardKind.Movie
    }

    A2ContentCard(
        kind = kind,
        title = result.title,
        subtitle = result.genre.takeIf { it.isNotBlank() },
        metadata = metadata,
        badgeText = if (result.contentType == ContentType.LIVE) stringResource(R.string.live_tv) else null,
        badgeTone = A2BadgeTone.Primary,
        contentDescription = result.title,
        onClick = onClick,
        modifier = modifier,
        artwork = {
            PosterImage(
                url = result.posterUrl,
                contentDescription = result.title,
                modifier = Modifier.matchParentSize()
            )
        }
    )
}
