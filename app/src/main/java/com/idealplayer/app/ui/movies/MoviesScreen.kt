package com.idealplayer.app.ui.movies

import com.idealplayer.app.ui.components.tvRememberedScrollFocus
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.idealplayer.app.core.designsystem.theme.IdealPlayerColors
import com.idealplayer.app.core.designsystem.theme.LocalIdealPlayerDimens
import com.idealplayer.app.core.model.Movie
import com.idealplayer.app.ui.components.*
import com.idealplayer.app.ui.components.a2.A2ContentCard
import com.idealplayer.app.ui.components.a2.A2ContentCardKind
import com.idealplayer.app.ui.components.a2.A2Badge
import com.idealplayer.app.ui.components.a2.A2BadgeTone
import com.idealplayer.app.ui.catalog.CatalogSortMenu
import com.idealplayer.app.ui.catalog.CatalogSortOption
import com.idealplayer.app.ui.catalog.CatalogListUiState
import com.idealplayer.app.ui.catalog.CatalogScrollResetEffect
import com.idealplayer.app.ui.catalog.catalogListUiState
import com.idealplayer.app.ui.navigation.Routes
import kotlinx.coroutines.flow.*
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.idealplayer.app.R


data class MoviesState(
    val movies: List<Movie> = emptyList(),
    val categories: List<String> = emptyList(),
    val categoryCounts: Map<String, Int> = emptyMap(),
    val selectedCategory: String? = null,
    val sortOption: CatalogSortOption = CatalogSortOption.TITLE,
    val isLoading: Boolean = true,
    val totalCount: Int = 0,
    val canLoadMore: Boolean = false,
    val isLoadingMore: Boolean = false,
    val loadFailed: Boolean = false
)

