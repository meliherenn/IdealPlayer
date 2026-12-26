package com.idealplayer.app.ui.details

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import coil.size.Precision
import coil.request.ImageRequest
import coil.compose.AsyncImage
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.idealplayer.app.R
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.idealplayer.app.core.designsystem.theme.IdealPlayerColors
import com.idealplayer.app.core.common.isUsableArtworkUrl
import com.idealplayer.app.core.designsystem.theme.LocalIdealPlayerDimens
import com.idealplayer.app.core.model.*
import com.idealplayer.app.metadata.MetadataResult
import com.idealplayer.app.ui.components.*
import com.idealplayer.app.ui.components.a2.A2ActionButton
import com.idealplayer.app.ui.components.a2.A2ActionVariant
import com.idealplayer.app.ui.components.a2.A2IconButton
import com.idealplayer.app.ui.components.a2.A2StatusSurface
import com.idealplayer.app.ui.components.a2.A2StatusType
import kotlinx.coroutines.flow.*
import com.idealplayer.app.metadata.CastMember

data class DetailState(
    val movie: Movie? = null,
    val series: Series? = null,
    val episodes: List<Episode> = emptyList(),
    val seasons: List<Int> = emptyList(),
    val selectedSeason: Int = 1,
    val resumeEpisode: Episode? = null,
    val nextEpisode: Episode? = null,
    val isLoading: Boolean = true,
    val isFavorite: Boolean = false,
    val isLoadingEpisodes: Boolean = false,
    val isEnrichingMetadata: Boolean = false,
    val metadataEnriched: Boolean = false,
    val episodeError: Int? = null,
    // Enriched metadata fields (available after TMDB fetch)
    val tagline: String = "",
    val trailerUrl: String = "",
    val castMembers: List<CastMember> = emptyList()
)

@Composable
fun DetailScreen(
    contentId: Long,
    contentType: String,
    isTv: Boolean,
    onBack: () -> Unit,
    onPlay: (String, String, Long, String, Long) -> Unit,
    viewModel: DetailViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(contentId, contentType) {
        viewModel.loadContent(contentId, contentType)
    }

    if (state.isLoading) {
        if (isTv) {
            TvDetailLoadingState(onBack = onBack)
        } else {
            LoadingScreen()
        }
        return
    }

    if (isTv) {
        if (state.movie == null && state.series == null) {
            TvDetailUnavailableState(onBack = onBack)
        } else {
            TvDetailContent(
                state = state,
                onBack = onBack,
                onPlay = onPlay,
                onToggleFavorite = viewModel::toggleFavorite,
                onRefreshEpisodes = viewModel::retryEpisodes,
                onSelectSeason = viewModel::selectSeason,
                onRepairMovieArtwork = viewModel::repairMovieArtwork
            )
        }
    } else {
        MobileDetailContent(
                state = state,
                onBack = onBack,
                onPlay = onPlay,
                onToggleFavorite = viewModel::toggleFavorite,
                onRefreshEpisodes = viewModel::retryEpisodes,
                onSelectSeason = viewModel::selectSeason,
                onRepairMovieArtwork = viewModel::repairMovieArtwork
            )
    }
}

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// TV Detail — scrollable, adaptive actions
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

