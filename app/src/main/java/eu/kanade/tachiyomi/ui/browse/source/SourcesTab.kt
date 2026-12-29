package eu.kanade.tachiyomi.ui.browse.source

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.browse.SourcesScreen
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.TabContent
import eu.kanade.tachiyomi.ui.browse.extension.details.ExtensionDetailsScreen
import eu.kanade.tachiyomi.ui.browse.extension.details.SourcePreferencesScreen
import eu.kanade.tachiyomi.ui.browse.source.browse.BrowseSourceScreen
import eu.kanade.tachiyomi.ui.browse.source.browse.BrowseSourceViewModel.Listing
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.GlobalSearchScreen
import eu.kanade.tachiyomi.ui.reader.roj.RojSourceActionSheet
import eu.kanade.tachiyomi.ui.reader.roj.RojSourceSortDialog
import eu.kanade.tachiyomi.ui.webview.WebViewScreen
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.FilterList
import mihon.icons.materialsymbols.rounded.SwapCalls
import mihon.icons.materialsymbols.rounded.TravelExplore
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun Screen.sourcesTab(): TabContent {
    val navigator = LocalNavigator.currentOrThrow
    val context = LocalContext.current
    val viewModel = metroViewModel<SourcesViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()

    val editBackground = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (editBackground.value) {
        eu.kanade.tachiyomi.ui.reader.roj.WallEditor("sources", rojLabel("خلفية قائمة المصادر"), { editBackground.value = false })
    }
    return TabContent(
        titleRes = MR.strings.label_sources,
        actions = listOf(
            AppBar.Action(
                title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فرز المصادر")),
                icon = MaterialSymbols.Rounded.SwapCalls,
                onClick = viewModel::openSortDialog,
            ),
            AppBar.Action(
                title = stringResource(MR.strings.action_global_search),
                icon = MaterialSymbols.Rounded.TravelExplore,
                onClick = { navigator.push(GlobalSearchScreen()) },
            ),
            AppBar.Action(
                title = stringResource(MR.strings.action_filter),
                icon = MaterialSymbols.Rounded.FilterList,
                onClick = { navigator.push(SourcesFilterScreen()) },
            ),
            AppBar.OverflowAction(
                title = rojLabel("خلفية قائمة المصادر"),
                onClick = { editBackground.value = true },
            ),
        ),
        content = { contentPadding, snackbarHostState ->
            SourcesScreen(
                state = state,
                contentPadding = contentPadding,
                onClickItem = { source, listing ->
                    viewModel.recordSourceOpened(source.id)
                    navigator.push(BrowseSourceScreen(source.id, listing.query))
                },
                onClickPin = viewModel::togglePin,
                onLongClickItem = viewModel::showSourceDialog,
                onOpenSortDialog = viewModel::openSortDialog,
                onToggleReorderMode = viewModel::toggleReorderMode,
                onMoveUp = viewModel::moveSourceUp,
                onMoveDown = viewModel::moveSourceDown,
            )

            if (state.showSortDialog) {
                RojSourceSortDialog(
                    currentMode = state.sortMode,
                    onSelectMode = viewModel::setSortMode,
                    onDismiss = viewModel::closeSortDialog,
                )
            }

            state.dialog?.let { dialog ->
                val source = dialog.source
                val meta = dialog.meta
                RojSourceActionSheet(
                    source = source,
                    versionName = meta.versionName,
                    sourceCount=meta.sourceCount,
                    onRemove={meta.pkgName?.let { viewModel.removeExtension(source.id,it) }},
                    hasWebView = !meta.webViewUrl.isNullOrBlank(),
                    hasExtensionDetails = !meta.pkgName.isNullOrBlank(),
                    onOpenSettings = {
                        viewModel.closeDialog()
                        navigator.push(SourcePreferencesScreen(source.id))
                    },
                    onOpenLatest = {
                        viewModel.closeDialog()
                        viewModel.recordSourceOpened(source.id)
                        navigator.push(BrowseSourceScreen(source.id, Listing.Latest.query))
                    },
                    onOpenPopular = {
                        viewModel.closeDialog()
                        viewModel.recordSourceOpened(source.id)
                        navigator.push(BrowseSourceScreen(source.id, Listing.Popular.query))
                    },
                    onOpenWebView = {
                        viewModel.closeDialog()
                        val url = meta.webViewUrl ?: return@RojSourceActionSheet
                        navigator.push(
                            WebViewScreen(
                                url = url,
                                initialTitle = source.name,
                                sourceId = source.id,
                            ),
                        )
                    },
                    onClearCookies = {
                        viewModel.closeDialog()
                        viewModel.clearSourceCookies(source) { ok ->
                            Toast.makeText(
                                context,
                                if (ok) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم مسح كوكيز") + " " + "${source.name}") else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لا توجد كوكيز لمسحها")),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                    onTogglePin = {
                        viewModel.togglePin(source)
                        viewModel.closeDialog()
                    },
                    onMoveToTop = {
                        viewModel.moveSourceToTop(source.id)
                        viewModel.closeDialog()
                        Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم رفع") + " " + "${source.name}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إلى القمة")), Toast.LENGTH_SHORT).show()
                    },
                    onOpenExtensionDetails = {
                        viewModel.closeDialog()
                        meta.pkgName?.let { pkg -> navigator.push(ExtensionDetailsScreen(pkg)) }
                    },
                    onDisable = {
                        viewModel.toggleSource(source)
                        viewModel.closeDialog()
                    },
                    onDismiss = viewModel::closeDialog,
                )
            }

            val internalErrString = stringResource(MR.strings.internal_error)
            LaunchedEffect(Unit) {
                viewModel.events.collectLatest { event ->
                    when (event) {
                        SourcesViewModel.Event.FailedFetchingSources -> {
                            launch { snackbarHostState.showSnackbar(internalErrString) }
                        }
                    }
                }
            }
        },
    )
}
