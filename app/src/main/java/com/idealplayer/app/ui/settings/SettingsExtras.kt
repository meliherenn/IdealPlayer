package com.idealplayer.app.ui.settings

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.idealplayer.app.R
import com.idealplayer.app.core.database.ProviderAccountEntity
import com.idealplayer.app.core.designsystem.theme.A2Shape
import com.idealplayer.app.core.designsystem.theme.A2Spacing
import com.idealplayer.app.core.designsystem.theme.IdealPlayerColors
import com.idealplayer.app.core.designsystem.theme.LocalIdealPlayerDimens
import com.idealplayer.app.core.model.ContentType
import com.idealplayer.app.data.repository.CategoryEditorEntry
import com.idealplayer.app.ui.components.a2.A2ActionButton
import com.idealplayer.app.ui.components.a2.A2ActionVariant
import com.idealplayer.app.ui.components.rememberTvFocusVisualState
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** Whole hours plus the common half/three-quarter hour zones. */
internal val CATCHUP_OFFSET_CHOICES_MINUTES: List<Int> =
    ((-12..14).map { it * 60 } + listOf(-210, 210, 270, 330, 345, 390, 570, 630)).sorted()

internal fun formatUtcOffset(minutes: Int): String {
    val sign = if (minutes < 0) "−" else "+"
    val absolute = abs(minutes)
    return "UTC$sign%02d:%02d".format(java.util.Locale.ROOT, absolute / 60, absolute % 60)
}

/** Days until [expiresAt], rounded up, or null when the expiry is unknown or unlimited. */
internal fun accountDaysLeft(expiresAt: Long, now: Long = System.currentTimeMillis()): Long? {
    if (expiresAt <= 0L) return null
    val remaining = expiresAt - now
    return if (remaining <= 0L) 0L else (remaining + TimeUnit.DAYS.toMillis(1) - 1) / TimeUnit.DAYS.toMillis(1)
}

@Composable
internal fun ProviderAccountPanel(account: ProviderAccountEntity, refreshFailed: Boolean) {
    val unknown = stringResource(R.string.account_unknown)
    val dateFormat = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
    val daysLeft = accountDaysLeft(account.expiresAt)
    val expiry = when {
        account.expiresAt == ProviderAccountEntity.EXPIRY_NEVER -> stringResource(R.string.account_expiry_never)
        daysLeft == null -> unknown
        daysLeft == 0L -> stringResource(R.string.account_expired, dateFormat.format(Date(account.expiresAt)))
        else -> pluralStringResource(
            R.plurals.account_expiry_days_left, daysLeft.toInt(),
            dateFormat.format(Date(account.expiresAt)), daysLeft.toInt()
        )
    }
    val warning = daysLeft != null && daysLeft <= ACCOUNT_EXPIRY_WARNING_DAYS
    Column(verticalArrangement = Arrangement.spacedBy(A2Spacing.xs), modifier = Modifier.padding(vertical = A2Spacing.xs)) {
        Text(
            stringResource(R.string.settings_account_title),
            style = MaterialTheme.typography.titleSmall,
            color = IdealPlayerColors.TextSecondary
        )
        AccountInfoRow(stringResource(R.string.account_status), account.status.ifBlank { unknown })
        AccountInfoRow(stringResource(R.string.account_expires), expiry, highlight = warning)
        AccountInfoRow(
            stringResource(R.string.account_connections),
            stringResource(
                R.string.account_connections_value,
                account.activeConnections.takeIf { it >= 0 }?.toString() ?: unknown,
                account.maxConnections.takeIf { it >= 0 }?.toString() ?: unknown
            )
        )
        if (account.isTrial) AccountInfoRow(stringResource(R.string.account_trial), "✓")
        if (account.serverTimezone.isNotBlank()) {
            AccountInfoRow(stringResource(R.string.account_server_timezone), account.serverTimezone)
        }
        if (refreshFailed) {
            Text(
                stringResource(R.string.account_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = IdealPlayerColors.Error,
                modifier = Modifier.padding(horizontal = A2Spacing.sm)
            )
        }
    }
}

internal const val ACCOUNT_EXPIRY_WARNING_DAYS = 7L

@Composable
private fun AccountInfoRow(label: String, value: String, highlight: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(IdealPlayerColors.CardBackground, A2Shape.medium)
            .border(1.dp, if (highlight) IdealPlayerColors.Error else IdealPlayerColors.CardBorder, A2Shape.medium)
            .padding(horizontal = A2Spacing.md, vertical = A2Spacing.sm),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = IdealPlayerColors.TextSecondary)
        Spacer(Modifier.width(A2Spacing.sm))
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = if (highlight) IdealPlayerColors.Error else IdealPlayerColors.TextPrimary
        )
    }
}

private enum class EditorAction { TOGGLE, UP, DOWN }

/**
 * Category visibility/order editor. Every row exposes three D-pad targets (show/hide, up, down);
 * after a move the focus follows the moved category so it can be moved repeatedly.
 */
