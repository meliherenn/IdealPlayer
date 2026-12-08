package com.idealplayer.app.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.os.ConfigurationCompat
import com.idealplayer.app.R
import com.idealplayer.app.core.player.TrackInfo
import com.idealplayer.app.core.player.TrackKind
import com.idealplayer.app.core.player.readableCodecName
import java.util.Locale

internal data class TrackDisplayStrings(
    val audioFallbackFormat: (Int) -> String,
    val subtitleFallbackFormat: (Int) -> String,
    val qualifierDefault: String,
    val qualifierForced: String,
    val qualifierHearingImpaired: String,
    val roleDub: String,
    val roleCommentary: String,
    val roleAudioDescription: String,
    val channelsFormat: (Int) -> String
)

internal data class FormattedTrack(
    val track: TrackInfo,
    val title: String,
    val subtitle: String?
)

private val UNKNOWN_LANGUAGE_CODES = setOf("und", "unk", "mul", "zxx")

private val GENERIC_TRACK_LABEL_REGEX = Regex(
    pattern = """^(audio|subtitle|track)(\s+\d+)?(\s*\([^)]*\))?(\s*•.*)?$""",
    option = RegexOption.IGNORE_CASE
)

private val ISO_639_2_TO_639_1 = mapOf(
    "tur" to "tr",
    "eng" to "en",
    "deu" to "de",
    "ger" to "de",
    "fra" to "fr",
    "fre" to "fr",
    "spa" to "es",
    "ita" to "it",
    "por" to "pt",
    "rus" to "ru",
    "ara" to "ar",
    "jpn" to "ja",
    "kor" to "ko",
    "zho" to "zh",
    "chi" to "zh",
    "nld" to "nl",
    "dut" to "nl",
    "pol" to "pl",
    "swe" to "sv",
    "nor" to "no",
    "dan" to "da",
    "fin" to "fi",
    "ell" to "el",
    "gre" to "el",
    "ces" to "cs",
    "cze" to "cs",
    "ron" to "ro",
    "rum" to "ro",
    "hun" to "hu",
    "ukr" to "uk",
    "bul" to "bg",
    "hrv" to "hr",
    "srp" to "sr",
    "slk" to "sk",
    "slo" to "sk",
    "slv" to "sl",
    "heb" to "he",
    "hin" to "hi",
    "fas" to "fa",
    "per" to "fa",
    "kur" to "ku",
    "aze" to "az",
    "kat" to "ka",
    "geo" to "ka",
    "hye" to "hy",
    "arm" to "hy",
    "sqi" to "sq",
    "alb" to "sq",
    "mkd" to "mk",
    "mac" to "mk",
    "bos" to "bs",
    "ind" to "id",
    "msa" to "ms",
    "may" to "ms",
    "tha" to "th",
    "vie" to "vi"
)

internal fun resolveTrackLanguageDisplayName(
    languageCode: String?,
    locale: Locale
): String? {
    val trimmed = languageCode?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    val normalized = trimmed.replace('_', '-')
    val parts = normalized.split('-').filter(String::isNotBlank)
    if (parts.isEmpty()) return null

    val primaryRaw = parts.first().lowercase(Locale.ROOT)
    if (primaryRaw in UNKNOWN_LANGUAGE_CODES) return null
    if (primaryRaw.length !in 2..3 || !primaryRaw.all(Char::isLetter)) return null

    val canonicalPrimary = ISO_639_2_TO_639_1[primaryRaw] ?: primaryRaw
    val canonicalTag = if (parts.size > 1) {
        (listOf(canonicalPrimary) + parts.drop(1)).joinToString("-")
    } else {
        canonicalPrimary
    }

    val targetLocale = Locale.forLanguageTag(canonicalTag)
    if (targetLocale.language.isBlank()) return null

    val rawDisplay = targetLocale.getDisplayLanguage(locale).trim()
    if (rawDisplay.isBlank() ||
        rawDisplay.equals(primaryRaw, ignoreCase = true) ||
        rawDisplay.equals(canonicalPrimary, ignoreCase = true)
    ) {
        return null
    }
    val languageName = rawDisplay.replaceFirstChar { ch ->
        if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
    }
    val countryName = targetLocale.country
        .takeIf { it.isNotBlank() }
        ?.let { targetLocale.getDisplayCountry(locale).trim() }
        ?.takeIf { it.isNotBlank() && !it.equals(targetLocale.country, ignoreCase = true) }

    return if (countryName != null) "$languageName ($countryName)" else languageName
}

