package com.idealplayer.app.ui.settings

import android.content.ClipData
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.idealplayer.app.R
import com.idealplayer.app.core.designsystem.theme.A2Shape
import com.idealplayer.app.core.designsystem.theme.A2Spacing
import com.idealplayer.app.core.designsystem.theme.IdealPlayerColors
import com.idealplayer.app.core.licenses.LicenseEntry
import com.idealplayer.app.ui.components.a2.A2ActionButton
import com.idealplayer.app.ui.components.a2.A2ActionVariant
import com.idealplayer.app.ui.components.a2.A2Dialog
import com.idealplayer.app.ui.components.a2.A2DialogShell
import com.idealplayer.app.ui.components.createQrCode
import kotlinx.coroutines.launch

private const val PRIVACY_POLICY_URL = "https://idealplayer.netlify.app/privacy"

private enum class AboutDialog { PRIVACY, LICENSES, SUPPORT }

/** Privacy policy, open source licences and support information in Settings > General. */
@Composable
internal fun AboutActions(isTv: Boolean, viewModel: AboutViewModel = hiltViewModel()) {
    val uriHandler = LocalUriHandler.current
    val report by viewModel.supportReport.collectAsStateWithLifecycle()
    val focusRequesters = remember { AboutDialog.entries.associateWith { FocusRequester() } }
    var dialog by remember { mutableStateOf<AboutDialog?>(null) }
    var lastDialog by remember { mutableStateOf<AboutDialog?>(null) }

    LaunchedEffect(dialog) {
        val closed = lastDialog
        lastDialog = dialog
        // A remote needs a focused button again once the dialog window is gone.
        if (isTv && dialog == null && closed != null) {
            withFrameNanos { }
            runCatching { focusRequesters.getValue(closed).requestFocus() }
        }
    }

    AboutButton(Icons.Filled.PrivacyTip, R.string.privacy_policy, focusRequesters.getValue(AboutDialog.PRIVACY)) {
        // Most TVs have no browser, so the address is shown as a code for the phone.
        if (isTv) {
            dialog = AboutDialog.PRIVACY
        } else {
            runCatching { uriHandler.openUri(PRIVACY_POLICY_URL) }.onFailure { dialog = AboutDialog.PRIVACY }
        }
    }
    AboutButton(Icons.Filled.Description, R.string.open_source_licenses, focusRequesters.getValue(AboutDialog.LICENSES)) {
        viewModel.loadLicenses()
        dialog = AboutDialog.LICENSES
    }
    AboutButton(Icons.Filled.BugReport, R.string.support_information, focusRequesters.getValue(AboutDialog.SUPPORT)) {
        viewModel.openSupportReport()
        dialog = AboutDialog.SUPPORT
    }

    when (dialog) {
        AboutDialog.PRIVACY -> PrivacyDialog(onDismiss = { dialog = null })
        AboutDialog.LICENSES -> LicensesDialog(viewModel, onDismiss = { dialog = null })
        AboutDialog.SUPPORT -> report?.let { text ->
            SupportDialog(
                report = text,
                isTv = isTv,
                onDismiss = {
                    dialog = null
                    viewModel.closeSupportReport()
                }
            )
        }
        null -> Unit
    }
}

@Composable
private fun AboutButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: Int,
    focusRequester: FocusRequester,
    onClick: () -> Unit
) {
    A2ActionButton(
        text = stringResource(label),
        onClick = onClick,
        icon = icon,
        variant = A2ActionVariant.Ghost,
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .padding(vertical = A2Spacing.xs)
    )
}

@Composable
private fun PrivacyDialog(onDismiss: () -> Unit) {
    val qrCode = remember { createQrCode(PRIVACY_POLICY_URL) }
    A2Dialog(onDismissRequest = onDismiss) {
        A2DialogShell(
            title = stringResource(R.string.privacy_policy),
            message = stringResource(R.string.privacy_policy_scan),
            modifier = Modifier.padding(A2Spacing.md),
            content = {
                Spacer(Modifier.height(A2Spacing.md))
                qrCode?.let {
                    Image(
                        bitmap = it.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier
                            .size(200.dp)
                            .background(Color.White, A2Shape.medium)
                            .padding(A2Spacing.sm)
                    )
                }
                Spacer(Modifier.height(A2Spacing.sm))
                Text(PRIVACY_POLICY_URL, style = MaterialTheme.typography.bodyMedium, color = IdealPlayerColors.TextPrimary)
            },
            actions = { CloseButton(onDismiss) }
        )
    }
}

