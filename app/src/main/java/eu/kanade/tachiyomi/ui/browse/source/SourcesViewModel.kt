package eu.kanade.tachiyomi.ui.browse.source

import android.content.Context
import android.webkit.CookieManager
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.domain.source.interactor.GetEnabledSources
import eu.kanade.domain.source.interactor.ToggleSource
import eu.kanade.domain.source.interactor.ToggleSourcePin
import eu.kanade.presentation.browse.SourceUiModel
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.reader.roj.RojSourceOrderState
import eu.kanade.tachiyomi.ui.reader.roj.RojSourceOrderStore
import eu.kanade.tachiyomi.ui.reader.roj.RojSourceSortMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import logcat.LogPriority
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.source.model.Pin
import tachiyomi.domain.source.model.Source
import tachiyomi.domain.source.service.SourceManager
import java.io.File
import java.util.TreeMap
import kotlin.time.Duration.Companion.seconds

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class SourcesViewModel(
    private val context: Context,
    private val getEnabledSources: GetEnabledSources,
    private val toggleSource: ToggleSource,
    private val toggleSourcePin: ToggleSourcePin,
    private val extensionManager: ExtensionManager,
    private val sourceManager: SourceManager,
    private val networkHelper: NetworkHelper,
) : ViewModel() {

    init {
        RojSourceOrderStore.init(context)
    }

    private val _events = Channel<Event>(Int.MAX_VALUE)
    val events = _events.receiveAsFlow()

    private val dialog = MutableStateFlow<Dialog?>(null)
    private val showSortDialog = MutableStateFlow(false)
    private val isReorderMode = MutableStateFlow(false)
    @Volatile private var latestLoadedExtensions: List<Extension.Loaded> = emptyList()

    private val enabledSourcesRaw = getEnabledSources.subscribe()
        .catch {
            logcat(LogPriority.ERROR, it)
            _events.send(Event.FailedFetchingSources)
        }

    val state: StateFlow<State> = combine(
        enabledSourcesRaw,
        extensionManager.loadedExtensionsFlow,
        RojSourceOrderStore.state,
        dialog,
        combine(showSortDialog, isReorderMode) { s, r -> s to r },
    ) { sources, loadedExtensions, orderState, dlg, (sortOpen, reorderActive) ->
        latestLoadedExtensions = loadedExtensions
        val extBySourceId = buildExtensionIndex(loadedExtensions)
        val items = toSourceUiModels(sources, orderState, extBySourceId)
        State(
            dialog = dlg,
            showSortDialog = sortOpen,
            sortMode = orderState.sortMode,
            isReorderMode = reorderActive && orderState.sortMode == RojSourceSortMode.CUSTOM,
            isLoading = false,
            items = items,
        )
    }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5.seconds), State())

    private fun buildExtensionIndex(loaded: List<Extension.Loaded>): Map<Long, Extension.Loaded> {
        val map = HashMap<Long, Extension.Loaded>(loaded.size * 2)
        for (ext in loaded) {
            for (src in ext.sources) {
                map[src.id] = ext
            }
        }
        return map
    }

    private fun readTimestamps(pkgName: String?): Pair<Long, Long> {
        if (pkgName.isNullOrBlank()) return 0L to 0L
        val privateFile = File(File(context.filesDir, "exts"), "$pkgName.ext")
        val privateTime = if (privateFile.exists()) privateFile.lastModified() else 0L
        val pkgInfo = runCatching { context.packageManager.getPackageInfo(pkgName, 0) }.getOrNull()
        val firstInstall = pkgInfo?.firstInstallTime ?: privateTime
        val lastUpdate = maxOf(pkgInfo?.lastUpdateTime ?: 0L, privateTime)
        return firstInstall to lastUpdate
    }

    private fun toSourceUiModels(
        sources: List<Source>,
        orderState: RojSourceOrderState,
        extBySourceId: Map<Long, Extension.Loaded>,
    ): List<SourceUiModel> {
        val mode = orderState.sortMode
        if (mode != RojSourceSortMode.DEFAULT) {
            val unique = sources.filterNot { it.isUsedLast }.distinctBy { it.id }
            val timestamps = HashMap<Long, Pair<Long, Long>>(unique.size)
            if (mode == RojSourceSortMode.INSTALL_DATE || mode == RojSourceSortMode.UPDATE_DATE) {
                for (s in unique) {
                    timestamps[s.id] = readTimestamps(extBySourceId[s.id]?.pkgName)
                }
            }
            val sorted = RojSourceOrderStore.sortSources(
                sources = unique,
                mode = mode,
                idOf = { it.id },
                nameOf = { it.name },
                lastOpenedOf = { orderState.lastOpenedMap[it.id] ?: 0L },
                installTimeOf = { timestamps[it.id]?.first ?: 0L },
                updateTimeOf = { timestamps[it.id]?.second ?: 0L },
                customOrder = orderState.customOrder,
            )
            return sorted.map { SourceUiModel.Item(it) }
        }

        val map = TreeMap<String, MutableList<Source>> { d1, d2 ->
            when {
                d1 == LAST_USED_KEY && d2 != LAST_USED_KEY -> -1
                d2 == LAST_USED_KEY && d1 != LAST_USED_KEY -> 1
                d1 == PINNED_KEY && d2 != PINNED_KEY -> -1
                d2 == PINNED_KEY && d1 != PINNED_KEY -> 1
                d1 == "" && d2 != "" -> 1
                d2 == "" && d1 != "" -> -1
                else -> d1.compareTo(d2)
            }
        }
        val byLang = sources.groupByTo(map) {
            when {
                it.isUsedLast -> LAST_USED_KEY
                Pin.Actual in it.pin -> PINNED_KEY
                else -> it.lang
            }
        }

        return byLang.flatMap {
            listOf(
                SourceUiModel.Header(it.key),
                *it.value.map { source ->
                    SourceUiModel.Item(source)
                }.toTypedArray(),
            )
        }
    }

    private fun currentVisibleSourceIds(): List<Long> =
        state.value.items.mapNotNull { (it as? SourceUiModel.Item)?.source?.id }.distinct()

    fun setSortMode(mode: RojSourceSortMode) {
        RojSourceOrderStore.setSortMode(mode)
        if (mode == RojSourceSortMode.CUSTOM) {
            isReorderMode.value = true
        } else {
            isReorderMode.value = false
        }
    }

    fun openSortDialog() {
        showSortDialog.value = true
    }

    fun closeSortDialog() {
        showSortDialog.value = false
    }

    fun toggleReorderMode() {
        if (RojSourceOrderStore.state.value.sortMode != RojSourceSortMode.CUSTOM) {
            RojSourceOrderStore.setSortMode(RojSourceSortMode.CUSTOM)
            isReorderMode.value = true
        } else {
            isReorderMode.update { !it }
        }
    }

    fun moveSourceUp(sourceId: Long) {
        RojSourceOrderStore.moveSourceUp(sourceId, currentVisibleSourceIds())
    }

    fun moveSourceDown(sourceId: Long) {
        RojSourceOrderStore.moveSourceDown(sourceId, currentVisibleSourceIds())
    }

    fun moveSourceToTop(sourceId: Long) {
        RojSourceOrderStore.moveSourceToTop(sourceId, currentVisibleSourceIds())
    }

    fun recordSourceOpened(sourceId: Long) {
        RojSourceOrderStore.recordSourceOpened(sourceId)
    }

    fun removeExtension(id:Long,pkg:String) {
        val ext=latestLoadedExtensions.firstOrNull { it.pkgName==pkg && it.sources.any { s->s.id==id } } ?: return
        closeDialog()
        extensionManager.uninstallExtension(ext)
    }

    private suspend fun resolveSourceMeta(source: Source): SourceActionMeta {
        val loadedExt = latestLoadedExtensions
            .firstOrNull { ext -> ext.sources.any { it.id == source.id } }
        val runtimeSource = sourceManager.get(source.id)
        val httpSource = runtimeSource as? HttpSource
        return SourceActionMeta(
            pkgName = loadedExt?.pkgName,
            sourceCount=loadedExt?.sources?.size ?: 0,
            versionName = loadedExt?.versionName,
            isConfigurable = runtimeSource is ConfigurableSource,
            webViewUrl = httpSource?.getHomeUrl(),
            baseUrl = httpSource?.baseUrl,
        )
    }

    fun clearSourceCookies(source: Source, onResult: (Boolean) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val runtimeSource = sourceManager.get(source.id) as? HttpSource
            val url = runtimeSource?.baseUrl?.toHttpUrlOrNull()
            val ok = if (runtimeSource != null && url != null) {
                runCatching {
                    networkHelper.cookieJar.remove(url)
                    val cm = CookieManager.getInstance()
                    val raw = cm.getCookie(runtimeSource.baseUrl)
                    if (!raw.isNullOrBlank()) {
                        raw.split(";").forEach { part ->
                            val name = part.substringBefore("=").trim()
                            if (name.isNotEmpty()) {
                                cm.setCookie(runtimeSource.baseUrl, "$name=; Max-Age=0; path=/")
                            }
                        }
                        cm.flush()
                    }
                }.isSuccess
            } else {
                false
            }
            withContext(Dispatchers.Main) { onResult(ok) }
        }
    }

    fun toggleSource(source: Source) {
        toggleSource.await(source)
    }

    fun togglePin(source: Source) {
        toggleSourcePin.await(source)
    }

    fun showSourceDialog(source: Source) {
        viewModelScope.launch(Dispatchers.IO) {
            val meta = resolveSourceMeta(source)
            dialog.update { Dialog(source, meta) }
        }
    }

    fun closeDialog() {
        dialog.update { null }
    }

    sealed interface Event {
        data object FailedFetchingSources : Event
    }

    data class Dialog(val source: Source, val meta: SourceActionMeta = SourceActionMeta(null, null, false, null, null))

    data class SourceActionMeta(
        val pkgName: String?,
        val versionName: String?,
        val isConfigurable: Boolean,
        val webViewUrl: String?,
        val baseUrl: String?,
        val sourceCount:Int=0,
    )

    @Immutable
    data class State(
        val dialog: Dialog? = null,
        val showSortDialog: Boolean = false,
        val sortMode: RojSourceSortMode = RojSourceSortMode.DEFAULT,
        val isReorderMode: Boolean = false,
        val isLoading: Boolean = true,
        val items: List<SourceUiModel> = listOf(),
    ) {
        val isEmpty = items.isEmpty()
    }

    companion object {
        const val PINNED_KEY = "pinned"
        const val LAST_USED_KEY = "last_used"
    }
}
