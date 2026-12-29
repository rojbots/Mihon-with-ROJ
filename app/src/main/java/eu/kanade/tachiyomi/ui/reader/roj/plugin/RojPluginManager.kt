// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj.plugin

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import dalvik.system.DexClassLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

/**
 * ROJ Plugin Platform — Central Lifecycle, Sandbox, Repository, & External APK Manager.
 *
 * Supports:
 * 1. Internal installable `.rojplugin` ZIP packages verified via SHA-256 + `minHostVersionCode`,
 *    extracted into isolated sandboxes (`filesDir/roj_plugins/<pluginId>/`).
 * 2. Standalone External APK plugins auto-discovered via `PackageManager` metadata
 *    (`roj.plugin.manifest` or `roj.plugin.id` + `roj.plugin.name`).
 * 3. Instant reactive StateFlows so enabling/disabling/uninstalling a theme or UI plugin
 *    applies or reverts cleanly across the entire app without leaving stale state.
 */
object RojPluginManager {

    private const val PLUGINS_DIR_NAME = "roj_plugins"
    private const val REGISTRY_FILE_NAME = "registry.json"
    private const val REPOS_FILE_NAME = "repos.json"
    private const val PREFS_FILE_NAME = "prefs.json"

    const val META_MANIFEST_JSON = "roj.plugin.manifest"
    const val META_PLUGIN_ID = "roj.plugin.id"
    const val META_PLUGIN_NAME = "roj.plugin.name"
    const val META_PLUGIN_VERSION = "roj.plugin.version"
    const val META_PLUGIN_DESC = "roj.plugin.description"
    const val META_PLUGIN_CATEGORY = "roj.plugin.category"
    const val META_LAUNCH_ACTIVITY = "roj.plugin.launch_activity"

    data class InstallResult(
        val success: Boolean,
        val plugin: RojInstalledPlugin? = null,
        val requiresRestart: Boolean = false,
        val errorMessage: String? = null,
    )

    @Volatile
    private var rootDir: File? = null

    @Volatile
    private var initialized: Boolean = false

    private val _installedPlugins = MutableStateFlow<List<RojInstalledPlugin>>(emptyList())
    val installedPlugins: StateFlow<List<RojInstalledPlugin>> = _installedPlugins.asStateFlow()

    private val _remoteCatalog = MutableStateFlow<List<RojRemotePluginEntry>>(emptyList())
    val remoteCatalog: StateFlow<List<RojRemotePluginEntry>> = _remoteCatalog.asStateFlow()

    private val _repoUrls = MutableStateFlow<List<String>>(
        listOf(RojPluginIntegrity.OFFICIAL_PLUGIN_REPO_INDEX_URL),
    )
    val repoUrls: StateFlow<List<String>> = _repoUrls.asStateFlow()

    private val _activeThemePlugin = MutableStateFlow<RojInstalledPlugin?>(null)
    val activeThemePlugin: StateFlow<RojInstalledPlugin?> = _activeThemePlugin.asStateFlow()

    private val _activeStatsOverridePlugin = MutableStateFlow<RojInstalledPlugin?>(null)
    val activeStatsOverridePlugin: StateFlow<RojInstalledPlugin?> = _activeStatsOverridePlugin.asStateFlow()

    private val _activeUiContributions =
        MutableStateFlow<Map<RojUiSlot, List<Pair<RojInstalledPlugin, RojPluginUiContribution>>>>(emptyMap())
    val activeUiContributions: StateFlow<Map<RojUiSlot, List<Pair<RojInstalledPlugin, RojPluginUiContribution>>>> =
        _activeUiContributions.asStateFlow()

    private val _lastSyncError = MutableStateFlow<String?>(null)
    val lastSyncError: StateFlow<String?> = _lastSyncError.asStateFlow()

