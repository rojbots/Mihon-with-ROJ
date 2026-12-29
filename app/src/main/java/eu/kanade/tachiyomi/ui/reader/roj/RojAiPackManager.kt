// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.content.Context
import eu.kanade.tachiyomi.ui.reader.roj.plugin.RojPluginIntegrity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

enum class RojAiPackStatus {
    NOT_INSTALLED,
    CHECKING,
    DOWNLOADING,
    INSTALLED,
    UPDATE_AVAILABLE,
    ERROR,
}

data class RojAiPackUiState(
    val status: RojAiPackStatus = RojAiPackStatus.NOT_INSTALLED,
    val installedVersion: String? = null,
    val installedVersionCode: Int = 0,
    val latestVersion: String? = null,
    val latestVersionCode: Int = 0,
    val latestChangelog: String = "",
    val installedBytes: Long = 0L,
    val latestTotalBytes: Long = 0L,
    val hasBackupForRollback: Boolean = false,
    val downloadProgress: Float = 0f,
    val currentFileLabel: String = "",
    val downloadedBytes: Long = 0L,
    val totalBytesToDownload: Long = 0L,
    val errorMessage: String? = null,
)

/**
 * ROJ Studio v15.0.0 — External Hot-Swappable AI & Inpainter Pack Manager.
 *
 * - Keeps base APK ultra-lightweight (~70–100 MB instead of 425 MB).
 * - Downloads neural models (LaMa Inpainter, Comic Text Detector, PaddleOCR v4) on demand
 *   with HTTP Range resume, SHA-256 verification, atomic staging -> active swap, and instant
 *   rollback to previous working pack if needed.
 * - Reads `inpainterSpec` dynamically from `manifest.json` so future inpainter upgrades
 *   work seamlessly without updating the host APK.
 */
object RojAiPackManager {

    private const val ROOT_DIR_NAME = "roj_ai_pack"
    private const val ACTIVE_DIR_NAME = "active"
    private const val STAGING_DIR_NAME = "staging"
    private const val BACKUP_DIR_NAME = "backup"
    private const val MANIFEST_FILE_NAME = "manifest.json"

    private val _uiState = MutableStateFlow(RojAiPackUiState())
    val uiState: StateFlow<RojAiPackUiState> = _uiState.asStateFlow()

    private val cancelFlag = AtomicBoolean(false)

    @Volatile
    private var cachedManifest: RojAiPackManifest? = null

    @Volatile
    private var latestRemoteManifest: RojAiPackManifest? = null

    private fun rootDir(context: Context): File =
        File(context.applicationContext.filesDir, ROOT_DIR_NAME).apply { if (!exists()) mkdirs() }

    private fun activeDir(context: Context): File = File(rootDir(context), ACTIVE_DIR_NAME)
    private fun stagingDir(context: Context): File = File(rootDir(context), STAGING_DIR_NAME)
    private fun backupDir(context: Context): File = File(rootDir(context), BACKUP_DIR_NAME)

    fun refreshLocalState(context: Context) {
        val active = activeDir(context)
        val backup = backupDir(context)
        val hasBackup = File(backup, MANIFEST_FILE_NAME).exists()
        val localManifest = readActiveManifest(context)
        cachedManifest = localManifest

        val installedBytes = if (active.exists()) {
            active.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        } else {
            0L
        }

        val remote = latestRemoteManifest
        val hasAllRequired = localManifest != null && localManifest.files
            .filter { it.required }
            .all { entry ->
                val f = File(active, entry.fileName)
                f.exists() && f.length() > 0L
            }

        val newStatus = when {
            hasAllRequired && remote != null && remote.packVersionCode > localManifest.packVersionCode ->
                RojAiPackStatus.UPDATE_AVAILABLE
            hasAllRequired -> RojAiPackStatus.INSTALLED
            else -> RojAiPackStatus.NOT_INSTALLED
        }

        _uiState.value = _uiState.value.copy(
            status = newStatus,
            installedVersion = if (hasAllRequired) localManifest.packVersion else null,
            installedVersionCode = if (hasAllRequired) localManifest.packVersionCode else 0,
            latestVersion = remote?.packVersion ?: _uiState.value.latestVersion,
            latestVersionCode = remote?.packVersionCode ?: _uiState.value.latestVersionCode,
            latestChangelog = remote?.changelog ?: _uiState.value.latestChangelog,
            installedBytes = installedBytes,
            latestTotalBytes = remote?.totalBytes ?: _uiState.value.latestTotalBytes,
            hasBackupForRollback = hasBackup,
            errorMessage = null,
        )
    }

