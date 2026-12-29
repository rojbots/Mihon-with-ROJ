package eu.kanade.presentation.more.settings.screen

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.reader.roj.RojGlossaryEntry
import eu.kanade.tachiyomi.ui.reader.roj.RojGlossaryScopeType
import eu.kanade.tachiyomi.ui.reader.roj.RojGlossaryStore
import eu.kanade.tachiyomi.ui.reader.roj.plugin.RojInstalledPlugin
import eu.kanade.tachiyomi.ui.reader.roj.plugin.RojJsonCodec
import eu.kanade.tachiyomi.ui.reader.roj.plugin.RojPluginManager
import eu.kanade.tachiyomi.ui.reader.roj.plugin.RojPluginStatsBridge
import tachiyomi.presentation.core.components.material.Scaffold
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Generic host screen for interactive `CUSTOM_PAGE` ROJ plugins.
 * Each plugin is strictly dormant until installed & enabled via Plugin Center,
 * and stores its data in an isolated sandbox (`filesDir/roj_plugins/<pluginId>/data.json`).
 */
data class RojPluginModuleScreen(val pluginId: String) : Screen() {

    @Composable
    override fun Content() {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow

        LaunchedEffect(Unit) {
            RojPluginManager.init(context)
        }

        val installed by RojPluginManager.installedPlugins.collectAsState()
        val plugin = installed.firstOrNull { it.id == pluginId }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = plugin?.let { "${it.manifest.iconEmoji} ${it.manifest.name}" } ?: (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إضافة ROJ")),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            if (plugin == null || !plugin.enabled) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(contentPadding)
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("هذه الإضافة غير مفعّلة حالياً.")),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("قم بتفعيلها من «إدارة الإضافات (Plugin Center)» لاستخدامها.")),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                return@Scaffold
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding),
            ) {
                when (plugin.manifest.moduleId) {
                    "stats_editor" -> SecretStatsEditorModule(plugin = plugin)
                    "vocab" -> RojVocabModule(plugin = plugin)
                    "glossary_hub" -> RojGlossaryHubModule(plugin = plugin)
                    "story_wiki" -> RojStoryWikiModule(plugin = plugin)
                    "reading_analytics" -> RojReadingAnalyticsModule(plugin = plugin)
                    else -> {
                        Column(modifier = Modifier.padding(20.dp)) {
                            Text(
                                text = eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("وحدة الإضافة غير مدعومة") + " · " + plugin.manifest.moduleId.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// 1. Secret Stats Editor (PIN-Protected: 91230)
// ============================================================================

@Composable
fun SecretStatsPinAndEditorDialog(
    plugin: RojInstalledPlugin,
    onDismiss: () -> Unit,
) {
    var unlocked by remember(plugin.id) { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf(false) }

    if (!unlocked) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("🔐 التحقق السري"))) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أدخل الرقم السري لفتح محرر الإحصائيات:")),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = {
                            pinInput = it.filter { ch -> ch.isDigit() }
                            pinError = false
                        },
                        label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الرقم السري"))) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        isError = pinError,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (pinError) {
                        Text(
                            text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الرقم السري غير صحيح.")),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (RojPluginStatsBridge.verifyPin(plugin, pinInput)) {
                            unlocked = true
                        } else {
                            pinError = true
                        }
                    },
                ) {
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("دخول")))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إلغاء"))) }
            },
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("🔐 تعديل مكونات صفحة الإحصائيات"))) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                ) {
                    SecretStatsEditorFields(
                        plugin = plugin,
                        onSaved = onDismiss,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = onDismiss) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إغلاق"))) }
            },
        )
    }
}

