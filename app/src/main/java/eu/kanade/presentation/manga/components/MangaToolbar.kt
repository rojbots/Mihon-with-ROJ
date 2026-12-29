package eu.kanade.presentation.manga.components

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.components.AppBarTitle
import eu.kanade.presentation.components.DownloadDropdownMenu
import eu.kanade.presentation.manga.DownloadAction
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Download
import mihon.icons.materialsymbols.rounded.FilterList
import mihon.icons.materialsymbols.rounded.FlipToBack
import mihon.icons.materialsymbols.rounded.SelectAll
import mihon.icons.materialsymbols.rounded.Settings
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import eu.kanade.tachiyomi.R
import mihon.icons.materialsymbols.roundedfilled.Visibility
import mihon.icons.materialsymbols.roundedfilled.VisibilityOff
import tachiyomi.presentation.core.theme.active

@Composable
fun MangaToolbar(
    title: String,
    hasFilters: Boolean,
    navigateUp: () -> Unit,
    onClickFilter: () -> Unit,
    onClickShare: (() -> Unit)?,
    onClickDownload: ((DownloadAction) -> Unit)?,
    onClickEditCategory: (() -> Unit)?,
    onClickRefresh: () -> Unit,
    onClickMigrate: (() -> Unit)?,
    onClickEditNotes: () -> Unit,
    onClickTranslateManga: (() -> Unit)? = null,
    isMangaTranslated: Boolean = false,
    isMangaTranslating: Boolean = false,
    onClickTagDictionary: (() -> Unit)? = null,
    onToggleMangaTranslationVisible: (() -> Unit)? = null,
    isGlobalTranslationEnabled: Boolean = true,
    onToggleGlobalTranslationEnabled: (() -> Unit)? = null,
    onClickPageSettings: (() -> Unit)? = null,

    // For action mode
    actionModeCounter: Int,
    onCancelActionMode: () -> Unit,
    onSelectAll: () -> Unit,
    onInvertSelection: () -> Unit,

    titleAlphaProvider: () -> Float,
    backgroundAlphaProvider: () -> Float,
    modifier: Modifier = Modifier,
) {
    val isActionMode = actionModeCounter > 0
    AppBar(
        titleContent = {
            if (isActionMode) {
                AppBarTitle(actionModeCounter.toString())
            } else {
                AppBarTitle(title, modifier = Modifier.alpha(titleAlphaProvider()))
            }
        },
        modifier = modifier,
        backgroundColor = MaterialTheme.colorScheme
            .surfaceColorAtElevation(3.dp)
            .copy(alpha = if (isActionMode) 1f else backgroundAlphaProvider()),
        navigateUp = navigateUp,
        actions = {
            var downloadExpanded by remember { mutableStateOf(false) }
            if (onClickDownload != null) {
                val onDismissRequest = { downloadExpanded = false }
                DownloadDropdownMenu(
                    expanded = downloadExpanded,
                    onDismissRequest = onDismissRequest,
                    onDownloadClicked = onClickDownload,
                )
            }

            val filterTint = if (hasFilters) MaterialTheme.colorScheme.active else LocalContentColor.current
            AppBarActions(
                actions = buildList {
                    if (isActionMode) {
                        add(
                            AppBar.Action(
                                title = stringResource(MR.strings.action_select_all),
                                icon = MaterialSymbols.Rounded.SelectAll,
                                onClick = onSelectAll,
                            ),
                        )
                        add(
                            AppBar.Action(
                                title = stringResource(MR.strings.action_select_inverse),
                                icon = MaterialSymbols.Rounded.FlipToBack,
                                onClick = onInvertSelection,
                            ),
                        )
                        return@buildList
                    }
                    if (onClickPageSettings != null) {
                        add(
                            AppBar.Action(
                                title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إعدادات عرض الصفحة")),
                                icon = MaterialSymbols.Rounded.Settings,
                                onClick = onClickPageSettings,
                            ),
                        )
                    }
                    if (onToggleMangaTranslationVisible != null) {
                        add(
                            AppBar.Action(
                                title = if (isMangaTranslated) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إغلاق الترجمة وعرض الأصل")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تفعيل عرض الترجمة المحفوظة")),
                                icon = if (isMangaTranslated) MaterialSymbols.RoundedFilled.Visibility else MaterialSymbols.RoundedFilled.VisibilityOff,
                                iconTint = if (isMangaTranslated) MaterialTheme.colorScheme.active else LocalContentColor.current.copy(alpha = 0.7f),
                                onClick = onToggleMangaTranslationVisible,
                            ),
                        )
                    }
                    if (onClickTranslateManga != null) {
                        val trTint = when {
                            isMangaTranslating -> MaterialTheme.colorScheme.tertiary
                            isMangaTranslated -> MaterialTheme.colorScheme.active
                            else -> LocalContentColor.current
                        }
                        add(
                            AppBar.Action(
                                title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ترجمة معلومات المانغا")),
                                icon = ImageVector.vectorResource(R.drawable.ic_roj_translate),
                                iconTint = trTint,
                                onClick = onClickTranslateManga,
                            ),
                        )
                    }
                    if (onClickDownload != null) {
                        add(
                            AppBar.Action(
                                title = stringResource(MR.strings.manga_download),
                                icon = MaterialSymbols.Rounded.Download,
                                onClick = { downloadExpanded = !downloadExpanded },
                            ),
                        )
                    }
                    add(
                        AppBar.Action(
                            title = stringResource(MR.strings.action_filter),
                            icon = MaterialSymbols.Rounded.FilterList,
                            iconTint = filterTint,
                            onClick = onClickFilter,
                        ),
                    )
                    add(
                        AppBar.OverflowAction(
                            title = stringResource(MR.strings.action_webview_refresh),
                            onClick = onClickRefresh,
                        ),
                    )
                    if (onClickEditCategory != null) {
                        add(
                            AppBar.OverflowAction(
                                title = stringResource(MR.strings.action_edit_categories),
                                onClick = onClickEditCategory,
                            ),
                        )
                    }
                    if (onClickMigrate != null) {
                        add(
                            AppBar.OverflowAction(
                                title = stringResource(MR.strings.action_migrate),
                                onClick = onClickMigrate,
                            ),
                        )
                    }
                    if (onClickShare != null) {
                        add(
                            AppBar.OverflowAction(
                                title = stringResource(MR.strings.action_share),
                                onClick = onClickShare,
                            ),
                        )
                    }
                    if (onClickTagDictionary != null) {
                        add(
                            AppBar.OverflowAction(
                                title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("قاموس التاغات المحفوظة")),
                                onClick = onClickTagDictionary,
                            ),
                        )
                    }
                    if (onToggleGlobalTranslationEnabled != null) {
                        add(
                            AppBar.OverflowAction(
                                title = if (isGlobalTranslationEnabled) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إغلاق الترجمة التلقائية لكل المانغات")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تفعيل الترجمة التلقائية لكل المانغات")),
                                onClick = onToggleGlobalTranslationEnabled,
                            ),
                        )
                    }
                    add(
                        AppBar.OverflowAction(
                            title = stringResource(MR.strings.action_notes),
                            onClick = onClickEditNotes,
                        ),
                    )
                },
            )
        },
        isActionMode = isActionMode,
        onCancelActionMode = onCancelActionMode,
    )
}