@Composable
fun MoviesScreen(
    isTv: Boolean,
    onNavigate: (String) -> Unit,
    onMovieClick: (Long) -> Unit,
    viewModel: MoviesViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var isDrawerExpanded by remember { mutableStateOf(false) }

    if (isTv) {
        IdealPlayerDrawer(
            isExpanded = isDrawerExpanded,
            selectedRoute = Routes.MOVIES,
            isTv = true,
            onToggle = { isDrawerExpanded = !isDrawerExpanded },
            onNavigate = onNavigate
        ) {
            if (state.isLoading && state.categories.isEmpty()) LoadingScreen()
            else TvMoviesContent(state, viewModel, onMovieClick)
        }
    } else {
        if (state.isLoading && state.categories.isEmpty()) LoadingScreen()
        else MobileMoviesContent(
            state = state,
            viewModel = viewModel,
            onMovieClick = onMovieClick,
            onSearch = { onNavigate(Routes.SEARCH) }
        )
    }
}

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// TV: Side category panel + grid
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvMoviesContent(
    state: MoviesState,
    viewModel: MoviesViewModel,
    onMovieClick: (Long) -> Unit
) {
    val dimens = LocalIdealPlayerDimens.current
    val allCategoryFocusRequester = remember { FocusRequester() }

    val displayMovies = state.movies
    if (com.idealplayer.app.BuildConfig.COMPOSITION_METRICS_ENABLED) SideEffect {
        com.idealplayer.app.core.common.CompositionMetrics.gauge("movies.grid.loaded", displayMovies.size.toLong())
        com.idealplayer.app.core.common.CompositionMetrics.gauge("movies.grid.total", state.totalCount.toLong())
        com.idealplayer.app.core.common.CompositionMetrics.gauge("movies.grid.columns", dimens.gridColumns.toLong())
    }
    var hasRequestedInitialFocus by remember { mutableStateOf(false) }

    val gridState = rememberLazyGridState()
    val gridKeys = remember(displayMovies) { displayMovies.map(Movie::id) }
    val gridFocus = rememberTvLazyGridFocus(gridState, gridKeys)
    val jumpStep = (dimens.gridColumns.coerceAtLeast(1) * 3).coerceAtLeast(10)
    CatalogScrollResetEffect(state.selectedCategory, sortOption = state.sortOption) {
        gridState.requestScrollToItem(0)
    }
    val contentState = catalogListUiState(displayMovies.size, state.isLoading, state.loadFailed)
    LaunchedEffect(gridState, state.movies.size, state.canLoadMore, state.isLoadingMore, state.loadFailed) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            .collect { lastVisible ->
                if (lastVisible != null && lastVisible >= state.movies.size - 12 && state.canLoadMore && !state.isLoadingMore && !state.loadFailed) {
                    viewModel.loadMore()
                }
            }
    }

    // Category changes are initiated from the focused category item. Requesting focus again
    // here used to pull focus back to "All" every time a user chose a category or the grid
    // refreshed. Only establish the entry focus once, after the first composed frame.
    LaunchedEffect(state.isLoading) {
        if (hasRequestedInitialFocus || state.isLoading) return@LaunchedEffect
        withFrameNanos { }
        allCategoryFocusRequester.requestFocusSafely()
        hasRequestedInitialFocus = true
    }

    Row(modifier = Modifier.fillMaxSize()) {
        TvCategoryPanel {
            item(key = tvCategoryLazyKey("movies", null)) {
                TvRailCategoryItem(
                    name = stringResource(R.string.category_all),
                    isSelected = state.selectedCategory == null,
                    modifier = Modifier
                        .focusRequester(allCategoryFocusRequester)
                        .focusProperties {
                            // Let spatial focus search choose a currently composed grid card.
                            // The grid may retain a non-zero scroll position after filtering,
                            // so its first item is not necessarily attached.
                            if (contentState.blocksContentFocus) right = FocusRequester.Cancel
                            up = FocusRequester.Cancel
                        },
                    onClick = {
                        gridFocus.navigator.cancelMove()
                        viewModel.selectCategory(null)
                    }
                )
            }
            itemsIndexed(
                items = state.categories,
                key = { _, cat -> tvCategoryLazyKey("movies", cat) }
            ) { index, cat ->
                TvRailCategoryItem(
                    name = cat,
                    isSelected = state.selectedCategory == cat,
                    modifier = Modifier.focusProperties {
                        if (contentState.blocksContentFocus) right = FocusRequester.Cancel
                        if (index == state.categories.lastIndex) {
                            down = FocusRequester.Cancel
                        }
                    },
                    onClick = {
                        gridFocus.navigator.cancelMove()
                        viewModel.selectCategory(cat)
                    }
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = 32.dp, top = 36.dp, end = 48.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.movies),
                    style = MaterialTheme.typography.headlineLarge,
                    color = IdealPlayerColors.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                CatalogSortMenu(
                    selected = state.sortOption,
                    onSelected = {
                        gridFocus.navigator.cancelMove()
                        viewModel.selectSortOption(it)
                    },
                    isTv = true
                )
            }
            Spacer(modifier = Modifier.height(24.dp))

            if (contentState == CatalogListUiState.Loading) {
                LoadingScreen()
            } else if (contentState == CatalogListUiState.Failed) {
                com.idealplayer.app.ui.catalog.CatalogPageRetry(viewModel::retryPage)
            } else if (contentState == CatalogListUiState.Empty) {
                MoviesEmptyState(
                    selectedCategory = state.selectedCategory,
                    onShowAll = {
                        gridFocus.navigator.cancelMove()
                        viewModel.selectCategory(null)
                    }
                )
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(dimens.gridColumns),
                    modifier = Modifier.fillMaxSize().tvRememberedScrollFocus(),
                    // Top inset leaves room for the focused card's scale + 4dp ring on the first row.
                    contentPadding = PaddingValues(top = 16.dp, bottom = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    itemsIndexed(displayMovies, key = { _, it -> it.id }) { _, movie ->
                        MoviePosterCard(
                            movie = movie,
                            modifier = Modifier
                                .width(250.dp)
                                .height(403.dp)
                                .tvLazyItemFocus(gridFocus, movie.id)
                                .onPreviewKeyEvent { keyEvent ->
                                    if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (keyEvent.nativeKeyEvent.keyCode) {
                                        AndroidKeyEvent.KEYCODE_PROG_YELLOW,
                                        AndroidKeyEvent.KEYCODE_BOOKMARK -> {
                                            viewModel.toggleFavorite(movie)
                                            true
                                        }
                                        AndroidKeyEvent.KEYCODE_PAGE_UP,
                                        AndroidKeyEvent.KEYCODE_CHANNEL_UP,
                                        AndroidKeyEvent.KEYCODE_MEDIA_REWIND -> {
                                            gridFocus.navigator.moveBy(movie.id, -jumpStep)
                                            true
                                        }
                                        AndroidKeyEvent.KEYCODE_PAGE_DOWN,
                                        AndroidKeyEvent.KEYCODE_CHANNEL_DOWN,
                                        AndroidKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                                            gridFocus.navigator.moveBy(movie.id, jumpStep)
                                            true
                                        }
                                        else -> false
                                    }
                                },
                            onPosterError = { viewModel.repairArtwork(movie.id) },
                            onClick = { onMovieClick(movie.id) }
                        )
                    }
                    if (state.loadFailed) {
                        item(key = "catalog-page-retry", span = { GridItemSpan(maxLineSpan) }) {
                            com.idealplayer.app.ui.catalog.CatalogPageRetry(viewModel::retryPage)
                        }
                    }
                    if (state.isLoadingMore) {
                        item(span = { GridItemSpan(dimens.gridColumns) }) {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    color = IdealPlayerColors.Primary,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun FocusRequester.requestFocusSafely() {
    runCatching { requestFocus() }
}

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// Mobile: Quick category bar + bottom sheet + grid
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

@Composable
private fun MobileMoviesContent(
    state: MoviesState,
    viewModel: MoviesViewModel,
    onMovieClick: (Long) -> Unit,
    onSearch: () -> Unit
) {
    val dimens = LocalIdealPlayerDimens.current
    var showCategorySheet by remember { mutableStateOf(false) }
    var recentCategories by remember { mutableStateOf(listOf<String>()) }
    var pinnedCategories by remember { mutableStateOf(listOf<String>()) }

    val categoryCounts = state.categoryCounts
    val displayMovies = state.movies

    val gridState = rememberLazyGridState()
    CatalogScrollResetEffect(state.selectedCategory, sortOption = state.sortOption) {
        gridState.requestScrollToItem(0)
    }
    val contentState = catalogListUiState(displayMovies.size, state.isLoading, state.loadFailed)
    LaunchedEffect(gridState, state.movies.size, state.canLoadMore, state.isLoadingMore, state.loadFailed) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            .collect { lastVisible ->
                if (lastVisible != null && lastVisible >= state.movies.size - 12 && state.canLoadMore && !state.isLoadingMore && !state.loadFailed) {
                    viewModel.loadMore()
                }
            }
    }

    Column(modifier = Modifier.fillMaxSize().padding(top = dimens.screenPadding)) {
        MobileCatalogHeader(
            title = stringResource(R.string.movies),
            count = state.totalCount,
            selectedCategory = state.selectedCategory,
            sortOption = state.sortOption,
            onSortSelected = viewModel::selectSortOption,
            onSearch = onSearch,
            modifier = Modifier.padding(horizontal = dimens.screenPadding)
        )
        Spacer(modifier = Modifier.height(12.dp))

        // Quick category bar with "Browse All" button
        QuickCategoryBar(
            categories = state.categories,
            selectedCategory = state.selectedCategory,
            recentCategories = recentCategories,
            onCategorySelected = { cat ->
                viewModel.selectCategory(cat)
                if (cat != null && cat !in recentCategories) {
                    recentCategories = (listOf(cat) + recentCategories).take(10)
                }
            },
            onBrowseAll = { showCategorySheet = true }
        )

        Spacer(modifier = Modifier.height(8.dp))

        if (contentState == CatalogListUiState.Loading) {
            LoadingScreen()
        } else if (contentState == CatalogListUiState.Failed) {
            com.idealplayer.app.ui.catalog.CatalogPageRetry(viewModel::retryPage)
        } else if (contentState == CatalogListUiState.Empty) {
            MoviesEmptyState(
                selectedCategory = state.selectedCategory,
                onShowAll = { viewModel.selectCategory(null) }
            )
        } else {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(dimens.gridColumns),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = dimens.screenPadding, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(dimens.cardSpacing),
                verticalArrangement = Arrangement.spacedBy(dimens.cardSpacing)
            ) {
                items(displayMovies, key = { it.id }) { movie ->
                    MoviePosterCard(
                        movie = movie,
                        modifier = Modifier.fillMaxWidth(),
                        onPosterError = { viewModel.repairArtwork(movie.id) },
                        onClick = { onMovieClick(movie.id) }
                    )
                }
                if (state.loadFailed) {
                    item(key = "catalog-page-retry", span = { GridItemSpan(maxLineSpan) }) {
                        com.idealplayer.app.ui.catalog.CatalogPageRetry(viewModel::retryPage)
                    }
                }
                if (state.isLoadingMore) {
                    item(span = { GridItemSpan(dimens.gridColumns) }) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = IdealPlayerColors.Primary,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    // Category bottom sheet
    CategoryBottomSheet(
        isVisible = showCategorySheet,
        categories = state.categories,
        categoryCounts = categoryCounts,
        selectedCategory = state.selectedCategory,
        recentCategories = recentCategories,
        pinnedCategories = pinnedCategories,
        onCategorySelected = { cat ->
            viewModel.selectCategory(cat)
            if (cat != null && cat !in recentCategories) {
                recentCategories = (listOf(cat) + recentCategories).take(10)
            }
        },
        onDismiss = { showCategorySheet = false },
        onTogglePin = { cat ->
            pinnedCategories = if (cat in pinnedCategories) pinnedCategories - cat else pinnedCategories + cat
        }
    )
}

@Composable
private fun MoviesEmptyState(
    selectedCategory: String?,
    onShowAll: () -> Unit
) {
    when (resolveVodEmptyReason(selectedCategory)) {
        VodEmptyReason.CATEGORY_EMPTY -> EmptyScreen(
            title = stringResource(R.string.empty_movies_category_title),
            message = stringResource(R.string.empty_movies_category_message),
            actionLabel = stringResource(R.string.empty_action_show_all),
            onAction = onShowAll
        )
        VodEmptyReason.NO_ITEMS -> EmptyScreen(
            title = stringResource(R.string.empty_movies_catalog_title),
            message = stringResource(R.string.empty_movies_catalog_message)
        )
    }
}

@Composable
private fun MobileCatalogHeader(
    title: String,
    count: Int,
    selectedCategory: String?,
    sortOption: CatalogSortOption,
    onSortSelected: (CatalogSortOption) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = IdealPlayerColors.TextPrimary
            )
            Text(
                text = selectedCategory?.let { "$it • ${pluralStringResource(R.plurals.catalog_item_count, count, count)}" }
                    ?: pluralStringResource(R.plurals.catalog_item_count, count, count),
                style = MaterialTheme.typography.bodySmall,
                color = IdealPlayerColors.TextSecondary,
                maxLines = 1
            )
        }
        A2Badge(
            text = count.toString(),
            tone = A2BadgeTone.Selected,
            contentDescription = pluralStringResource(R.plurals.catalog_item_count, count, count)
        )
        Spacer(Modifier.width(8.dp))
        CatalogSortMenu(
            selected = sortOption,
            onSelected = onSortSelected,
            isTv = false
        )
        Spacer(Modifier.width(8.dp))
        FilledTonalIconButton(
            onClick = onSearch,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = IdealPlayerColors.SurfaceElevated,
                contentColor = IdealPlayerColors.TextPrimary
            )
        ) {
            Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.search))
        }
    }
}

@Composable
private fun MoviePosterCard(
    movie: Movie,
    modifier: Modifier = Modifier,
    onPosterError: () -> Unit,
    onClick: () -> Unit
) {
    val metadata = remember(movie.year, movie.rating) {
        buildList {
            if (movie.year > 0) add(movie.year.toString())
            if (movie.rating > 0.0) add(String.format(java.util.Locale.US, "%.1f", movie.rating))
        }.joinToString(" • ").takeIf { it.isNotBlank() }
    }

    A2ContentCard(
        kind = A2ContentCardKind.Movie,
        title = movie.name,
        metadata = metadata,
        contentDescription = movie.name,
        onClick = onClick,
        modifier = modifier,
        artwork = {
            PosterImage(
                url = movie.posterUrl,
                contentDescription = movie.name,
                sizeToLayout = true,
                onError = onPosterError,
                modifier = Modifier.matchParentSize()
            )
        }
    )
}