@Composable
private fun SecretStatsEditorModule(plugin: RojInstalledPlugin) {
    var unlocked by remember(plugin.id) { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf(false) }

    if (!unlocked) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("🔐 محرر الإحصائيات السري")),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أدخل الرقم السري للمتابعة وتعديل مكونات صفحة الإحصائيات.")),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = pinInput,
                onValueChange = {
                    pinInput = it.filter { ch -> ch.isDigit() }
                    pinError = false
                },
                label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الرقم السري"))) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                isError = pinError,
                modifier = Modifier.fillMaxWidth(),
            )
            if (pinError) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الرقم السري غير صحيح.")),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    if (RojPluginStatsBridge.verifyPin(plugin, pinInput)) {
                        unlocked = true
                    } else {
                        pinError = true
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فتح المحرر")))
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Text(
            text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اترك أي حقل فارغاً لعرض العداد الحقيقي الخاص به. فور تعطيل هذه الإضافة من «إدارة الإضافات» تعود جميع العدادات للأرقام الحقيقية فوراً. (تلميح سري: يمكنك أيضاً النقر 5 مرات على كلمة «إحصائيات» في صفحة الإحصائيات لفتح هذا المحرر).")),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        SecretStatsEditorFields(plugin = plugin, onSaved = {})
    }
}

