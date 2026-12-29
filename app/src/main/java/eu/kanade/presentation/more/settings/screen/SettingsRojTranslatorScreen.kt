// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.presentation.more.settings.screen

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import eu.kanade.tachiyomi.ui.reader.roj.RojUi
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.material3.ListItem
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.harf.AiClient
import app.harf.AiProfileStore
import app.harf.HarfApp
import app.harf.NetworkPolicy
import app.harf.translation.CancelToken
import app.harf.translation.CloudTranslator
import app.harf.translation.ModeRulesStore
import app.harf.translation.ModelCatalog
import app.harf.translation.ModelInstaller
import app.harf.translation.Profiles
import app.harf.translation.TranslationCache
import app.harf.translation.TranslationConfig
import app.harf.translation.TranslationRouter
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.reader.roj.RojCacheRetention
import eu.kanade.tachiyomi.ui.reader.roj.RojFontStyle
import eu.kanade.tachiyomi.ui.reader.roj.RojPageCache
import eu.kanade.tachiyomi.ui.reader.roj.RojTranslationMode
import eu.kanade.tachiyomi.ui.reader.roj.RojAiPackManager
import eu.kanade.tachiyomi.ui.reader.roj.RojAiPackStatus
import eu.kanade.tachiyomi.ui.reader.roj.RojBackupManager
import eu.kanade.tachiyomi.ui.reader.roj.RojFloatingRevertMode
import eu.kanade.tachiyomi.ui.reader.roj.RojGlossaryEntry
import eu.kanade.tachiyomi.ui.reader.roj.RojGlossaryScopeType
import eu.kanade.tachiyomi.ui.reader.roj.RojGlossaryStore
import eu.kanade.tachiyomi.ui.reader.roj.RojTranslatorPreferences
import eu.kanade.tachiyomi.ui.reader.roj.RojVolumeShortcut
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Add
import mihon.icons.materialsymbols.rounded.ContentCopy
import mihon.icons.materialsymbols.rounded.Delete
import mihon.icons.materialsymbols.rounded.Download
import mihon.icons.materialsymbols.rounded.Edit
import mihon.icons.materialsymbols.rounded.Refresh
import mihon.icons.materialsymbols.roundedfilled.CheckCircle
import mihon.icons.materialsymbols.roundedfilled.Visibility
import mihon.icons.materialsymbols.roundedfilled.VisibilityOff
import tachiyomi.presentation.core.components.material.Scaffold
import java.util.Locale

/**
 * Primary top-level Settings screen for ROJ Translator inside ROJ for Mihon v1.0.0.
 * Unifies all ROJ Lens v10.0.0 engines (AI Studio Multi-Key Vault, Google/Cloud, Offline Local Models,
 * Glossary, Custom Rules, Privacy/Safety) with Mihon-native interactive reader controls & cache retention.
 */
object SettingsRojTranslatorScreen : Screen() {

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        Settings { navigator.pop() }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    fun Settings(onExit: () -> Unit) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()

        LaunchedEffect(Unit) {
            HarfApp.init(context)
            RojTranslatorPreferences.init(context)
            RojPageCache.init(context)
            RojGlossaryStore.init(context)
            RojAiPackManager.refreshLocalState(context)
        }

        val config by RojTranslatorPreferences.config.collectAsState()
        var refreshTick by remember { mutableIntStateOf(0) }

        val harf = remember(refreshTick) {
            HarfApp.init(context)
            HarfApp.app
        }

        // Core engine prefs
        var preferGroq by remember(refreshTick) { mutableStateOf(harf.b("roj_prefer_groq", true)) }
        var route by remember(refreshTick) { mutableStateOf(harf.s("translation_route", "online")) }
        var cloudProvider by remember(refreshTick) { mutableStateOf(harf.s("translation_provider", "google")) }
        var sourceLang by remember(refreshTick, config.ocrScript) { mutableStateOf(harf.s("translation_source", "auto")) }
        var modelToken by remember { mutableStateOf<CancelToken?>(null) }
        var genre by remember(refreshTick) { mutableStateOf(TranslationConfig.workGenre()) }
        var promptMode by remember(refreshTick) { mutableStateOf(TranslationConfig.promptMode()) }
        var rotationMode by remember(refreshTick) { mutableStateOf(AiProfileStore.rotationMode()) }
        var allowExternal by remember(refreshTick) { mutableStateOf(harf.b("allow_external_text", true)) }
        var offlineLock by remember(refreshTick) { mutableStateOf(harf.b("offline_lock", false)) }

        var profiles by remember(refreshTick) { mutableStateOf(AiProfileStore.list()) }
        var activeProfileId by remember(refreshTick) { mutableStateOf(AiProfileStore.activeId()) }
        val hiddenKeys = remember { mutableStateMapOf<String, Boolean>() }

        val scopedGlossaries by RojGlossaryStore.entries.collectAsState()
        var includeKeysInBackup by remember { mutableStateOf(false) }

