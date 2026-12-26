package com.idealplayer.app.data.repository

import com.idealplayer.app.core.common.retryOnStorageError
import com.idealplayer.app.core.database.CategoryPreferenceDao
import com.idealplayer.app.core.database.CategoryPreferenceEntity
import com.idealplayer.app.core.model.ContentType
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** A playlist's category visibility/order for one content type. */
data class CategoryPreferences(private val byKey: Map<String, CategoryPreferenceEntity> = emptyMap()) {
    val hasHidden: Boolean = byKey.values.any(CategoryPreferenceEntity::hidden)

    fun isHidden(category: String): Boolean = byKey[keyOf(category)]?.hidden == true

    /** Positioned categories first (by position), the rest in their incoming order. */
    fun <T> arrange(items: List<T>, name: (T) -> String): List<T> {
        if (byKey.values.none { it.position != CategoryPreferenceEntity.NO_POSITION }) return items
        return items.withIndex().sortedWith(
            compareBy<IndexedValue<T>> { indexed ->
                byKey[keyOf(name(indexed.value))]?.position?.takeIf { it != CategoryPreferenceEntity.NO_POSITION }
                    ?: Int.MAX_VALUE
            }.thenBy { it.index }
        ).map { it.value }
    }

    /** Visible categories in display order. */
    fun <T> visible(items: List<T>, name: (T) -> String): List<T> =
        arrange(items.filterNot { isHidden(name(it)) }, name)

    companion object {
        fun keyOf(category: String): String = category.trim().lowercase(Locale.ROOT)
    }
}

@Singleton
class CategoryPreferenceRepository @Inject constructor(
    private val dao: CategoryPreferenceDao
) {
    fun observe(playlistId: Long, type: ContentType): Flow<CategoryPreferences> =
        dao.observe(playlistId, type.name)
            .map { rows -> CategoryPreferences(rows.associateBy(CategoryPreferenceEntity::categoryKey)) }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO).retryOnStorageError()

    suspend fun snapshot(playlistId: Long, type: ContentType): CategoryPreferences = withContext(Dispatchers.IO) {
        CategoryPreferences(dao.getAll(playlistId, type.name).associateBy(CategoryPreferenceEntity::categoryKey))
    }

    suspend fun setHidden(playlistId: Long, type: ContentType, category: String, hidden: Boolean) =
        withContext(Dispatchers.IO) {
            val key = CategoryPreferences.keyOf(category)
            if (key.isEmpty()) return@withContext
            val existing = dao.getAll(playlistId, type.name).firstOrNull { it.categoryKey == key }
            dao.upsertAll(
                listOf(
                    (existing ?: CategoryPreferenceEntity(playlistId, type.name, key)).copy(hidden = hidden)
                )
            )
        }

    /** Stores [orderedCategories] (visible and hidden, in display order) as explicit positions. */
    suspend fun saveOrder(playlistId: Long, type: ContentType, orderedCategories: List<String>) =
        withContext(Dispatchers.IO) {
            val existing = dao.getAll(playlistId, type.name).associateBy(CategoryPreferenceEntity::categoryKey)
            val rows = orderedCategories.map(CategoryPreferences::keyOf).filter(String::isNotEmpty).distinct()
                .mapIndexed { index, key ->
                    (existing[key] ?: CategoryPreferenceEntity(playlistId, type.name, key)).copy(position = index)
                }
            // Keep hidden flags of categories that are not in the current list (e.g. temporarily
            // empty after a provider refresh) without giving them a position.
            val retained = existing.values.filter { pref -> rows.none { it.categoryKey == pref.categoryKey } && pref.hidden }
                .map { it.copy(position = CategoryPreferenceEntity.NO_POSITION) }
            dao.replaceAll(playlistId, type.name, rows + retained)
        }

    suspend fun reset(playlistId: Long, type: ContentType) = withContext(Dispatchers.IO) {
        dao.deleteAll(playlistId, type.name)
    }
}