@Composable
private fun SecretStatsEditorFields(
    plugin: RojInstalledPlugin,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val s = plugin.settings

    var libraryCount by remember(s) { mutableStateOf(s[RojPluginStatsBridge.KEY_LIBRARY_COUNT].orEmpty()) }
    var readDays by remember(s) { mutableStateOf(s[RojPluginStatsBridge.KEY_READ_DAYS].orEmpty()) }
    var readHours by remember(s) { mutableStateOf(s[RojPluginStatsBridge.KEY_READ_HOURS].orEmpty()) }
    var completedCount by remember(s) { mutableStateOf(s[RojPluginStatsBridge.KEY_COMPLETED_COUNT].orEmpty()) }

    var globalUpdateCount by remember(s) { mutableStateOf(s[RojPluginStatsBridge.KEY_GLOBAL_UPDATE_COUNT].orEmpty()) }
    var startedCount by remember(s) { mutableStateOf(s[RojPluginStatsBridge.KEY_STARTED_COUNT].orEmpty()) }
    var localCount by remember(s) { mutableStateOf(s[RojPluginStatsBridge.KEY_LOCAL_COUNT].orEmpty()) }

    var totalChapters by remember(s) { mutableStateOf(s[RojPluginStatsBridge.KEY_TOTAL_CHAPTERS].orEmpty()) }
    var readChapters by remember(s) { mutableStateOf(s[RojPluginStatsBridge.KEY_READ_CHAPTERS].orEmpty()) }
    var downloadedChapters by remember(s) { mutableStateOf(s[RojPluginStatsBridge.KEY_DOWNLOADED_CHAPTERS].orEmpty()) }

    var trackedTitles by remember(s) { mutableStateOf(s[RojPluginStatsBridge.KEY_TRACKED_TITLES].orEmpty()) }
    var meanScore by remember(s) { mutableStateOf(s[RojPluginStatsBridge.KEY_MEAN_SCORE].orEmpty()) }
    var trackerCount by remember(s) { mutableStateOf(s[RojPluginStatsBridge.KEY_TRACKER_COUNT].orEmpty()) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("1. نظرة عامة")), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        NumberField((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("في المكتبة")), libraryCount) { libraryCount = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مدة القراءة (أيام)")), readDays, Modifier.weight(1f)) { readDays = it }
            NumberField((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مدة القراءة (ساعات)")), readHours, Modifier.weight(1f)) { readHours = it }
        }
        NumberField((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إدخالات مكتملة")), completedCount) { completedCount = it }

        HorizontalDivider()
        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("2. إدخالات")), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        NumberField((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("في التحديث العام")), globalUpdateCount) { globalUpdateCount = it }
        NumberField((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("بدأت")), startedCount) { startedCount = it }
        NumberField((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("محلي")), localCount) { localCount = it }

        HorizontalDivider()
        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("3. الفصول")), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        NumberField((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الكل (إجمالي الفصول)")), totalChapters) { totalChapters = it }
        NumberField((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إقرأ (الفصول المقروءة)")), readChapters) { readChapters = it }
        NumberField((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المنزّل")), downloadedChapters) { downloadedChapters = it }

        HorizontalDivider()
        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("4. متتبعين")), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        NumberField((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إدخالات متتبعة")), trackedTitles) { trackedTitles = it }
        OutlinedTextField(
            value = meanScore,
            onValueChange = { meanScore = it },
            label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("يعني النتيجة (مثال: 8.75)"))) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        NumberField((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مستعمل (عدد المتتبعات)")), trackerCount) { trackerCount = it }

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                modifier = Modifier.weight(1f),
                onClick = {
                    RojPluginManager.updatePluginSettingsBatch(
                        plugin.id,
                        mapOf(
                            RojPluginStatsBridge.KEY_LIBRARY_COUNT to libraryCount.trim(),
                            RojPluginStatsBridge.KEY_READ_DAYS to readDays.trim(),
                            RojPluginStatsBridge.KEY_READ_HOURS to readHours.trim(),
                            RojPluginStatsBridge.KEY_COMPLETED_COUNT to completedCount.trim(),
                            RojPluginStatsBridge.KEY_GLOBAL_UPDATE_COUNT to globalUpdateCount.trim(),
                            RojPluginStatsBridge.KEY_STARTED_COUNT to startedCount.trim(),
                            RojPluginStatsBridge.KEY_LOCAL_COUNT to localCount.trim(),
                            RojPluginStatsBridge.KEY_TOTAL_CHAPTERS to totalChapters.trim(),
                            RojPluginStatsBridge.KEY_READ_CHAPTERS to readChapters.trim(),
                            RojPluginStatsBridge.KEY_DOWNLOADED_CHAPTERS to downloadedChapters.trim(),
                            RojPluginStatsBridge.KEY_TRACKED_TITLES to trackedTitles.trim(),
                            RojPluginStatsBridge.KEY_MEAN_SCORE to meanScore.trim(),
                            RojPluginStatsBridge.KEY_TRACKER_COUNT to trackerCount.trim(),
                        ),
                    )
                    Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم حفظ التعديلات وتطبيقها على صفحة الإحصائيات.")), Toast.LENGTH_SHORT).show()
                    onSaved()
                },
            ) {
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حفظ وتطبيق")))
            }
            OutlinedButton(
                onClick = {
                    RojPluginStatsBridge.clearAllOverrides(plugin.id)
                    Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تمت استعادة الأرقام الحقيقية.")), Toast.LENGTH_SHORT).show()
                    onSaved()
                },
            ) {
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("استعادة الحقيقي")))
            }
        }
    }
}

@Composable
private fun NumberField(
    label: String,
    value: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.filter { ch -> ch.isDigit() }) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

// ============================================================================
// 2. ROJ Vocab Companion (English Manga Wordbook + Flashcards)
// ============================================================================

private data class VocabCardItem(
    val id: String,
    val english: String,
    val arabic: String,
    val mangaTitle: String,
    val contextSentence: String,
    val mastered: Boolean = false,
)

@Suppress("UNCHECKED_CAST")
private fun loadVocabList(pluginId: String): List<VocabCardItem> {
    val raw = RojPluginManager.readPluginDataFile(pluginId) ?: return emptyList()
    val arr = RojJsonCodec.parseArray(raw) ?: return emptyList()
    return arr.mapNotNull { item ->
        val m = item as? Map<String, Any?> ?: return@mapNotNull null
        val en = m["english"]?.toString()?.trim().orEmpty()
        val ar = m["arabic"]?.toString()?.trim().orEmpty()
        if (en.isBlank() || ar.isBlank()) return@mapNotNull null
        VocabCardItem(
            id = m["id"]?.toString()?.ifBlank { en } ?: en,
            english = en,
            arabic = ar,
            mangaTitle = m["mangaTitle"]?.toString().orEmpty(),
            contextSentence = m["contextSentence"]?.toString().orEmpty(),
            mastered = m["mastered"] == true,
        )
    }
}

private fun saveVocabList(pluginId: String, items: List<VocabCardItem>) {
    val encoded = RojJsonCodec.encode(
        items.map {
            mapOf(
                "id" to it.id,
                "english" to it.english,
                "arabic" to it.arabic,
                "mangaTitle" to it.mangaTitle,
                "contextSentence" to it.contextSentence,
                "mastered" to it.mastered,
            )
        },
    )
    RojPluginManager.writePluginDataFile(pluginId, encoded)
}

@Composable
private fun RojVocabModule(plugin: RojInstalledPlugin) {
    val context = LocalContext.current
    var items by remember(plugin.id) { mutableStateOf(loadVocabList(plugin.id)) }
    var tab by remember { mutableIntStateOf(0) }
    var showAddDialog by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var flashIdx by remember { mutableIntStateOf(0) }
    var revealed by remember { mutableStateOf(false) }

    val masteredCount = items.count { it.mastered }

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الكلمات (") + "${items.size}" + ")")) })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("بطاقات المراجعة"))) })
        }

        if (tab == 0) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المتقَنة:") + " " + "$masteredCount" + " / " + "${items.size}"),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Button(onClick = { showAddDialog = true }) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("+ إضافة كلمة")))
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("بحث في دفتر الكلمات..."))) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))

                val filtered = items.filter {
                    search.isBlank() ||
                        it.english.contains(search, true) ||
                        it.arabic.contains(search, true) ||
                        it.mangaTitle.contains(search, true)
                }

                if (filtered.isEmpty()) {
                    Text(
                        text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("دفتر الكلمات فارغ — اضغط «+ إضافة كلمة» لحفظ الكلمات الإنجليزية التي تقابلها في المانغا.")),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(filtered, key = { it.id }) { card ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "${if (card.mastered) "✅ " else ""}${card.english}  —  ${card.arabic}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    if (card.mangaTitle.isNotBlank()) {
                                        Text(
                                            text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("العمل:") + " " + "${card.mangaTitle}"),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    if (card.contextSentence.isNotBlank()) {
                                        Text(
                                            text = "«${card.contextSentence}»",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(
                                            onClick = {
                                                val next = items.map {
                                                    if (it.id == card.id) it.copy(mastered = !it.mastered) else it
                                                }
                                                items = next
                                                saveVocabList(plugin.id, next)
                                            },
                                        ) {
                                            Text(if (card.mastered) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إلغاء الإتقان")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم الإتقان ✓")))
                                        }
                                        TextButton(
                                            onClick = {
                                                val next = items.filterNot { it.id == card.id }
                                                items = next
                                                saveVocabList(plugin.id, next)
                                            },
                                        ) {
                                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حذف")), color = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val reviewPool = items.filterNot { it.mastered }.ifEmpty { items }
            if (reviewPool.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أضف كلمات أولاً لتبدأ جلسة بطاقات المراجعة.")))
                }
            } else {
                val safeIdx = flashIdx % reviewPool.size
                val current = reviewPool[safeIdx]
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("بطاقة") + " " + "${safeIdx + 1}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("من") + " " + "${reviewPool.size}"),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Spacer(Modifier.height(12.dp))
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { revealed = !revealed },
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = current.english,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            if (current.contextSentence.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = current.contextSentence,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.height(18.dp))
                            if (revealed) {
                                Text(
                                    text = current.arabic,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold,
                                )
                            } else {
                                Text(
                                    text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اضغط على البطاقة لإظهار المعنى")),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = {
                                revealed = false
                                flashIdx = (safeIdx + 1) % reviewPool.size
                            },
                        ) {
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("التالي ←")))
                        }
                        Button(
                            onClick = {
                                val next = items.map {
                                    if (it.id == current.id) it.copy(mastered = true) else it
                                }
                                items = next
                                saveVocabList(plugin.id, next)
                                revealed = false
                                flashIdx++
                                Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أحسنت! تم تعليم الكلمة كمتقَنة ✓")), Toast.LENGTH_SHORT).show()
                            },
                        ) {
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أتقنتها ✓")))
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var en by remember { mutableStateOf("") }
        var ar by remember { mutableStateOf("") }
        var manga by remember { mutableStateOf("") }
        var sentence by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إضافة كلمة جديدة"))) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = en, onValueChange = { en = it }, label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الكلمة أو العبارة (English)"))) }, singleLine = true)
                    OutlinedTextField(value = ar, onValueChange = { ar = it }, label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المعنى بالعربية"))) }, singleLine = true)
                    OutlinedTextField(value = manga, onValueChange = { manga = it }, label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اسم المانغا (اختياري)"))) }, singleLine = true)
                    OutlinedTextField(value = sentence, onValueChange = { sentence = it }, label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جملة السياق (اختياري)"))) })
                }
            },
            confirmButton = {
                Button(
                    enabled = en.isNotBlank() && ar.isNotBlank(),
                    onClick = {
                        val next = listOf(
                            VocabCardItem(
                                id = "${System.currentTimeMillis()}_${en.trim()}",
                                english = en.trim(),
                                arabic = ar.trim(),
                                mangaTitle = manga.trim(),
                                contextSentence = sentence.trim(),
                            ),
                        ) + items
                        items = next
                        saveVocabList(plugin.id, next)
                        showAddDialog = false
                    },
                ) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حفظ"))) }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إلغاء"))) }
            },
        )
    }
}

