package com.idealplayer.app.metadata

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CastMemberTest {
    @Test
    fun `cast members round trip through the cache column`() {
        val members = listOf(
            CastMember("Derya Pınar Ak", "Ege", tmdbProfileUrl("/a.jpg")),
            CastMember("Ahmet Haktan Zavlak", "", "")
        )

        val decoded = decodeCastMembers(encodeCastMembers(members))

        assertThat(decoded).isEqualTo(members)
        assertThat(decoded.first().profileUrl).isEqualTo("https://image.tmdb.org/t/p/w185/a.jpg")
    }

    @Test
    fun `blank or corrupt cache values decode to an empty cast`() {
        assertThat(encodeCastMembers(emptyList())).isEmpty()
        assertThat(decodeCastMembers("")).isEmpty()
        assertThat(decodeCastMembers("{not json")).isEmpty()
        assertThat(tmdbProfileUrl(null)).isEmpty()
        assertThat(tmdbProfileUrl("")).isEmpty()
    }
}