@Composable
internal fun CategoryEditorDialog(
    isTv: Boolean,
    type: ContentType,
    entries: List<CategoryEditorEntry>,
    onSelectType: (ContentType) -> Unit,
    onToggleHidden: (String, Boolean) -> Unit,
    onMove: (String, Int) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val dimens = LocalIdealPlayerDimens.current
    val requesters = remember(type) { mutableMapOf<Pair<String, EditorAction>, FocusRequester>() }
    fun requester(name: String, action: EditorAction) = requesters.getOrPut(name to action) { FocusRequester() }
    var pendingFocus by remember(type) { mutableStateOf<Pair<String, EditorAction>?>(null) }
    val firstTabRequester = remember { FocusRequester() }

    LaunchedEffect(isTv) {
        if (isTv) {
            withFrameNanos { }
            runCatching { firstTabRequester.requestFocus() }
        }
    }
    LaunchedEffect(entries, pendingFocus) {
        val target = pendingFocus ?: return@LaunchedEffect
        if (entries.none { it.name == target.first }) return@LaunchedEffect
        withFrameNanos { }
        runCatching { requester(target.first, target.second).requestFocus() }
        pendingFocus = null
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(if (isTv) 0.82f else 0.94f)
                .widthIn(max = 820.dp),
            shape = A2Shape.extraLarge,
            color = IdealPlayerColors.Surface,
            shadowElevation = 24.dp
        ) {
            Column(modifier = Modifier.padding(A2Spacing.lg), verticalArrangement = Arrangement.spacedBy(A2Spacing.sm)) {
                Text(
                    stringResource(R.string.settings_categories_edit),
                    style = MaterialTheme.typography.titleLarge,
                    color = IdealPlayerColors.TextPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(A2Spacing.sm)) {
                    listOf(
                        ContentType.LIVE to R.string.live_tv,
                        ContentType.MOVIE to R.string.movies,
                        ContentType.SERIES to R.string.series
                    ).forEachIndexed { index, (tabType, label) ->
                        A2ActionButton(
                            text = stringResource(label),
                            onClick = { onSelectType(tabType) },
                            variant = if (tabType == type) A2ActionVariant.Primary else A2ActionVariant.Secondary,
                            selected = tabType == type,
                            modifier = if (index == 0) Modifier.focusRequester(firstTabRequester) else Modifier
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = if (isTv) 420.dp else 480.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(A2Spacing.xs)
                ) {
                    if (entries.isEmpty()) {
                        Text(
                            stringResource(R.string.category_editor_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = IdealPlayerColors.TextSecondary,
                            modifier = Modifier.padding(A2Spacing.md)
                        )
                    }
                    entries.forEachIndexed { index, entry ->
                        key(entry.name) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = dimens.touchTargetMin)
                                    .clip(A2Shape.medium)
                                    .background(IdealPlayerColors.CardBackground)
                                    .padding(horizontal = A2Spacing.md, vertical = A2Spacing.xs),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        entry.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (entry.hidden) IdealPlayerColors.TextTertiary else IdealPlayerColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        if (entry.hidden) {
                                            stringResource(R.string.category_editor_hidden) + " · " +
                                                pluralStringResource(R.plurals.category_editor_count, entry.count, entry.count)
                                        } else {
                                            pluralStringResource(R.plurals.category_editor_count, entry.count, entry.count)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = IdealPlayerColors.TextTertiary
                                    )
                                }
                                EditorIconButton(
                                    isTv = isTv,
                                    icon = if (entry.hidden) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    description = stringResource(
                                        if (entry.hidden) R.string.category_editor_show else R.string.category_editor_hide,
                                        entry.name
                                    ),
                                    focusRequester = requester(entry.name, EditorAction.TOGGLE),
                                    onClick = { onToggleHidden(entry.name, !entry.hidden) }
                                )
                                EditorIconButton(
                                    isTv = isTv,
                                    icon = Icons.Filled.KeyboardArrowUp,
                                    description = stringResource(R.string.category_editor_move_up, entry.name),
                                    enabled = index > 0,
                                    focusRequester = requester(entry.name, EditorAction.UP),
                                    onClick = {
                                        pendingFocus = entry.name to EditorAction.UP
                                        onMove(entry.name, -1)
                                    }
                                )
                                EditorIconButton(
                                    isTv = isTv,
                                    icon = Icons.Filled.KeyboardArrowDown,
                                    description = stringResource(R.string.category_editor_move_down, entry.name),
                                    enabled = index < entries.lastIndex,
                                    focusRequester = requester(entry.name, EditorAction.DOWN),
                                    onClick = {
                                        pendingFocus = entry.name to EditorAction.DOWN
                                        onMove(entry.name, 1)
                                    }
                                )
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(A2Spacing.sm)) {
                    A2ActionButton(
                        text = stringResource(R.string.category_editor_reset),
                        onClick = onReset,
                        variant = A2ActionVariant.Ghost
                    )
                    A2ActionButton(
                        text = stringResource(R.string.close),
                        onClick = onDismiss,
                        variant = A2ActionVariant.Secondary
                    )
                }
            }
        }
    }
}

@Composable
private fun EditorIconButton(
    isTv: Boolean,
    icon: ImageVector,
    description: String,
    focusRequester: FocusRequester,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val focusState = rememberTvFocusVisualState(
        isFocused = isTv && isFocused,
        isSelected = false,
        defaultSurface = IdealPlayerColors.CardBackground,
        selectedSurface = IdealPlayerColors.SurfaceSelected,
        focusedSurface = IdealPlayerColors.SurfaceFocus
    )
    val dimens = LocalIdealPlayerDimens.current
    androidx.compose.foundation.layout.Box(
        modifier = Modifier
            .padding(start = A2Spacing.xs)
            .size(dimens.touchTargetMin)
            .graphicsLayer {
                scaleX = focusState.scale
                scaleY = focusState.scale
            }
            .clip(A2Shape.medium)
            .background(focusState.backgroundColor)
            .border(focusState.borderWidth, focusState.borderColor, A2Shape.medium)
            .focusRequester(focusRequester)
            .semantics { contentDescription = description }
            // Boundary buttons stay focusable (a disabled node would drop D-pad focus after a
            // move to the first/last slot); they simply do nothing.
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = { if (enabled) onClick() }
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (enabled) IdealPlayerColors.TextPrimary else IdealPlayerColors.TextTertiary.copy(alpha = 0.4f)
        )
    }
}
