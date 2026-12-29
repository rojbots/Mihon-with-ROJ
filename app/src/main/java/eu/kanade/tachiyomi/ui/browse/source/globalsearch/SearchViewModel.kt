package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.produceState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.ui.reader.roj.RojSmartSearchEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import mihon.domain.manga.model.toDomainManga
import tachiyomi.core.common.preference.toggle
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.source.local.isLocal

abstract class SearchViewModel(
    initialState: State = State(),
    sourcePreferences: SourcePreferences,
    private val sourceManager: SourceManager,
    private val extensionManager: ExtensionManager,
    private val networkToLocalManga: NetworkToLocalManga,
    private val getManga: GetManga,
    private val preferences: SourcePreferences,
) : ViewModel() {

    val state: StateFlow<State>
        field = MutableStateFlow<State>(initialState)

    // Subclasses can't touch the backing field (Kotlin forbids a visibility modifier on one),
    // so state writes from them go through here.
    protected fun updateState(function: (State) -> State) {
        state.update(function)
    }

    private val coroutineDispatcher = Dispatchers.IO.limitedParallelism(5)
    private var searchJob: Job? = null
    private val sourceResultCache = RojSmartSearchEngine.RojSearchLruCache<List<Manga>>(maxEntries = 48, ttlMs = 5 * 60 * 1000L)

    private val enabledLanguages = sourcePreferences.enabledLanguages.get()
    private val disabledSources = sourcePreferences.disabledSources.get()
    protected val pinnedSources = sourcePreferences.pinnedSources.get()

    private var lastQuery: String? = null
    private var lastSourceFilter: SourceFilter? = null

    protected var extensionFilter: String? = null

    open val sortComparator = { map: Map<Source, SearchItemResult> ->
        compareBy<Source>(
            { (map[it] as? SearchItemResult.Success)?.isEmpty ?: true },
            { "${it.id}" !in pinnedSources },
            { "${it.name.lowercase()} (${it.lang})" },
        )
    }

    init {
        viewModelScope.launch {
            preferences.globalSearchFilterState.changes().collectLatest { onlyShowHasResults ->
                state.update { it.copy(onlyShowHasResults = onlyShowHasResults) }
            }
        }
    }

    @Composable
    fun getManga(initialManga: Manga): androidx.compose.runtime.State<Manga> {
        return produceState(initialValue = initialManga) {
            getManga.subscribe(initialManga.url, initialManga.source)
                .filterNotNull()
                .collectLatest { manga ->
                    value = manga
                }
        }
    }

    open suspend fun getEnabledSources(): List<Source> {
        return sourceManager.getAll()
            .filter { (it.lang in enabledLanguages || it.isLocal()) && "${it.id}" !in disabledSources }
            .sortedWith(
                compareBy(
                    { "${it.id}" !in pinnedSources },
                    { "${it.name.lowercase()} (${it.lang})" },
                ),
            )
    }

    private suspend fun getSelectedSources(): List<Source> {
        val enabledSources = getEnabledSources()

        val filter = extensionFilter
        if (filter.isNullOrEmpty()) {
            return enabledSources
        }

        return extensionManager.getLoadedExtensions()
            .filter { it.pkgName == filter }
            .flatMap { it.sources }
            .filter { it in enabledSources }
    }

    fun updateSearchQuery(query: String?) {
        state.update { it.copy(searchQuery = query) }
    }

    fun setSourceFilter(filter: SourceFilter) {
        state.update { it.copy(sourceFilter = filter) }
        search()
    }

    fun toggleFilterResults() {
        preferences.globalSearchFilterState.toggle()
    }

    fun search() {
        val query = state.value.searchQuery
        val sourceFilter = state.value.sourceFilter

        if (query.isNullOrBlank()) return

        val sameQuery = this.lastQuery == query
        if (sameQuery && this.lastSourceFilter == sourceFilter && RojSmartSearchEngine.config.value.safetyFilter == eu.kanade.tachiyomi.ui.reader.roj.RojSourceSafetyFilter.ALL && !RojSmartSearchEngine.advancedQuery.value.isActive()) return

        this.lastQuery = query
        this.lastSourceFilter = sourceFilter

        searchJob?.cancel()

        searchJob = viewModelScope.launch(Dispatchers.IO) {
            val safetyFilter = RojSmartSearchEngine.config.value.safetyFilter
            val sources = getSelectedSources().filter { src ->
                eu.kanade.tachiyomi.ui.reader.roj.RojAdvancedSearchEngine.sourceMatchesSafety(
                    sourceName = src.name,
                    isExtensionNsfw = false,
                    filter = safetyFilter,
                )
            }

            // Reuse previous results if possible
            if (sameQuery) {
                val existingResults = state.value.items
                updateItems(
                    sources
                        .associateWith { existingResults[it] ?: SearchItemResult.Loading },
                )
            } else {
                updateItems(
                    sources
                        .associateWith { SearchItemResult.Loading },
                )
            }

            val smartCfg = RojSmartSearchEngine.config.value
            val advQuery = RojSmartSearchEngine.advancedQuery.value
            val compiledTags = if (advQuery.rawTagsExpression.isNotBlank()) {
                eu.kanade.tachiyomi.ui.reader.roj.RojAdvancedSearchEngine.compileTagPlan(advQuery.rawTagsExpression)
            } else {
                null
            }
            val queriesToRun = if (smartCfg.enabled) {
                RojSmartSearchEngine.decomposeQuery(query, smartCfg).searchQueriesToRun.ifEmpty { listOf(query) }
            } else {
                listOf(query)
            }
            val filterSig = compiledTags?.let { "${it.rawPositiveTags.joinToString(",")}|${it.rawExcludedTags.joinToString(",")}" }.orEmpty()
            val semaphore = Semaphore(RojSmartSearchEngine.recommendedConcurrency(null))

            // 120ms batched UI flush buffer prevents Compose jank on mid-range devices
            val pendingUpdates = ConcurrentHashMap<Source, SearchItemResult>()
            val flushJob = launch {
                while (isActive) {
                    delay(120L)
                    if (pendingUpdates.isNotEmpty()) {
                        val batch = HashMap<Source, SearchItemResult>(pendingUpdates.size)
                        val iter = pendingUpdates.entries.iterator()
                        while (iter.hasNext()) {
                            val e = iter.next()
                            batch[e.key] = e.value
                            iter.remove()
                        }
                        if (batch.isNotEmpty()) {
                            updateItemsBatch(batch)
                        }
                    }
                }
            }

            try {
                sources.map { source ->
                    async {
                        if (state.value.items[source] !is SearchItemResult.Loading) {
                            return@async
                        }

                        val cacheKey = "${source.id}|$query|$filterSig"
                        val cached = sourceResultCache.get(cacheKey)
                        if (cached != null) {
                            pendingUpdates[source] = SearchItemResult.Success(cached)
                            return@async
                        }

                        semaphore.withPermit {
                            try {
                                val mergedMangas = withTimeoutOrNull(12_000L) {
                                    withContext(coroutineDispatcher) {
                                        val acc = LinkedHashMap<String, eu.kanade.tachiyomi.source.model.SManga>()
                                        var firstError: Exception? = null
                                        val baseFilters = source.getFilterList()
                                        val effectiveFilters = if (compiledTags != null && !compiledTags.isEmpty) {
                                            eu.kanade.tachiyomi.ui.reader.roj.RojAdvancedSearchEngine.applyTagPlanToFilterList(
                                                baseFilters,
                                                compiledTags,
                                            )
                                        } else {
                                            baseFilters
                                        }
                                        // Adaptive dispatch: run cleanest primary query first; only run fallback variants if < 3 hits
                                        for ((idx, q) in queriesToRun.withIndex()) {
                                            if (idx > 0 && acc.size >= 3) break
                                            try {
                                                val t0 = System.currentTimeMillis()
                                                val p = source.getSearchManga(1, q, effectiveFilters)
                                                eu.kanade.tachiyomi.ui.reader.roj.RojSourceHealthStore.recordSuccess(source.id, System.currentTimeMillis() - t0)
                                                p.mangas.forEach { m -> acc.putIfAbsent(m.url, m) }
                                            } catch (ex: Exception) {
                                                if (firstError == null) firstError = ex
                                            }
                                        }
                                        if (acc.isEmpty() && firstError != null) throw firstError
                                        acc.values.toList()
                                    }
                                } ?: throw java.util.concurrent.TimeoutException((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("انتهت مهلة الاستجابة للمصدر")))

                                val titles = mergedMangas
                                    .map { it.toDomainManga(source.id) }
                                    .distinctBy { it.url }
                                    .let { networkToLocalManga(it) }

                                sourceResultCache.put(cacheKey, titles)
                                if (isActive) {
                                    pendingUpdates[source] = SearchItemResult.Success(titles)
                                }
                            } catch (e: Exception) {
                                if (isActive) {
                                    pendingUpdates[source] = SearchItemResult.Error(e)
                                }
                            }
                        }
                    }
                }.awaitAll()
            } finally {
                flushJob.cancel()
                if (pendingUpdates.isNotEmpty() && isActive) {
                    updateItemsBatch(HashMap(pendingUpdates))
                    pendingUpdates.clear()
                }
            }
        }
    }

    private fun updateItems(items: Map<Source, SearchItemResult>) {
        state.update {
            it.copy(
                items = items
                    .toSortedMap(sortComparator(items)),
            )
        }
    }

    private fun updateItem(source: Source, result: SearchItemResult) {
        state.update { currentState ->
            val newItems = currentState.items + (source to result)
            currentState.copy(
                items = newItems.toSortedMap(sortComparator(newItems)),
            )
        }
    }

    private fun updateItemsBatch(batch: Map<Source, SearchItemResult>) {
        state.update { currentState ->
            val newItems = currentState.items + batch
            currentState.copy(
                items = newItems.toSortedMap(sortComparator(newItems)),
            )
        }
    }

    fun setMigrateDialog(currentId: Long, target: Manga) {
        viewModelScope.launch(Dispatchers.IO) {
            val current = getManga.await(currentId) ?: return@launch
            state.update { it.copy(dialog = Dialog.Migrate(target, current)) }
        }
    }

    fun clearDialog() {
        state.update { it.copy(dialog = null) }
    }

    @Immutable
    data class State(
        val from: Manga? = null,
        val searchQuery: String? = null,
        val sourceFilter: SourceFilter = SourceFilter.PinnedOnly,
        val onlyShowHasResults: Boolean = false,
        val items: Map<Source, SearchItemResult> = mapOf(),
        val dialog: Dialog? = null,
    ) {
        val progress: Int = items.count { it.value !is SearchItemResult.Loading }
        val total: Int = items.size
        val filteredItems = items.filter { (_, result) -> result.isVisible(onlyShowHasResults) }
    }

    sealed interface Dialog {
        data class Migrate(val target: Manga, val current: Manga) : Dialog
    }
}

enum class SourceFilter {
    All,
    PinnedOnly,
}

sealed interface SearchItemResult {
    data object Loading : SearchItemResult

    data class Error(
        val throwable: Throwable,
    ) : SearchItemResult

    data class Success(
        val result: List<Manga>,
    ) : SearchItemResult {
        val isEmpty: Boolean
            get() = result.isEmpty()
    }

    fun isVisible(onlyShowHasResults: Boolean): Boolean {
        return !onlyShowHasResults || (this is Success && !this.isEmpty)
    }
}