// ============================================================================
// 3. ROJ Glossary Hub (Ready-Made Categorized Packs -> Direct Merge into ROJ Glossary)
// ============================================================================

private data class GlossaryPack(
    val id: String,
    val title: String,
    val genreScope: String,
    val description: String,
    val terms: List<Pair<String, String>>,
)

private val BUILTIN_GLOSSARY_PACKS = listOf(
    GlossaryPack(
        id = "murim",
        title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("⚔️ فنون قتالية وموريم (Murim & Martial Arts)")),
        genreScope = "murim",
        description = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مصطلحات الطوائف، التشي، الدانتيان، والرتب القتالية في المانهوا الكورية والصينية.")),
        terms = listOf(
            "Murim" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الموريم")),
            "Qi" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تشي")),
            "Dantian" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الدانتيان")),
            "Sect Leader" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("زعيم الطائفة")),
            "Heavenly Demon" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الشيطان السماوي")),
            "Orthodox Sect" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الطائفة الأرثوذكسية")),
            "Unorthodox Sect" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الطائفة غير الأرثوذكسية")),
            "Internal Energy" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الطاقة الداخلية")),
            "Elder" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الشيخ الأكبر")),
            "Young Master" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("السيد الشاب")),
            "Cultivation" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الصقل")),
            "Meridians" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مسارات الطاقة")),
        ),
    ),
    GlossaryPack(
        id = "fantasy",
        title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("🏰 إيسيكاي وفانتازيا وأبراج (Isekai & Dungeons)")),
        genreScope = "fantasy",
        description = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مصطلحات الزنازين، الصيادين، النقابة، الرتب، والمهارات السحرية.")),
        terms = listOf(
            "Dungeon" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("زنزانة")),
            "Hunter" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("صياد")),
            "Guild Master" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("قائد النقابة")),
            "Mana" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مانا")),
            "Awakened" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مستيقظ")),
            "Ranker" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مُصنّف")),
            "Constellation" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("كوكبة")),
            "Regressor" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عائد بالزمن")),
            "Boss Room" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("غرفة الزعيم")),
            "Status Window" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("نافذة الحالة")),
            "Inventory" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المخزون")),
            "Necromancer" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مستحضر أرواح")),
        ),
    ),
    GlossaryPack(
        id = "romance",
        title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("👑 رومانسي ونبلاء (Romance & Otome)")),
        genreScope = "romance",
        description = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ألقاب النبلاء والمخاطبات الراقية في مانهوا الفانتازيا الرومانسية.")),
        terms = listOf(
            "Grand Duke" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الدوق الأكبر")),
            "Crown Prince" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ولي العهد")),
            "Your Highness" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("سموّك")),
            "Your Majesty" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جلالتك")),
            "Your Grace" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("سعادتك")),
            "Marchioness" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الماركيزة")),
            "Villainess" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الشريرة")),
            "Engagement" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("خطوبة")),
            "Butler" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("كبير الخدم")),
            "Maid" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("خادمة")),
        ),
    ),
    GlossaryPack(
        id = "adult",
        title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("🔞 حزمة مصطلحات البالغين (Adult / Doujinshi)")),
        genreScope = "adult",
        description = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مصطلحات طبيعية ودقيقة لمحتوى البالغين تحافظ على السياق دون ترجمة حرفية مكسورة.")),
        terms = listOf(
            "cum" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("قذف")),
            "cumming" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أقذف")),
            "creampie" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("قذف داخلي")),
            "blowjob" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جنس فموي")),
            "handjob" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("استمناء باليد")),
            "moan" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تأوّه")),
            "climax" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الذروة")),
            "horny" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مثار")),
        ),
    ),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RojGlossaryHubModule(plugin: RojInstalledPlugin) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { RojGlossaryStore.init(context) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اختر أي حزمة مسرد جاهزة لدمجها مباشرة في مسرد مترجم ROJ (كقاعدة عامة لكل الأعمال أو حسب التصنيف).")),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(BUILTIN_GLOSSARY_PACKS, key = { it.id }) { pack ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(pack.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(pack.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        pack.terms.take(6).forEach { (en, ar) ->
                            AssistChip(onClick = {}, label = { Text("$en = $ar", style = MaterialTheme.typography.labelSmall) })
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                pack.terms.forEach { (en, ar) ->
                                    RojGlossaryStore.add(
                                        RojGlossaryEntry(
                                            source = en,
                                            target = ar,
                                            scopeType = RojGlossaryScopeType.GLOBAL,
                                            scopeValue = "all",
                                            scopeLabel = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("كل الأعمال")),
                                        ),
                                    )
                                }
                                Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم دمج") + " " + "${pack.terms.size}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مصطلحاً في المسرد العام ✓")), Toast.LENGTH_SHORT).show()
                            },
                        ) {
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("دمج كمسرد عام (") + "${pack.terms.size}" + ")"))
                        }
                        OutlinedButton(
                            onClick = {
                                pack.terms.forEach { (en, ar) ->
                                    RojGlossaryStore.add(
                                        RojGlossaryEntry(
                                            source = en,
                                            target = ar,
                                            scopeType = RojGlossaryScopeType.GENRE,
                                            scopeValue = pack.genreScope,
                                            scopeLabel = pack.genreScope,
                                        ),
                                    )
                                }
                                Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم دمج") + " " + "${pack.terms.size}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مصطلحاً لتصنيف") + " " + "${pack.genreScope}" + " ✓"), Toast.LENGTH_SHORT).show()
                            },
                        ) {
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("للتصنيف فقط")))
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// 4. ROJ Story & Lore Wiki (Characters + Where I Stopped Notes)
// ============================================================================

