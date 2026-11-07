package com.idealplayer.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import java.text.DateFormat

/**
 * Clock format for programme times that follows the device's 12/24-hour setting and locale.
 * DateFormat is not thread-safe: use it from composition/main thread only.
 */
@Composable
fun rememberClockTimeFormat(): DateFormat {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(configuration) { android.text.format.DateFormat.getTimeFormat(context) }
}
