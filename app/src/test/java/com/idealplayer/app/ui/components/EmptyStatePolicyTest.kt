package com.idealplayer.app.ui.components

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.model.VirtualLiveGroups
import org.junit.Test

class EmptyStatePolicyTest {

    @Test
    fun `live empty reason prioritizes search query over selected group`() {
        assertThat(resolveLiveEmptyReason(query = "spor", selectedGroup = "News"))
            .isEqualTo(LiveEmptyReason.SEARCH_NO_RESULTS)
        assertThat(resolveLiveEmptyReason(query = "spor", selectedGroup = VirtualLiveGroups.FAVORITES))
            .isEqualTo(LiveEmptyReason.SEARCH_NO_RESULTS)
    }

    @Test
    fun `live empty reason distinguishes favorites, recent, category, and empty catalog`() {
        assertThat(resolveLiveEmptyReason(query = "", selectedGroup = VirtualLiveGroups.FAVORITES))
            .isEqualTo(LiveEmptyReason.FAVORITES_EMPTY)
        assertThat(resolveLiveEmptyReason(query = "", selectedGroup = VirtualLiveGroups.RECENT))
            .isEqualTo(LiveEmptyReason.RECENT_EMPTY)
        assertThat(resolveLiveEmptyReason(query = "", selectedGroup = "Sports"))
            .isEqualTo(LiveEmptyReason.CATEGORY_EMPTY)
        assertThat(resolveLiveEmptyReason(query = "   ", selectedGroup = null))
            .isEqualTo(LiveEmptyReason.NO_CHANNELS)
    }

    @Test
    fun `vod empty reason distinguishes filtered category from empty catalog`() {
        assertThat(resolveVodEmptyReason("Action")).isEqualTo(VodEmptyReason.CATEGORY_EMPTY)
        assertThat(resolveVodEmptyReason(null)).isEqualTo(VodEmptyReason.NO_ITEMS)
        assertThat(resolveVodEmptyReason("   ")).isEqualTo(VodEmptyReason.NO_ITEMS)
    }

    @Test
    fun `deduplicateStatusMessage strips identical title and message while keeping distinct copy`() {
        assertThat(deduplicateStatusMessage("İçerik bulunamadı", "İçerik bulunamadı")).isEmpty()
        assertThat(deduplicateStatusMessage("No content", "  no content  ")).isEmpty()
        assertThat(deduplicateStatusMessage("Bu kategoride kanal yok", "Başka bir kategori seçin."))
            .isEqualTo("Başka bir kategori seçin.")
    }
}
