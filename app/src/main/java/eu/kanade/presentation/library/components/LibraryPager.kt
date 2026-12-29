package eu.kanade.presentation.library.components

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import eu.kanade.tachiyomi.ui.reader.roj.measureWall
import android.content.res.Configuration
import mihon.icons.materialsymbols.rounded.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import eu.kanade.core.preference.PreferenceMutableState
import eu.kanade.tachiyomi.ui.library.LibraryItem
import eu.kanade.tachiyomi.ui.reader.roj.RojSmartCategoryStore
import eu.kanade.tachiyomi.ui.reader.roj.RojSmartCategoryStudioDialog
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.library.model.LibraryDisplayMode
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.util.plus

@Composable
fun LibraryPager(
    state: PagerState,
    contentPadding: PaddingValues,
    hasActiveFilters: Boolean,
    selection: Set<Long>,
    searchQuery: String?,
    onGlobalSearchClicked: () -> Unit,
    getCategoryForPage: (Int) -> Category,
    getDisplayMode: (Int) -> PreferenceMutableState<LibraryDisplayMode>,
    getColumnsForOrientation: (Boolean) -> PreferenceMutableState<Int>,
    getItemsForCategory: (Category) -> List<LibraryItem>,
    onClickManga: (Category, LibraryManga) -> Unit,
    onLongClickManga: (Category, LibraryManga) -> Unit,
    onClickContinueReading: ((LibraryManga) -> Unit)?,
) {
    val context = LocalContext.current
    LaunchedEffect(context) { RojSmartCategoryStore.init(context) }
    val smartState by RojSmartCategoryStore.state.collectAsState()
    var showStudioDialog by remember { mutableStateOf(false) }

    if (showStudioDialog) {
        RojSmartCategoryStudioDialog(onDismiss = { showStudioDialog = false }, initialTab = 1)
    }

    HorizontalPager(
        modifier = Modifier.fillMaxSize(),
        state = state,
        verticalAlignment = Alignment.Top,
    ) { page ->
        if (page !in ((state.currentPage - 1)..(state.currentPage + 1))) {
            // To make sure only one offscreen page is being composed
            return@HorizontalPager
        }
        val category = getCategoryForPage(page)
        val rawItems = getItemsForCategory(category)
        val subCategories = remember(smartState.subCategories, category.id) {
            smartState.subCategories.filter { it.parentCategoryId == category.id }
        }
        var selectedSubId by remember(category.id) { mutableStateOf<String?>(null) }
        val activeSub = subCategories.firstOrNull { it.id == selectedSubId }

        val items = remember(rawItems, activeSub, smartState.showSubCategoryBar, smartState.manualMangaSubCategories) {
            if (activeSub == null || !smartState.showSubCategoryBar) {
                rawItems
            } else {
                rawItems.filter { item ->
                    RojSmartCategoryStore.matchesSubCategory(
                        sub = activeSub,
                        mangaId = item.libraryManga.manga.id,
                        mangaGenres = item.libraryManga.manga.genre,
                    )
                }
            }
        }

        val parentWall=RojSmartCategoryStore.categoryBgKey(category.id)
        val subWall=activeSub?.let{RojSmartCategoryStore.subCategoryBgKey(it.id)} ?: parentWall
        val wallId=if(eu.kanade.tachiyomi.ui.reader.roj.HasWall(subWall) || smartState.backgrounds.containsKey(subWall))subWall else parentWall
        val activeBgKey = if (activeSub != null && smartState.backgrounds.containsKey(RojSmartCategoryStore.subCategoryBgKey(activeSub.id))) {
            RojSmartCategoryStore.subCategoryBgKey(activeSub.id)
        } else {
            RojSmartCategoryStore.categoryBgKey(category.id)
        }
        val activeBg = if (smartState.showCategoryBackgrounds) smartState.backgrounds[activeBgKey] else null
        val activeBgFile = remember(activeBg) { activeBg?.let { RojSmartCategoryStore.backgroundFileFor(it.targetKey) } }

        Box(modifier = Modifier.fillMaxSize()) {
            val backdrop = Modifier.matchParentSize().padding(contentPadding).measureWall(parentWall)
            if (smartState.showCategoryBackgrounds && eu.kanade.tachiyomi.ui.reader.roj.HasWall(wallId)) {
                eu.kanade.tachiyomi.ui.reader.roj.RojBackdrop(wallId, backdrop)
            } else if (activeBg != null && activeBgFile != null) {
                AsyncImage(
                    model = activeBgFile,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = backdrop.alpha(activeBg.opacity),
                )
                if (activeBg.dimAlpha > 0.01f) {
                    Box(
                        modifier = backdrop.background(Color.Black.copy(alpha = activeBg.dimAlpha)),
                    )
                }
            } else {
                Box(backdrop)
            }

            eu.kanade.tachiyomi.ui.reader.roj.WallTheme(wallId.takeIf { smartState.showCategoryBackgrounds }) {
            Column(modifier = Modifier.fillMaxSize()) {
                if (smartState.showSubCategoryBar && subCategories.isNotEmpty()) {
                    androidx.compose.runtime.key(category.id){ LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        item {
                            FilterChip(
                                selected = selectedSubId == null,
                                onClick = { selectedSubId = null },
                                label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الكل (") + "${rawItems.size}" + ")")) },
                            )
                        }
                        items(subCategories, key = { it.id }) { sub ->
                            FilterChip(
                                selected = selectedSubId == sub.id,
                                onClick = { selectedSubId = if (selectedSubId == sub.id) null else sub.id },
                                label = {
                                    val count = remember(rawItems,sub,smartState.manualMangaSubCategories) {
                                        rawItems.count { RojSmartCategoryStore.matchesSubCategory(sub,it.libraryManga.id,it.libraryManga.manga.genre) }
                                    }
                                    Text(sub.name+" · "+count)
                                },
                            )
                        }
                        item {
                            FilterChip(
                                selected = false,
                                onClick = { showStudioDialog = true },
                                label = { androidx.compose.material3.Icon(mihon.icons.materialsymbols.MaterialSymbols.Rounded.Settings,rojLabel("إعدادات الفئات الفرعية")) },
                            )
                        }
                    } }
                }

                if (items.isEmpty()) {
                    LibraryPagerEmptyScreen(
                        searchQuery = searchQuery,
                        hasActiveFilters = hasActiveFilters || activeSub != null,
                        contentPadding = contentPadding,
                        onGlobalSearchClicked = onGlobalSearchClicked,
                    )
                } else {
                    val displayMode by getDisplayMode(page)
                    val columns by if (displayMode != LibraryDisplayMode.List) {
                        val configuration = LocalConfiguration.current
                        val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

                        remember(isLandscape) { getColumnsForOrientation(isLandscape) }
                    } else {
                        remember { mutableIntStateOf(0) }
                    }

                    val onClickMangaItem: (LibraryManga) -> Unit = { onClickManga(category, it) }
                    val onLongClickMangaItem: (LibraryManga) -> Unit = { onLongClickManga(category, it) }

                    when (displayMode) {
                        LibraryDisplayMode.List -> {
                            LibraryList(
                                items = items,
                                contentPadding = contentPadding,
                                selection = selection,
                                onClick = onClickMangaItem,
                                onLongClick = onLongClickMangaItem,
                                onClickContinueReading = onClickContinueReading,
                                searchQuery = searchQuery,
                                onGlobalSearchClicked = onGlobalSearchClicked,
                            )
                        }
                        LibraryDisplayMode.CompactGrid, LibraryDisplayMode.CoverOnlyGrid -> {
                            LibraryCompactGrid(
                                items = items,
                                showTitle = displayMode is LibraryDisplayMode.CompactGrid,
                                columns = columns,
                                contentPadding = contentPadding,
                                selection = selection,
                                onClick = onClickMangaItem,
                                onLongClick = onLongClickMangaItem,
                                onClickContinueReading = onClickContinueReading,
                                searchQuery = searchQuery,
                                onGlobalSearchClicked = onGlobalSearchClicked,
                            )
                        }
                        LibraryDisplayMode.ComfortableGrid -> {
                            LibraryComfortableGrid(
                                items = items,
                                columns = columns,
                                contentPadding = contentPadding,
                                selection = selection,
                                onClick = onClickMangaItem,
                                onLongClick = onLongClickMangaItem,
                                onClickContinueReading = onClickContinueReading,
                                searchQuery = searchQuery,
                                onGlobalSearchClicked = onGlobalSearchClicked,
                            )
                        }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun LibraryPagerEmptyScreen(
    searchQuery: String?,
    hasActiveFilters: Boolean,
    contentPadding: PaddingValues,
    onGlobalSearchClicked: () -> Unit,
) {
    val msg = when {
        !searchQuery.isNullOrEmpty() -> MR.strings.no_results_found
        hasActiveFilters -> MR.strings.error_no_match
        else -> MR.strings.information_no_manga_category
    }

    Column(
        modifier = Modifier
            .padding(contentPadding + PaddingValues(8.dp))
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        EmptyScreen(
            stringRes = msg,
            modifier = Modifier.weight(1f),
        )
    }
}
