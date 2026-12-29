package eu.kanade.tachiyomi.ui.browse.source.browse

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import android.widget.Toast
import mihon.icons.materialsymbols.rounded.Edit
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.AdaptiveSheet
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.ui.reader.roj.RojFilterPresetStore
import eu.kanade.tachiyomi.ui.reader.roj.RojPresetCard
import eu.kanade.tachiyomi.ui.reader.roj.RojPresetEditor
import eu.kanade.tachiyomi.ui.reader.roj.RojSmartTagPickerDialog
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.BookmarkAdd
import mihon.icons.materialsymbols.roundedfilled.Bookmark
import mihon.icons.materialsymbols.rounded.Delete
import tachiyomi.core.common.preference.TriState
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.CheckboxItem
import tachiyomi.presentation.core.components.CollapsibleBox
import tachiyomi.presentation.core.components.HeadingItem
import tachiyomi.presentation.core.components.SelectItem
import tachiyomi.presentation.core.components.SortItem
import tachiyomi.presentation.core.components.TextItem
import tachiyomi.presentation.core.components.TriStateItem
import tachiyomi.presentation.core.components.material.Button
import tachiyomi.presentation.core.i18n.stringResource

@Composable
fun SourceFilterDialog(
    onDismissRequest: () -> Unit,
    filters: FilterList,
    onReset: () -> Unit,
    onFilter: () -> Unit,
    onUpdate: (FilterList) -> Unit,
    sourceId: Long = 0L,
    sourceName: String = "",
    sourceBaseUrl: String = "",
) {
    val context = LocalContext.current
    LaunchedEffect(context) { RojFilterPresetStore.init(context) }

    val presetsMap by RojFilterPresetStore.presetsBySource.collectAsState()
    val srcKey = remember(sourceId, sourceName) { RojFilterPresetStore.sourceKey(sourceId, sourceName) }
    val savedPresets = presetsMap[srcKey].orEmpty()

    var uiRevision by remember { mutableIntStateOf(0) }
    var wallKey by remember(srcKey){mutableStateOf("filter."+srcKey)}
    var activePresetName by remember { mutableStateOf<String?>(null) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var showPresetsDropdown by remember { mutableStateOf(false) }
    var editingCard by remember { mutableStateOf<eu.kanade.tachiyomi.ui.reader.roj.RojFilterPreset?>(null) }
    var editPanel by remember { mutableStateOf(false) }
    var importOpen by remember { mutableStateOf(false) }

    val updateFilters = {
        uiRevision++
        onUpdate(filters)
    }
    var activeTagFilter by remember {
        mutableStateOf<Filter.Text?>(null)
    }

    AdaptiveSheet(onDismissRequest = onDismissRequest) {
        Box {
        val defaultWall = "filter." + srcKey
        val visibleWall = if (eu.kanade.tachiyomi.ui.reader.roj.HasWall(wallKey)) wallKey else defaultWall
        var headerHeight by remember { mutableIntStateOf(0) }
        val inset = with(LocalDensity.current) { headerHeight.toDp() }
        eu.kanade.tachiyomi.ui.reader.roj.RojBackdrop(visibleWall, Modifier.matchParentSize().padding(top = inset))
        eu.kanade.tachiyomi.ui.reader.roj.WallTheme(visibleWall) {
        LazyColumn(modifier = Modifier.imePadding()) {
            stickyHeader {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { headerHeight = it.height }
                        .background(MaterialTheme.colorScheme.background)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TextButton(
                        onClick = {
                            wallKey="filter."+srcKey
                            activePresetName = null
                            onReset()
                            uiRevision++
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = stringResource(MR.strings.action_reset),
                            style = LocalTextStyle.current.copy(
                                color = MaterialTheme.colorScheme.primary,
                            ),
                            maxLines = 1,
                        )
                    }

                    // Green zone: Saved presets dropdown
                    Box {
                        FilledTonalButton(
                            onClick = { showPresetsDropdown = true },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector = MaterialSymbols.RoundedFilled.Bookmark,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = activePresetName ?: if (savedPresets.isEmpty()) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المحفوظات")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المحفوظات (") + "${savedPresets.size}" + ")"),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            
                        }

                        DropdownMenu(
                            expanded = showPresetsDropdown,
                            onDismissRequest = { showPresetsDropdown = false },
                        ) {
                            DropdownMenuItem(text={Text(eu.kanade.tachiyomi.ui.reader.roj.rojText("استيراد من مصدر آخر","Import from another source","Importer d’une autre source","Importar de otra fuente"))},
                                onClick={showPresetsDropdown=false;importOpen=true})
                            DropdownMenuItem(
                                text = { Text(rojLabel("خلفية لوحة الفلاتر")) },
                                onClick = { showPresetsDropdown = false; editPanel = true },
                            )
                            savedPresets.forEach { preset ->
                                DropdownMenuItem(text={RojPresetCard(preset)}, trailingIcon={
                                    TextButton(onClick={editingCard=preset;showPresetsDropdown=false;showSaveDialog=true}){Icon(mihon.icons.materialsymbols.MaterialSymbols.Rounded.Edit,rojLabel("تعديل الفلتر"))}
                                }, onClick={
                                    RojFilterPresetStore.applyToFilters(filters,preset.values)
                                    wallKey="preset."+preset.id
                                    activePresetName=preset.name.ifBlank { rojLabel("فلتر محفوظ") }
                                    showPresetsDropdown=false
                                    updateFilters()
                                })
                            }
                        }
                    }

                    // Red zone: Save current filters preset button
                    OutlinedButton(
                        onClick = {
                            editingCard = null
                            showSaveDialog = true
                        },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.BookmarkAdd,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حفظ")),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    Button(
                        onClick = {
                            onFilter()
                            onDismissRequest()
                        },
                    ) {
                        Text(stringResource(MR.strings.action_filter), maxLines = 1)
                    }
                }
                HorizontalDivider()
            }

            itemsIndexed(
                items = filters,
                key = { index, filter -> "${filter::class.java.simpleName}_${filter.name}_$index" },
            ) { _, filter ->
                FilterItem(
                    filter = filter,
                    uiRevision = uiRevision,
                    onUpdate = updateFilters,
                    onOpenTagPicker = { textFilter -> activeTagFilter = textFilter },
                )
            }
        }
        }
    } }

    if (editPanel) eu.kanade.tachiyomi.ui.reader.roj.WallEditor("filter." + srcKey, rojLabel("خلفية لوحة الفلاتر"), { editPanel = false })
    if (showSaveDialog) RojPresetEditor(srcKey,editingCard,filters,{showSaveDialog=false}) {
        wallKey=it?.let{"preset."+it.id} ?: "filter."+srcKey
        activePresetName=it?.name?.ifBlank { rojLabel("فلتر محفوظ") }
        showSaveDialog=false
    }
    if (importOpen) eu.kanade.tachiyomi.ui.reader.roj.RojPresetImport(srcKey,filters,{importOpen=false}) {
        wallKey="preset."+it.id
        activePresetName=it.name.ifBlank { rojLabel("فلتر محفوظ") }
        importOpen=false
        updateFilters()
    }

    activeTagFilter?.let { tf ->
        RojSmartTagPickerDialog(
            fieldLabel = tf.name,
            currentValue = tf.state,
            sourceName = sourceName,
            sourceBaseUrl = sourceBaseUrl,
            onAppendTag = { updated ->
                tf.state = updated
                uiRevision++
                updateFilters()
            },
            onDismiss = { activeTagFilter = null },
        )
    }
}