private data class StoryWikiEntry(
    val id: String,
    val title: String,
    val lastChapter: String,
    val rating: String,
    val summary: String,
    val characters: String,
)

@Suppress("UNCHECKED_CAST")
private fun loadStoryWiki(pluginId: String): List<StoryWikiEntry> {
    val raw = RojPluginManager.readPluginDataFile(pluginId) ?: return emptyList()
    val arr = RojJsonCodec.parseArray(raw) ?: return emptyList()
    return arr.mapNotNull { item ->
        val m = item as? Map<String, Any?> ?: return@mapNotNull null
        val title = m["title"]?.toString()?.trim().orEmpty()
        if (title.isBlank()) return@mapNotNull null
        StoryWikiEntry(
            id = m["id"]?.toString()?.ifBlank { title } ?: title,
            title = title,
            lastChapter = m["lastChapter"]?.toString().orEmpty(),
            rating = m["rating"]?.toString().orEmpty(),
            summary = m["summary"]?.toString().orEmpty(),
            characters = m["characters"]?.toString().orEmpty(),
        )
    }
}

private fun saveStoryWiki(pluginId: String, entries: List<StoryWikiEntry>) {
    val encoded = RojJsonCodec.encode(
        entries.map {
            mapOf(
                "id" to it.id,
                "title" to it.title,
                "lastChapter" to it.lastChapter,
                "rating" to it.rating,
                "summary" to it.summary,
                "characters" to it.characters,
            )
        },
    )
    RojPluginManager.writePluginDataFile(pluginId, encoded)
}

