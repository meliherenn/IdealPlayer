package com.idealplayer.app.data.repository

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.database.ChannelEntity
import com.idealplayer.app.core.database.MovieEntity
import com.idealplayer.app.core.database.PlaylistEntity
import com.idealplayer.app.core.database.ProviderAccountEntity
import com.idealplayer.app.core.model.ContentType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class CategoryPreferenceRepositoryTest {
    private lateinit var fixture: RepositorySecurityFixture
    private lateinit var preferences: CategoryPreferenceRepository
    private val db get() = fixture.database
    private val content get() = fixture.content

    @Before fun before() = runBlocking<Unit> {
        fixture = RepositorySecurityFixture()
        preferences = CategoryPreferenceRepository(db.categoryPreferenceDao())
        db.playlistDao().insert(PlaylistEntity(id = 1, name = "Synthetic", type = "M3U_URL"))
        val channels = listOf("Ulusal" to "TRT 1 HD", "Spor" to "Türk Spor 2", "Yabancı" to "Foreign One")
            .mapIndexed { index, (group, name) ->
                ChannelEntity(
                    id = index + 1L, playlistId = 1, name = name, groupTitle = group,
                    streamUrl = "https://example.test/live/$index", sortOrder = index
                )
            }
        db.channelDao().insertAll(channels)
        db.movieDao().insertAll(
            listOf(MovieEntity(id = 50, playlistId = 1, name = "Işıklı Çiğdem", categoryName = "Yerli", streamUrl = "https://example.test/m/50"))
        )
    }

    @After fun after() = fixture.close()

    @Test fun `hidden categories leave the rail, All pages and search but keep their order`() = runBlocking<Unit> {
        preferences.setHidden(1, ContentType.LIVE, "Yabancı", true)

        assertThat(content.getChannelGroupCounts(1).first().keys).containsExactly("Ulusal", "Spor").inOrder()
        val all = content.getChannelsPage(1, groupTitle = null, limit = 50, offset = 0)
        assertThat(all.items.map { it.id }).containsExactly(1L, 2L).inOrder()
        assertThat(all.totalCount).isEqualTo(2)
        assertThat(content.searchChannelsNow(1, "foreign")).isEmpty()

        preferences.setHidden(1, ContentType.LIVE, "  yabancı ", false)
        assertThat(content.getChannelsPage(1, null, 50, 0).items).hasSize(3)
    }

    @Test fun `saved order puts positioned categories first and survives hide toggles`() = runBlocking<Unit> {
        preferences.saveOrder(1, ContentType.LIVE, listOf("Spor", "Yabancı", "Ulusal"))
        assertThat(content.getChannelGroupCounts(1).first().keys).containsExactly("Spor", "Yabancı", "Ulusal").inOrder()

        preferences.setHidden(1, ContentType.LIVE, "Spor", true)
        assertThat(content.getChannelGroupCounts(1).first().keys).containsExactly("Yabancı", "Ulusal").inOrder()

        preferences.reset(1, ContentType.LIVE)
        assertThat(content.getChannelGroupCounts(1).first().keys).containsExactly("Ulusal", "Spor", "Yabancı").inOrder()
    }

    @Test fun `search folds Turkish letters and accents in both directions`() = runBlocking<Unit> {
        assertThat(content.searchChannelsNow(1, "turk spor", allowFullScanFallback = false).map { it.id }).containsExactly(2L)
        assertThat(content.searchChannelsNow(1, "TÜRK", allowFullScanFallback = false).map { it.id }).containsExactly(2L)
        assertThat(content.searchChannelsNow(1, "trt-1", allowFullScanFallback = false).map { it.id }).containsExactly(1L)
        assertThat(content.searchMoviesNow(1, "isikli", allowFullScanFallback = false).map { it.id }).containsExactly(50L)
        assertThat(content.searchMoviesNow(1, "ÇİĞDEM", allowFullScanFallback = false).map { it.id }).containsExactly(50L)
    }

    @Test fun `arrange keeps provider order for categories without a position`() {
        val prefs = CategoryPreferences(
            mapOf("b" to com.idealplayer.app.core.database.CategoryPreferenceEntity(1, "LIVE", "b", position = 0))
        )
        assertThat(prefs.arrange(listOf("A", "B", "C")) { it }).containsExactly("B", "A", "C").inOrder()
    }

    @Test fun `xtream account fields map to stored account state`() {
        assertThat(parseXtreamExpiry("1798761600")).isEqualTo(1_798_761_600_000L)
        assertThat(parseXtreamExpiry(null)).isEqualTo(ProviderAccountEntity.EXPIRY_NEVER)
        assertThat(parseXtreamExpiry("null")).isEqualTo(ProviderAccountEntity.EXPIRY_NEVER)
        assertThat(parseXtreamExpiry("soon")).isEqualTo(ProviderAccountEntity.EXPIRY_UNKNOWN)

        val response = com.idealplayer.app.core.network.dto.XtreamAuthResponse(
            userInfo = com.idealplayer.app.core.network.dto.XtreamUserInfo(
                status = "Active", expDate = "1798761600", isTrial = "1", activeCons = "1", maxConnections = "1"
            ),
            serverInfo = com.idealplayer.app.core.network.dto.XtreamServerInfo(timezone = "Europe/Istanbul")
        )
        val account = response.toAccountEntity(playlistId = 1, now = 5)!!
        assertThat(account.maxConnections).isEqualTo(1)
        assertThat(account.activeConnections).isEqualTo(1)
        assertThat(account.isTrial).isTrue()
        assertThat(account.serverTimezone).isEqualTo("Europe/Istanbul")
        assertThat(
            response.copy(serverInfo = com.idealplayer.app.core.network.dto.XtreamServerInfo(timezone = "Nowhere/City"))
                .toAccountEntity(1, 5)!!.serverTimezone
        ).isEmpty()
    }
}