@Composable
internal fun TvDetailContent(
    state: DetailState,
    onBack: () -> Unit,
    onPlay: (String, String, Long, String, Long) -> Unit,
    onToggleFavorite: () -> Unit,
    onRefreshEpisodes: () -> Unit,
    onSelectSeason: (Int) -> Unit,
    onRepairMovieArtwork: (Long) -> Unit
) {
    val movie = state.movie
    val series = state.series
    val title = movie?.name ?: series?.name ?: ""
    val posterUrl = movie?.posterUrl ?: series?.posterUrl ?: ""
    val backdropUrl = movie?.backdropUrl ?: series?.backdropUrl ?: ""
    val plot = movie?.plot ?: series?.plot ?: ""
    val year = movie?.year ?: series?.year ?: 0
    val rating = movie?.rating ?: series?.rating ?: 0.0
    val genre = movie?.genre ?: series?.genre ?: ""
    val cast = movie?.cast ?: series?.cast ?: ""
    val director = movie?.director ?: series?.director ?: ""
    // Without a genre the provider category is the only hint of what the title is.
    val categoryName = (movie?.categoryName ?: series?.categoryName).orEmpty().takeIf { genre.isBlank() }.orEmpty()
    val heroArtworkUrl = backdropUrl.takeIf(::isUsableArtworkUrl) ?: posterUrl
    val onArtworkError: () -> Unit = { movie?.id?.let(onRepairMovieArtwork) }
    val scrollState = rememberScrollState()
    val backFocusRequester = remember { FocusRequester() }
    val hasPlayableAction = movie?.playbackAvailable == true ||
        (state.resumeEpisode ?: state.episodes.firstOrNull())?.playbackAvailable == true
    var hasRequestedBackFallback by remember(movie?.id, series?.id) { mutableStateOf(false) }

    LaunchedEffect(hasPlayableAction, movie?.id, series?.id) {
        if (!hasPlayableAction && !hasRequestedBackFallback) {
            withFrameNanos { }
            runCatching { backFocusRequester.requestFocus() }
            hasRequestedBackFallback = true
        }
    }

    // Opaque root: nothing behind this screen (e.g. the splash window background) may show
    // through, and the backdrop below is drawn once per frame without offscreen layers.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(IdealPlayerColors.Background)
    ) {
        TvDetailBackdrop(
            url = heroArtworkUrl,
            onError = onArtworkError,
            modifier = Modifier.fillMaxSize()
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(start = 56.dp, end = 48.dp, top = 24.dp, bottom = 32.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (series != null) 400.dp else 470.dp),
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    TvDetailBackButton(
                        onBack = onBack,
                        focusRequester = backFocusRequester
                    )
                    Spacer(modifier = Modifier.height(22.dp))
                    Text(
                        text = stringResource(
                            if (series != null) R.string.detail_kind_series else R.string.detail_kind_movie
                        ),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            shadow = null,
                            letterSpacing = 3.sp
                        ),
                        color = IdealPlayerColors.Primary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.ExtraBold),
                        color = IdealPlayerColors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    TvDetailMetaRow(
                        year = year,
                        rating = rating,
                        runtimeMinutes = movie?.duration ?: 0,
                        seasonCount = if (series != null) state.seasons.size else 0,
                        episodeCount = series?.episodeCount ?: 0,
                        genre = genre
                    )
                    if (plot.isNotBlank()) {
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = plot,
                            style = MaterialTheme.typography.bodyLarge,
                            color = IdealPlayerColors.TextPrimary.copy(alpha = 0.86f),
                            maxLines = if (series != null) 3 else 5,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = 24.sp,
                            modifier = Modifier.widthIn(max = 640.dp)
                        )
                    } else if (!state.isEnrichingMetadata) {
                        // Neither TMDB nor the provider had a description; say so instead of a blank gap.
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = stringResource(R.string.detail_no_overview),
                            style = MaterialTheme.typography.bodyLarge,
                            color = IdealPlayerColors.TextTertiary
                        )
                    }
                    // The indicator carries the "loading details" label; a second plain copy duplicated it.
                    MetadataLoadingIndicator(state.isEnrichingMetadata)
                    Spacer(modifier = Modifier.height(22.dp))
                    DetailActionButtons(state, onToggleFavorite, onPlay, isTv = true)
                    // With TMDB cast photos the cast strip below replaces the plain name list.
                    val showCastText = cast.isNotBlank() && state.castMembers.isEmpty()
                    if (showCastText || director.isNotBlank() || categoryName.isNotBlank()) {
                        Spacer(modifier = Modifier.height(20.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                            if (categoryName.isNotBlank()) {
                                TvDetailCredit(
                                    label = stringResource(R.string.detail_category),
                                    value = categoryName,
                                    modifier = Modifier.widthIn(max = 260.dp)
                                )
                            }
                            if (director.isNotBlank()) {
                                TvDetailCredit(
                                    label = stringResource(R.string.director),
                                    value = director,
                                    modifier = Modifier.widthIn(max = 180.dp)
                                )
                            }
                            if (showCastText) {
                                TvDetailCredit(
                                    label = stringResource(R.string.cast),
                                    value = cast,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.width(40.dp))

                val posterShape = RoundedCornerShape(18.dp)
                Box(
                    modifier = Modifier
                        .padding(top = 64.dp)
                        .width(196.dp)
                        .aspectRatio(2f / 3f)
                        .clip(posterShape)
                        .background(IdealPlayerColors.SurfaceElevated)
                        .border(1.dp, IdealPlayerColors.GlassBorder, posterShape)
                ) {
                    PosterImage(
                        url = posterUrl.takeIf(::isUsableArtworkUrl) ?: heroArtworkUrl,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        onError = onArtworkError,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            if (series != null) {
                Spacer(modifier = Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.episodes),
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = IdealPlayerColors.TextPrimary
                    )
                    Spacer(modifier = Modifier.width(20.dp))
                    if (state.seasons.isNotEmpty() && !state.isLoadingEpisodes) {
                        SeasonSelector(
                            seasons = state.seasons,
                            selected = state.selectedSeason,
                            isTv = true,
                            modifier = Modifier.weight(1f)
                        ) { onSelectSeason(it) }
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                    if (series.seriesId > 0) {
                        Spacer(modifier = Modifier.width(12.dp))
                        A2ActionButton(
                            text = stringResource(R.string.refresh_episodes),
                            onClick = onRefreshEpisodes,
                            modifier = Modifier.testTag("detail-refresh"),
                            enabled = !state.isLoadingEpisodes,
                            variant = A2ActionVariant.Ghost
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
                when {
                    state.isLoadingEpisodes -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp,
                                color = IdealPlayerColors.Primary
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = stringResource(R.string.loading_episodes),
                                style = MaterialTheme.typography.bodyMedium,
                                color = IdealPlayerColors.TextSecondary
                            )
                        }
                    }

                    state.seasons.isNotEmpty() -> {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            contentPadding = PaddingValues(vertical = 10.dp, horizontal = 4.dp)
                        ) {
                            items(state.episodes, key = { it.id }) { episode ->
                                TvEpisodeRow(
                                    episode = episode,
                                    modifier = Modifier
                                        .width(420.dp)
                                        .height(150.dp),
                                    onPlay = {
                                        onPlay(
                                            episode.streamUrl,
                                            "${series.name} S${episode.seasonNumber}E${episode.episodeNumber}",
                                            episode.id,
                                            "SERIES",
                                            episode.resumePosition
                                        )
                                    }
                                )
                            }
                        }
                    }

                    else -> {
                        Text(
                            text = stringResource(state.episodeError ?: R.string.no_episodes_available),
                            style = MaterialTheme.typography.bodyMedium,
                            color = IdealPlayerColors.TextTertiary
                        )
                        if (state.episodeError != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            A2ActionButton(
                                text = stringResource(R.string.retry),
                                onClick = onRefreshEpisodes,
                                variant = A2ActionVariant.Secondary
                            )
                        }
                    }
                }
            }

            if (state.castMembers.isNotEmpty()) {
                Spacer(modifier = Modifier.height(if (series != null) 28.dp else 22.dp))
                TvCastSection(castMembers = state.castMembers)
            }
        }
    }
}

/**
 * Cast strip: lazily composed circular portraits. Each photo is a ~10 KB TMDB w185 image
 * decoded at its on-screen size (no crossfade), so only the visible 6-7 portraits cost memory.
 * Every card has the same size, which keeps D-pad search inside the row predictable.
 */
@Composable
private fun TvCastSection(castMembers: List<CastMember>) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.cast),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = IdealPlayerColors.TextPrimary
        )
        Spacer(modifier = Modifier.height(12.dp))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp)
        ) {
            items(castMembers, key = { "${it.name}|${it.character}" }) { member ->
                TvCastCard(member)
            }
        }
    }
}