@Composable
private fun RojStoryWikiModule(plugin: RojInstalledPlugin) {
    var entries by remember(plugin.id) { mutableStateOf(loadStoryWiki(plugin.id)) }
    var editing by remember { mutableStateOf<StoryWikiEntry?>(null) }
    var creatingNew by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الأعمال المحفوظة (") + "${entries.size}" + ")"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Button(onClick = { creatingNew = true }) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("+ إضافة عمل"))) }
        }
        Spacer(Modifier.height(10.dp))

        if (entries.isEmpty()) {
            Text(
                text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("سجّل أسماء الشخصيات وملخص «أين توقفت؟» لكل مانهوا تتابعها حتى لا تنسى الأحداث.")),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(entries, key = { it.id }) { entry ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(entry.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                if (entry.rating.isNotBlank()) {
                                    Text("★ ${entry.rating}/10", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                }
                            }
                            if (entry.lastChapter.isNotBlank()) {
                                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أين توقفت: فصل") + " " + "${entry.lastChapter}"), style = MaterialTheme.typography.labelMedium)
                            }
                            if (entry.summary.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(entry.summary, style = MaterialTheme.typography.bodySmall)
                            }
                            if (entry.characters.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الشخصيات:")), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                Text(entry.characters, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { editing = entry }) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعديل"))) }
                                TextButton(
                                    onClick = {
                                        val next = entries.filterNot { it.id == entry.id }
                                        entries = next
                                        saveStoryWiki(plugin.id, next)
                                    },
                                ) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حذف")), color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }
                }
            }
        }
    }

    val dialogTarget = if (creatingNew) StoryWikiEntry("", "", "", "", "", "") else editing
    if (dialogTarget != null) {
        var title by remember(dialogTarget) { mutableStateOf(dialogTarget.title) }
        var lastCh by remember(dialogTarget) { mutableStateOf(dialogTarget.lastChapter) }
        var rating by remember(dialogTarget) { mutableStateOf(dialogTarget.rating) }
        var summary by remember(dialogTarget) { mutableStateOf(dialogTarget.summary) }
        var chars by remember(dialogTarget) { mutableStateOf(dialogTarget.characters) }

        AlertDialog(
            onDismissRequest = {
                creatingNew = false
                editing = null
            },
            title = { Text(if (creatingNew) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إضافة بطاقة عمل")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعديل بطاقة العمل"))) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اسم المانغا / المانهوا"))) }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = lastCh, onValueChange = { lastCh = it }, label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("آخر فصل"))) }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = rating, onValueChange = { rating = it }, label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("التقييم (1-10)"))) }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = summary, onValueChange = { summary = it }, label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ملخص أين توقفت؟"))) })
                    OutlinedTextField(value = chars, onValueChange = { chars = it }, label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الشخصيات والأدوار (سطر لكل شخصية)"))) })
                }
            },
            confirmButton = {
                Button(
                    enabled = title.isNotBlank(),
                    onClick = {
                        val updated = StoryWikiEntry(
                            id = dialogTarget.id.ifBlank { "wiki_${System.currentTimeMillis()}" },
                            title = title.trim(),
                            lastChapter = lastCh.trim(),
                            rating = rating.trim(),
                            summary = summary.trim(),
                            characters = chars.trim(),
                        )
                        val next = listOf(updated) + entries.filterNot { it.id == updated.id }
                        entries = next
                        saveStoryWiki(plugin.id, next)
                        creatingNew = false
                        editing = null
                    },
                ) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حفظ"))) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        creatingNew = false
                        editing = null
                    },
                ) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إلغاء"))) }
            },
        )
    }
}