        val exportLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/json"),
        ) { uri ->
            if (uri != null) {
                runCatching {
                    val json = RojBackupManager.exportToJsonString(context, includeAiKeys = includeKeysInBackup)
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    }
                    Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم حفظ نسخة إعدادات ومسارد روج بنجاح")), Toast.LENGTH_LONG).show()
                }.onFailure {
                    Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فشل التصدير:") + " " + "${it.message}"), Toast.LENGTH_LONG).show()
                }
            }
        }

        val importLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) {
                runCatching {
                    val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                        ?: error((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعذر قراءة الملف")))
                    val summary = RojBackupManager.importFromJsonString(context, raw)
                    refreshTick++
                    Toast.makeText(
                        context,
                        (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تمت الاستعادة (") + "${summary.glossariesCount}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مصطلح ·") + " " + "${summary.rulesCount}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("قاعدة ·") + " " + "${summary.aiProfilesCount}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ملف AI)")),
                        Toast.LENGTH_LONG,
                    ).show()
                }.onFailure {
                    Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فشل الاستيراد:") + " " + "${it.message}"), Toast.LENGTH_LONG).show()
                }
            }
        }
        var customRules by remember(refreshTick) { mutableStateOf(ModeRulesStore.all()) }
        var cacheStats by remember(refreshTick) { mutableStateOf(RojPageCache.stats(context)) }

        var testingEngine by remember { mutableStateOf(false) }
        var testResult by remember { mutableStateOf<String?>(null) }

        var downloadingModelId by remember { mutableStateOf<String?>(null) }
        var downloadProgress by remember { mutableStateOf("") }

        // Dialog states
        var editingProfile by remember { mutableStateOf<AiProfileStore.SavedProfile?>(null) }
        var showAddProfileDialog by remember { mutableStateOf(false) }
        var showAddTermDialog by remember { mutableStateOf(false) }
        var showAddRuleDialog by remember { mutableStateOf(false) }

        val sections = listOf(
            rojLabel("القراءة والمعالجة") to rojLabel("وضع الترجمة وقراءة الصور والتبييض"),
            rojLabel("اللغة والترجمة") to rojLabel("المحرّك والأسلوب والمصطلحات"),
            rojLabel("مظهر النص") to rojLabel("الخط والفقاعات"),
            rojLabel("الترجمة المحلية") to rojLabel("نماذج اللغات وحزم المعالجة"),
            rojLabel("مزوّدو الذكاء الاصطناعي") to rojLabel("الحسابات والمفاتيح والتبديل التلقائي"),
            rojLabel("الخصوصية") to rojLabel("السماح بالاتصال وقفل العمل دون إنترنت"),
            rojLabel("التخزين والنسخ الاحتياطي") to rojLabel("الصفحات المحفوظة والذاكرة والتصدير"),
            rojLabel("تحديد النص") to rojLabel("الإيماءات ومدة الضغط والتقاط النص القريب"),
            rojLabel("مؤشر المترجم") to rojLabel("الظهور والموضع والألوان وترتيب الأدوات"),
        )
        val order = listOf(7, 8, 0, 1, 2, 3, 4, 5, 6)
        var section by rememberSaveable { mutableIntStateOf(-1) }
        fun back() {
            if (section >= 0) section = -1 else onExit()
        }
        BackHandler(enabled = section >= 0) { section = -1 }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = sections.getOrNull(section)?.first ?: rojLabel("مترجم روج"),
                    navigateUp = { back() },
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            LazyColumn(
                state = androidx.compose.runtime.key(section) { androidx.compose.foundation.lazy.rememberLazyListState() },
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(horizontal = 16.dp),
            ) {
                if (section < 0) {
                    items(order.size) { position ->
                        val i = order[position]
                        val (title, description) = sections[i]
                        ListItem(
                            headlineContent = { Text(title) },
                            supportingContent = { Text(description) },
                            modifier = Modifier.clickable { section = i },
                        )
                    }
                }
                if (section == 7) item {
                    SectionCard(title = RojUi.translate("الترجمة باللمس", "Touch translation")) {
                        eu.kanade.tachiyomi.ui.reader.roj.SelectionSettings(config)
                    }
                }
                if (section == 8) item {
                    SectionCard(title = RojUi.translate("أثناء القراءة", "While reading")) {
                        eu.kanade.tachiyomi.ui.reader.roj.PanelSettings(config)
                    }
                }
                if (section == 0) item {
                    SectionCard(title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("القراءة والتبييض"))) {
                        eu.kanade.tachiyomi.ui.reader.roj.RojSharedControls(config)
                    }
                }
                if (section == 0) item {
                    SectionCard(title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("وضع الترجمة والإيماءات الذكية"))) {
                        Text(
                            text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("آلية التشغيل الأساسية في القارئ")),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(6.dp))
                        RojTranslationMode.entries.forEach { mode ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = config.mode == mode,
                                    onClick = { RojTranslatorPreferences.setMode(mode) },
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(mode.labelAr, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    Text(mode.descAr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اختصار زر الصوت لترجمة الصفحة بالكامل")), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RojVolumeShortcut.entries.forEach { vs ->
                                FilterChip(
                                    selected = config.volumeShortcut == vs,
                                    onClick = { RojTranslatorPreferences.setVolumeShortcut(vs) },
                                    label = { Text(vs.labelAr) },
                                )
                            }
                        }

                        if (config.hideConflictNotice) {
                            Spacer(Modifier.height(6.dp))
                            TextButton(onClick = { RojTranslatorPreferences.setHideConflictNotice(false) }) {
                                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إعادة تفعيل تنبيه تعارض إيماءات القارئ")))
                            }
                        }
                    }
                }

                // 2. Translation Engine Route & Languages
                if (section == 1) item {
                    SectionCard(title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("محرك الترجمة واللغة والأسلوب"))) {
                        SwitchRow((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تفضيل Groq")), (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ضمن مفاتيح AI المفعّلة فقط")), preferGroq) {
                            preferGroq = it
                            harf.prefs.edit().putBoolean("roj_prefer_groq", it).apply()
                        }
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مصدر الترجمة الأساسي")), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                "ai" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الذكاء الاصطناعي (AI)")),
                                "online" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مترجم جوجل / سحابي")),
                                "local" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("محلي (بدون إنترنت)")),
                            ).forEach { (id, label) ->
                                FilterChip(
                                    selected = route == id,
                                    onClick = {
                                        route = id
                                        harf.prefs.edit().putString("translation_route", id).apply()
                                        refreshTick++
                                    },
                                    label = { Text(label) },
                                )
                            }
                        }

                        if (route == "online") {
                            Spacer(Modifier.height(8.dp))
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المزود السحابي")), style = MaterialTheme.typography.labelMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CloudTranslator.PROVIDERS.forEach { p ->
                                    FilterChip(
                                        selected = cloudProvider == p,
                                        onClick = {
                                            cloudProvider = p
                                            harf.prefs.edit().putString("translation_provider", p).apply()
                                        },
                                        label = { Text(CloudTranslator.name(p)) },
                                    )
                                }
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لغة المانغا الأصلية")), style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("auto" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تلقائي")), "en" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الإنجليزية")), "ja" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اليابانية")), "ko" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الكورية")), "zh" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الصينية"))).forEach { (code, label) ->
                                FilterChip(
                                    selected = sourceLang == code,
                                    onClick = {
                                        sourceLang = code
                                        if (code != "auto") RojTranslatorPreferences.setScript(if (code == "en") "latin" else code)
                                        harf.prefs.edit().putString("translation_source", code).apply()
                                    },
                                    label = { Text(label) },
                                )
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("نوع العمل وأسلوب الصياغة")), style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TranslationConfig.GENRE_IDS.forEach { g ->
                                FilterChip(
                                    selected = genre == g,
                                    onClick = {
                                        genre = g
                                        harf.prefs.edit().putString("work_genre", g).apply()
                                    },
                                    label = { Text(TranslationConfig.genreLabel(g, true)) },
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TranslationConfig.PROMPT_IDS.forEach { pm ->
                                FilterChip(
                                    selected = promptMode == pm,
                                    onClick = {
                                        promptMode = pm
                                        harf.prefs.edit().putString("prompt_mode", pm).apply()
                                    },
                                    label = { Text(TranslationConfig.promptLabel(pm, true)) },
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                enabled = !testingEngine,
                                onClick = {
                                    testingEngine = true
                                    testResult = null
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            runCatching {
                                                TranslationCache.clear()
                                                val out = TranslationRouter.translate(
                                                    context,
                                                    listOf("Don't give up! We'll win this match!"),
                                                    Profiles.selected(),
                                                    "manga dialogue test",
                                                    CancelToken(),
                                                ) { _, _ -> }
                                                val first = out.firstOrNull()
                                                if (!first?.translated().isNullOrBlank()) {
                                                    (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("✓ نجح الاختبار (") + "${TranslationRouter.routeLabel()}" + "): " + "${first!!.translated()}")
                                                } else {
                                                    "✕ " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فشل") + " · ${first?.error() ?: eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لا توجد نتيجة")}"
                                                }
                                            }.getOrElse { (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("✕ خطأ:") + " " + "${it.message}") }
                                        }
                                        testResult = res
                                        testingEngine = false
                                    }
                                },
                            ) {
                                if (testingEngine) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(8.dp))
                                } else {
                                    Icon(MaterialSymbols.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اختبار المحرك الحالي")))
                            }
                        }
                        testResult?.let { msg ->
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (msg.startsWith("✓")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }

                // 3. AI Studio & Multi-Key Encrypted Vault (ROJ Lens v10.0.0)
                if (section == 4) item {
                    SectionCard(title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("استوديو الذكاء الاصطناعي وخزنة المفاتيح (AI Vault)"))) {
                        Text(
                            text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تُعطى أولوية لمفاتيح Groq المفعّلة عند اختيار AI. تُجمع الفقاعات في دفعات حسب طول النص.")),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))

                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("آلية التبديل بين المفاتيح المحفوظة")), style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AiProfileStore.ROTATION_MODES.forEach { m ->
                                FilterChip(
                                    selected = rotationMode == m,
                                    onClick = {
                                        rotationMode = m
                                        AiProfileStore.setRotationMode(m)
                                    },
                                    label = { Text(AiProfileStore.rotationLabel(m, true)) },
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        if (profiles.isEmpty()) {
                            Text(
                                text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لا توجد مفاتيح AI محفوظة بعد. أضف مفتاح Gemini أو Groq أو OpenRouter لتفعيل الترجمة الفائقة.")),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            profiles.forEach { prof ->
                                val isActive = prof.id() == activeProfileId
                                val rawKey = remember(prof.id(), refreshTick) { AiProfileStore.keyFor(prof.id()).orEmpty() }
                                val isHidden = hiddenKeys[prof.id()] == true
                                val displayKey = if (isHidden && rawKey.length > 6) {
                                    "••••••••••••" + rawKey.takeLast(4)
                                } else {
                                    rawKey
                                }

                                Card(
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (isActive) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                        },
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = prof.name(),
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                                Text(
                                                    text = "${prof.model()} · ${AiClient.hostLabel(prof.baseUrl())}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            if (isActive) {
                                                Icon(
                                                    MaterialSymbols.RoundedFilled.CheckCircle,
                                                    contentDescription = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("نشط")),
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(20.dp),
                                                )
                                            } else {
                                                TextButton(onClick = {
                                                    AiProfileStore.setActive(prof)
                                                    harf.prefs.edit().putString("translation_route", "ai").apply()
                                                    refreshTick++
                                                }) {
                                                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تفعيل")))
                                                }
                                            }
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text(
                                                text = displayKey.ifBlank { (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("(بدون مفتاح)")) },
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f),
                                            )
                                            IconButton(onClick = { hiddenKeys[prof.id()] = !isHidden }) {
                                                Icon(
                                                    imageVector = if (isHidden) {
                                                        MaterialSymbols.RoundedFilled.Visibility
                                                    } else {
                                                        MaterialSymbols.RoundedFilled.VisibilityOff
                                                    },
                                                    contentDescription = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إظهار/إخفاء المفتاح")),
                                                )
                                            }
                                            IconButton(onClick = {
                                                copyPlainText(context, rawKey)
                                                Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم نسخ المفتاح")), Toast.LENGTH_SHORT).show()
                                            }) {
                                                Icon(MaterialSymbols.Rounded.ContentCopy, contentDescription = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("نسخ")))
                                            }
                                            IconButton(onClick = { editingProfile = prof }) {
                                                Icon(MaterialSymbols.Rounded.Edit, contentDescription = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعديل")))
                                            }
                                            IconButton(onClick = {
                                                runCatching { AiProfileStore.delete(prof.id()) }
                                                refreshTick++
                                            }) {
                                                Icon(MaterialSymbols.Rounded.Delete, contentDescription = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حذف")))
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { showAddProfileDialog = true }) {
                            Icon(MaterialSymbols.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إضافة مفتاح / مزوّد AI جديد")))
                        }
                    }
                }

                // 4. Offline Local Models
                // 0. External Hot-Swappable AI & Inpainter Pack (v15.0.0)
                if (section == 3) item {
                    val packState by RojAiPackManager.uiState.collectAsState()
                    SectionCard(title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حزمة الذكاء والمبيّض الخارجي (AI Pack)"))) {
                        Text(
                            text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حزمة المبيّض العصبي (LaMa) وكاشف الفقاعات وOCR تُحمَّل وتُحدَّث خارجياً دون تضخيم حجم التطبيق أو الحاجة لتحديثه.")),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        val statusText = when (packState.status) {
                            RojAiPackStatus.INSTALLED -> eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مثبّت وجاهز محلياً") + " (v${packState.installedVersion ?: "1.0.0"})"
                            RojAiPackStatus.UPDATE_AVAILABLE -> eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تحديث جديد متاح") + " (v${packState.latestVersion ?: ""})"
                            RojAiPackStatus.DOWNLOADING -> (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جاري التحميل:") + " " + "${packState.currentFileLabel}")
                            RojAiPackStatus.CHECKING -> (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جاري فحص التحديثات..."))
                            RojAiPackStatus.ERROR -> eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("خطأ:") + " ${packState.errorMessage ?: eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعذر التحميل")}"
                            RojAiPackStatus.NOT_INSTALLED -> (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("غير محمّلة — التطبيق يعمل بوضع خفيف بدون المبيّض العصبي"))
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = when (packState.status) {
                                RojAiPackStatus.INSTALLED -> MaterialTheme.colorScheme.primary
                                RojAiPackStatus.ERROR -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                        )
                        if (packState.installedBytes > 0L) {
                            val instMb = String.format(Locale.US, "%.1f", packState.installedBytes / (1024.0 * 1024.0))
                            Text(
                                text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الحجم على الجهاز:") + " " + "$instMb" + " MB"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (packState.latestChangelog.isNotBlank()) {
                            Text(
                                text = packState.latestChangelog,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (packState.status == RojAiPackStatus.DOWNLOADING) {
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { packState.downloadProgress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            val doneMb = String.format(Locale.US, "%.1f", packState.downloadedBytes / (1024.0 * 1024.0))
                            val totMb = String.format(Locale.US, "%.1f", packState.totalBytesToDownload / (1024.0 * 1024.0))
                            Text(
                                text = "$doneMb / $totMb MB (${(packState.downloadProgress * 100).toInt()}%)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            if (packState.status == RojAiPackStatus.DOWNLOADING) {
                                OutlinedButton(
                                    onClick = { RojAiPackManager.cancelDownload() },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إيقاف التحميل")))
                                }
                            } else {
                                Button(
                                    onClick = {
                                        scope.launch {
                                            val res = RojAiPackManager.downloadAndInstallLatest(context)
                                            if (res.isSuccess) {
                                                Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم تثبيت حزمة الذكاء والمبيّض بنجاح!")), Toast.LENGTH_SHORT).show()
                                            } else {
                                                Toast.makeText(context, res.exceptionOrNull()?.message ?: (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فشل التحميل")), Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(MaterialSymbols.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        when (packState.status) {
                                            RojAiPackStatus.UPDATE_AVAILABLE -> (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تحديث الحزمة"))
                                            RojAiPackStatus.INSTALLED -> (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إعادة التثبيت"))
                                            else -> (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تحميل الحزمة (~310 MB)"))
                                        },
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            val res = RojAiPackManager.checkForUpdates(context)
                                            val msg = if (res.isSuccess) {
                                                (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أحدث إصدار: v") + "${res.getOrNull()?.packVersion}")
                                            } else {
                                                res.exceptionOrNull()?.message ?: (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعذر الفحص"))
                                            }
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                ) {
                                    Icon(MaterialSymbols.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فحص")))
                                }
                            }
                        }
                        if (packState.installedBytes > 0L || packState.hasBackupForRollback) {
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                if (packState.hasBackupForRollback) {
                                    OutlinedButton(
                                        onClick = {
                                            val ok = RojAiPackManager.rollbackToPrevious(context)
                                            Toast.makeText(
                                                context,
                                                if (ok) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم الرجوع للإصدار السابق من الحزمة")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعذر الرجوع")),
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("رجوع للنسخة السابقة")))
                                    }
                                }
                                if (packState.installedBytes > 0L) {
                                    OutlinedButton(
                                        onClick = {
                                            RojAiPackManager.deleteInstalledPack(context)
                                            Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم حذف حزمة الذكاء وتحرير المساحة")), Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(MaterialSymbols.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حذف الحزمة")))
                                    }
                                }
                            }
                        }
                    }
                }

                // 1. Mode & Interactive Gestures
                if (section == 3) item {
                    SectionCard(title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("النماذج المحلية (الترجمة بدون إنترنت)"))) {
                        val selectedModel = remember(refreshTick) { ModelCatalog.selected() }
                        ModelCatalog.PACKS.forEach { pack ->
                            val ready = remember(refreshTick, pack.id()) { ModelInstaller.ready(context, pack.id()) }
                            val isSelected = selectedModel == pack.id()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${pack.name()} (${pack.bytes() / (1024 * 1024)} MB)",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    )
                                    if (pack.id() == "hy15-7b-q4" || pack.id() == "hy-mt2-q8") {
                                        Text(pack.license().substringBefore(" / "), style = MaterialTheme.typography.labelSmall)
                                        if (pack.bytes() > 4000000000L) Text(eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("يتطلب ذاكرة كبيرة وقد يكون أبطأ"), style = MaterialTheme.typography.labelSmall)
                                    }
                                    Text(
                                        text = if (ready) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مثبّت وجاهز محلياً")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("غير مثبّت")),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (downloadingModelId == pack.id()) {
                                    Text(downloadProgress, style = MaterialTheme.typography.labelSmall)
                                    androidx.compose.material3.TextButton(onClick = { modelToken?.cancel() }) {
                                        Text(eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إيقاف"))
                                    }
                                } else if (ready) {
                                    if (!isSelected) {
                                        TextButton(onClick = {
                                            harf.prefs.edit()
                                                .putString("local_model", pack.id())
                                                .putString("translation_route", "local")
                                                .apply()
                                            refreshTick++
                                        }) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اختيار"))) }
                                    }
                                    IconButton(onClick = {
                                        runCatching { ModelInstaller.delete(context, pack.id()) }
                                        refreshTick++
                                    }) {
                                        Icon(MaterialSymbols.Rounded.Delete, contentDescription = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حذف النموذج")))
                                    }
                                } else {
                                    OutlinedButton(
                                        enabled = downloadingModelId == null,
                                        onClick = {
                                            val transfer = CancelToken()
                                            modelToken = transfer
                                            downloadingModelId = pack.id()
                                            downloadProgress = "0%"
                                            scope.launch {
                                                val err = withContext(Dispatchers.IO) {
                                                    runCatching {
                                                        ModelInstaller.download(context, pack.id(), transfer) { done, total, _ ->
                                                            val pct = if (total > 0) ((done * 100) / total).toInt() else 0
                                                            downloadProgress = "$pct%"
                                                        }
                                                        null
                                                    }.getOrElse { it.message ?: (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فشل التحميل")) }
                                                }
                                                modelToken = null
                                                downloadingModelId = null
                                                downloadProgress = ""
                                                if (transfer.cancelled()) {
                                                    Toast.makeText(context,eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم إيقاف التحميل"),Toast.LENGTH_SHORT).show()
                                                } else if (err != null) {
                                                    Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                                                } else {
                                                    Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم تثبيت") + " " + "${pack.name()}"), Toast.LENGTH_SHORT).show()
                                                }
                                                refreshTick++
                                            }
                                        },
                                    ) {
                                        Icon(MaterialSymbols.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تحميل")))
                                    }
                                }
                            }
                        }
                    }
                }

                // 5. Cache & Persistence Policy
                if (section == 6) item {
                    SectionCard(title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حفظ الصفحات المترجمة والذاكرة المؤقتة"))) {
                        Text(
                            text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مدة الاحتفاظ بالنسخ المعدّلة على الجهاز")),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(4.dp))
                        RojCacheRetention.entries.forEach { ret ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = config.cacheRetention == ret,
                                    onClick = { RojTranslatorPreferences.setCacheRetention(ret) },
                                )
                                Text(ret.labelAr, style = MaterialTheme.typography.bodyMedium)
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                        SwitchRow(
                            title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الترجمة الاستباقية للصفحة التالية (Lookahead)")),
                            subtitle = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تجهّز الصفحة التالية بصمت أثناء القراءة لتختفي لحظة الانتظار عند التقليب")),
                            checked = config.lookaheadPreloadEnabled,
                            onCheckedChange = { RojTranslatorPreferences.setLookaheadPreloadEnabled(it) },
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("سقف ذاكرة الكاش التلقائي (LRU):") + " " + "${config.cacheMaxSizeMb}" + " MB"),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Slider(
                            value = config.cacheMaxSizeMb.toFloat(),
                            onValueChange = { RojTranslatorPreferences.setCacheMaxSizeMb(it.toInt()) },
                            valueRange = 50f..500f,
                            steps = 8,
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                        val mb = String.format(Locale.US, "%.2f", cacheStats.totalBytes / (1024.0 * 1024.0))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الصفحات المحفوظة:") + " " + "${cacheStats.pageCount}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("صفحة")), style = MaterialTheme.typography.bodyMedium)
                                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المساحة المستخدمة:") + " " + "$mb" + " MB"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            OutlinedButton(onClick = {
                                RojPageCache.clearAll(context)
                                TranslationCache.clear()
                                refreshTick++
                                Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم مسح جميع الصفحات المترجمة المحفوظة")), Toast.LENGTH_SHORT).show()
                            }) {
                                Icon(MaterialSymbols.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مسح الكل")))
                            }
                        }
                    }
                }

                // 6. Typography & Bubble Visual Quality
                if (section == 2) item {
                    SectionCard(title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("خط الترجمة ومظهر الفقاعة"))) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الخط العربي داخل الفقاعات")), style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            RojFontStyle.entries.forEach { style ->
                                FilterChip(
                                    selected = config.fontStyle == style,
                                    onClick = { RojTranslatorPreferences.setFontStyle(style) },
                                    label = { Text(style.labelAr) },
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حجم الخط النسبي") + " · ${String.format(Locale.US, "%.0f%%", config.fontScale * 100)}")
                        Slider(
                            value = config.fontScale,
                            onValueChange = { RojTranslatorPreferences.setFontScale(it) },
                            valueRange = 0.7f..1.4f,
                        )
                        Text(eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("قوة مسح النص الأصلي (هامش المسح)") + " · ${String.format(Locale.US, "%.0f%%", config.erasePaddingScale * 100)}")
                        Slider(
                            value = config.erasePaddingScale,
                            onValueChange = { RojTranslatorPreferences.setErasePaddingScale(it) },
                            valueRange = 0.75f..1.4f,
                        )
                        SwitchRow(
                            title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("التعرّف على نمط الخط الأصلي ومطابقته")),
                            subtitle = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("يكتشف الخط المائل والعريض والخفيف والصراخ في المانغا ويطبّق ما يقابله بالعربية تلقائياً")),
                            checked = config.matchOriginalFontStyle,
                            onCheckedChange = { RojTranslatorPreferences.setMatchOriginalFontStyle(it) },
                        )
                    }
                }

                // 7. Glossary & Custom Rules
                if (section == 1) item {
                    SectionCard(title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المصطلحات الاختيارية والقواعد المخصصة"))) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المسرد الذكي متعدد النطاقات (") + "${scopedGlossaries.size}" + ")"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                            TextButton(onClick = { showAddTermDialog = true }) {
                                Icon(MaterialSymbols.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إضافة مصطلح")))
                            }
                        }
                        scopedGlossaries.take(15).forEach { entry ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${entry.source} → ${entry.target}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        text = "${entry.scopeType.labelAr} · ${entry.scopeLabel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(onClick = {
                                    RojGlossaryStore.delete(entry.id)
                                    refreshTick++
                                }) {
                                    Icon(MaterialSymbols.Rounded.Delete, contentDescription = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حذف")), modifier = Modifier.size(18.dp))
                                }
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("قواعد الصياغة (") + "${customRules.size}" + ")"), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                            TextButton(onClick = { showAddRuleDialog = true }) {
                                Icon(MaterialSymbols.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إضافة قاعدة")))
                            }
                        }
                        customRules.take(8).forEach { rule ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = rule.note(),
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = {
                                    runCatching { ModeRulesStore.delete(rule.id()) }
                                    refreshTick++
                                }) {
                                    Icon(MaterialSymbols.Rounded.Delete, contentDescription = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حذف")), modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }

                // 8. Safety & Privacy (100% Safe)
                if (section == 5) item {
                    SectionCard(title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الأمان والخصوصية"))) {
                        SwitchRow(
                            title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("السماح بالترجمة السحابية والذكاء الاصطناعي")),
                            subtitle = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("يرسل النص وسياقه للمزوّد المختار، وقصاصات الصور عند تفعيل الإنقاذ البصري")),
                            checked = allowExternal,
                            onCheckedChange = {
                                allowExternal = it
                                NetworkPolicy.allowExternal(it)
                            },
                        )
                        SwitchRow(
                            title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("قفل عدم الاتصال الكامل (Offline Lock)")),
                            subtitle = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("يمنع أي اتصال خارجي تماماً ويحصر المترجم بالعمل المحلي فقط")),
                            checked = offlineLock,
                            onCheckedChange = {
                                offlineLock = it
                                NetworkPolicy.lock(it)
                            },
                        )
                        Text(
                            text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جميع مفاتيح API مشفّرة محلياً عبر Android KeyStore (AES-256-GCM) ولا تُشارك مطلقاً.")),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (section == 6) item {
                    SectionCard(title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("النسخ الاحتياطي واستعادة إعدادات ومسارد روج"))) {
                        Text(
                            text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("نسخة موحدة (v3) تحفظ جميع إعدادات روج، المسارد، القواعد، فلاتر المصادر المحفوظة، الترتيب المخصص للمصادر، ومجموعات المزيج في ملف JSON واحد.")),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SwitchRow(
                            title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تضمين مفاتيح AI المحفوظة في ملف النسخة")),
                            subtitle = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اتركه مغلقاً إذا كنت ستشارك الملف مع شخص آخر")),
                            checked = includeKeysInBackup,
                            onCheckedChange = { includeKeysInBackup = it },
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { exportLauncher.launch("roj-for-mihon-backup.json") },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تصدير نسخة احتياطية")))
                            }
                            OutlinedButton(
                                onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("استيراد نسخة")))
                            }
                        }
                    }
                }

                item { Spacer(Modifier.height(24.dp)) }
            }
        }

        // Add / Edit AI Profile Dialog
        if (showAddProfileDialog || editingProfile != null) {
            AiProfileEditorDialog(
                existing = editingProfile,
                onDismiss = {
                    showAddProfileDialog = false
                    editingProfile = null
                },
                onSaved = {
                    showAddProfileDialog = false
                    editingProfile = null
                    refreshTick++
                },
            )
        }

        // Add Scoped Glossary Term Dialog
        if (showAddTermDialog) {
            var src by remember { mutableStateOf("") }
            var dst by remember { mutableStateOf("") }
            var scType by remember { mutableStateOf(RojGlossaryScopeType.GLOBAL) }
            var scGenre by remember { mutableStateOf("manga") }
            AlertDialog(
                onDismissRequest = { showAddTermDialog = false },
                title = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إضافة مصطلح للمسرد الذكي"))) },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(value = src, onValueChange = { src = it }, label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الكلمة الأصلية (مثل Qi / Isagi)"))) })
                        OutlinedTextField(value = dst, onValueChange = { dst = it }, label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الترجمة المعتمدة (مثل تشي / إيساغي)"))) })
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("النطاق")), style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = scType == RojGlossaryScopeType.GLOBAL,
                                onClick = { scType = RojGlossaryScopeType.GLOBAL },
                                label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عام للجميع"))) },
                            )
                            FilterChip(
                                selected = scType == RojGlossaryScopeType.GENRE,
                                onClick = { scType = RojGlossaryScopeType.GENRE },
                                label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حسب التصنيف/الوضع"))) },
                            )
                        }
                        if (scType == RojGlossaryScopeType.GENRE) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                RojGlossaryStore.GENRE_SCOPES.forEach { (id, lbl) ->
                                    FilterChip(
                                        selected = scGenre == id,
                                        onClick = { scGenre = id },
                                        label = { Text(lbl) },
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        if (src.isNotBlank() && dst.isNotBlank()) {
                            val (sv, sl) = if (scType == RojGlossaryScopeType.GLOBAL) {
                                "*" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عام"))
                            } else {
                                scGenre to (RojGlossaryStore.GENRE_SCOPES.firstOrNull { it.first == scGenre }?.second ?: scGenre)
                            }
                            RojGlossaryStore.add(
                                RojGlossaryEntry(
                                    source = src.trim(),
                                    target = dst.trim(),
                                    scopeType = scType,
                                    scopeValue = sv,
                                    scopeLabel = sl,
                                ),
                            )
                            refreshTick++
                        }
                        showAddTermDialog = false
                    }) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حفظ"))) }
                },
                dismissButton = {
                    TextButton(onClick = { showAddTermDialog = false }) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إلغاء"))) }
                },
            )
        }

        // Add Custom Rule Dialog
        if (showAddRuleDialog) {
            var note by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { showAddRuleDialog = false },
                title = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إضافة قاعدة ترجمة مخصصة"))) },
                text = {
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مثال: استخدم لهجة عربية فصحى سلسة وحماسية"))) },
                        minLines = 2,
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        if (note.isNotBlank()) {
                            runCatching { ModeRulesStore.add("global", note.trim()) }
                            refreshTick++
                        }
                        showAddRuleDialog = false
                    }) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حفظ"))) }
                },
                dismissButton = {
                    TextButton(onClick = { showAddRuleDialog = false }) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إلغاء"))) }
                },
            )
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiProfileEditorDialog(
    existing: AiProfileStore.SavedProfile?,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    var presetId by remember { mutableStateOf(existing?.providerId() ?: "gemini") }
    val initialPreset = remember(presetId) { AiProfileStore.preset(presetId) }
    var name by remember { mutableStateOf(existing?.name() ?: initialPreset.name()) }
    var baseUrl by remember { mutableStateOf(existing?.baseUrl() ?: initialPreset.baseUrl()) }
    var model by remember { mutableStateOf(existing?.model() ?: initialPreset.defaultModel()) }
    var isGemini by remember { mutableStateOf(existing?.gemini() ?: initialPreset.gemini()) }
    var apiKey by remember {
        mutableStateOf(if (existing != null) AiProfileStore.keyFor(existing.id()).orEmpty() else "")
    }
    var inRotation by remember { mutableStateOf(existing?.inRotation() ?: true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إضافة مفتاح AI جديد")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعديل ملف AI"))) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اختر المزوّد الجاهز")), style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AiProfileStore.PRESETS.forEach { p ->
                        FilterChip(
                            selected = presetId == p.id(),
                            onClick = {
                                presetId = p.id()
                                name = p.name()
                                baseUrl = p.baseUrl()
                                model = p.defaultModel()
                                isGemini = p.gemini()
                            },
                            label = { Text(p.name()) },
                        )
                    }
                }
                val portalUrl = when (presetId.lowercase(Locale.US)) {
                    "gemini" -> "https://aistudio.google.com/app/apikey"
                    "openai" -> "https://platform.openai.com/api-keys"
                    "openrouter" -> "https://openrouter.ai/keys"
                    "groq" -> "https://console.groq.com/keys"
                    "deepseek" -> "https://platform.deepseek.com/api_keys"
                    "grok", "xai" -> "https://console.x.ai/"
                    "anthropic", "claude" -> "https://console.anthropic.com/settings/keys"
                    "mistral" -> "https://console.mistral.ai/api-keys/"
                    else -> ""
                }
                if (portalUrl.isNotBlank()) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                val intent = android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse(portalUrl),
                                )
                                context.startActivity(intent)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فتح صفحة استخراج مفتاح") + " " + "$name" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مباشرة ↗")), maxLines = 1)
                    }
                }
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الاسم"))) }, singleLine = true)
                OutlinedTextField(value = apiKey, onValueChange = { apiKey = it }, label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مفتاح API (Token)"))) }, singleLine = true)
                OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اسم النموذج (Model)"))) }, singleLine = true)
                OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("رابط الخادم (Base URL)"))) }, singleLine = true)
                SwitchRow(
                    title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إدراجه في التبديل التلقائي")),
                    subtitle = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("يُستخدم كبديل تلقائي عند نفاد الحصة أو خطأ 429/503")),
                    checked = inRotation,
                    onCheckedChange = { inRotation = it },
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                if (apiKey.isBlank()) {
                    Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("يرجى إدخال مفتاح API")), Toast.LENGTH_SHORT).show()
                    return@Button
                }
                runCatching {
                    val saved = AiProfileStore.upsert(
                        existing?.id(),
                        name.trim().ifBlank { "AI Profile" },
                        presetId,
                        isGemini,
                        baseUrl.trim(),
                        model.trim(),
                        apiKey.trim(),
                        inRotation,
                        true,
                    )
                    AiProfileStore.setActive(saved)
                    HarfApp.app.prefs.edit().putString("translation_route", "ai").apply()
                    onSaved()
                }.onFailure {
                    Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("خطأ:") + " " + "${it.message}"), Toast.LENGTH_LONG).show()
                }
            }) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حفظ وتفعيل"))) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إلغاء"))) }
        },
    )
}

private fun copyPlainText(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("ROJ", text))
}
