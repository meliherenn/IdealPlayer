package com.idealplayer.app.core.diagnostics

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import com.idealplayer.app.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Remembers why the app last closed, on this device only. Nothing is sent anywhere; the user can read
 * the text in Settings and decide to share it. Exception messages are left out because they can
 * contain stream addresses or account details.
 */
@Singleton
class AppHealthLog @Inject constructor(@ApplicationContext private val context: Context) {
    private val crashFile get() = File(context.noBackupFilesDir, "last_crashes.txt")

    fun install() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                appendCrash(crashFile, describeCrash(error, Instant.now(), BuildConfig.VERSION_NAME))
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Reads files and asks the system; call it off the main thread. */
    fun buildReport(): String = buildString {
        appendLine("IdealPlayer support information")
        appendLine("app=${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("device=${"${Build.MANUFACTURER} ${Build.MODEL}".trim()} sdk=${Build.VERSION.SDK_INT}")
        appendLine("crashes:")
        val crashes = runCatching { crashFile.readLines() }.getOrDefault(emptyList())
        appendLine(crashes.asReversed().joinToString("\n").ifBlank { "none" })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            appendLine("unexpected exits:")
            append(unexpectedExits().joinToString("\n").ifBlank { "none" })
        }
    }.trimEnd()

    @RequiresApi(Build.VERSION_CODES.R)
    private fun unexpectedExits(): List<String> = runCatching {
        context.getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(context.packageName, 0, MAX_EXITS_READ)
            .mapNotNull { exit ->
                exitReasonName(exit.reason)?.let { "${Instant.ofEpochMilli(exit.timestamp).toMinutes()} $it" }
            }
            .take(MAX_ENTRIES)
    }.getOrDefault(emptyList())

    companion object {
        internal const val MAX_ENTRIES = 5
        private const val MAX_EXITS_READ = 20
    }
}

private const val APP_PACKAGE = "com.idealplayer.app"
private const val MAX_CAUSES = 4

private fun Instant.toMinutes(): Instant = truncatedTo(ChronoUnit.MINUTES)

/** One line: time, version, exception types from outer to root cause, and the first app frame. */
internal fun describeCrash(error: Throwable, at: Instant, version: String): String {
    val causes = generateSequence(error) { it.cause }.take(MAX_CAUSES).toList()
    val frame = causes.asReversed().firstNotNullOfOrNull { cause ->
        cause.stackTrace.firstOrNull { it.className.startsWith(APP_PACKAGE) }
    } ?: causes.last().stackTrace.firstOrNull()
    val location = frame?.let { " at ${it.className}.${it.methodName}:${it.lineNumber}" }.orEmpty()
    return "${at.toMinutes()} v$version ${causes.joinToString(" < ") { it.javaClass.name }}$location"
}

internal fun appendCrash(file: File, line: String) {
    val kept = if (file.exists()) file.readLines().takeLast(AppHealthLog.MAX_ENTRIES - 1) else emptyList()
    file.writeText((kept + line).joinToString("\n"))
}

/** Null for ordinary exits such as an update or the user closing the app. */
@RequiresApi(Build.VERSION_CODES.R)
internal fun exitReasonName(reason: Int): String? = when (reason) {
    ApplicationExitInfo.REASON_CRASH -> "crash"
    ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
    ApplicationExitInfo.REASON_ANR -> "not responding"
    ApplicationExitInfo.REASON_LOW_MEMORY -> "low memory"
    ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "excessive resource use"
    ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "initialization failure"
    else -> null
}
