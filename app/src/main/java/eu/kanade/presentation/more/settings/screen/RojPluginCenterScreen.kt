package eu.kanade.presentation.more.settings.screen

import android.widget.Toast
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.ui.reader.roj.plugin.RojInstalledPlugin
import eu.kanade.tachiyomi.ui.reader.roj.plugin.RojPluginIntegrity
import eu.kanade.tachiyomi.ui.reader.roj.plugin.RojPluginManager
import eu.kanade.tachiyomi.ui.reader.roj.plugin.RojPluginType
import eu.kanade.tachiyomi.ui.reader.roj.plugin.RojRemotePluginEntry
import eu.kanade.tachiyomi.ui.reader.roj.plugin.RojSettingType
import kotlinx.coroutines.launch
import tachiyomi.presentation.core.components.material.Scaffold

/**
 * إدارة الإضافات (ROJ Plugin Center) — Full dual-mode plugin management screen.
 *
 * Tabs:
 * 0 — المثبّتة (Installed internal & external APK plugins with toggle, reorder, settings, update, uninstall)
 * 1 — المتجر الرسمي (Official & custom GitHub plugin repositories with 1-tap install/update)
 * 2 — المستودعات و APK (Custom repository URLs & external APK scanner)
 */
object RojPluginCenterScreen : Screen() {

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    override fun Content() {
        val context = LocalContext.current
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()

        LaunchedEffect(Unit) {
            RojPluginManager.init(context)
            RojPluginManager.refreshRemoteCatalog()
        }

        val installed by RojPluginManager.installedPlugins.collectAsState()
        val catalog by RojPluginManager.remoteCatalog.collectAsState()
        val repoUrls by RojPluginManager.repoUrls.collectAsState()
        val syncError by RojPluginManager.lastSyncError.collectAsState()

        var selectedTab by remember { mutableIntStateOf(0) }
        var isRefreshing by remember { mutableStateOf(false) }
        var busyPluginId by remember { mutableStateOf<String?>(null) }
        var settingsPlugin by remember { mutableStateOf<RojInstalledPlugin?>(null) }
        var confirmUninstallPlugin by remember { mutableStateOf<RojInstalledPlugin?>(null) }
        var newRepoInput by remember { mutableStateOf("") }

        val installedById = remember(installed) { installed.associateBy { it.id } }
        val catalogById = remember(catalog) { catalog.associateBy { it.id } }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إدارة الإضافات (Plugin Center)")),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding),
            ) {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المثبّتة (") + "${installed.size}" + ")")) },
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المتجر (") + "${catalog.size}" + ")")) },
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        text = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المستودعات و APK"))) },
                    )
                }

                when (selectedTab) {
                    0 -> {
                        if (installed.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("🧩 لا توجد إضافات مثبّتة بعد")),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("يمكنك تثبيت الإضافات من المتجر الرسمي (مثل إضافة المظهر Pink Blossom) أو تثبيت إضافات APK مستقلة تتكامل تلقائياً مع التطبيق.")),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(16.dp))
                                Button(onClick = { selectedTab = 1 }) {
                                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تصفح متجر الإضافات")))
                                }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(installed, key = { it.id }) { plugin ->
                                    val remoteUpdate = catalogById[plugin.id]
                                        ?.takeIf { it.versionCode > plugin.manifest.versionCode }
                                    InstalledPluginCard(
                                        plugin = plugin,
                                        remoteUpdate = remoteUpdate,
                                        isBusy = busyPluginId == plugin.id,
                                        canMoveUp = plugin.order > 0,
                                        canMoveDown = plugin.order < installed.lastIndex,
                                        onToggleEnabled = { enabled ->
                                            RojPluginManager.setPluginEnabled(plugin.id, enabled)
                                            val msg = if (enabled) {
                                                (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم تفعيل") + " " + "${plugin.manifest.name}")
                                            } else {
                                                (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم تعطيل") + " " + "${plugin.manifest.name}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("والعودة للوضع السابق"))
                                            }
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        },
                                        onMoveUp = { RojPluginManager.movePluginOrder(plugin.id, -1) },
                                        onMoveDown = { RojPluginManager.movePluginOrder(plugin.id, +1) },
                                        onOpenSettings = { settingsPlugin = plugin },
                                        onOpenModule = { navigator.push(RojPluginModuleScreen(plugin.id)) },
                                        onLaunchExternal = {
                                            if (!RojPluginManager.launchExternalPlugin(context, plugin)) {
                                                Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعذّر فتح نشاط الإضافة الخارجية.")), Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        onUpdate = { entry ->
                                            scope.launch {
                                                busyPluginId = plugin.id
                                                val res = RojPluginManager.installFromRemote(context, entry)
                                                busyPluginId = null
                                                Toast.makeText(
                                                    context,
                                                    if (res.success) {
                                                        (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم تحديث") + " " + "${entry.name}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إلى") + " " + "${entry.version}")
                                                    } else {
                                                        res.errorMessage ?: (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فشل التحديث"))
                                                    },
                                                    Toast.LENGTH_LONG,
                                                ).show()
                                            }
                                        },
                                        onRequestUninstall = { confirmUninstallPlugin = plugin },
                                    )
                                }
                            }
                        }
                    }

                    1 -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الإضافات المتاحة من المستودعات")),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    OutlinedButton(
                                        enabled = !isRefreshing,
                                        onClick = {
                                            scope.launch {
                                                isRefreshing = true
                                                RojPluginManager.refreshRemoteCatalog()
                                                isRefreshing = false
                                            }
                                        },
                                    ) {
                                        if (isRefreshing) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                            )
                                            Spacer(Modifier.width(8.dp))
                                        }
                                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تحديث القائمة")))
                                    }
                                }
                            }

                            if (!syncError.isNullOrBlank()) {
                                item {
                                    Card(
                                        colors = CardDefaults.cardColors(
                                            containerColor = MaterialTheme.colorScheme.errorContainer,
                                        ),
                                    ) {
                                        Text(
                                            text = syncError!!,
                                            modifier = Modifier.padding(12.dp),
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                }
                            }

                            if (catalog.isEmpty() && !isRefreshing) {
                                item {
                                    Text(
                                        text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اضغط «تحديث القائمة» لجلب الإضافات من المستودع الرسمي.")),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(vertical = 12.dp),
                                    )
                                }
                            }

                            items(catalog, key = { it.id }) { entry ->
                                val existing = installedById[entry.id]
                                val hasUpdate = existing != null && entry.versionCode > existing.manifest.versionCode
                                val compatible = RojPluginIntegrity.isHostCompatible(entry.minHostVersionCode)
                                RemotePluginCard(
                                    entry = entry,
                                    isInstalled = existing != null,
                                    hasUpdate = hasUpdate,
                                    isCompatible = compatible,
                                    isBusy = busyPluginId == entry.id,
                                    onInstallOrUpdate = {
                                        scope.launch {
                                            busyPluginId = entry.id
                                            val res = RojPluginManager.installFromRemote(context, entry)
                                            busyPluginId = null
                                            val msg = if (res.success) {
                                                if (res.requiresRestart) {
                                                    (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم تثبيت") + " " + "${entry.name}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("— يُنصح بإعادة تشغيل التطبيق لتفعيل كافة المكونات."))
                                                } else {
                                                    (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم تثبيت وتفعيل") + " " + "${entry.name}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فوراً ✨"))
                                                }
                                            } else {
                                                res.errorMessage ?: (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فشل تثبيت الإضافة"))
                                            }
                                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                        }
                                    },
                                )
                            }
                        }
                    }

                    2 -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            item {
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Text(
                                            text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إضافات APK المستقلة")),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("يتعرف ROJ تلقائياً على أي إضافة APK مستقلة مثبّتة على جهازك تحمل بيانات التعريف roj.plugin.manifest أو roj.plugin.id، ويدمجها في نفس القائمة.")),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Spacer(Modifier.height(10.dp))
                                        Button(
                                            onClick = {
                                                RojPluginManager.rescanExternalApkPlugins(context)
                                                val count = RojPluginManager.installedPlugins.value
                                                    .count { it.manifest.type == RojPluginType.EXTERNAL_APK }
                                                Toast.makeText(
                                                    context,
                                                    (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم الفحص: تم العثور على") + " " + "$count" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إضافة APK خارجية.")),
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            },
                                        ) {
                                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فحص إضافات APK المثبّتة على الجهاز")))
                                        }
                                    }
                                }
                            }

                            item {
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Text(
                                            text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مستودعات الإضافات (Repositories)")),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        repoUrls.forEach { url ->
                                            val isOfficial = url == RojPluginIntegrity.OFFICIAL_PLUGIN_REPO_INDEX_URL
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = if (isOfficial) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المستودع الرسمي (ROJ Official)")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مستودع مخصص")),
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                    )
                                                    Text(
                                                        text = url,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                                if (!isOfficial) {
                                                    TextButton(onClick = { RojPluginManager.removeRepoUrl(url) }) {
                                                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إزالة")))
                                                    }
                                                }
                                            }
                                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                        }

                                        Spacer(Modifier.height(8.dp))
                                        OutlinedTextField(
                                            value = newRepoInput,
                                            onValueChange = { newRepoInput = it },
                                            label = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("رابط index.json لمستودع إضافي"))) },
                                            placeholder = { Text("https://.../index.json") },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Button(
                                            enabled = newRepoInput.trim().startsWith("http"),
                                            onClick = {
                                                val ok = RojPluginManager.addRepoUrl(newRepoInput.trim())
                                                if (ok) {
                                                    newRepoInput = ""
                                                    scope.launch { RojPluginManager.refreshRemoteCatalog() }
                                                    Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تمت إضافة المستودع وتحديث القائمة.")), Toast.LENGTH_SHORT).show()
                                                }
                                            },
                                        ) {
                                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إضافة مستودع")))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        settingsPlugin?.let { target ->
            val fresh = installedById[target.id] ?: target
            RojPluginSettingsDialog(
                plugin = fresh,
                onDismiss = { settingsPlugin = null },
            )
        }

        confirmUninstallPlugin?.let { target ->
            AlertDialog(
                onDismissRequest = { confirmUninstallPlugin = null },
                title = { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حذف الإضافة") + " " + "${target.manifest.name}" + "؟")) },
                text = {
                    Text(
                        if (target.manifest.type == RojPluginType.EXTERNAL_APK) {
                            (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("سيتم فتح نافذة النظام لإلغاء تثبيت تطبيق الإضافة الخارجي (") + "${target.externalPackageName}" + ").")
                        } else {
                            (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("سيتم حذف الإضافة وملفاتها المعزولة بالكامل، والعودة الفورية للإعدادات الافتراضية دون المساس بمكتبتك أو بياناتك."))
                        },
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            RojPluginManager.uninstallPlugin(context, target.id)
                            confirmUninstallPlugin = null
                            Toast.makeText(context, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم حذف") + " " + "${target.manifest.name}"), Toast.LENGTH_SHORT).show()
                        },
                    ) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حذف")))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { confirmUninstallPlugin = null }) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إلغاء")))
                    }
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InstalledPluginCard(
    plugin: RojInstalledPlugin,
    remoteUpdate: RojRemotePluginEntry?,
    isBusy: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onToggleEnabled: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenModule: () -> Unit,
    onLaunchExternal: () -> Unit,
    onUpdate: (RojRemotePluginEntry) -> Unit,
    onRequestUninstall: () -> Unit,
) {
    val m = plugin.manifest
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (plugin.enabled) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${m.iconEmoji} ${m.name}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "v${m.version} · ${m.category.arabicLabel} · " +
                            if (m.type == RojPluginType.EXTERNAL_APK) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("APK خارجي")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حزمة داخلية")),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = plugin.enabled,
                    onCheckedChange = onToggleEnabled,
                )
            }

            if (m.description.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = m.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!m.moduleId.isNullOrBlank()) {
                    Button(
                        enabled = plugin.enabled,
                        onClick = onOpenModule,
                    ) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فتح الإضافة")))
                    }
                }
                if (m.settingsSchema.isNotEmpty()) {
                    OutlinedButton(onClick = onOpenSettings) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إعدادات الإضافة")))
                    }
                }
                if (m.type == RojPluginType.EXTERNAL_APK) {
                    OutlinedButton(onClick = onLaunchExternal) {
                        Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فتح الإضافة")))
                    }
                }
                if (remoteUpdate != null) {
                    Button(
                        enabled = !isBusy,
                        onClick = { onUpdate(remoteUpdate) },
                    ) {
                        Text(if (isBusy) (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جارٍ التحديث...")) else (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تحديث إلى") + " " + "${remoteUpdate.version}"))
                    }
                }
                if (canMoveUp) {
                    TextButton(onClick = onMoveUp) { Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("▲ أولوية"))) }
                }
                if (canMoveDown) {
                    TextButton(onClick = onMoveDown) { Text("▼") }
                }
                TextButton(onClick = onRequestUninstall) {
                    Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حذف")), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemotePluginCard(
    entry: RojRemotePluginEntry,
    isInstalled: Boolean,
    hasUpdate: Boolean,
    isCompatible: Boolean,
    isBusy: Boolean,
    onInstallOrUpdate: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${entry.iconEmoji} ${entry.name}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "v${entry.version} · ${entry.author} · ${RojPluginIntegrity.formatByteSize(entry.sizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (entry.description.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = entry.description,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            if (entry.capabilities.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    entry.capabilities.forEach { cap ->
                        AssistChip(
                            onClick = {},
                            label = { Text(cap.arabicLabel, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                when {
                    !isCompatible -> {
                        Text(
                            text = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("يتطلب إصداراً أحدث من التطبيق")),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    isBusy -> {
                        Button(enabled = false, onClick = {}) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جارٍ التثبيت...")))
                        }
                    }
                    hasUpdate -> {
                        Button(onClick = onInstallOrUpdate) {
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تحديث إلى v") + "${entry.version}"))
                        }
                    }
                    isInstalled -> {
                        OutlinedButton(onClick = onInstallOrUpdate) {
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مثبّتة ✓ (إعادة تثبيت)")))
                        }
                    }
                    else -> {
                        Button(onClick = onInstallOrUpdate) {
                            Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تثبيت الإضافة")))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Reusable dynamic per-plugin settings dialog generated strictly from the plugin's `settingsSchema`.
 */
@Composable
fun RojPluginSettingsDialog(
    plugin: RojInstalledPlugin,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(("${plugin.manifest.iconEmoji}" + " " + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إعدادات") + " " + "${plugin.manifest.name}")) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                plugin.manifest.settingsSchema.forEach { field ->
                    when (field.type) {
                        RojSettingType.BOOLEAN -> {
                            val checked = plugin.settingBoolean(field.key, field.defaultValue.equals("true", true))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = field.label,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Switch(
                                    checked = checked,
                                    onCheckedChange = { v ->
                                        RojPluginManager.updatePluginSetting(plugin.id, field.key, v.toString())
                                    },
                                )
                            }
                        }
                        RojSettingType.CHOICE -> {
                            val current = plugin.settingString(field.key, field.defaultValue)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = field.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                field.options.forEach { (value, label) ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RadioButton(
                                            selected = current == value,
                                            onClick = {
                                                RojPluginManager.updatePluginSetting(plugin.id, field.key, value)
                                            },
                                        )
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                }
                            }
                        }
                        RojSettingType.TEXT, RojSettingType.FLOAT -> {
                            var draft by remember(plugin.settings[field.key]) {
                                mutableStateOf(plugin.settingString(field.key, field.defaultValue))
                            }
                            OutlinedTextField(
                                value = draft,
                                onValueChange = {
                                    draft = it
                                    RojPluginManager.updatePluginSetting(plugin.id, field.key, it)
                                },
                                label = { Text(field.label) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم")))
            }
        },
    )
}