    fun readActiveManifest(context: Context): RojAiPackManifest? {
        val f = File(activeDir(context), MANIFEST_FILE_NAME)
        if (!f.exists()) return null
        return runCatching { RojAiPackManifest.parse(f.readText(Charsets.UTF_8)) }.getOrNull()
    }

    fun activeInpainterSpec(context: Context): RojInpainterSpec {
        val m = cachedManifest ?: readActiveManifest(context)?.also { cachedManifest = it }
        return m?.inpainterSpec ?: RojInpainterSpec.DEFAULT_LAMA
    }

    /**
     * Resolves a neural model file by [role] (`inpainter`, `detector`, `ocr_rec`, `ocr_dict`),
     * preferring the active external AI pack directory and falling back to legacy `roj_models/`.
     */
    fun resolveModelFile(context: Context, role: String, fallbackFileName: String): File? {
        val active = activeDir(context)
        val manifest = cachedManifest ?: readActiveManifest(context)?.also { cachedManifest = it }
        val manifestName = manifest?.fileForRole(role)?.fileName
        if (!manifestName.isNullOrBlank()) {
            val fromManifest = File(active, manifestName)
            if (fromManifest.exists() && fromManifest.length() > 0L) return fromManifest
        }
        val directActive = File(active, fallbackFileName)
        if (directActive.exists() && directActive.length() > 0L) return directActive

        val legacy = File(File(context.applicationContext.filesDir, "roj_models"), fallbackFileName)
        if (legacy.exists() && legacy.length() > 0L) return legacy
        return null
    }

    fun cancelDownload() {
        cancelFlag.set(true)
    }