@Composable
private fun FilterItem(
    filter: Filter<*>,
    uiRevision: Int = 0,
    onUpdate: () -> Unit,
    onOpenTagPicker: (Filter.Text) -> Unit = {},
) {
    when (filter) {
        is Filter.Header -> {
            HeadingItem(filter.name)
        }
        is Filter.Separator -> {
            HorizontalDivider()
        }
        is Filter.CheckBox -> {
            CheckboxItem(
                label = filter.name,
                checked = filter.state,
            ) {
                filter.state = !filter.state
                onUpdate()
            }
        }
        is Filter.TriState -> {
            TriStateItem(
                label = filter.name,
                state = filter.state.toTriStateFilter(),
            ) {
                filter.state = filter.state.toTriStateFilter().next().toTriStateInt()
                onUpdate()
            }
        }
        is Filter.Text -> {
            var localText by remember(filter, uiRevision) { mutableStateOf(filter.state) }
            val field=filter.name.trim().lowercase()
            val dateField=field in setOf("uploaded","upload date",rojLabel("تاريخ النشر"))
            if(dateField || field in setOf("pages","likes","views","favorites",rojLabel("المشاهدات"),rojLabel("الإعجابات"),rojLabel("الصفحات"))){
                eu.kanade.tachiyomi.ui.reader.roj.RangeButton(filter.name+"  "+localText,date=dateField){a,b->
                    val tokens=eu.kanade.tachiyomi.ui.reader.roj.extensionRange(a,b,dateField)
                    val code=if(dateField)"uploaded" else field
                    filter.state=tokens.joinToString(" "+code+":")
                    localText=filter.state
                    onUpdate()
                }
            } else Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(end = 8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    TextItem(
                        label = filter.name,
                        value = localText,
                    ) { newVal ->
                        localText = newVal
                        filter.state = newVal
                    }
                }
                TextButton(onClick = { onOpenTagPicker(filter) }) {
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تاغات ذكية")), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        is Filter.Select<*> -> {
            SelectItem(
                label = filter.name,
                options = filter.values,
                selectedIndex = filter.state,
            ) {
                filter.state = it
                onUpdate()
            }
        }
        is Filter.Sort -> {
            CollapsibleBox(
                heading = filter.name,
            ) {
                Column {
                    filter.values.mapIndexed { index, item ->
                        val sortAscending = filter.state?.ascending
                            ?.takeIf { index == filter.state?.index }
                        SortItem(
                            label = item,
                            sortDescending = if (sortAscending != null) !sortAscending else null,
                            onClick = {
                                val ascending = if (index == filter.state?.index) {
                                    !filter.state!!.ascending
                                } else {
                                    filter.state?.ascending ?: true
                                }
                                filter.state = Filter.Sort.Selection(
                                    index = index,
                                    ascending = ascending,
                                )
                                onUpdate()
                            },
                        )
                    }
                }
            }
        }
        is Filter.Group<*> -> {
            CollapsibleBox(
                heading = filter.name,
            ) {
                Column {
                    filter.state
                        .filterIsInstance<Filter<*>>()
                        .map { FilterItem(filter = it, onUpdate = onUpdate, onOpenTagPicker = onOpenTagPicker) }
                }
            }
        }
    }
}

private fun Int.toTriStateFilter(): TriState {
    return when (this) {
        Filter.TriState.STATE_IGNORE -> TriState.DISABLED
        Filter.TriState.STATE_INCLUDE -> TriState.ENABLED_IS
        Filter.TriState.STATE_EXCLUDE -> TriState.ENABLED_NOT
        else -> TriState.DISABLED
    }
}

private fun TriState.toTriStateInt(): Int {
    return when (this) {
        TriState.DISABLED -> Filter.TriState.STATE_IGNORE
        TriState.ENABLED_IS -> Filter.TriState.STATE_INCLUDE
        TriState.ENABLED_NOT -> Filter.TriState.STATE_EXCLUDE
    }
}
