package com.idealplayer.app.core.common

import java.text.Normalizer
import java.util.Locale

object StringUtils {
    // Regex is immutable; share compiled patterns across catalog rows and concurrent searches.
    private val combiningMarksPattern = Regex("[\\p{InCombiningDiacriticalMarks}]")
    private val nonWordPattern = Regex("[^a-zA-Z0-9\\s]")
    private val whitespacePattern = Regex("\\s+")
    private val quotesPattern = Regex("[\"“”]")
    private val minimalSeparatorsPattern = Regex("[-_.:|/\\\\]+")
    private val providerPrefixPattern = Regex("(?i)^\\s*(?:(?:TR|EN|ENG|DE|FR|ES|IT|AR|NL|VOD|F[İI]LM|MOVIE|S[İI]NEMA)\\s*[:|/\\-]\\s*)+")
    private val fileExtensionsPattern = Regex("(?i)\\.(mkv|mp4|avi|srt|sub)\\b")
    private val qualityTagsPattern = Regex("(?i)\\b(1080p|720p|4k|8k|2160p|1440p|480p|360p|uhd|fhd|hd|x264|x265|hevc|h264|h265|av1|xvid|divx|web-dl|webrip|web|hdrip|bluray|bdrip|brrip|dvdrip|cam|ts|tc|scr|screener)\\b")
    private val displayTagsPattern = Regex("(?i)\\b(hdr|hdr10|10bit|8bit|60fps)\\b")
    private val episodeTagsPattern = Regex("(?i)\\b(S\\d{1,2}E\\d{1,2}|S\\d{1,2}|E\\d{1,2})\\b")
    private val languageTagsPattern = Regex("(?i)\\b(tur|turkce|türkçe|ingilizce|eng|altyazil?i?|dublajl?i?|multi|dual)\\b")
    private val languageAnnotationsPattern = Regex("(?i)(\\([^)]*(dublaj|altyaz)[^)]*\\))|\\[(?:[^]]*(dublaj|altyaz)[^]]*)\\]")
    private val wrappedYearPattern = Regex("\\(\\d{4}\\)|\\[\\d{4}\\]")
    private val standaloneYearPattern = Regex("\\b(19|20)\\d{2}\\b")
    private val bracketNotesPattern = Regex("\\[[^\\]]*\\]")
    private val shortParenthesesPattern = Regex("\\([^)]{1,15}\\)")
    private val separatorsPattern = Regex("[-+_.:|/\\\\]+")
    private val alternateTitleSeparatorPattern = Regex("\\s+(?:\\+|/|\\||-|–|—)\\s+")
    private val parenthesizedYearPattern = Regex("\\((19|20)\\d{2}\\)")
    private val bracketedYearPattern = Regex("\\[(19|20)\\d{2}\\]")
    private val anyYearPattern = Regex("(19|20)\\d{2}")
    private val firstInstallmentSuffixPattern = Regex("\\s+1$")

    fun normalizeTitle(title: String): String {
        return Normalizer.normalize(transliterateSpecialLetters(title), Normalizer.Form.NFD)
            .replace(combiningMarksPattern, "")
            .replace(nonWordPattern, "")
            .trim()
            .lowercase(Locale.ENGLISH)
            .replace(whitespacePattern, " ")
    }

    /**
     * Accent/case-insensitive key stored with catalog rows for SQL search. Separators become
     * spaces so "TRT-1" and "trt 1" match; Turkish ı/İ, ş, ğ, ç, ö, ü fold to ASCII.
     */
    fun searchKey(value: String): String = normalizeTitle(minimalSeparatorsPattern.replace(value, " "))

    private fun transliterateSpecialLetters(value: String): String {
        return value
            .replace('ı', 'i')
            .replace('İ', 'I')
            .replace('đ', 'd')
            .replace('Đ', 'D')
            .replace('ø', 'o')
            .replace('Ø', 'O')
            .replace('æ', 'a')
            .replace('Æ', 'A')
            .replace('œ', 'o')
            .replace('Œ', 'O')
    }