@Composable
private fun TvCastCard(member: CastMember) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, label = "castScale")
    val context = LocalContext.current
    val photoSizePx = with(androidx.compose.ui.platform.LocalDensity.current) { TV_CAST_PHOTO_SIZE.roundToPx() }
    val request = remember(member.profileUrl, photoSizePx) {
        member.profileUrl.takeIf { it.isNotBlank() }?.let {
            ImageRequest.Builder(context)
                .data(it)
                .size(photoSizePx, photoSizePx)
                .precision(Precision.INEXACT)
                .crossfade(false)
                .build()
        }
    }
    val cardShape = RoundedCornerShape(18.dp)
    Column(
        modifier = Modifier
            .width(TV_CAST_CARD_WIDTH)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(cardShape)
            .background(if (focused) IdealPlayerColors.SurfaceSelected else Color.Transparent)
            .border(if (focused) 3.dp else 0.dp, if (focused) IdealPlayerColors.FocusBorder else Color.Transparent, cardShape)
            // Focusable only so the remote can scroll the strip; there is no person screen.
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(TV_CAST_PHOTO_SIZE)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(IdealPlayerColors.SurfaceElevated)
                .border(
                    width = 2.dp,
                    color = if (focused) IdealPlayerColors.FocusBorder else IdealPlayerColors.GlassBorder,
                    shape = androidx.compose.foundation.shape.CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = castInitials(member.name),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = IdealPlayerColors.TextTertiary
            )
            if (request != null) {
                AsyncImage(
                    model = request,
                    contentDescription = member.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = member.name,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = IdealPlayerColors.TextPrimary,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Text(
            text = member.character,
            style = MaterialTheme.typography.bodySmall,
            color = IdealPlayerColors.TextTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

private val TV_CAST_PHOTO_SIZE = 104.dp
private val TV_CAST_CARD_WIDTH = 148.dp

internal fun castInitials(name: String): String =
    name.split(' ').filter { it.isNotBlank() }.take(2)
        .mapNotNull { it.firstOrNull()?.uppercaseChar() }
        .joinToString("")

/**
 * YouTube players in preference order. Many IPTV boxes ship with official YouTube disabled and a
 * third-party client instead; without an explicit package the link may land in a browser or a
 * downloader that happens to be the default handler.
 */
internal val TRAILER_PLAYER_PACKAGES = listOf(
    "com.google.android.youtube.tv",
    "com.google.android.youtube",
    "com.teamsmart.videomanager.tv",
    "com.liskovsoft.smarttubetv",
    "com.liskovsoft.smarttubetv.beta",
    "io.gh.reisxd.tizentube.cobalt"
)

/** First installed YouTube player; otherwise any app that opens the link. */
internal fun openTrailer(context: android.content.Context, url: String): Boolean {
    val uri = Uri.parse(url)
    val attempts = TRAILER_PLAYER_PACKAGES.map { Intent(Intent.ACTION_VIEW, uri).setPackage(it) } +
        Intent(Intent.ACTION_VIEW, uri)
    for (intent in attempts) {
        try {
            if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return true
        } catch (_: android.content.ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }
    return false
}

/**
 * Hero artwork for TV sticks. The image only covers the upper-right area (the left side is the
 * near-opaque text column anyway) and is rendered together with its scrims into one cached
 * offscreen layer, so scrolling/focus frames composite a single texture instead of a 1080p
 * bitmap plus two full-screen gradients. Bounded 1280x720 decode, no blur, crossfade or shimmer.
 */
@Composable
private fun TvDetailBackdrop(
    url: String,
    onError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val safeUrl = url.takeIf(::isUsableArtworkUrl) ?: return
    val background = IdealPlayerColors.Background
    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(0.70f)
                .fillMaxHeight(0.80f)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithCache {
                    val horizontal = Brush.horizontalGradient(
                        0f to background,
                        0.28f to background.copy(alpha = 0.78f),
                        0.62f to background.copy(alpha = 0.30f),
                        1f to background.copy(alpha = 0.12f)
                    )
                    val vertical = Brush.verticalGradient(
                        0f to background.copy(alpha = 0.30f),
                        0.20f to Color.Transparent,
                        0.52f to Color.Transparent,
                        1f to background
                    )
                    onDrawWithContent {
                        drawContent()
                        drawRect(horizontal)
                        drawRect(vertical)
                    }
                }
        ) {
            val bounds = artworkDecodeBounds(isTvLayout = true, decodeClass = ArtworkDecodeClass.Backdrop)
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(safeUrl)
                    .size(bounds.widthPx, bounds.heightPx)
                    .precision(Precision.INEXACT)
                    .crossfade(false)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                onError = { onError() },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun TvDetailMetaRow(
    year: Int,
    rating: Double,
    runtimeMinutes: Int,
    seasonCount: Int,
    episodeCount: Int,
    genre: String
) {
    val genres = remember(genre) {
        genre.split(",").map(String::trim).filter(String::isNotBlank).take(3)
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (rating > 0) {
            TvDetailPill(
                text = String.format(java.util.Locale.US, "%.1f", normalizeContentRating(rating)),
                icon = Icons.Filled.Star,
                accent = IdealPlayerColors.RatingStarColor
            )
        }
        if (year > 0) TvDetailPill(text = year.toString())
        if (runtimeMinutes > 0) {
            TvDetailPill(text = com.idealplayer.app.ui.components.runtimeLabel(runtimeMinutes))
        }
        if (seasonCount > 1) {
            TvDetailPill(text = pluralStringResource(R.plurals.detail_season_count, seasonCount, seasonCount))
        }
        if (episodeCount > 0) {
            TvDetailPill(text = pluralStringResource(R.plurals.detail_episode_count, episodeCount, episodeCount))
        }
        if (genres.isNotEmpty()) {
            Text(
                text = genres.joinToString("  •  "),
                style = MaterialTheme.typography.bodyMedium,
                color = IdealPlayerColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
    }
}

@Composable
private fun TvDetailPill(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    accent: Color = IdealPlayerColors.TextPrimary
) {
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(IdealPlayerColors.GlassBackground)
            .border(1.dp, IdealPlayerColors.GlassBorder, shape)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = accent
        )
    }
}

@Composable
private fun TvDetailCredit(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            // Locale-aware so Turkish "Kategori" becomes "KATEGORİ", not "KATEGORI".
            text = label.uppercase(LocalConfiguration.current.locales[0]),
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = IdealPlayerColors.TextTertiary,
            letterSpacing = 1.5.sp
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = IdealPlayerColors.TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TvDetailLoadingState(onBack: () -> Unit) {
    val backFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { backFocusRequester.requestFocus() }
    }

    Box(modifier = Modifier.fillMaxSize().padding(32.dp)) {
        TvDetailBackButton(
            onBack = onBack,
            focusRequester = backFocusRequester
        )
        A2StatusSurface(
            type = A2StatusType.Loading,
            title = stringResource(R.string.loading),
            message = stringResource(R.string.loading_details),
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = 640.dp)
        )
    }
}

@Composable
private fun TvDetailUnavailableState(onBack: () -> Unit) {
    val backFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { backFocusRequester.requestFocus() }
    }

    Box(modifier = Modifier.fillMaxSize().padding(32.dp)) {
        TvDetailBackButton(
            onBack = onBack,
            focusRequester = backFocusRequester
        )
        A2StatusSurface(
            type = A2StatusType.Empty,
            title = stringResource(R.string.no_content),
            message = stringResource(R.string.no_content),
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = 640.dp)
        )
    }
}

@Composable
private fun TvDetailBackButton(
    onBack: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier
) {
    A2IconButton(
        icon = Icons.AutoMirrored.Filled.ArrowBack,
        contentDescription = stringResource(R.string.player_back),
        onClick = onBack,
        modifier = modifier
            .focusRequester(focusRequester),
        variant = A2ActionVariant.Secondary
    )
}

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// Mobile Detail — ENHANCED stacked vertical layout
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

@Composable
internal fun MobileDetailContent(
    state: DetailState,
    onBack: () -> Unit,
    onPlay: (String, String, Long, String, Long) -> Unit,
    onToggleFavorite: () -> Unit,
    onRefreshEpisodes: () -> Unit,
    onSelectSeason: (Int) -> Unit,
    onRepairMovieArtwork: (Long) -> Unit
) {
    val movie = state.movie
    val series = state.series
    val title = movie?.name ?: series?.name ?: ""
    val posterUrl = movie?.posterUrl ?: series?.posterUrl ?: ""
    val backdropUrl = movie?.backdropUrl ?: series?.backdropUrl ?: ""
    val plot = movie?.plot ?: series?.plot ?: ""
    val year = movie?.year ?: series?.year ?: 0
    val rating = movie?.rating ?: series?.rating ?: 0.0
    val genre = movie?.genre ?: series?.genre ?: ""
    val cast = movie?.cast ?: series?.cast ?: ""
    val director = movie?.director ?: series?.director ?: ""
    val tagline = state.tagline
    val trailerUrl = state.trailerUrl
    val hasBackdrop = isUsableArtworkUrl(backdropUrl)
    val onArtworkError: () -> Unit = { movie?.id?.let(onRepairMovieArtwork) }
    val dimens = LocalIdealPlayerDimens.current
    val scrollState = rememberScrollState()
    val windowSize = LocalWindowInfo.current.containerSize
    val isLandscape = windowSize.width > windowSize.height

    Box(modifier = Modifier.fillMaxSize()) {
        // ─── Backdrop with multi-stop gradient ───
        if (hasBackdrop) {
            PosterImage(
                url = backdropUrl, 
                contentDescription = title, 
                contentScale = ContentScale.Crop,
                decodeClass = ArtworkDecodeClass.Backdrop,
                onError = onArtworkError,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(320.dp)
                    .graphicsLayer { alpha = 0.52f }
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(320.dp)
                    .background(
                        Brush.verticalGradient(
                            0.0f to IdealPlayerColors.Background.copy(alpha = 0.3f),
                            0.3f to IdealPlayerColors.Background.copy(alpha = 0.48f),
                            0.6f to IdealPlayerColors.Background.copy(alpha = 0.82f),
                            1.0f to IdealPlayerColors.Background
                        )
                    )
            )
        }

        Column(modifier = Modifier.fillMaxSize().verticalScroll(scrollState)) {
            // ─── Top bar ───
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                A2IconButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.player_back),
                    onClick = onBack,
                    variant = A2ActionVariant.Ghost
                )
            }

            if (isLandscape) {
                // ─── Landscape: poster + info side by side ───
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = dimens.screenPadding)) {
                    PosterImage(
                        url = posterUrl,
                        contentDescription = title,
                        onError = onArtworkError,
                        modifier = Modifier.width(160.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp))
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.headlineMedium, color = IdealPlayerColors.TextPrimary)
                        if (tagline.isNotBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(tagline, style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic), 
                                color = IdealPlayerColors.TextTertiary, maxLines = 2)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        DetailMetaRow(
                            year = year,
                            rating = rating,
                            genre = genre,
                            runtime = movie?.duration ?: 0,
                            seasonCount = if (series != null) state.seasons.size else 0,
                            episodeCount = series?.episodeCount ?: 0
                        )
                        // Overview
                        if (plot.isNotBlank()) { 
                            Spacer(modifier = Modifier.height(8.dp))
                            ExpandableOverview(plot)
                        } else if (state.isEnrichingMetadata) {
                            Spacer(modifier = Modifier.height(8.dp))
                            MetadataLoadingPlaceholder()
                        }
                        MetadataLoadingIndicator(state.isEnrichingMetadata)
                        Spacer(modifier = Modifier.height(12.dp))
                        DetailActionButtons(state, onToggleFavorite, onPlay, trailerUrl)
                    }
                }
            } else {
                // ─── Portrait: hero header ───
                Spacer(modifier = Modifier.height(if (hasBackdrop) 160.dp else 8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = dimens.screenPadding),
                    verticalAlignment = Alignment.Bottom
                ) {
                    PosterImage(
                        url = posterUrl, 
                        contentDescription = title,
                        onError = onArtworkError,
                        modifier = Modifier
                            .width(120.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(12.dp))
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            title, 
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold), 
                            color = IdealPlayerColors.TextPrimary,
                            maxLines = 3, 
                            overflow = TextOverflow.Ellipsis
                        )
                        // Tagline
                        if (tagline.isNotBlank()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                tagline,
                                style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                                color = IdealPlayerColors.TextTertiary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        DetailMetaRow(
                            year = year,
                            rating = rating,
                            genre = genre,
                            runtime = movie?.duration ?: 0,
                            seasonCount = if (series != null) state.seasons.size else 0,
                            episodeCount = series?.episodeCount ?: 0
                        )
                    }
                }

                // ─── Action Row ───
                Spacer(modifier = Modifier.height(16.dp))
                Row(modifier = Modifier.padding(horizontal = dimens.screenPadding)) {
                    DetailActionButtons(state, onToggleFavorite, onPlay, trailerUrl)
                }

                // ─── Overview / Description ───
                if (plot.isNotBlank()) {
                    Spacer(modifier = Modifier.height(16.dp))
                    ExpandableOverview(
                        text = plot,
                        modifier = Modifier.padding(horizontal = dimens.screenPadding)
                    )
                } else if (state.isEnrichingMetadata) {
                    Spacer(modifier = Modifier.height(16.dp))
                    MetadataLoadingPlaceholder(Modifier.padding(horizontal = dimens.screenPadding))
                }
                MetadataLoadingIndicator(state.isEnrichingMetadata, Modifier.padding(horizontal = dimens.screenPadding))
            }

            // ─── Metadata info sections ───
            // Always show these sections when data is available, regardless of other fields
            val sectionPadding = Modifier.padding(horizontal = dimens.screenPadding)

            // Genre chips (if not already shown in meta row, show as chips for better visibility)
            if (genre.isNotBlank() && genre.contains(",")) {
                Spacer(modifier = Modifier.height(16.dp))
                GenreChipsRow(genre, sectionPadding)
            }

            // Cast
            if (cast.isNotBlank()) {
                Spacer(modifier = Modifier.height(16.dp))
                DetailInfoSection(
                    label = stringResource(R.string.cast),
                    value = cast,
                    modifier = sectionPadding
                )
            }

            // Director / Creator
            if (director.isNotBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                DetailInfoSection(
                    label = stringResource(R.string.director),
                    value = director,
                    modifier = sectionPadding
                )
            }

            // ─── Rating display (when available and substantial) ───
            if (rating > 0 && plot.isNotBlank()) {
                Spacer(modifier = Modifier.height(16.dp))
                RatingBar(rating, sectionPadding)
            }

            // ─── Episodes section for series ───
            if (series != null) {
                Spacer(modifier = Modifier.height(20.dp))
                HorizontalDivider(color = IdealPlayerColors.DividerColor, modifier = sectionPadding)
                Spacer(modifier = Modifier.height(12.dp))

                if (series.seriesId > 0) {
                    A2ActionButton(
                        text = stringResource(R.string.refresh_episodes),
                        onClick = onRefreshEpisodes,
                        enabled = !state.isLoadingEpisodes,
                        variant = A2ActionVariant.Secondary,
                        modifier = sectionPadding.testTag("detail-refresh")
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }
                if (state.isLoadingEpisodes) {
                    Row(
                        modifier = sectionPadding,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = IdealPlayerColors.Primary)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(stringResource(R.string.loading_episodes), style = MaterialTheme.typography.bodyMedium, color = IdealPlayerColors.TextSecondary)
                    }
                } else if (state.seasons.isNotEmpty()) {
                    SeasonSelector(
                        seasons = state.seasons,
                        selected = state.selectedSeason,
                        isTv = false,
                        modifier = sectionPadding
                    ) { onSelectSeason(it) }
                    Spacer(modifier = Modifier.height(8.dp))
                    state.episodes.forEach { ep ->
                        EpisodeRow(ep, false) { onPlay(ep.streamUrl, "${series.name} S${ep.seasonNumber}E${ep.episodeNumber}", ep.id, "SERIES", ep.resumePosition) }
                    }
                } else {
                    Column(modifier = sectionPadding) {
                        Text(stringResource(state.episodeError ?: R.string.no_episodes_available),
                            style = MaterialTheme.typography.bodyMedium, color = IdealPlayerColors.TextTertiary)
                        if (state.episodeError != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            A2ActionButton(
                                text = stringResource(R.string.retry),
                                onClick = onRefreshEpisodes,
                                variant = A2ActionVariant.Secondary
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
// Enhanced shared detail composables
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

@Composable
private fun ExpandableOverview(text: String, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    val maxLines = if (expanded) Int.MAX_VALUE else 4
    
    Column(modifier = modifier) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = IdealPlayerColors.TextSecondary,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis
        )
        // Show expand/collapse only if text is likely longer than 4 lines
        if (text.length > 200) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (expanded) {
                    stringResource(R.string.a2_overview_collapse)
                } else {
                    stringResource(R.string.a2_overview_expand)
                },
                style = MaterialTheme.typography.labelMedium,
                color = IdealPlayerColors.Primary,
                modifier = Modifier.clickable { expanded = !expanded }
            )
        }
    }
}

@Composable
private fun MetadataLoadingPlaceholder(modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        repeat(3) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(if (it == 2) 0.6f else 1f)
                    .height(14.dp)
                    .padding(vertical = 2.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(IdealPlayerColors.SurfaceVariant.copy(alpha = 0.5f))
            )
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Composable
private fun MetadataLoadingIndicator(isLoading: Boolean, modifier: Modifier = Modifier) {
    if (isLoading) {
        Spacer(modifier = Modifier.height(8.dp))
        Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = IdealPlayerColors.TextTertiary)
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.loading_details), style = MaterialTheme.typography.bodySmall, color = IdealPlayerColors.TextTertiary)
        }
    }
}

