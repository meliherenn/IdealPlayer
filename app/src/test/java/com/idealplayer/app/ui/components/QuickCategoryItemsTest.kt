package com.idealplayer.app.ui.components

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class QuickCategoryItemsTest {
    @Test fun `all and an identically labelled provider category keep distinct identities`() {
        val items = quickCategoryItems(listOf("All", "quick:all"))
        assertThat(items.map { it.category }).containsExactly(null, "All", "quick:all").inOrder()
        assertThat(items.map { it.key }.distinct()).hasSize(3)
    }

    @Test fun `retained category keys survive insertion and removal before them`() {
        val original = quickCategoryItems(listOf("A", "B", "C"))
        val inserted = quickCategoryItems(listOf("X", "A", "B", "C"))
        assertThat(inserted.filter { it.category != "X" }).containsExactlyElementsIn(original).inOrder()
        assertThat(quickCategoryItems(listOf("A", "B", "C"))).isEqualTo(original)
    }

    @Test fun `repeated provider labels remain separate without lazy key collisions`() {
        val items = quickCategoryItems(listOf("Same", "Same", "0:Same", "Same", "quick:browse"))
        assertThat(items.map { it.category }).containsExactly(null, "Same", "Same", "0:Same", "Same", "quick:browse").inOrder()
        assertThat(items.map { it.key }.distinct()).hasSize(6)
        assertThat(items.map { it.key }).doesNotContain("quick:browse")
        assertThat(items).isEqualTo(quickCategoryItems(listOf("Same", "Same", "0:Same", "Same", "quick:browse")))
    }

    @Test fun `quick bar keeps the first five categories in source order`() {
        assertThat(quickCategoryItems(listOf("F", "E", "D", "C", "B", "A")).map { it.category })
            .containsExactly(null, "F", "E", "D", "C", "B").inOrder()
        assertThat(quickCategoryItems(emptyList()).single().category).isNull()
    }
}