    /**
     * Clean a title for TMDB search by removing quality tags, codec info,
     * provider names, episode markers etc.
     *
     * For very short titles (≤ 3 chars), we skip aggressive cleaning
     * to avoid destroying the search query entirely.
     */
    fun cleanTitleForSearch(title: String): String {
        // For very short titles, only do minimal cleanup.
        // Keep numeric titles such as "10", but remove wrapper quotes/separators.
        if (title.trim().length <= 3) {
            return title.trim()
                .replace(quotesPattern, "")
                .replace(minimalSeparatorsPattern, " ")
                .trim()
                .replace(whitespacePattern, " ")
        }

        // Catalog refreshes run this for every title, and each pattern scans the whole text. Skip
        // the ones that need a character the title does not have.
        val hasDigit = title.any(Char::isDigit)
        val hasParenthesis = '(' in title
        val hasBracket = '[' in title

        var clean = title

        // Provider catalogs commonly prepend locale/content buckets. Remove only tokens that
        // are followed by an explicit separator so real titles such as "Tron" stay intact.
        clean = clean.replace(
            providerPrefixPattern,
            ""
        )

        // 1. Remove common file extensions and tags
        if ('.' in title) clean = clean.replace(fileExtensionsPattern, "")

        // 2. Remove quality and codec tags (more comprehensive)
        clean = clean.replace(qualityTagsPattern, "")

        // 3. Remove HDR, 10bit, 60fps, etc.
        clean = clean.replace(displayTagsPattern, "")

        // 4. Remove S01E01, S01, E01 style tags
        if (hasDigit) clean = clean.replace(episodeTagsPattern, "")

        // 5. Remove language, dubbing, sub tags
        clean = clean.replace(languageTagsPattern, "")
        if (hasParenthesis || hasBracket) clean = clean.replace(languageAnnotationsPattern, "")

        // 6. Remove year in parentheses or brackets (but save for later use)
        if (hasDigit) {
            clean = clean.replace(wrappedYearPattern, "")
            clean = clean.replace(standaloneYearPattern, "")
        }

        // 7. Remove content commonly inside brackets or parentheses that is noise
        // e.g. [TR-EN], (ProviderName) — but be careful not to remove meaningful parenthetical names
        if (hasBracket) clean = clean.replace(bracketNotesPattern, "")
        // Only remove parenthetical content if it looks like noise (short, has numbers/special chars)
        if (hasParenthesis) clean = clean.replace(shortParenthesesPattern, "")

        // 8. Normalize quote/separator punctuation so provider titles still match TMDB titles.
        // Example: "Doctor Who" Joy to the World -> Doctor Who Joy to the World
        clean = clean.replace(quotesPattern, "")
        clean = clean.replace(separatorsPattern, " ")

        // 9. Remove multiple spaces and trim
        val result = clean.trim().replace(whitespacePattern, " ")

        // Safety: if cleaning destroyed the title, fall back to original with minimal cleanup
        return if (result.isBlank() || result.length < 2) {
            title.trim()
                .replace(quotesPattern, "")
                .replace(minimalSeparatorsPattern, " ")
                .trim()
                .replace(whitespacePattern, " ")
        } else {
            result
        }
    }

    /**
     * Builds conservative TMDB query alternatives without discarding the complete title.
     * Provider catalogs often join a localized and an original title with a spaced separator;
     * searching the two halves as fallbacks improves coverage while the full title remains the
     * first and safest query.
     */
    fun metadataSearchTitleVariants(title: String): List<String> {
        val titleWithoutYear = extractYearFromTitle(title).first
        val splitParts = titleWithoutYear.split(alternateTitleSeparatorPattern)
        val noiseTokens = setOf("tr", "en", "eng", "vod", "film", "movie", "sinema")

        val cleaned = buildList {
            add(cleanTitleForSearch(title))
            splitParts.forEach { part -> add(cleanTitleForSearch(part)) }
        }
        // Providers number the first film of a series ("Sentetik Yol 1"); TMDB lists it unnumbered.
        val unnumberedFirstParts = cleaned.mapNotNull { candidate ->
            candidate.replace(firstInstallmentSuffixPattern, "").takeIf { it != candidate }
        }

        return (cleaned + unnumberedFirstParts)
            .map(String::trim)
            .filter { candidate ->
                val normalized = normalizeTitle(candidate)
                normalized.length >= 2 && normalized !in noiseTokens
            }
            .distinctBy(::normalizeTitle)
    }