@Composable
private fun SupportDialog(report: String, isTv: Boolean, onDismiss: () -> Unit) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    A2Dialog(onDismissRequest = onDismiss) {
        A2DialogShell(
            title = stringResource(R.string.support_information),
            message = stringResource(
                if (isTv) R.string.support_information_message_tv else R.string.support_information_message
            ),
            modifier = Modifier.padding(A2Spacing.md),
            content = {
                Spacer(Modifier.height(A2Spacing.md))
                Text(
                    report,
                    style = MaterialTheme.typography.bodySmall,
                    color = IdealPlayerColors.TextPrimary,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            actions = {
                if (!isTv) {
                    A2ActionButton(
                        text = stringResource(R.string.action_copy),
                        onClick = {
                            scope.launch {
                                clipboard.setClipEntry(
                                    ClipEntry(ClipData.newPlainText("IdealPlayer support", report))
                                )
                                onDismiss()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(A2Spacing.sm))
                }
                CloseButton(onDismiss)
            }
        )
    }
}

@Composable
private fun CloseButton(onDismiss: () -> Unit) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { focusRequester.requestFocus() }
    }
    A2ActionButton(
        text = stringResource(R.string.close),
        onClick = onDismiss,
        variant = A2ActionVariant.Ghost,
        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester)
    )
}

@Composable
private fun LicensesDialog(viewModel: AboutViewModel, onDismiss: () -> Unit) {
    val licenses by viewModel.licenses.collectAsStateWithLifecycle()
    val open by viewModel.openLicense.collectAsStateWithLifecycle()
    var lastOpened by remember { mutableStateOf<LicenseEntry?>(null) }

    A2Dialog(
        onDismissRequest = { if (open != null) viewModel.closeLicense() else onDismiss() }
    ) {
        Surface(
            modifier = Modifier
                .padding(A2Spacing.md)
                .widthIn(max = 840.dp)
                .fillMaxWidth()
                .fillMaxHeight(0.9f),
            shape = A2Shape.extraLarge,
            color = IdealPlayerColors.Surface,
            contentColor = IdealPlayerColors.TextPrimary
        ) {
            Column(Modifier.padding(A2Spacing.lg)) {
                Text(
                    open?.entry?.title ?: stringResource(R.string.open_source_licenses),
                    style = MaterialTheme.typography.titleLarge
                )
                Spacer(Modifier.height(A2Spacing.sm))
                val license = open
                when {
                    license != null && license.blocks != null ->
                        LicenseText(license.blocks, Modifier.weight(1f))
                    license != null || licenses.isEmpty() ->
                        Column(Modifier.weight(1f)) { CircularProgressIndicator(color = IdealPlayerColors.Primary) }
                    else -> LicenseList(
                        licenses = licenses,
                        focusOn = lastOpened,
                        onOpen = {
                            lastOpened = it
                            viewModel.openLicense(it)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(A2Spacing.sm))
                A2ActionButton(
                    text = stringResource(if (license != null) R.string.license_back_to_list else R.string.close),
                    onClick = { if (license != null) viewModel.closeLicense() else onDismiss() },
                    variant = A2ActionVariant.Ghost,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun LicenseList(
    licenses: List<LicenseEntry>,
    focusOn: LicenseEntry?,
    onOpen: (LicenseEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val start = licenses.indexOf(focusOn).coerceAtLeast(0)
    val state = androidx.compose.foundation.lazy.rememberLazyListState(start)
    LazyColumn(modifier, state = state, verticalArrangement = Arrangement.spacedBy(A2Spacing.xs)) {
        itemsIndexed(licenses) { index, entry ->
            FocusableBlock(requestFocus = index == start, onClick = { onOpen(entry) }) {
                Column(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalArrangement = Arrangement.Center) {
                    Text(entry.title, style = MaterialTheme.typography.bodyMedium, color = IdealPlayerColors.TextPrimary)
                    if (entry.detail.isNotBlank()) {
                        Text(entry.detail, style = MaterialTheme.typography.bodySmall, color = IdealPlayerColors.TextSecondary)
                    }
                }
            }
        }
    }
}

/** Every block takes focus, which is what lets a remote scroll through the text. */
@Composable
private fun LicenseText(blocks: List<String>, modifier: Modifier = Modifier) {
    LazyColumn(modifier) {
        itemsIndexed(blocks) { index, block ->
            FocusableBlock(requestFocus = index == 0, onClick = null) {
                Text(block, style = MaterialTheme.typography.bodySmall, color = IdealPlayerColors.TextSecondary)
            }
        }
    }
}

@Composable
private fun FocusableBlock(requestFocus: Boolean, onClick: (() -> Unit)?, content: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusRequester = remember { FocusRequester() }
    if (requestFocus) {
        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { focusRequester.requestFocus() }
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .border(1.dp, if (focused) IdealPlayerColors.Primary else Color.Transparent, A2Shape.medium)
            .then(
                if (onClick != null) {
                    Modifier.clickable(interaction, indication = null, onClick = onClick)
                } else {
                    Modifier.focusable(interactionSource = interaction)
                }
            )
            .padding(horizontal = A2Spacing.sm, vertical = A2Spacing.xs)
    ) { content() }
}
