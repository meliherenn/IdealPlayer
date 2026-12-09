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

/** Localized short runtime label such as "2 sa 20 dk" / "2h 20m", or "45 dk" / "45m" under an hour. */
@Composable
fun runtimeLabel(minutes: Int): String {
    val (hours, remainder) = com.idealplayer.app.core.common.StringUtils.splitHoursMinutes(minutes)
    return if (hours > 0) {
        androidx.compose.ui.res.stringResource(com.idealplayer.app.R.string.duration_hours_minutes, hours, remainder)
    } else {
        androidx.compose.ui.res.stringResource(com.idealplayer.app.R.string.duration_minutes_only, remainder)
    }
}