    fun init(context: Context) {
        val dir = File(context.applicationContext.filesDir, PLUGINS_DIR_NAME)
        if (!initialized || rootDir?.absolutePath != dir.absolutePath) {
            initWithDirectory(dir)
        }
        rescanExternalApkPlugins(context.applicationContext)
    }

    /**
     * Pure-JVM testable initialization using any sandbox directory.
     */
    fun initWithDirectory(baseDir: File) {
        synchronized(this) {
            baseDir.mkdirs()
            rootDir = baseDir
            loadReposLocked(baseDir)
            loadInstalledFromDiskLocked(baseDir)
            initialized = true
        }
    }

    /**
     * Resets in-memory state (primarily for unit tests).
     */
    fun resetForTests() {
        synchronized(this) {
            rootDir = null
            initialized = false
            _installedPlugins.value = emptyList()
            _remoteCatalog.value = emptyList()
            _repoUrls.value = listOf(RojPluginIntegrity.OFFICIAL_PLUGIN_REPO_INDEX_URL)
            _activeThemePlugin.value = null
            _activeStatsOverridePlugin.value = null
            _activeUiContributions.value = emptyMap()
            _lastSyncError.value = null
        }
    }

    private fun loadReposLocked(baseDir: File) {
        val f = File(baseDir, REPOS_FILE_NAME)
        val loaded = if (f.exists()) {
            RojJsonCodec.parseArray(runCatching { f.readText() }.getOrDefault(""))
                ?.mapNotNull { it?.toString()?.trim()?.takeIf { u -> u.startsWith("http") } }
                .orEmpty()
        } else {
            emptyList()
        }
        val merged = LinkedHashSet<String>()
        merged.add(RojPluginIntegrity.OFFICIAL_PLUGIN_REPO_INDEX_URL)
        merged.addAll(loaded)
        _repoUrls.value = merged.toList()
    }

    private fun saveReposLocked(baseDir: File, urls: List<String>) {
        val f = File(baseDir, REPOS_FILE_NAME)
        runCatching { f.writeText(RojJsonCodec.encode(urls)) }
        _repoUrls.value = urls
    }

    fun addRepoUrl(url: String): Boolean {
        val clean = url.trim()
        if (!clean.startsWith("https://") && !clean.startsWith("http://")) return false
        synchronized(this) {
            val base = rootDir ?: return false
            val next = (_repoUrls.value + clean).distinct()
            saveReposLocked(base, next)
            return true
        }
    }