@Composable
private fun DetailMetaChip(text: String) {
    Surface(shape = RoundedCornerShape(6.dp), color = IdealPlayerColors.SurfaceVariant) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = IdealPlayerColors.TextSecondary,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun DetailMetaRow(
    year: Int,
    rating: Double,
    genre: String,
    runtime: Int = 0,
    seasonCount: Int = 0,
    episodeCount: Int = 0
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp), 
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.horizontalScroll(rememberScrollState())
    ) {
        if (year > 0) {
            Surface(shape = RoundedCornerShape(6.dp), color = IdealPlayerColors.Primary.copy(alpha = 0.15f)) {
                Text(year.toString(), style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), 
                    color = IdealPlayerColors.Primary, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
            }
        }
        if (rating > 0) {
            Surface(shape = RoundedCornerShape(6.dp), color = IdealPlayerColors.RatingStarColor.copy(alpha = 0.15f)) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        Icons.Filled.Star, 
                        contentDescription = null, 
                        tint = IdealPlayerColors.RatingStarColor,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        String.format(java.util.Locale.US, "%.1f", rating), 
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), 
                        color = IdealPlayerColors.RatingStarColor
                    )
                }
            }
        }
        if (runtime > 0) DetailMetaChip(com.idealplayer.app.ui.components.runtimeLabel(runtime))
        if (seasonCount > 1) {
            DetailMetaChip(pluralStringResource(R.plurals.detail_season_count, seasonCount, seasonCount))
        }
        if (episodeCount > 0) {
            DetailMetaChip(pluralStringResource(R.plurals.detail_episode_count, episodeCount, episodeCount))
        }
        if (genre.isNotBlank()) {
            val shortGenre = genre.split(",").take(2).joinToString(", ") { it.trim() }
            Text(
                shortGenre, 
                style = MaterialTheme.typography.bodySmall, 
                color = IdealPlayerColors.TextTertiary,
                maxLines = 1, 
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun GenreChipsRow(genre: String, modifier: Modifier = Modifier) {
    val genres = genre.split(",").map { it.trim() }.filter { it.isNotBlank() }
    LazyRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(genres) { g ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = IdealPlayerColors.SurfaceVariant,
                border = BorderStroke(0.5.dp, IdealPlayerColors.DividerColor)
            ) {
                Text(
                    g,
                    style = MaterialTheme.typography.labelSmall,
                    color = IdealPlayerColors.TextSecondary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun RatingBar(rating: Double, modifier: Modifier = Modifier) {
    val normalizedRating = normalizeContentRating(rating)
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        val starRating = normalizedRating / 2
        val filledStars = starRating.toInt().coerceIn(0, 5)
        val halfStar = filledStars < 5 && starRating - filledStars >= 0.5
        repeat(filledStars) {
            Icon(Icons.Filled.Star, contentDescription = null, tint = IdealPlayerColors.RatingStarColor, modifier = Modifier.size(18.dp))
        }
        if (halfStar) {
            @Suppress("DEPRECATION")
            Icon(Icons.Filled.StarHalf, contentDescription = null, tint = IdealPlayerColors.RatingStarColor, modifier = Modifier.size(18.dp))
        }
        repeat((5 - filledStars - if (halfStar) 1 else 0).coerceAtLeast(0)) {
            Icon(Icons.Filled.StarBorder, contentDescription = null, tint = IdealPlayerColors.TextTertiary.copy(alpha = 0.4f), modifier = Modifier.size(18.dp))
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            String.format(java.util.Locale.US, "%.1f / 10", normalizedRating),
            style = MaterialTheme.typography.labelMedium,
            color = IdealPlayerColors.TextTertiary
        )
    }
}

internal fun normalizeContentRating(rating: Double): Double = when {
    !rating.isFinite() -> 0.0
    else -> rating.coerceIn(0.0, 10.0)
}

@Composable
private fun DetailActionButtons(
    state: DetailState,
    onToggleFavorite: () -> Unit,
    onPlay: (String, String, Long, String, Long) -> Unit,
    trailerUrl: String = "",
    isTv: Boolean = false
) {
    val movie = state.movie
    val series = state.series
    val context = LocalContext.current
    // The TV layout passes no explicit URL; it used to drop the trailer entirely.
    val effectiveTrailerUrl = trailerUrl.ifBlank { state.trailerUrl }
    val trailerUnavailable = stringResource(R.string.detail_trailer_unavailable)
    val onOpenTrailer: () -> Unit = {
        if (!openTrailer(context, effectiveTrailerUrl)) {
            android.widget.Toast.makeText(context, trailerUnavailable, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    val resumeEpisode = state.resumeEpisode ?: state.episodes.firstOrNull()
    val hasMoviePlayback = movie?.playbackAvailable == true
    val hasSeriesPlayback = resumeEpisode?.playbackAvailable == true
    val primaryActionFocusRequester = remember(isTv, movie?.id, series?.id) { FocusRequester() }
    var hasRequestedInitialTvFocus by remember(isTv, movie?.id, series?.id) {
        mutableStateOf(false)
    }

    val canFocusPrimaryAction = isTv && (hasMoviePlayback || hasSeriesPlayback)

    LaunchedEffect(canFocusPrimaryAction, movie?.id, series?.id, resumeEpisode?.id) {
        // Episode loading, season selection and metadata enrichment all update this state.
        // Re-requesting the play button on each update pulled focus away from a selected
        // season/episode. Request it only when the detail screen first becomes playable.
        if (canFocusPrimaryAction && !hasRequestedInitialTvFocus) {
            androidx.compose.runtime.withFrameNanos { }
            runCatching {
                primaryActionFocusRequester.requestFocus()
            }
            hasRequestedInitialTvFocus = true
        }
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (movie != null) {
            A2ActionButton(
                text = if (movie.resumePosition > 0) stringResource(R.string.action_resume) else stringResource(R.string.action_play),
                icon = Icons.Filled.PlayArrow,
                enabled = hasMoviePlayback,
                modifier = Modifier.testTag("detail-play")
                    .then(if (isTv) Modifier.focusRequester(primaryActionFocusRequester) else Modifier),
                onClick = { onPlay(movie.streamUrl, movie.name, movie.id, "MOVIE", movie.resumePosition) }
            )
        } else if (series != null) {
            A2ActionButton(
                text = when {
                    (resumeEpisode?.resumePosition ?: 0L) > 0L -> stringResource(
                        R.string.action_resume_episode,
                        resumeEpisode?.seasonNumber ?: state.selectedSeason,
                        resumeEpisode?.episodeNumber ?: 1
                    )
                    state.isLoadingEpisodes -> stringResource(R.string.loading_episodes)
                    resumeEpisode != null -> stringResource(
                        R.string.action_play_episode,
                        resumeEpisode.seasonNumber,
                        resumeEpisode.episodeNumber
                    )
                    else -> stringResource(R.string.action_play)
                },
                icon = Icons.Filled.PlayArrow,
                enabled = hasSeriesPlayback,
                loading = state.isLoadingEpisodes,
                modifier = Modifier.testTag("detail-play")
                    .then(if (isTv) Modifier.focusRequester(primaryActionFocusRequester) else Modifier),
                onClick = {
                    val playableEpisode = resumeEpisode ?: return@A2ActionButton
                    onPlay(
                        playableEpisode.streamUrl,
                        "${series.name} S${playableEpisode.seasonNumber}E${playableEpisode.episodeNumber}",
                        playableEpisode.id,
                        "SERIES",
                        playableEpisode.resumePosition
                    )
                }
            )

            val nextEpisode = state.nextEpisode
            if (nextEpisode != null) {
                A2ActionButton(
                    onClick = {
                        onPlay(
                            nextEpisode.streamUrl,
                            "${series.name} S${nextEpisode.seasonNumber}E${nextEpisode.episodeNumber}",
                            nextEpisode.id,
                            "SERIES",
                            nextEpisode.resumePosition
                        )
                    },
                    text = stringResource(R.string.next_episode),
                    modifier = Modifier.testTag("detail-next"),
                    icon = Icons.Filled.SkipNext,
                    variant = A2ActionVariant.Secondary
                )
            }
        }

        if (isTv && effectiveTrailerUrl.isNotBlank()) {
            A2ActionButton(
                text = stringResource(R.string.a2_trailer),
                icon = Icons.Filled.Movie,
                modifier = Modifier.testTag("detail-trailer"),
                variant = A2ActionVariant.Secondary,
                onClick = onOpenTrailer
            )
        }

        // Favorite button
        A2IconButton(
            icon = if (state.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
            contentDescription = stringResource(
                if (state.isFavorite) R.string.remove_from_favorites else R.string.add_to_favorites
            ),
            selected = state.isFavorite,
            modifier = Modifier.testTag("detail-favorite"),
            onClick = onToggleFavorite
        )

        // Trailer (when TMDB has one). On TV it sits next to Play; on mobile it follows the
        // heart, labelled, so it never reads as a second play button when the row wraps.
        if (!isTv && effectiveTrailerUrl.isNotBlank()) {
            A2ActionButton(
                text = stringResource(R.string.a2_trailer),
                icon = Icons.Filled.Movie,
                modifier = Modifier.testTag("detail-trailer"),
                variant = A2ActionVariant.Secondary,
                onClick = onOpenTrailer
            )
        }
    }
}

@Composable
private fun DetailInfoSection(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            label, 
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), 
            color = IdealPlayerColors.TextTertiary,
            letterSpacing = 0.5.sp
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            value, 
            style = MaterialTheme.typography.bodyMedium, 
            color = IdealPlayerColors.TextSecondary,
            maxLines = 4, 
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun SeasonSelector(
    seasons: List<Int>,
    selected: Int,
    isTv: Boolean,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit
) {
    LazyRow(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(seasons, key = { it }) { season ->
            if (isTv) {
                TvSeasonChip(
                    season = season,
                    isSelected = season == selected,
                    onClick = { onSelect(season) }
                )
            } else {
                A2ActionButton(
                    text = stringResource(R.string.season_format, season),
                    onClick = { onSelect(season) },
                    variant = A2ActionVariant.Ghost,
                    selected = season == selected
                )
            }
        }
    }
}

@Composable
private fun EpisodeRow(
    episode: Episode,
    isTv: Boolean,
    onPlay: () -> Unit
) {
    if (isTv) {
        TvEpisodeRow(
            episode = episode,
            onPlay = onPlay
        )
        return
    }

    var isFocused by remember { mutableStateOf(false) }
    val dimens = LocalIdealPlayerDimens.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = dimens.screenPadding, vertical = 3.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (isFocused) IdealPlayerColors.SurfaceVariant else IdealPlayerColors.CardBackground)
            .then(if (isFocused) Modifier.border(1.dp, IdealPlayerColors.FocusBorder, RoundedCornerShape(10.dp)) else Modifier)
            .clickable(onClick = onPlay)
            .onFocusChanged { isFocused = it.isFocused }
            .focusable()
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                stringResource(R.string.episode_format, episode.episodeNumber, episode.name),
                style = MaterialTheme.typography.titleSmall,
                color = IdealPlayerColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (episode.plot.isNotBlank()) {
                Text(episode.plot, style = MaterialTheme.typography.bodySmall, color = IdealPlayerColors.TextTertiary,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (episode.durationMinutes > 0) {
                Text(com.idealplayer.app.ui.components.runtimeLabel(episode.durationMinutes),
                    style = MaterialTheme.typography.labelSmall, color = IdealPlayerColors.TextTertiary)
            }
        }
        if (episode.lastPosition > 0) {
            Spacer(modifier = Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = IdealPlayerColors.SurfaceSelected,
                border = BorderStroke(1.dp, IdealPlayerColors.SelectedBorder)
            ) {
                Text(stringResource(if (episode.isWatchedToEnd) R.string.episode_watched else R.string.action_resume), style = MaterialTheme.typography.labelSmall, color = IdealPlayerColors.Secondary,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Icon(Icons.Filled.PlayCircle, stringResource(R.string.action_play), tint = IdealPlayerColors.Primary, modifier = Modifier.size(28.dp))
    }
}

@Composable
private fun TvSeasonChip(
    season: Int,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    A2ActionButton(
        text = stringResource(R.string.season_format, season),
        onClick = onClick,
        variant = A2ActionVariant.Ghost,
        selected = isSelected
    )
}

@Composable
private fun TvEpisodeRow(
    episode: Episode,
    modifier: Modifier = Modifier,
    onPlay: () -> Unit
) {
    val interactionSource = remember(episode.id, episode.episodeNumber, episode.lastPosition) { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val episodeShape = RoundedCornerShape(20.dp)
    val focusState = rememberTvFocusVisualState(
        isFocused = isFocused,
        isSelected = episode.lastPosition > 0L,
        defaultSurface = IdealPlayerColors.CardBackground,
        selectedSurface = IdealPlayerColors.SurfaceSelected,
        focusedSurface = IdealPlayerColors.SurfaceFocus,
        selectedFocusedSurface = IdealPlayerColors.SurfaceFocus
    )
    val watchedFraction = if (episode.lastPosition > 0L && episode.totalDuration > 0L) {
        (episode.lastPosition.toFloat() / episode.totalDuration).coerceIn(0f, 1f)
    } else null
    val episodeTitle = episode.name.ifBlank {
        stringResource(R.string.episode_format, episode.episodeNumber, "").trimEnd(' ', '—')
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = focusState.scale
                scaleY = focusState.scale
            }
            .clip(episodeShape)
            .background(focusState.backgroundColor)
            .border(focusState.borderWidth, focusState.borderColor, episodeShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onPlay
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (isFocused) IdealPlayerColors.Primary
                        else IdealPlayerColors.GlassBackground
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = episode.episodeNumber.toString().padStart(2, '0'),
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                    color = if (isFocused) Color.White else IdealPlayerColors.TextPrimary
                )
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = episodeTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = focusState.contentColor,
                    fontWeight = if (isFocused) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (episode.plot.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = episode.plot,
                        style = MaterialTheme.typography.bodySmall,
                        color = focusState.secondaryContentColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (episode.durationMinutes > 0) {
                        Text(
                            text = com.idealplayer.app.ui.components.runtimeLabel(episode.durationMinutes),
                            style = MaterialTheme.typography.labelMedium,
                            color = focusState.secondaryContentColor
                        )
                    }
                    if (episode.lastPosition > 0) {
                        if (episode.durationMinutes > 0) Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stringResource(
                                if (episode.isWatchedToEnd) R.string.episode_watched else R.string.action_resume
                            ),
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = IdealPlayerColors.Secondary
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Icon(
                imageVector = Icons.Filled.PlayCircle,
                contentDescription = stringResource(R.string.action_play),
                tint = if (isFocused) IdealPlayerColors.Primary else focusState.secondaryContentColor,
                modifier = Modifier.size(34.dp)
            )
        }
        if (watchedFraction != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(IdealPlayerColors.GlassBackground)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(watchedFraction)
                        .fillMaxHeight()
                        .background(IdealPlayerColors.Primary)
                )
            }
        }
    }
}

internal fun Movie.mergeWith(metadata: MetadataResult?): Movie {
    metadata ?: return this

    return copy(
        posterUrl = if (!isUsableArtworkUrl(posterUrl) && isUsableArtworkUrl(metadata.posterUrl)) metadata.posterUrl else posterUrl,
        backdropUrl = if (!isUsableArtworkUrl(backdropUrl) && isUsableArtworkUrl(metadata.backdropUrl)) metadata.backdropUrl else backdropUrl,
        genre = metadata.genre.ifBlank { genre },
        plot = metadata.overview.ifBlank { plot },
        cast = metadata.cast.ifBlank { cast },
        director = metadata.director.ifBlank { director },
        year = if (year == 0 && metadata.year > 0) metadata.year else year,
        duration = if (duration == 0 && metadata.runtime > 0) metadata.runtime else duration,
        rating = if (rating == 0.0 && metadata.rating > 0) metadata.rating else rating,
        imdbId = if (imdbId.isBlank() && metadata.imdbId.isNotBlank()) metadata.imdbId else imdbId,
        tmdbId = if (tmdbId == 0 && metadata.tmdbId > 0) metadata.tmdbId else tmdbId
    )
}

internal fun Series.mergeWith(metadata: MetadataResult?): Series {
    metadata ?: return this

    return copy(
        posterUrl = if (!isUsableArtworkUrl(posterUrl) && isUsableArtworkUrl(metadata.posterUrl)) metadata.posterUrl else posterUrl,
        backdropUrl = if (!isUsableArtworkUrl(backdropUrl) && isUsableArtworkUrl(metadata.backdropUrl)) metadata.backdropUrl else backdropUrl,
        genre = metadata.genre.ifBlank { genre },
        plot = metadata.overview.ifBlank { plot },
        cast = metadata.cast.ifBlank { cast },
        director = metadata.director.ifBlank { director },
        year = if (year == 0 && metadata.year > 0) metadata.year else year,
        rating = if (rating == 0.0 && metadata.rating > 0) metadata.rating else rating,
        imdbId = if (imdbId.isBlank() && metadata.imdbId.isNotBlank()) metadata.imdbId else imdbId,
        tmdbId = if (tmdbId == 0 && metadata.tmdbId > 0) metadata.tmdbId else tmdbId
    )
}

internal fun findAdjacentEpisode(
    episodes: List<Episode>,
    currentEpisode: Episode?,
    direction: Int
): Episode? {
    if (currentEpisode == null || episodes.isEmpty()) return null

    val index = episodes.indexOfFirst { it.id == currentEpisode.id }
    if (index == -1) return null

    val targetIndex = index + direction
    return episodes.getOrNull(targetIndex)
}
