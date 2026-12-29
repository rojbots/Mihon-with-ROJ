// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import kotlin.math.roundToInt

/**
 * Schema-driven input normalization mode for hot-swappable neural inpainters.
 */
enum class RojInputNorm(val id: String) {
    ZERO_ONE("ZERO_ONE"),
    MINUS_ONE_ONE("MINUS_ONE_ONE"),
    ZERO_255("ZERO_255"),
    ;

    fun normalizeChannel(byteVal: Int): Float {
        val v = byteVal.coerceIn(0, 255)
        return when (this) {
            ZERO_ONE -> v / 255f
            MINUS_ONE_ONE -> (v / 127.5f) - 1f
            ZERO_255 -> v.toFloat()
        }
    }

    companion object {
        fun fromId(id: String?): RojInputNorm =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: ZERO_ONE
    }
}

/**
 * Schema-driven output scale mode for hot-swappable neural inpainters.
 */
enum class RojOutputScale(val id: String) {
    ZERO_255("ZERO_255"),
    ZERO_ONE("ZERO_ONE"),
    MINUS_ONE_ONE("MINUS_ONE_ONE"),
    ;

    fun denormalizeToByte(raw: Float): Int {
        val scaled = when (this) {
            ZERO_255 -> raw
            ZERO_ONE -> raw * 255f
            MINUS_ONE_ONE -> (raw + 1f) * 127.5f
        }
        return scaled.roundToInt().coerceIn(0, 255)
    }

    companion object {
        fun fromId(id: String?): RojOutputScale =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: ZERO_255
    }
}

/**
 * Dynamic tensor specification for the neural inpainter.
 * Allows future inpainter models (LaMa v2, MI-GAN, custom fine-tunes) to be hot-swapped
 * via `ai-pack-manifest.json` with zero APK code changes or compatibility conflicts.
 */
data class RojInpainterSpec(
    val modelFileName: String = "lama_fp32.onnx",
    val engine: String = "onnx",
    val inputSize: Int = 512,
    val imageInputName: String = "image",
    val maskInputName: String = "mask",
    val outputName: String = "output",
    val inputNormalization: RojInputNorm = RojInputNorm.ZERO_ONE,
    val outputScale: RojOutputScale = RojOutputScale.ZERO_255,
    val invertMask: Boolean = false,
    val maskThreshold: Float = 0.5f,
    val blendFeatherPx: Int = 0,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("modelFileName", modelFileName)
        put("engine", engine)
        put("inputSize", inputSize)
        put("imageInputName", imageInputName)
        put("maskInputName", maskInputName)
        put("outputName", outputName)
        put("inputNormalization", inputNormalization.id)
        put("outputScale", outputScale.id)
        put("invertMask", invertMask)
        put("maskThreshold", maskThreshold.toDouble())
        put("blendFeatherPx", blendFeatherPx)
    }

    companion object {
        val DEFAULT_LAMA = RojInpainterSpec()

        fun fromJson(o: JSONObject?): RojInpainterSpec {
            if (o == null) return DEFAULT_LAMA
            return RojInpainterSpec(
                modelFileName = o.optString("modelFileName", "lama_fp32.onnx").ifBlank { "lama_fp32.onnx" },
                engine = o.optString("engine", "onnx").ifBlank { "onnx" },
                inputSize = o.optInt("inputSize", 512).coerceIn(128, 2048),
                imageInputName = o.optString("imageInputName", "image").ifBlank { "image" },
                maskInputName = o.optString("maskInputName", "mask").ifBlank { "mask" },
                outputName = o.optString("outputName", "output").ifBlank { "output" },
                inputNormalization = RojInputNorm.fromId(o.optString("inputNormalization", "ZERO_ONE")),
                outputScale = RojOutputScale.fromId(o.optString("outputScale", "ZERO_255")),
                invertMask = o.optBoolean("invertMask", false),
                maskThreshold = o.optDouble("maskThreshold", 0.5).toFloat().coerceIn(0.05f, 0.95f),
                blendFeatherPx = o.optInt("blendFeatherPx", 0).coerceIn(0, 16),
            )
        }
    }
}