    fun removeRepoUrl(url: String): Boolean {
        if (url == RojPluginIntegrity.OFFICIAL_PLUGIN_REPO_INDEX_URL) return false
        synchronized(this) {
            val base = rootDir ?: return false
            val next = _repoUrls.value.filterNot { it == url }
            saveReposLocked(base, next)
            return true
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun loadInstalledFromDiskLocked(baseDir: File) {
        val regFile = File(baseDir, REGISTRY_FILE_NAME)
        val metaById = LinkedHashMap<String, Map<String, Any?>>()
        if (regFile.exists()) {
            val arr = RojJsonCodec.parseArray(runCatching { regFile.readText() }.getOrDefault(""))
            arr?.forEach { item ->
                val m = item as? Map<String, Any?> ?: return@forEach
                val id = m["id"]?.toString()?.trim().orEmpty()
                if (id.isNotBlank()) metaById[id] = m
            }
        }

        val loaded = mutableListOf<RojInstalledPlugin>()
        val subDirs = baseDir.listFiles { f -> f.isDirectory }?.sortedBy { it.name }.orEmpty()
        for (dir in subDirs) {
            val manifestFile = File(dir, "plugin.json")
            if (!manifestFile.exists()) continue
            val rawManifest = runCatching { manifestFile.readText() }.getOrNull() ?: continue
            val manifest = RojPluginManifest.fromJsonString(rawManifest) ?: continue
            val meta = metaById[manifest.id]
            val enabled = (meta?.get("enabled") as? Boolean) ?: true
            val order = (meta?.get("order") as? Number)?.toInt() ?: loaded.size
            val installedAt = (meta?.get("installedAt") as? Number)?.toLong() ?: dir.lastModified()
            val sourceRepo = meta?.get("sourceRepoUrl")?.toString().orEmpty()
            val prefs = loadPluginSettingsLocked(dir, manifest)

            loaded.add(
                RojInstalledPlugin(
                    manifest = manifest,
                    enabled = enabled,
                    order = order,
                    installedAt = installedAt,
                    installDirPath = dir.absolutePath,
                    sourceRepoUrl = sourceRepo,
                    settings = prefs,
                ),
            )
        }

        publishInstalledLocked(loaded.sortedBy { it.order })
    }

    private fun loadPluginSettingsLocked(pluginDir: File, manifest: RojPluginManifest): Map<String, String> {
        val defaults = LinkedHashMap(manifest.defaultSettings())
        val prefsFile = File(pluginDir, PREFS_FILE_NAME)
        if (prefsFile.exists()) {
            val map = RojJsonCodec.parseObject(runCatching { prefsFile.readText() }.getOrDefault(""))
            map?.forEach { (k, v) ->
                if (v != null) defaults[k] = v.toString()
            }
        }
        return defaults
    }

    private fun saveRegistryLocked(list: List<RojInstalledPlugin>) {
        val base = rootDir ?: return
        val serialized = list.mapIndexed { idx, p ->
            mapOf(
                "id" to p.id,
                "enabled" to p.enabled,
                "order" to idx,
                "installedAt" to p.installedAt,
                "sourceRepoUrl" to p.sourceRepoUrl,
                "type" to p.manifest.type.name,
                "externalPackageName" to (p.externalPackageName ?: ""),
            )
        }
        runCatching {
            File(base, REGISTRY_FILE_NAME).writeText(RojJsonCodec.encode(serialized))
        }
    }

    private fun publishInstalledLocked(list: List<RojInstalledPlugin>) {
        val normalized = list.sortedBy { it.order }.mapIndexed { idx, p -> p.copy(order = idx) }
        _installedPlugins.value = normalized

        // Resolve active theme plugin (highest-priority enabled plugin providing a themeSpec)
        _activeThemePlugin.value = normalized.firstOrNull { it.enabled && it.manifest.themeSpec != null }

        // Resolve active stats override plugin (highest-priority enabled plugin with STATS_OVERRIDE)
        _activeStatsOverridePlugin.value = normalized.firstOrNull {
            it.enabled && it.manifest.capabilities.contains(RojPluginCapability.STATS_OVERRIDE)
        }

        // Resolve active UI slot contributions across all enabled plugins
        val slotMap = LinkedHashMap<RojUiSlot, MutableList<Pair<RojInstalledPlugin, RojPluginUiContribution>>>()
        for (plugin in normalized) {
            if (!plugin.enabled) continue
            for (contrib in plugin.manifest.uiContributions) {
                slotMap.getOrPut(contrib.slot) { mutableListOf() }.add(plugin to contrib)
            }
        }
        slotMap.values.forEach { items -> items.sortBy { it.second.order } }
        _activeUiContributions.value = slotMap
    }

    /**
     * Pure-JVM core installer for `.rojplugin` ZIP packages.
     * Validates SHA-256, prevents Zip-Slip path traversal, validates `plugin.json` &
     * `minHostVersionCode`, preserves existing user settings on update, and hot-activates.
     */
    fun installFromZipBytes(
        zipBytes: ByteArray,
        expectedSha256: String = "",
        sourceRepoUrl: String = "",
        hostVersionCode: Int = RojPluginIntegrity.CURRENT_HOST_VERSION_CODE,
    ): InstallResult {
        val base = rootDir
            ?: return InstallResult(false, errorMessage = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("نظام الإضافات غير مهيّأ بعد.")))

        if (zipBytes.isEmpty()) {
            return InstallResult(false, errorMessage = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حزمة الإضافة فارغة.")))
        }
        if (!RojPluginIntegrity.verifySha256(zipBytes, expectedSha256)) {
            return InstallResult(false, errorMessage = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فشل التحقق الأمني (SHA-256) لحزمة الإضافة.")))
        }

        val extractedFiles = LinkedHashMap<String, ByteArray>()
        val zipRead = runCatching {
            ZipInputStream(BufferedInputStream(ByteArrayInputStream(zipBytes))).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val name = entry.name.replace('\\', '/').trimStart('/')
                    if (name.isBlank() || name.contains("..")) {
                        error((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("مسار غير آمن داخل حزمة الإضافة:") + " " + "$name"))
                    }
                    if (!entry.isDirectory) {
                        extractedFiles[name] = zis.readBytes()
                    }
                    zis.closeEntry()
                }
            }
        }
        if (zipRead.isFailure) {
            return InstallResult(
                false,
                errorMessage = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حزمة الإضافة تالفة أو غير صالحة:") + " " + "${zipRead.exceptionOrNull()?.message}"),
            )
        }

        val manifestBytes = extractedFiles["plugin.json"]
            ?: return InstallResult(false, errorMessage = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ملف التعريف plugin.json مفقود داخل الحزمة.")))
        val manifest = RojPluginManifest.fromJsonString(String(manifestBytes, StandardCharsets.UTF_8))
            ?: return InstallResult(false, errorMessage = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعذّر قراءة ملف التعريف plugin.json.")))

        if (!RojPluginIntegrity.isHostCompatible(manifest.minHostVersionCode, hostVersionCode)) {
            return InstallResult(
                false,
                errorMessage = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("هذه الإضافة تتطلب إصداراً أحدث من التطبيق (رمز الإصدار") + " " + "${manifest.minHostVersionCode}" + "+)."),
            )
        }

        val safeDirName = manifest.id.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val pluginDir = File(base, safeDirName)
        val tmpDir = File(base, ".tmp_${safeDirName}_${System.currentTimeMillis()}")

        return synchronized(this) {
            val writeResult = runCatching {
                tmpDir.mkdirs()
                for ((relPath, data) in extractedFiles) {
                    val out = File(tmpDir, relPath)
                    val canonicalRoot = tmpDir.canonicalPath + File.separator
                    if (!out.canonicalPath.startsWith(canonicalRoot)) {
                        error("Zip-Slip blocked: $relPath")
                    }
                    out.parentFile?.mkdirs()
                    out.writeBytes(data)
                }
                // Preserve existing per-plugin prefs.json across updates
                val oldPrefs = File(pluginDir, PREFS_FILE_NAME)
                if (oldPrefs.exists()) {
                    oldPrefs.copyTo(File(tmpDir, PREFS_FILE_NAME), overwrite = true)
                }
                if (pluginDir.exists()) pluginDir.deleteRecursively()
                if (!tmpDir.renameTo(pluginDir)) {
                    tmpDir.copyRecursively(pluginDir, overwrite = true)
                    tmpDir.deleteRecursively()
                }
            }

            if (writeResult.isFailure) {
                tmpDir.deleteRecursively()
                return@synchronized InstallResult(
                    false,
                    errorMessage = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فشل حفظ ملفات الإضافة:") + " " + "${writeResult.exceptionOrNull()?.message}"),
                )
            }

            val existing = _installedPlugins.value.firstOrNull { it.id == manifest.id }
            val mergedSettings = loadPluginSettingsLocked(pluginDir, manifest)
            val installed = RojInstalledPlugin(
                manifest = manifest,
                enabled = existing?.enabled ?: true,
                order = existing?.order ?: _installedPlugins.value.size,
                installedAt = System.currentTimeMillis(),
                installDirPath = pluginDir.absolutePath,
                sourceRepoUrl = sourceRepoUrl.ifBlank { existing?.sourceRepoUrl.orEmpty() },
                settings = mergedSettings,
            )

            val updatedList = _installedPlugins.value.filterNot { it.id == manifest.id } + installed
            publishInstalledLocked(updatedList)
            saveRegistryLocked(_installedPlugins.value)

            InstallResult(
                success = true,
                plugin = installed,
                requiresRestart = manifest.requiresRestart,
            )
        }
    }

    suspend fun refreshRemoteCatalog(): Result<List<RojRemotePluginEntry>> = withContext(Dispatchers.IO) {
        val urls = _repoUrls.value
        val collected = LinkedHashMap<String, RojRemotePluginEntry>()
        var lastError: String? = null

        for (url in urls) {
            val fetched = runCatching { fetchText(url) }
            val body = fetched.getOrNull()
            if (body == null) {
                lastError = rojLabel("تعذّر الاتصال بالمستودع") + ": ${fetched.exceptionOrNull()?.message ?: "خطأ شبكة"}"
                continue
            }
            val parsed = RojPluginRepoIndex.fromJsonString(body, sourceUrl = url)
            if (parsed == null) {
                lastError = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تنسيق فهرس المستودع غير صالح."))
                continue
            }
            for (entry in parsed.plugins) {
                val prev = collected[entry.id]
                if (prev == null || entry.versionCode > prev.versionCode) {
                    collected[entry.id] = entry
                }
            }
        }

        val list = collected.values.toList()
        _remoteCatalog.value = list
        _lastSyncError.value = if (list.isEmpty()) lastError else null
        if (list.isEmpty() && lastError != null) {
            Result.failure(IllegalStateException(lastError))
        } else {
            Result.success(list)
        }
    }

    suspend fun installFromRemote(context: Context, entry: RojRemotePluginEntry): InstallResult =
        withContext(Dispatchers.IO) {
            init(context)
            val bytes = runCatching { fetchBytes(entry.downloadUrl) }
                .getOrElse {
                    return@withContext InstallResult(
                        false,
                        errorMessage = rojLabel("فشل تنزيل الإضافة") + ": ${it.message ?: "تحقق من الاتصال"}",
                    )
                }
            installFromZipBytes(
                zipBytes = bytes,
                expectedSha256 = entry.sha256,
                sourceRepoUrl = entry.sourceRepoUrl,
            )
        }

    fun setPluginEnabled(pluginId: String, enabled: Boolean) {
        synchronized(this) {
            val next = _installedPlugins.value.map {
                if (it.id == pluginId) it.copy(enabled = enabled) else it
            }
            publishInstalledLocked(next)
            saveRegistryLocked(_installedPlugins.value)
        }
    }

    fun movePluginOrder(pluginId: String, delta: Int) {
        synchronized(this) {
            val current = _installedPlugins.value.toMutableList()
            val idx = current.indexOfFirst { it.id == pluginId }
            if (idx == -1) return
            val target = (idx + delta).coerceIn(0, current.lastIndex)
            if (target == idx) return
            val item = current.removeAt(idx)
            current.add(target, item)
            val reordered = current.mapIndexed { i, p -> p.copy(order = i) }
            publishInstalledLocked(reordered)
            saveRegistryLocked(_installedPlugins.value)
        }
    }

    fun readPluginDataFile(pluginId: String, fileName: String = "data.json"): String? {
        val target = _installedPlugins.value.firstOrNull { it.id == pluginId } ?: return null
        val dir = target.installDirPath?.let { File(it) }
            ?: rootDir?.let { File(it, "ext_${pluginId.replace(Regex("[^a-zA-Z0-9._-]"), "_")}") }
            ?: return null
        val f = File(dir, fileName)
        return if (f.exists()) runCatching { f.readText(StandardCharsets.UTF_8) }.getOrNull() else null
    }

    fun writePluginDataFile(pluginId: String, content: String, fileName: String = "data.json"): Boolean {
        val target = _installedPlugins.value.firstOrNull { it.id == pluginId } ?: return false
        val dir = target.installDirPath?.let { File(it) }
            ?: rootDir?.let { File(it, "ext_${pluginId.replace(Regex("[^a-zA-Z0-9._-]"), "_")}") }
            ?: return false
        return runCatching {
            dir.mkdirs()
            File(dir, fileName).writeText(content, StandardCharsets.UTF_8)
            true
        }.getOrDefault(false)
    }

    fun updatePluginSettingsBatch(pluginId: String, updates: Map<String, String>) {
        synchronized(this) {
            val target = _installedPlugins.value.firstOrNull { it.id == pluginId } ?: return
            val updatedSettings = LinkedHashMap(target.settings).apply { putAll(updates) }
            val prefsDir = target.installDirPath?.let { File(it) }
                ?: rootDir?.let { File(it, "ext_${pluginId.replace(Regex("[^a-zA-Z0-9._-]"), "_")}") }
            if (prefsDir != null) {
                prefsDir.mkdirs()
                runCatching {
                    File(prefsDir, PREFS_FILE_NAME).writeText(RojJsonCodec.encode(updatedSettings))
                }
            }
            val next = _installedPlugins.value.map {
                if (it.id == pluginId) it.copy(settings = updatedSettings) else it
            }
            publishInstalledLocked(next)
        }
    }

    fun updatePluginSetting(pluginId: String, key: String, value: String) {
        synchronized(this) {
            val target = _installedPlugins.value.firstOrNull { it.id == pluginId } ?: return
            val updatedSettings = LinkedHashMap(target.settings).apply { put(key, value) }
            val prefsDir = target.installDirPath?.let { File(it) }
                ?: rootDir?.let { File(it, "ext_${pluginId.replace(Regex("[^a-zA-Z0-9._-]"), "_")}") }
            if (prefsDir != null) {
                prefsDir.mkdirs()
                runCatching {
                    File(prefsDir, PREFS_FILE_NAME).writeText(RojJsonCodec.encode(updatedSettings))
                }
            }
            val next = _installedPlugins.value.map {
                if (it.id == pluginId) it.copy(settings = updatedSettings) else it
            }
            publishInstalledLocked(next)
        }
    }

    fun uninstallPlugin(context: Context?, pluginId: String): Boolean {
        val target = _installedPlugins.value.firstOrNull { it.id == pluginId } ?: return false
        if (target.manifest.type == RojPluginType.EXTERNAL_APK && !target.externalPackageName.isNullOrBlank()) {
            if (context != null) {
                val intent = Intent(Intent.ACTION_DELETE).apply {
                    data = Uri.parse("package:${target.externalPackageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { context.startActivity(intent) }
            }
            return true
        }
        synchronized(this) {
            target.installDirPath?.let { path ->
                runCatching { File(path).deleteRecursively() }
            }
            val next = _installedPlugins.value.filterNot { it.id == pluginId }
            publishInstalledLocked(next)
            saveRegistryLocked(_installedPlugins.value)
            return true
        }
    }

    /**
     * Discovers standalone External APK plugins installed on the device via Android PackageManager
     * metadata (`roj.plugin.manifest` or `roj.plugin.id` + `roj.plugin.name`).
     */
    @Suppress("DEPRECATION")
    fun rescanExternalApkPlugins(context: Context) {
        val pm = context.packageManager ?: return
        val packages = runCatching {
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
        }.getOrDefault(emptyList())

        val discovered = mutableListOf<RojInstalledPlugin>()
        val existingById = _installedPlugins.value.associateBy { it.id }

        for (appInfo in packages) {
            val meta = appInfo.metaData ?: continue
            val manifestJson = meta.getString(META_MANIFEST_JSON)
            val parsedManifest = if (!manifestJson.isNullOrBlank()) {
                RojPluginManifest.fromJsonString(manifestJson)?.copy(type = RojPluginType.EXTERNAL_APK)
            } else {
                val extId = meta.getString(META_PLUGIN_ID)?.trim()
                val extName = meta.getString(META_PLUGIN_NAME)?.trim()
                if (!extId.isNullOrBlank() && !extName.isNullOrBlank()) {
                    RojPluginManifest(
                        id = extId,
                        name = extName,
                        version = meta.getString(META_PLUGIN_VERSION)?.ifBlank { "1.0.0" } ?: "1.0.0",
                        versionCode = 1,
                        description = meta.getString(META_PLUGIN_DESC).orEmpty(),
                        category = RojPluginCategory.parse(meta.getString(META_PLUGIN_CATEGORY)),
                        type = RojPluginType.EXTERNAL_APK,
                        iconEmoji = "📦",
                        capabilities = listOf(RojPluginCapability.EXTERNAL_ACTIVITY),
                        externalLaunchActivity = meta.getString(META_LAUNCH_ACTIVITY),
                    )
                } else {
                    null
                }
            } ?: continue

            val prev = existingById[parsedManifest.id]
            val extPrefsDir = rootDir?.let {
                File(it, "ext_${parsedManifest.id.replace(Regex("[^a-zA-Z0-9._-]"), "_")}")
            }
            val settings = if (extPrefsDir != null) {
                loadPluginSettingsLocked(extPrefsDir, parsedManifest)
            } else {
                parsedManifest.defaultSettings()
            }

            discovered.add(
                RojInstalledPlugin(
                    manifest = parsedManifest,
                    enabled = prev?.enabled ?: true,
                    order = prev?.order ?: (1000 + discovered.size),
                    installedAt = prev?.installedAt ?: System.currentTimeMillis(),
                    externalPackageName = appInfo.packageName,
                    settings = settings,
                ),
            )
        }

        synchronized(this) {
            val internalOnly = _installedPlugins.value.filter { it.manifest.type == RojPluginType.INTERNAL_PACKAGE }
            val merged = internalOnly + discovered
            publishInstalledLocked(merged)
            saveRegistryLocked(_installedPlugins.value)
        }
    }

    /**
     * Launches an External APK plugin's declared activity (or default launcher activity).
     */
    fun launchExternalPlugin(context: Context, plugin: RojInstalledPlugin): Boolean {
        val pkg = plugin.externalPackageName ?: return false
        val activity = plugin.manifest.externalLaunchActivity
        val intent = if (!activity.isNullOrBlank()) {
            Intent().apply {
                setClassName(pkg, activity)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } ?: return false
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /**
     * Optional sandboxed DEX loader hook for future code-bearing `.rojplugin` extensions
     * containing a `classes.dex` + `dexEntryClass` in `plugin.json`.
     */
    fun loadOptionalDexEntryClass(context: Context, pluginId: String): Class<*>? {
        val plugin = _installedPlugins.value.firstOrNull { it.id == pluginId && it.enabled } ?: return null
        val entryClass = plugin.manifest.dexEntryClass ?: return null
        val dir = plugin.installDirPath?.let { File(it) } ?: return null
        val dexFile = File(dir, "classes.dex")
        if (!dexFile.exists()) return null
        val optDir = File(context.codeCacheDir, "roj_plugin_dex/$pluginId").apply { mkdirs() }
        return runCatching {
            val loader = DexClassLoader(
                dexFile.absolutePath,
                optDir.absolutePath,
                null,
                context.classLoader,
            )
            loader.loadClass(entryClass)
        }.getOrNull()
    }

    private fun fetchText(urlStr: String): String =
        String(fetchBytes(urlStr), StandardCharsets.UTF_8)

    private fun fetchBytes(urlStr: String): ByteArray {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 25_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json, application/octet-stream, */*")
            setRequestProperty("User-Agent", "Mihon-with-ROJ/10.0.0")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                error("HTTP $code")
            }
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }
}
