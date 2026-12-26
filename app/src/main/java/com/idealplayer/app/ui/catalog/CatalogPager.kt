package com.idealplayer.app.ui.catalog

import com.idealplayer.app.core.common.rethrowIfCancellation
import com.idealplayer.app.core.model.CatalogPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

internal data class CatalogPageState<T>(
    val items: List<T> = emptyList(),
    val totalCount: Int = 0,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val canLoadMore: Boolean = false,
    val failed: Boolean = false,
    val generation: Long = 0
)

/** One source/selection owns every page, including refreshes and append retries. */
internal class CatalogPager<T>(private val pageSize: Int = 60, private val keyOf: (T) -> Any? = { it }) {
    // Nothing was asked yet, so "empty" would be a claim about a list nobody has read.
    private val mutable = MutableStateFlow(CatalogPageState<T>(isLoading = true))
    val state = mutable.asStateFlow()
    private var generation = 0L
    private var job: Job? = null
    private var scope: CoroutineScope? = null
    private var fetch: (suspend (Int, Int) -> CatalogPage<T>)? = null
    private var retryAppend = false
    private var retryTarget = pageSize
    private val replacements = mutableMapOf<Any?, T>()

    /**
     * [loadFollows] keeps the state loading until [reset]. What a screen needs before its first page,
     * such as category counts, can wait on a running refresh; the list must not look empty meanwhile.
     */
    fun clear(loadFollows: Boolean = false) {
        generation++
        job?.cancel()
        scope = null
        fetch = null
        replacements.clear()
        mutable.value = CatalogPageState(isLoading = loadFollows, generation = generation)
    }

    fun reset(
        scope: CoroutineScope,
        retained: List<T> = emptyList(),
        fetch: suspend (offset: Int, limit: Int) -> CatalogPage<T>
    ) {
        generation++
        job?.cancel()
        this.scope = scope
        this.fetch = fetch
        replacements.clear()
        mutable.value = CatalogPageState(items = retained, isLoading = retained.isEmpty(), generation = generation)
        load(append = false, target = maxOf(pageSize, retained.size))
    }

    /** Confirmed row changes must also survive an append/failure holding an older snapshot. */
    fun replaceItem(item: T) {
        val key = keyOf(item)
        val current = mutable.value
        if (current.items.none { keyOf(it) == key }) return
        replacements[key] = item
        mutable.value = current.copy(items = applyReplacements(current.items))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeItems(scope: CoroutineScope, observe: (Int) -> Flow<List<T>>): Job = scope.launch {
        state.map { it.generation to it.items.size }.distinctUntilChanged()
            .flatMapLatest { (owner, size) ->
                if (size == 0) emptyFlow() else observe(size).map { Triple(owner, size, it) }
            }.collect { (owner, size, rows) ->
                if (owner != generation) return@collect
                val current = mutable.value
                if (current.items.size != size) return@collect
                if (rows.map(keyOf) != current.items.map(keyOf)) {
                    // Membership/order changed (sync, deletion, sort metadata or access policy).
                    // Cancel any append using the old offsets, then reconcile the retained prefix.
                    val loader = fetch ?: return@collect
                    reset(scope, rows, loader)
                } else {
                    rows.zip(current.items).forEach { (row, old) ->
                        if (row != old) replacements[keyOf(row)] = row
                    }
                    if (rows != current.items) mutable.value = current.copy(items = rows)
                }
            }
    }

    private fun applyReplacements(items: List<T>): List<T> = items.map {
        replacements.getOrElse(keyOf(it)) { it }
    }

    fun append() {
        val current = mutable.value
        if (job?.isActive == true || current.isLoading || !current.canLoadMore || current.failed) return
        load(append = true)
    }

    fun retry() {
        if (job?.isActive == true || !mutable.value.failed) return
        load(append = retryAppend, target = retryTarget)
    }

    private fun load(append: Boolean, target: Int = pageSize) {
        val owner = generation
        val loader = fetch ?: return
        val previous = mutable.value
        retryAppend = append
        retryTarget = target
        mutable.value = previous.copy(
            isLoading = !append && previous.items.isEmpty(), isLoadingMore = append, failed = false
        )
        job = scope?.launch {
            try {
                val result = mutableListOf<T>()
                if (append) result += previous.items
                var total: Int
                do {
                    val page = loader(result.size, pageSize)
                    currentCoroutineContext().ensureActive()
                    if (owner != generation) return@launch
                    result += page.items
                    total = page.totalCount
                    if (page.items.isEmpty()) break
                } while (!append && result.size < target && result.size < total)
                if (owner == generation) {
                    mutable.value = CatalogPageState(
                        items = applyReplacements(result), totalCount = total,
                        canLoadMore = result.size < total, generation = owner
                    )
                }
            } catch (error: Exception) {
                error.rethrowIfCancellation()
                if (owner == generation) mutable.value = previous.copy(
                    items = applyReplacements(previous.items),
                    isLoading = false, isLoadingMore = false, failed = true
                )
            }
        }
    }
}