data class RojAiPackFileEntry(
    val role: String,
    val fileName: String,
    val url: String,
    val sizeBytes: Long,
    val sha256: String,
    val required: Boolean,
    val label: String,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("role", role)
        put("fileName", fileName)
        put("url", url)
        put("sizeBytes", sizeBytes)
        put("sha256", sha256)
        put("required", required)
        put("label", label)
    }

    companion object {
        fun fromJson(o: JSONObject): RojAiPackFileEntry = RojAiPackFileEntry(
            role = o.optString("role", ""),
            fileName = o.optString("fileName", ""),
            url = o.optString("url", ""),
            sizeBytes = o.optLong("sizeBytes", 0L).coerceAtLeast(0L),
            sha256 = o.optString("sha256", "").trim().lowercase(),
            required = o.optBoolean("required", true),
            label = o.optString("label", o.optString("fileName", "")),
        )
    }
}

/**
 * Full remote/local manifest for ROJ External AI & Inpainter Pack.
 */
data class RojAiPackManifest(
    val schemaVersion: Int = 1,
    val packVersion: String = "1.0.0",
    val packVersionCode: Int = 100,
    val minHostVersionCode: Int = 1500,
    val updatedAt: String = "",
    val changelog: String = "",
    val inpainterSpec: RojInpainterSpec = RojInpainterSpec.DEFAULT_LAMA,
    val files: List<RojAiPackFileEntry> = emptyList(),
) {
    val totalBytes: Long
        get() = files.sumOf { it.sizeBytes }

    fun isCompatibleWithHost(hostVersionCode: Int): Boolean =
        hostVersionCode >= minHostVersionCode

    fun fileForRole(role: String): RojAiPackFileEntry? =
        files.firstOrNull { it.role.equals(role, ignoreCase = true) }

    fun toJson(): JSONObject = JSONObject().apply {
        put("schemaVersion", schemaVersion)
        put("packVersion", packVersion)
        put("packVersionCode", packVersionCode)
        put("minHostVersionCode", minHostVersionCode)
        put("updatedAt", updatedAt)
        put("changelog", changelog)
        put("inpainterSpec", inpainterSpec.toJson())
        val arr = JSONArray()
        files.forEach { arr.put(it.toJson()) }
        put("files", arr)
    }

    companion object {
        const val DEFAULT_MANIFEST_URL =
            "https://rojbots.github.io/roj-mihon-plugins/ai-pack-manifest.json"

        fun parse(rawJson: String): RojAiPackManifest {
            val root = JSONObject(rawJson)
            val filesArr = root.optJSONArray("files") ?: JSONArray()
            val files = buildList {
                for (i in 0 until filesArr.length()) {
                    val obj = filesArr.optJSONObject(i) ?: continue
                    val entry = RojAiPackFileEntry.fromJson(obj)
                    if (entry.fileName.isNotBlank() && entry.url.isNotBlank()) {
                        add(entry)
                    }
                }
            }
            return RojAiPackManifest(
                schemaVersion = root.optInt("schemaVersion", 1),
                packVersion = root.optString("packVersion", "1.0.0"),
                packVersionCode = root.optInt("packVersionCode", 100),
                minHostVersionCode = root.optInt("minHostVersionCode", 1500),
                updatedAt = root.optString("updatedAt", ""),
                changelog = root.optString("changelog", ""),
                inpainterSpec = RojInpainterSpec.fromJson(root.optJSONObject("inpainterSpec")),
                files = files,
            )
        }

        /**
         * Pure-JVM SHA-256 verifier. Returns true if [expectedHex] is blank (optional checksum)
         * or matches the file's SHA-256 digest case-insensitively.
         */
        fun verifyFileSha256(file: File, expectedHex: String): Boolean {
            val expected = expectedHex.trim().lowercase()
            if (expected.isEmpty()) return file.exists() && file.length() > 0L
            if (!file.exists()) return false
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(65536)
            FileInputStream(file).use { fis ->
                while (true) {
                    val n = fis.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            val actual = md.digest().joinToString("") { "%02x".format(it) }
            return actual == expected
        }
    }
}