// ============================================================================
// 5. ROJ Reading Analytics (Daily/Weekly Goals + Streak Tracker)
// ============================================================================

@Composable
private fun RojReadingAnalyticsModule(plugin: RojInstalledPlugin) {
    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH).format(Date()) }
    val s = plugin.settings

    val dailyGoal = s["daily_goal"]?.toIntOrNull()?.coerceAtLeast(1) ?: 10
    val weeklyGoal = s["weekly_goal"]?.toIntOrNull()?.coerceAtLeast(1) ?: 60
    val lastDate = s["last_read_date"].orEmpty()
    val todayCount = if (lastDate == todayKey) s["today_chapters"]?.toIntOrNull() ?: 0 else 0
    val weeklyCount = s["weekly_chapters"]?.toIntOrNull() ?: 0
    val totalLogged = s["total_logged_chapters"]?.toIntOrNull() ?: 0
    val streak = s["streak_days"]?.toIntOrNull() ?: 0

    var goalDraft by remember(dailyGoal) { mutableStateOf(dailyGoal.toString()) }

    fun logChapters(delta: Int) {
        val newToday = todayCount + delta
        val newStreak = if (lastDate == todayKey) streak.coerceAtLeast(1) else streak + 1
        RojPluginManager.updatePluginSettingsBatch(
            plugin.id,
            mapOf(
                "last_read_date" to todayKey,
                "today_chapters" to newToday.toString(),
                "weekly_chapters" to (weeklyCount + delta).toString(),
                "total_logged_chapters" to (totalLogged + delta).toString(),
                "streak_days" to newStreak.toString(),
            ),
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("🔥 سلسلة الأيام المتتالية (Streak)")), style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = ("$streak" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("يوم")),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إجمالي المسجّل")), style = MaterialTheme.typography.labelMedium)
                    Text(("$totalLogged" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فصل")), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("هدف اليوم:") + " " + "$todayCount" + " / " + "$dailyGoal" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فصل")), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                LinearProgressIndicator(
                    progress = { (todayCount.toFloat() / dailyGoal.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("هدف الأسبوع:") + " " + "$weeklyCount" + " / " + "$weeklyGoal" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فصل")), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                LinearProgressIndicator(
                    progress = { (weeklyCount.toFloat() / weeklyGoal.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تسجيل سريع لجلسة القراءة")), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { logChapters(1) }, modifier = Modifier.weight(1f)) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("+1 فصل"))) }
                    Button(onClick = { logChapters(5) }, modifier = Modifier.weight(1f)) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("+5 فصول"))) }
                    Button(onClick = { logChapters(10) }, modifier = Modifier.weight(1f)) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("+10 فصول"))) }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعديل الهدف اليومي")), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = goalDraft,
                        onValueChange = { goalDraft = it.filter { ch -> ch.isDigit() } },
                        label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عدد الفصول اليومي"))) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = {
                            val g = goalDraft.toIntOrNull()?.coerceAtLeast(1) ?: 10
                            RojPluginManager.updatePluginSettingsBatch(
                                plugin.id,
                                mapOf("daily_goal" to g.toString(), "weekly_goal" to (g * 7).toString()),
                            )
                        },
                    ) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حفظ"))) }
                }
            }
        }
    }
}