    suspend fun checkForUpdates(
        context: Context,
        manifestUrl: String = RojAiPackManifest.DEFAULT_MANIFEST_URL,
    ): Result<RojAiPackManifest> = withContext(Dispatchers.IO) {
        _uiState.value = _uiState.value.copy(status = RojAiPackStatus.CHECKING, errorMessage = null)
        runCatching {
            val conn = (URL(manifestUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mihon-with-ROJ/15.0.0")
            }
            val raw = try {
                val code = conn.responseCode
                if (code !in 200..299) error("HTTP $code")
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                conn.disconnect()
            }
            val manifest = RojAiPackManifest.parse(raw)
            if (!manifest.isCompatibleWithHost(RojPluginIntegrity.CURRENT_HOST_VERSION_CODE)) {
                error((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تتطلب الحزمة إصدار تطبيق أحدث (") + "${manifest.minHostVersionCode}" + ")"))
            }
            latestRemoteManifest = manifest
            refreshLocalState(context)
            manifest
        }.onFailure { err ->
            refreshLocalState(context)
            _uiState.value = _uiState.value.copy(
                status = RojAiPackStatus.ERROR,
                errorMessage = err.message ?: (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعذر التحقق من تحديثات الحزمة")),
            )
        }
    }

    suspend fun downloadAndInstallLatest(
        context: Context,
        manifestUrl: String = RojAiPackManifest.DEFAULT_MANIFEST_URL,
    ): Result<RojAiPackManifest> = withContext(Dispatchers.IO) {
        cancelFlag.set(false)
        val manifest = latestRemoteManifest ?: checkForUpdates(context, manifestUrl).getOrElse {
            return@withContext Result.failure(it)
        }

        val staging = stagingDir(context).apply { if (!exists()) mkdirs() }
        val totalExpected = manifest.totalBytes.coerceAtLeast(1L)
        var completedBytesBeforeCurrent = 0L

        _uiState.value = _uiState.value.copy(
            status = RojAiPackStatus.DOWNLOADING,
            downloadProgress = 0f,
            downloadedBytes = 0L,
            totalBytesToDownload = totalExpected,
            currentFileLabel = (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("جاري تحضير التحميل...")),
            errorMessage = null,
        )

        return@withContext runCatching {
            for (entry in manifest.files) {
                if (cancelFlag.get()) error((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم إيقاف التحميل")))
                val target = File(staging, entry.fileName)
                val part = File(staging, "${entry.fileName}.part")

                // Skip if already staged and verified
                if (target.exists() && target.length() > 0L &&
                    RojAiPackManifest.verifyFileSha256(target, entry.sha256)
                ) {
                    completedBytesBeforeCurrent += target.length()
                    continue
                }

                downloadWithResume(
                    urlStr = entry.url,
                    partFile = part,
                    label = entry.label,
                    completedPrefix = completedBytesBeforeCurrent,
                    totalPackBytes = totalExpected,
                )

                if (cancelFlag.get()) error((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تم إيقاف التحميل")))
                if (!RojAiPackManifest.verifyFileSha256(part, entry.sha256)) {
                    part.delete()
                    error((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فشل التحقق من سلامة الملف:") + " " + "${entry.fileName}"))
                }
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }
                completedBytesBeforeCurrent += target.length()
            }

            // Write manifest into staging
            File(staging, MANIFEST_FILE_NAME).writeText(manifest.toJson().toString(2), Charsets.UTF_8)

            // Atomic Swap: active -> backup, staging -> active
            val active = activeDir(context)
            val backup = backupDir(context)
            if (active.exists()) {
                if (backup.exists()) backup.deleteRecursively()
                if (!active.renameTo(backup)) {
                    active.copyRecursively(backup, overwrite = true)
                    active.deleteRecursively()
                }
            }
            if (!staging.renameTo(active)) {
                staging.copyRecursively(active, overwrite = true)
                staging.deleteRecursively()
            }

            cachedManifest = manifest
            reloadAllNeuralEngines()
            refreshLocalState(context)
            manifest
        }.onFailure { err ->
            refreshLocalState(context)
            _uiState.value = _uiState.value.copy(
                status = RojAiPackStatus.ERROR,
                errorMessage = err.message ?: (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فشل تحميل حزمة الذكاء")),
            )
        }
    }

    fun rollbackToPrevious(context: Context): Boolean {
        val active = activeDir(context)
        val backup = backupDir(context)
        if (!File(backup, MANIFEST_FILE_NAME).exists()) return false
        return runCatching {
            val tempOld = File(rootDir(context), "rollback_old_${System.currentTimeMillis()}")
            if (active.exists()) active.renameTo(tempOld)
            val moved = backup.renameTo(active)
            if (moved) {
                tempOld.deleteRecursively()
            } else if (tempOld.exists()) {
                tempOld.renameTo(active)
            }
            cachedManifest = null
            reloadAllNeuralEngines()
            refreshLocalState(context)
            moved
        }.getOrDefault(false)
    }

    fun deleteInstalledPack(context: Context) {
        runCatching {
            activeDir(context).deleteRecursively()
            stagingDir(context).deleteRecursively()
            backupDir(context).deleteRecursively()
            File(context.applicationContext.filesDir, "roj_models").deleteRecursively()
            cachedManifest = null
            reloadAllNeuralEngines()
            refreshLocalState(context)
        }
    }

    private fun reloadAllNeuralEngines() {
        runCatching { RojNeuralInpainter.reload() }
        runCatching { RojNeuralDetector.reload() }
        runCatching { RojComicOcrEnsemble.reload() }
    }

    private fun downloadWithResume(
        urlStr: String,
        partFile: File,
        label: String,
        completedPrefix: Long,
        totalPackBytes: Long,
    ) {
        val existingLen = if (partFile.exists()) partFile.length() else 0L
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mihon-with-ROJ/15.0.0")
            if (existingLen > 0L) {
                setRequestProperty("Range", "bytes=$existingLen-")
            }
        }

        try {
            val code = conn.responseCode
            val resumeAccepted = (code == HttpURLConnection.HTTP_PARTIAL && existingLen > 0L)
            if (code !in 200..299 && code != HttpURLConnection.HTTP_PARTIAL) {
                error((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("فشل تحميل") + " " + "$label" + " (HTTP " + "$code" + ")"))
            }

            var currentBytes = if (resumeAccepted) existingLen else 0L
            val buf = ByteArray(65536)
            var lastEmit = 0L

            conn.inputStream.use { input ->
                if (resumeAccepted) {
                    RandomAccessFile(partFile, "rw").use { raf ->
                        raf.seek(existingLen)
                        while (true) {
                            if (cancelFlag.get()) return
                            val n = input.read(buf)
                            if (n <= 0) break
                            raf.write(buf, 0, n)
                            currentBytes += n
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 180L) {
                                lastEmit = now
                                val done = completedPrefix + currentBytes
                                _uiState.value = _uiState.value.copy(
                                    currentFileLabel = label,
                                    downloadedBytes = done,
                                    totalBytesToDownload = maxOf(totalPackBytes, done),
                                    downloadProgress = (done.toFloat() / maxOf(totalPackBytes, done)).coerceIn(0f, 1f),
                                )
                            }
                        }
                    }
                } else {
                    FileOutputStream(partFile, false).use { out ->
                        while (true) {
                            if (cancelFlag.get()) return
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            currentBytes += n
                            val now = System.currentTimeMillis()
                            if (now - lastEmit >= 180L) {
                                lastEmit = now
                                val done = completedPrefix + currentBytes
                                _uiState.value = _uiState.value.copy(
                                    currentFileLabel = label,
                                    downloadedBytes = done,
                                    totalBytesToDownload = maxOf(totalPackBytes, done),
                                    downloadProgress = (done.toFloat() / maxOf(totalPackBytes, done)).coerceIn(0f, 1f),
                                )
                            }
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }
}
