package com.idealplayer.app.ui.live

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.idealplayer.app.R
import com.idealplayer.app.core.designsystem.theme.A2Shape
import com.idealplayer.app.core.designsystem.theme.IdealPlayerColors

/** The editor owns transient text/selection; the ViewModel retains the published search query.
 * Only this field writes the TV query, including Clear. Model acknowledgements must not reset
 * a newer edit or the caret. A recreated screen starts from the retained ViewModel query.
 */
@Composable
internal fun rememberTvLiveSearchInput(
    initialQuery: String,
    onQueryChange: (String) -> Unit
): TextFieldState {
    val input = remember { TextFieldState(initialQuery) }
    val currentOnQueryChange by rememberUpdatedState(onQueryChange)
    LaunchedEffect(input) {
        snapshotFlow { input.text.toString() }.collect { currentOnQueryChange(it) }
    }
    return input
}

/** Focus browses the TV UI; OK explicitly opens the keyboard. Mobile keeps its existing editor. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun TvLiveSearchField(
    initialQuery: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val input = rememberTvLiveSearchInput(initialQuery, onQueryChange)
    val inputFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var keyboardRequested by remember { mutableStateOf(false) }
    var fieldFocused by remember { mutableStateOf(false) }
    var imeWasVisible by remember { mutableStateOf(false) }
    val imeVisible = WindowInsets.isImeVisible
    LaunchedEffect(imeVisible) {
        if (imeWasVisible && !imeVisible) keyboardRequested = false
        imeWasVisible = imeVisible
    }
    LaunchedEffect(keyboardRequested) {
        if (keyboardRequested) {
            // Enabling input starts the connection; show only if focus is still here.
            withFrameNanos { }
            if (keyboardRequested && fieldFocused) keyboard?.show()
        }
    }
    OutlinedTextField(
        state = input,
        modifier = modifier.height(56.dp).focusRequester(inputFocus).onFocusChanged {
            fieldFocused = it.isFocused
            if (!it.hasFocus) keyboardRequested = false
        }.onPreviewKeyEvent { event ->
            val keyCode = event.nativeKeyEvent.keyCode
            if (fieldFocused && event.type == KeyEventType.KeyDown &&
                (keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
                    (!imeVisible && (keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
                        keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER)))
            ) {
                imeWasVisible = false
                if (keyboardRequested) keyboard?.show()
                keyboardRequested = true
                true
            } else false
        },
        keyboardOptions = KeyboardOptions(showKeyboardOnFocus = keyboardRequested, imeAction = ImeAction.Search),
        onKeyboardAction = { onSearch() },
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = MaterialTheme.typography.bodyLarge,
        placeholder = {
            Text(
                stringResource(R.string.live_search_hint), color = IdealPlayerColors.TextSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        },
        leadingIcon = {
            Icon(Icons.Filled.Search, contentDescription = null,
                tint = IdealPlayerColors.TextSecondary, modifier = Modifier.size(24.dp))
        },
        trailingIcon = if (input.text.isNotEmpty()) {
            {
                IconButton(onClick = {
                    input.clearText()
                    inputFocus.requestFocus()
                }, modifier = Modifier.size(56.dp)) {
                    Icon(Icons.Filled.Clear, stringResource(R.string.action_clear_search),
                        tint = IdealPlayerColors.TextSecondary)
                }
            }
        } else null,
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
