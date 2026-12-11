package com.idealplayer.app.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class VirtualLiveGroupsTest {

    @Test
    fun `prependVirtualGroups omits empty virtual groups`() {
        val provider = listOf("News", "Sports")

        assertThat(VirtualLiveGroups.prependVirtualGroups(provider, favoriteCount = 0, recentCount = 0))
            .containsExactly("News", "Sports").inOrder()
        assertThat(VirtualLiveGroups.prependVirtualGroups(provider, favoriteCount = 3, recentCount = 0))
            .containsExactly(VirtualLiveGroups.FAVORITES, "News", "Sports").inOrder()
        assertThat(VirtualLiveGroups.prependVirtualGroups(provider, favoriteCount = 0, recentCount = 2))
            .containsExactly(VirtualLiveGroups.RECENT, "News", "Sports").inOrder()
        assertThat(VirtualLiveGroups.prependVirtualGroups(provider, favoriteCount = 3, recentCount = 2))
            .containsExactly(VirtualLiveGroups.FAVORITES, VirtualLiveGroups.RECENT, "News", "Sports").inOrder()
    }

    @Test
    fun `prependVirtualGroupCounts preserves virtual counts ahead of provider counts`() {
        val provider = linkedMapOf("News" to 10, "Sports" to 5)

        val result = VirtualLiveGroups.prependVirtualGroupCounts(provider, favoriteCount = 4, recentCount = 2)

        assertThat(result.keys.toList()).containsExactly(
            VirtualLiveGroups.FAVORITES,
            VirtualLiveGroups.RECENT,
            "News",
            "Sports"
        ).inOrder()
        assertThat(result[VirtualLiveGroups.FAVORITES]).isEqualTo(4)
        assertThat(result[VirtualLiveGroups.RECENT]).isEqualTo(2)
        assertThat(result["News"]).isEqualTo(10)
    }

    @Test
    fun `isVirtual distinguishes sentinel ids from normal provider names`() {
        assertThat(VirtualLiveGroups.isVirtual(VirtualLiveGroups.FAVORITES)).isTrue()
        assertThat(VirtualLiveGroups.isVirtual(VirtualLiveGroups.RECENT)).isTrue()
        assertThat(VirtualLiveGroups.isVirtual("Favorites")).isFalse()
        assertThat(VirtualLiveGroups.isVirtual("Favoriler")).isFalse()
        assertThat(VirtualLiveGroups.isVirtual(null)).isFalse()
    }

    @Test
    fun `filterChannels matches Turkish characters case-insensitively`() {
        val channels = listOf(
            Channel(id = 1L, playlistId = 1L, name = "İstanbul Haber", streamUrl = "https://s.example.test/1"),
            Channel(id = 2L, playlistId = 1L, name = "Spor Kanalı", streamUrl = "https://s.example.test/2")
        )

        assertThat(VirtualLiveGroups.filterChannels(channels, "istanbul").map { it.id })
            .containsExactly(1L)
        assertThat(VirtualLiveGroups.filterChannels(channels, "kanali").map { it.id })
            .containsExactly(2L)
        assertThat(VirtualLiveGroups.filterChannels(channels, "   ").map { it.id })
            .containsExactly(1L, 2L).inOrder()
    }
}
