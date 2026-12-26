package com.idealplayer.app.core.licenses

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One entry of the licence list; [assetPaths] are the original texts packaged with the app. */
data class LicenseEntry(val title: String, val detail: String, val assetPaths: List<String>)

/** Reads the notices the build packages from `third_party/licenses`. */
class LicenseCatalog @Inject constructor(
    @ApplicationContext private val context: Context
) {
    suspend fun entries(): List<LicenseEntry> = withContext(Dispatchers.IO) {
        GENERAL_ENTRIES +
            parseLicenseIndex(read("$ROOT/$COMPONENTS/index.json"), "$ROOT/$COMPONENTS") +
            parseLicenseIndex(read("$ROOT/$NATIVE/index.json"), "$ROOT/$NATIVE")
    }

    /** Paragraph blocks, so a text of several hundred kilobytes can be shown in a lazy list. */
    suspend fun text(entry: LicenseEntry): List<String> = withContext(Dispatchers.IO) {
        entry.assetPaths.flatMap { splitLicenseText(read(it)) }
    }

    private fun read(path: String): String =
        context.assets.open(path).bufferedReader().use { it.readText() }

    private companion object {
        const val ROOT = "licenses"
        const val COMPONENTS = "component-notices"
        const val NATIVE = "native-notices"
        val GENERAL_ENTRIES = listOf(
            LicenseEntry("IdealPlayer", "GPL-3.0", listOf("$ROOT/DISTRIBUTION.txt")),
            LicenseEntry("GNU General Public License 3.0", "GPL-3.0", listOf("$ROOT/GPL-3.0.txt")),
            LicenseEntry("GNU Lesser General Public License 2.1", "LGPL-2.1", listOf("$ROOT/LGPL-2.1.txt")),
            LicenseEntry("Apache License 2.0", "Apache-2.0", listOf("$ROOT/Apache-2.0.txt"))
        )
    }
}

@Serializable
private data class LicenseIndex(
    val components: List<IndexedComponent> = emptyList(),
    @SerialName("source_notices")
    val sourceNotices: List<IndexedComponent> = emptyList()
)

@Serializable
private data class IndexedComponent(
    val coordinate: String? = null,
    val component: String? = null,
    @SerialName("source_component") val sourceComponent: String? = null,
    @SerialName("source_archive") val sourceArchive: String? = null,
    val publisher: String? = null,
    @SerialName("declared_licenses")
    val declaredLicenses: List<DeclaredLicense> = emptyList(),
    @SerialName("embedded_notices")
    val embeddedNotices: List<NoticeFile> = emptyList(),
    val notices: List<NoticeFile> = emptyList()
)

@Serializable private data class DeclaredLicense(val id: String? = null, val text: NoticeFile? = null)

@Serializable private data class NoticeFile(val file: String? = null)

private val indexJson = Json { ignoreUnknownKeys = true }

internal fun parseLicenseIndex(json: String, folder: String): List<LicenseEntry> {
    val index = indexJson.decodeFromString<LicenseIndex>(json)
    return (index.components + index.sourceNotices).mapNotNull { item ->
        val files = (item.declaredLicenses.mapNotNull { it.text } + item.embeddedNotices + item.notices)
            .mapNotNull { it.file }
            .distinct()
        val title = item.coordinate ?: item.component ?: item.sourceComponent ?: item.sourceArchive
        if (title == null || files.isEmpty()) return@mapNotNull null
        LicenseEntry(
            title = title,
            detail = item.declaredLicenses.mapNotNull { it.id }.distinct().joinToString(", ")
                .ifBlank { item.publisher.orEmpty() },
            assetPaths = files.map { "$folder/$it" }
        )
    }.sortedBy { it.title.lowercase() }
}

private const val MAX_BLOCK_LINES = 12

internal fun splitLicenseText(text: String): List<String> =
    text.replace("\r\n", "\n").split(Regex("\n[ \t]*\n"))
        .flatMap { it.lines().chunked(MAX_BLOCK_LINES) { lines -> lines.joinToString("\n").trimEnd() } }
        .filter(String::isNotBlank)