internal fun formatTrackList(
    tracks: List<TrackInfo>,
    kind: TrackKind,
    strings: TrackDisplayStrings,
    locale: Locale
): List<FormattedTrack> {
    if (tracks.isEmpty()) return emptyList()

    data class PendingTrack(
        val track: TrackInfo,
        val baseTitle: String,
        val title: String,
        val languageDisplay: String?
    )

    val initial = tracks.mapIndexed { position, track ->
        val ordinal = position + 1
        val languageDisplay = resolveTrackLanguageDisplayName(track.language, locale)
        val rawProviderLabel = track.providerLabel.trim()
        val effectiveProviderLabel = rawProviderLabel
            .takeIf { it.isNotBlank() && !isGenericTrackLabel(it) }
            ?.let { label ->
                // Some containers store a raw language code ("tr", "eng") in the label field.
                resolveTrackLanguageDisplayName(label, locale) ?: label
            }
        val legacyCustomName = track.name.trim()
            .takeIf {
                rawProviderLabel.isEmpty() &&
                    track.language.isBlank() &&
                    it.isNotBlank() &&
                    !isGenericTrackLabel(it)
            }
        val fallbackRawLanguage = track.language.trim()
            .takeUnless { it.isBlank() || it.lowercase(Locale.ROOT) in UNKNOWN_LANGUAGE_CODES }
        val base = effectiveProviderLabel
            ?: languageDisplay
            ?: fallbackRawLanguage
            ?: legacyCustomName
            ?: when (kind) {
                TrackKind.AUDIO -> strings.audioFallbackFormat(ordinal)
                TrackKind.SUBTITLE -> strings.subtitleFallbackFormat(ordinal)
            }

        val qualifiers = buildList {
            for (token in localizeTrackRoles(track.role, strings)) {
                if (!base.contains(token, ignoreCase = true)) add(token)
            }
            if (track.isDefault) add(strings.qualifierDefault)
            if (track.isForced) add(strings.qualifierForced)
            if (track.isHearingImpaired) add(strings.qualifierHearingImpaired)
        }.distinctBy { it.lowercase(locale) }

        val title = if (qualifiers.isEmpty()) base else "$base (${qualifiers.joinToString()})"
        PendingTrack(
            track = track,
            baseTitle = base,
            title = title,
            languageDisplay = languageDisplay
        )
    }

    val duplicateGroups = initial
        .groupBy { it.title.trim().lowercase(locale) }
        .filterValues { it.size > 1 }

    fun trackDetails(track: TrackInfo): List<String> = buildList {
        readableCodecName(track.codec)?.let(::add)
        if (track.channelCount > 0) add(strings.channelsFormat(track.channelCount))
    }

    return initial.map { pending ->
        val group = duplicateGroups[pending.title.trim().lowercase(locale)]
        val finalTitle = if (group == null) {
            pending.title
        } else {
            val details = trackDetails(pending.track)
            val detailsDistinguish = details.isNotEmpty() &&
                group.map { trackDetails(it.track) }.distinct().size == group.size
            val suffix = if (detailsDistinguish) {
                details
            } else {
                listOf("#${group.indexOf(pending) + 1}")
            }
            "${pending.title} • ${suffix.joinToString(" • ")}"
        }

        val subtitle = when {
            pending.track.isAudioDescription &&
                !finalTitle.contains(strings.roleAudioDescription, ignoreCase = true) -> {
                strings.roleAudioDescription
            }

            pending.languageDisplay != null &&
                !pending.baseTitle.equals(pending.languageDisplay, ignoreCase = true) -> {
                pending.languageDisplay
            }

            else -> null
        }

        FormattedTrack(
            track = pending.track,
            title = finalTitle,
            subtitle = subtitle
        )
    }
}

private fun localizeTrackRoles(role: String, strings: TrackDisplayStrings): List<String> {
    if (role.isBlank()) return emptyList()
    return role.split(",")
        .map(String::trim)
        .filter(String::isNotBlank)
        .map { token ->
            when (token.lowercase(Locale.ROOT)) {
                "dub" -> strings.roleDub
                "commentary" -> strings.roleCommentary
                "audio description" -> strings.roleAudioDescription
                else -> token
            }
        }
}

private fun isGenericTrackLabel(label: String): Boolean {
    return GENERIC_TRACK_LABEL_REGEX.matches(label.trim())
}

@Composable
internal fun rememberTrackDisplayStrings(): TrackDisplayStrings {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val defaultLabel = stringResource(R.string.player_default_track)
    val forcedLabel = stringResource(R.string.player_track_qualifier_forced)
    val ccLabel = stringResource(R.string.player_track_qualifier_cc)
    val dubLabel = stringResource(R.string.player_track_role_dub)
    val commentaryLabel = stringResource(R.string.player_track_role_commentary)
    val audioDescriptionLabel = stringResource(R.string.player_audio_description)
    return remember(
        configuration,
        defaultLabel,
        forcedLabel,
        ccLabel,
        dubLabel,
        commentaryLabel,
        audioDescriptionLabel
    ) {
        val resources = context.resources
        TrackDisplayStrings(
            audioFallbackFormat = { ordinal ->
                resources.getString(R.string.player_track_audio_fallback, ordinal)
            },
            subtitleFallbackFormat = { ordinal ->
                resources.getString(R.string.player_track_subtitle_fallback, ordinal)
            },
            qualifierDefault = defaultLabel,
            qualifierForced = forcedLabel,
            qualifierHearingImpaired = ccLabel,
            roleDub = dubLabel,
            roleCommentary = commentaryLabel,
            roleAudioDescription = audioDescriptionLabel,
            channelsFormat = { count ->
                resources.getString(R.string.player_track_channels_format, count)
            }
        )
    }
}

@Composable
internal fun rememberFormattedTracks(
    tracks: List<TrackInfo>,
    kind: TrackKind
): List<FormattedTrack> {
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) {
        ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    }
    val strings = rememberTrackDisplayStrings()
    return remember(tracks, kind, strings, locale) {
        formatTrackList(
            tracks = tracks,
            kind = kind,
            strings = strings,
            locale = locale
        )
    }
}
