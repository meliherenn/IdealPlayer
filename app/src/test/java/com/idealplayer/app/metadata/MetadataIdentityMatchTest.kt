package com.idealplayer.app.metadata

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.network.dto.TmdbDetailResponse
import org.junit.Test

class MetadataIdentityMatchTest {

    @Test
    fun `direct id accepts matching localized or original identity`() {
        assertThat(
            isPlausibleDirectMetadataMatch(
                requestedTitle = "The Matrix (1999)",
                requestedYear = 1999,
                detail = TmdbDetailResponse(
                    id = 603,
                    title = "Matrix",
                    originalTitle = "The Matrix",
                    releaseDate = "1999-03-30"
                )
            )
        ).isTrue()
    }

    @Test
    fun `direct id rejects unrelated title even when year matches`() {
        assertThat(
            isPlausibleDirectMetadataMatch(
                requestedTitle = "Synthetic Space Journey (2020)",
                requestedYear = 2020,
                detail = TmdbDetailResponse(
                    id = 44,
                    title = "Unrelated Family Comedy",
                    releaseDate = "2020-05-10"
                )
            )
        ).isFalse()
    }

    @Test
    fun `direct id rejects a distant remake year with the same title`() {
        assertThat(
            isPlausibleDirectMetadataMatch(
                requestedTitle = "Synthetic Story (1990)",
                requestedYear = 1990,
                detail = TmdbDetailResponse(
                    id = 91,
                    title = "Synthetic Story",
                    releaseDate = "2020-01-01"
                )
            )
        ).isFalse()
    }

    @Test
    fun `bilingual provider title can match either title half`() {
        assertThat(
            metadataTitleSimilarity(
                requestedTitle = "Sentetik Yol + Synthetic Road (2024)",
                candidateTitle = "Synthetic Road",
                candidateOriginalTitle = null
            )
        ).isEqualTo(1.0)
    }

    @Test
    fun `metadata language tag follows appLanguage and falls back to system locale`() {
        assertThat(resolveMetadataLanguageTag(appLanguage = "tr", systemLanguage = "en")).isEqualTo("tr-TR")
        assertThat(resolveMetadataLanguageTag(appLanguage = "en", systemLanguage = "tr")).isEqualTo("en-US")
        assertThat(resolveMetadataLanguageTag(appLanguage = "system", systemLanguage = "en")).isEqualTo("en-US")
        assertThat(resolveMetadataLanguageTag(appLanguage = "system", systemLanguage = "tr")).isEqualTo("tr-TR")
        assertThat(resolveMetadataLanguageTag(appLanguage = "de", systemLanguage = "en")).isEqualTo("de-DE")
    }

    @Test
    fun `cross media match accepts an exact title once the provider day tag is stripped`() {
        assertThat(
            isExactCrossMediaMatch(
                requestedTitle = "Sentetik Teşkilat [PAZAR]",
                requestedYear = 0,
                candidateTitle = "Sentetik Teşkilat",
                candidateOriginalTitle = "Sentetik Teşkilat",
                candidateYear = 2021
            )
        ).isTrue()
    }

    @Test
    fun `cross media match rejects fuzzy titles and series that start after the requested year`() {
        assertThat(
            isExactCrossMediaMatch(
                requestedTitle = "Synthetic Road",
                requestedYear = 0,
                candidateTitle = "Synthetic Roads",
                candidateOriginalTitle = null,
                candidateYear = null
            )
        ).isFalse()
        assertThat(
            isExactCrossMediaMatch(
                requestedTitle = "Synthetic Road (2015)",
                requestedYear = 2015,
                candidateTitle = "Synthetic Road",
                candidateOriginalTitle = null,
                candidateYear = 2022
            )
        ).isFalse()
    }

    @Test
    fun `cross media match never trusts very short titles`() {
        assertThat(
            isExactCrossMediaMatch(
                requestedTitle = "Ağ",
                requestedYear = 0,
                candidateTitle = "Ag",
                candidateOriginalTitle = null,
                candidateYear = null
            )
        ).isFalse()
    }
}
