// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.ArrowDownward
import mihon.icons.materialsymbols.rounded.ArrowUpward
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.Delete
import mihon.icons.materialsymbols.rounded.DragHandle
import mihon.icons.materialsymbols.rounded.Edit
import mihon.icons.materialsymbols.rounded.FilterList
import tachiyomi.domain.category.model.Category

internal val categorySections = listOf(rojLabel("ربط المصادر"), rojLabel("الفئات الفرعية"), rojLabel("خلفيات الفئات"), rojLabel("شارات الأغلفة"), rojLabel("تحديث بيانات الأعمال"))

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RojSmartCategoryStudioDialog(
    onDismiss: () -> Unit,
    initialTab: Int = 0,
) {
    val context = LocalContext.current
    LaunchedEffect(context) {
        RojSmartCategoryStore.init(context)
        RojProgressBadgeStore.init(context)
    }

    val smartState by RojSmartCategoryStore.state.collectAsState()
    val badgeCfg by RojProgressBadgeStore.config.collectAsState()

    val categories by produceState<List<Category>>(initialValue = emptyList()) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.appGraph.getCategories.await().filterNot { it.isSystemCategory } }.getOrDefault(emptyList())
        }
    }
    val sources by produceState<List<Pair<Long, String>>>(initialValue = emptyList()) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.appGraph.sourceManager.getOnlineSources()
                    .map { it.id to "${it.name} (${it.lang.uppercase()})" }
                    .sortedBy { it.second }
            }.getOrDefault(emptyList())
        }
    }

    val selectedTab = initialTab
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.88f)
                .clip(RoundedCornerShape(22.dp))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(22.dp)),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(RojUi.translate(categorySections[selectedTab]), modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = onDismiss) {
                        Icon(MaterialSymbols.Rounded.Close, RojUi.translate("إغلاق"))
                    }
                }
                HorizontalDivider()

                // Body
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (selectedTab) {
                        0 -> {
                            StudioSwitchCard(
                                title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حفظ العمل في فئة مصدره")),
                                subtitle = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اختر فئة لكل مصدر أدناه. اضغط على القلب للحفظ فيها، أو اضغط مطوّلاً لاختيار فئة أخرى.")),
                                checked = smartState.autoSourceCategoryEnabled,
                                onCheckedChange = { RojSmartCategoryStore.setOptions(autoSourceCategoryEnabled = it) },
                            )

                            if (categories.isEmpty()) {
                                Text(
                                    text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أنشئ فئة واحدة على الأقل في المكتبة أولاً لربط المصادر بها.")),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                var srcFilter by remember { mutableStateOf("") }
                                OutlinedTextField(
                                    value = srcFilter,
                                    onValueChange = { srcFilter = it },
                                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("بحث باسم المصدر أو الفئة"))) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = MaterialSymbols.Rounded.FilterList,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                var mode by remember { mutableIntStateOf(0) }
                                var limit by remember(mode,srcFilter) { mutableIntStateOf(30) }
                                val byId = categories.associate { it.id to it.name }
                                val filteredSources = sources.filter { (id,name) ->
                                    val cat = byId[smartState.sourceCategoryMap[id]]
                                    (mode == 0 || (mode == 1) == (cat != null)) &&
                                        (name.contains(srcFilter.trim(),true) || cat.orEmpty().contains(srcFilter.trim(),true))
                                }.sortedBy { it.second.lowercase() }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الكل")),(eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مرتبط")),(eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("غير مرتبط"))).forEachIndexed { i,title ->
                                        androidx.compose.material3.FilterChip(selected = mode == i, onClick = { mode = i }, label = { Text(title) })
                                    }
                                }
                                Text(filteredSources.size.toString() + " / " + sources.size)
                                filteredSources.take(limit).forEach { (sourceId, sourceLabel) ->
                                    val mappedCatId = smartState.sourceCategoryMap[sourceId]
                                    val mappedCatName = categories.firstOrNull { it.id == mappedCatId }?.name ?: (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اختر فئة"))
                                    var expanded by remember(sourceId) { mutableStateOf(false) }

                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            Text(
                                                text = sourceLabel,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Box {
                                                FilledTonalButton(
                                                    onClick = { expanded = true },
                                                    shape = RoundedCornerShape(10.dp),
                                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                                ) {
                                                    Text(
                                                        text = mappedCatName,
                                                        style = MaterialTheme.typography.labelMedium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    
                                                }
                                                DropdownMenu(
                                                    expanded = expanded,
                                                    onDismissRequest = { expanded = false },
                                                ) {
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إلغاء الربط")),
                                                                fontWeight = if (mappedCatId == null) FontWeight.Bold else FontWeight.Normal,
                                                            )
                                                        },
                                                        onClick = {
                                                            RojSmartCategoryStore.setSourceCategoryMapping(sourceId, sourceLabel, null)
                                                            expanded = false
                                                        },
                                                    )
                                                    categories.forEach { cat ->
                                                        DropdownMenuItem(
                                                            text = {
                                                                Text(
                                                                    text = cat.name,
                                                                    fontWeight = if (mappedCatId == cat.id) FontWeight.Bold else FontWeight.Normal,
                                                                )
                                                            },
                                                            onClick = {
                                                                RojSmartCategoryStore.setSourceCategoryMapping(sourceId, sourceLabel, cat.id)
                                                                expanded = false
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                if (limit < filteredSources.size) {
                                    androidx.compose.material3.TextButton(onClick = { limit += 30 }) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عرض المزيد"))) }
                                }
                            }
                        }

                        1 -> {
                            StudioSwitchCard(
                                title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إظهار شريط الفئات الفرعية داخل المكتبة")),
                                subtitle = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("يعرض الفئات الفرعية أسفل الفئة الرئيسية لفرز الأعمال حسب التاغات تلقائياً أو يدوياً.")),
                                checked = smartState.showSubCategoryBar,
                                onCheckedChange = { RojSmartCategoryStore.setOptions(showSubCategoryBar = it) },
                            )

                            if (categories.isEmpty()) {
                                Text(
                                    text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أنشئ فئة رئيسية أولاً لإضافة فئات فرعية داخلها.")),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                var selectedParentId by remember(categories) { mutableStateOf(categories.first().id) }
                                var editing by remember { mutableStateOf<String?>(null) }
                                var deleting by remember { mutableStateOf<RojSubCategory?>(null) }
                                deleting?.let { item ->
                                    androidx.compose.material3.AlertDialog(onDismissRequest={deleting=null}, title={Text(item.name)},
                                        text={Text(rojText("حذف الفئة الفرعية فقط؟ ستبقى الأعمال في مكتبتك.","Remove this subcategory? Titles stay in your library.","Supprimer cette sous-catégorie sans supprimer les titres ?","¿Eliminar esta subcategoría sin borrar los títulos?"))},
                                        confirmButton={ androidx.compose.material3.TextButton({RojSmartCategoryStore.deleteSubCategory(item.id);if(editing==item.id) editing=null;deleting=null}) {Text(RojUi.translate("حذف"))} },
                                        dismissButton={ androidx.compose.material3.TextButton({deleting=null}) {Text(RojUi.translate("إلغاء"))} })
                                }
                                var subName by remember { mutableStateOf("") }
                                var autoTagsInput by remember { mutableStateOf("") }

                                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اختر الفئة الرئيسية:")), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    categories.forEach { cat ->
                                        FilterChip(
                                            selected = selectedParentId == cat.id,
                                            onClick = { if(selectedParentId!=cat.id){editing=null;subName="";autoTagsInput=""};selectedParentId = cat.id },
                                            label = { Text(cat.name, maxLines = 1) },
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = subName,
                                    onValueChange = { subName = it },
                                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اسم الفئة الفرعية (مثال: أكشن، رومانسي، فانتازيا)"))) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                OutlinedTextField(
                                    value = autoTagsInput,
                                    onValueChange = { autoTagsInput = it },
                                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تاغات التصنيف التلقائي (اختياري، مفصولة بفاصلة)"))) },
                                    placeholder = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("Action, أكشن, Martial Arts"))) },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Button(
                                    enabled = subName.isNotBlank() && smartState.subCategories.none { it.id!=editing && it.parentCategoryId==selectedParentId && it.name.equals(subName.trim(),true) },
                                    shape = RoundedCornerShape(12.dp),
                                    onClick = {
                                        val tags = autoTagsInput.split(",", "،").map { it.trim() }.filter { it.isNotBlank() }
                                        RojSmartCategoryStore.addOrUpdateSubCategory(selectedParentId, subName.trim(), tags,editing)
                                        editing=null
                                        subName = ""
                                        autoTagsInput = ""
                                    },
                                ) {
                                    Text(if(editing==null) RojUi.translate("إضافة فئة فرعية") else RojUi.translate("حفظ"))
                                }
                                if(editing!=null) androidx.compose.material3.TextButton({editing=null;subName="";autoTagsInput=""}) {
                                    Text(RojUi.translate("إلغاء"))
                                }

                                HorizontalDivider()
                                val subs = smartState.subCategories.filter { it.parentCategoryId == selectedParentId }
                                if (subs.isEmpty()) {
                                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لا توجد فئات فرعية داخل هذه الفئة بعد.")), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                } else {
                                    val centers=remember(selectedParentId){mutableMapOf<String,Float>()}
                                    val live=androidx.compose.runtime.rememberUpdatedState(subs)
                                    subs.forEachIndexed { index,sub -> androidx.compose.runtime.key(sub.id){
                                        Card(
                                            modifier = Modifier.fillMaxWidth().onGloballyPositioned { centers[sub.id]=it.positionInWindow().y+it.size.height/2f },
                                            shape = RoundedCornerShape(12.dp),
                                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(sub.name, fontWeight = FontWeight.Bold)
                                                    if (sub.autoTags.isNotEmpty()) {
                                                        Text(
                                                            text = eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تلقائي") + " · ${sub.autoTags.joinToString(" · ")}",
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                }
                                                Icon(MaterialSymbols.Rounded.DragHandle,rojLabel("سحب لتغيير الترتيب"),Modifier.pointerInput(sub.id){
                                                    var y=0f
                                                    detectDragGestures(onDragStart={y=centers[sub.id] ?: 0f}){touch,d->
                                                        touch.consume()
                                                        y+=d.y
                                                        val rows=live.value
                                                        val i=rows.indexOfFirst{it.id==sub.id}
                                                        val dest=rows.indices.minByOrNull{ kotlin.math.abs((centers[rows[it].id] ?: Float.MAX_VALUE)-y) } ?: i
                                                        if(i>=0 && dest!=i) RojSmartCategoryStore.moveSub(sub.id,(dest-i).coerceIn(-1,1))
                                                    }
                                                }.padding(10.dp))
                                                IconButton({RojSmartCategoryStore.moveSub(sub.id,-1)},enabled=index>0) { androidx.compose.material3.Icon(mihon.icons.materialsymbols.MaterialSymbols.Rounded.ArrowUpward,rojLabel("رفع")) }
                                                IconButton({RojSmartCategoryStore.moveSub(sub.id,1)},enabled=index<subs.lastIndex) { androidx.compose.material3.Icon(mihon.icons.materialsymbols.MaterialSymbols.Rounded.ArrowDownward,rojLabel("خفض")) }
                                                IconButton({editing=sub.id;subName=sub.name;autoTagsInput=sub.autoTags.joinToString(", ")}) {androidx.compose.material3.Icon(mihon.icons.materialsymbols.MaterialSymbols.Rounded.Edit,rojLabel("تعديل"))}
                                                IconButton(onClick = { deleting=sub }) {
                                                    Icon(
                                                        imageVector = MaterialSymbols.Rounded.Delete,
                                                        contentDescription = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حذف")),
                                                        tint = MaterialTheme.colorScheme.error,
                                                    )
                                                }
                                            } }
                                        }
                                    }
                                }
                            }
                        }

                        2 -> {
                            StudioSwitchCard(
                                title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تفعيل صور الخلفية المخصصة للفئات")),
                                subtitle = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ضع خلفية مخصصة مع تحكم كامل بالشفافية والتعتيم لكل فئة رئيسية أو فرعية.")),
                                checked = smartState.showCategoryBackgrounds,
                                onCheckedChange = { RojSmartCategoryStore.setOptions(showCategoryBackgrounds = it) },
                            )

                            val targets = buildList {
                                categories.forEach { add(RojSmartCategoryStore.categoryBgKey(it.id) to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فئة:") + " " + "${it.name}")) }
                                smartState.subCategories.forEach { add(RojSmartCategoryStore.subCategoryBgKey(it.id) to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فرعية:") + " " + "${it.name}")) }
                            }

                            if (!smartState.showCategoryBackgrounds) {
                                Text(rojLabel("فعّل الخلفيات لتخصيص الفئات."))
                            } else if (targets.isEmpty()) {
                                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لا توجد فئات بعد.")), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                targets.forEach { (key, label) ->
                                    val bg = smartState.backgrounds[key]
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(label, fontWeight = FontWeight.Bold)
                                            val old = remember(bg) {
                                                bg?.let { saved ->
                                                    RojSmartCategoryStore.backgroundFileFor(key)?.let { file ->
                                                        Wall(android.net.Uri.fromFile(file).toString(), opacity = saved.opacity, dim = saved.dimAlpha)
                                                    }
                                                }
                                            }
                                            WallButton(key, (rojLabel("خلفية") + " ") + label, legacy = old, onSave = { chosen ->
                                                if (chosen.uri.isBlank()) RojSmartCategoryStore.removeBackground(key)
                                            })
                                        }
                                    }
                                }
                            }
                        }

                        3 -> {
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("شارة نسبة القراءة %")), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)

                            StudioSwitchCard(
                                title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عرض نسبة التقدم % على الأغلفة")),
                                checked = badgeCfg.enabled,
                                onCheckedChange = { v -> RojProgressBadgeStore.updateConfig { it.copy(enabled = v) } },
                            )

                            if (badgeCfg.enabled) {
                                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حجم الشارة:")), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("tiny" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("صغير جداً")), "small" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("صغير (افتراضي)")), "medium" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("متوسط"))).forEach { (id, lbl) ->
                                        FilterChip(
                                            selected = badgeCfg.sizeMode == id,
                                            onClick = { RojProgressBadgeStore.updateConfig { it.copy(sizeMode = id) } },
                                            label = { Text(lbl) },
                                        )
                                    }
                                }

                                StudioSwitchCard(
                                    title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إظهار شارة 100% للأعمال المكتملة")),
                                    checked = badgeCfg.showCompleted100,
                                    onCheckedChange = { v -> RojProgressBadgeStore.updateConfig { it.copy(showCompleted100 = v) } },
                                )
                                StudioSwitchCard(
                                    title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إظهار الشارات في تصفح المصادر (حتى خارج المفضلة)")),
                                    checked = badgeCfg.showOnBrowse,
                                    onCheckedChange = { v -> RojProgressBadgeStore.updateConfig { it.copy(showOnBrowse = v) } },
                                )
                                StudioSwitchCard(
                                    title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إظهار الشارات داخل المكتبة أيضاً")),
                                    checked = badgeCfg.showOnLibrary,
                                    onCheckedChange = { v -> RojProgressBadgeStore.updateConfig { it.copy(showOnLibrary = v) } },
                                )

                            }
                            HorizontalDivider()
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("شارات الإعجابات والصفحات (أسفل أيقونة المكتبة)")), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)

                            StudioSwitchCard(
                                title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عرض عدد الإعجابات")),
                                checked = badgeCfg.showLikesBadge,
                                onCheckedChange = { v -> RojProgressBadgeStore.updateConfig { it.copy(showLikesBadge = v) } },
                            )
                            StudioSwitchCard(
                                title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عرض عدد الصفحات (أسفل الإعجابات)")),
                                checked = badgeCfg.showPagesBadge,
                                onCheckedChange = { v -> RojProgressBadgeStore.updateConfig { it.copy(showPagesBadge = v) } },
                            )
                            StudioSwitchCard(
                                title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اختصار الأرقام الكبيرة (مثل 153.5K بدل 153508)")),
                                checked = badgeCfg.compactNumbers,
                                onCheckedChange = { v -> RojProgressBadgeStore.updateConfig { it.copy(compactNumbers = v) } },
                            )
                        }

                        4 -> {
                            StudioSwitchCard(
                                title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تحديث الفصول تلقائياً عند دخول أي عمل")),
                                subtitle = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("يجلب أحدث الفصول تلقائياً فور فتح صفحة العمل (وكذلك جميع المصادر المدمجة معه) دون الحاجة للسحب للتحديث يدوياً.")),
                                checked = badgeCfg.autoRefreshChaptersOnOpen,
                                onCheckedChange = { v -> RojProgressBadgeStore.updateConfig { it.copy(autoRefreshChaptersOnOpen = v) } },
                            )

                            StudioSwitchCard(
                                title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جلب الإعجابات والصفحات الحية تلقائياً أثناء التصفح")),
                                checked = badgeCfg.autoPrefetchBrowseMetadata,
                                onCheckedChange = { v -> RojProgressBadgeStore.updateConfig { it.copy(autoPrefetchBrowseMetadata = v) } },
                            )
                        }
                    }
                }

                // Footer
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Button(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم")))
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioSwitchCard(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
            )
        }
    }
}