    /**
     * Extract year from a title string and return both the cleaned title and the year.
     * E.g. "The Matrix (1999)" -> Pair("The Matrix", 1999)
     * E.g. "Inception 2010 1080p" -> Pair("Inception 2010 1080p", 2010) (year from trailing position)
     */
    fun extractYearFromTitle(title: String): Pair<String, Int?> {
        // Try parenthesized year first
        val parenMatch = parenthesizedYearPattern.find(title)
        if (parenMatch != null) {
            val year = parenMatch.value.trim('(', ')').toIntOrNull()
            val cleaned = title.replace(parenMatch.value, "").trim()
            return Pair(cleaned, year)
        }

        // Try bracketed year
        val bracketMatch = bracketedYearPattern.find(title)
        if (bracketMatch != null) {
            val year = bracketMatch.value.trim('[', ']').toIntOrNull()
            val cleaned = title.replace(bracketMatch.value, "").trim()
            return Pair(cleaned, year)
        }

        // Try trailing standalone year
        val trailingMatch = standaloneYearPattern.findAll(title).lastOrNull()
        if (trailingMatch != null) {
            val year = trailingMatch.value.toIntOrNull()
            return Pair(title, year)
        }

        return Pair(title, null)
    }

    fun fuzzyMatch(query: String, target: String, threshold: Double = 0.85): Boolean {
        val normalizedQuery = normalizeTitle(query)
        val normalizedTarget = normalizeTitle(target)
        if (normalizedQuery == normalizedTarget) return true
        if (normalizedTarget.contains(normalizedQuery) || normalizedQuery.contains(normalizedTarget)) return true

        // Very short strings need exact match
        if (normalizedQuery.length < 3 || normalizedTarget.length < 3) return false

        val similarity = jaroWinklerSimilarity(normalizedQuery, normalizedTarget)
        return similarity >= threshold
    }

    fun fuzzyMatchScore(query: String, target: String): Double {
        if (target.isBlank()) return 0.0
        val normalizedQuery = normalizeTitle(query)
        val normalizedTarget = normalizeTitle(target)
        if (normalizedQuery.isEmpty() || normalizedTarget.isEmpty()) return 0.0
        if (normalizedQuery == normalizedTarget) return 1.0
        if (normalizedTarget.contains(normalizedQuery) || normalizedQuery.contains(normalizedTarget)) {
            // Boost containment score by how close the lengths are
            val lengthRatio = minOf(normalizedQuery.length, normalizedTarget.length).toDouble() /
                              maxOf(normalizedQuery.length, normalizedTarget.length).toDouble()
            return 0.85 + (lengthRatio * 0.10) // Range: 0.85 - 0.95
        }

        if (normalizedQuery.length < 2 || normalizedTarget.length < 2) return 0.0

        return jaroWinklerSimilarity(normalizedQuery, normalizedTarget)
    }

    private fun jaroWinklerSimilarity(s1: String, s2: String): Double {
        if (s1 == s2) return 1.0
        if (s1.isEmpty() || s2.isEmpty()) return 0.0

        val matchDistance = (maxOf(s1.length, s2.length) / 2) - 1
        val s1Matches = BooleanArray(s1.length)
        val s2Matches = BooleanArray(s2.length)

        var matches = 0
        var transpositions = 0

        for (i in s1.indices) {
            val start = maxOf(0, i - matchDistance)
            val end = minOf(i + matchDistance + 1, s2.length)
            for (j in start until end) {
                if (s2Matches[j] || s1[i] != s2[j]) continue
                s1Matches[i] = true
                s2Matches[j] = true
                matches++
                break
            }
        }

        if (matches == 0) return 0.0

        var k = 0
        for (i in s1.indices) {
            if (!s1Matches[i]) continue
            while (!s2Matches[k]) k++
            if (s1[i] != s2[k]) transpositions++
            k++
        }

        val jaro = (matches.toDouble() / s1.length +
                matches.toDouble() / s2.length +
                (matches - transpositions / 2.0) / matches) / 3.0

        var prefix = 0
        for (i in 0 until minOf(4, minOf(s1.length, s2.length))) {
            if (s1[i] == s2[i]) prefix++ else break
        }

        return jaro + prefix * 0.1 * (1 - jaro)
    }

    fun formatDuration(durationMs: Long): String {
        val totalSeconds = durationMs / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    /** Splits a runtime in minutes into whole hours and remaining minutes; negative input counts as zero. */
    fun splitHoursMinutes(minutes: Int): Pair<Int, Int> {
        val safe = minutes.coerceAtLeast(0)
        return safe / 60 to safe % 60
    }

    fun extractYear(text: String?): Int? {
        if (text.isNullOrBlank()) return null
        val match = anyYearPattern.find(text)
        return match?.value?.toIntOrNull()
    }
}
