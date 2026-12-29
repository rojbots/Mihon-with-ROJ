// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.content.Context
import app.harf.HarfApp
import app.harf.AiClient
import app.harf.AiProfileStore
import app.harf.ProviderConsent
import app.harf.translation.CancelToken
import app.harf.translation.Profiles
import app.harf.translation.TranslationRouter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

data class RojParsedTitle(
    val leadingMeta: String,
    val coreTitle: String,
    val trailingMeta: String,
)

data class RojMangaTranslatedInfo(
    val mangaId: Long,
    val translatedTitle: String = "",
    val translatedDescription: String = "",
    val translatedTags: Map<String, String> = emptyMap(),
    val customTitle: String = "",
    val customDescription: String = "",
    val showTranslated: Boolean = true,
    val preserveTitleBrackets: Boolean = true,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    fun effectiveTitle(original: String): String {
        if (customTitle.isNotBlank()) return customTitle
        return if (showTranslated && translatedTitle.isNotBlank()) translatedTitle else original
    }

    fun effectiveDescription(original: String?): String? {
        if (customDescription.isNotBlank()) return customDescription
        return if (showTranslated && translatedDescription.isNotBlank()) translatedDescription else original
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("mangaId", mangaId)
        put("title", translatedTitle)
        put("desc", translatedDescription)
        put("customTitle", customTitle)
        put("customDesc", customDescription)
        put("show", showTranslated)
        put("keepBrackets", preserveTitleBrackets)
        put("ts", updatedAt)
        val tagsObj = JSONObject()
        translatedTags.forEach { (k, v) -> tagsObj.put(k, v) }
        put("tags", tagsObj)
    }

    companion object {
        fun fromJson(o: JSONObject): RojMangaTranslatedInfo {
            val tagsObj = o.optJSONObject("tags")
            val tagsMap = LinkedHashMap<String, String>()
            if (tagsObj != null) {
                val keys = tagsObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = tagsObj.optString(k, "")
                    if (v.isNotBlank()) tagsMap[k] = v
                }
            }
            return RojMangaTranslatedInfo(
                mangaId = o.optLong("mangaId", -1L),
                translatedTitle = o.optString("title", ""),
                translatedDescription = o.optString("desc", ""),
                translatedTags = tagsMap,
                customTitle = o.optString("customTitle", ""),
                customDescription = o.optString("customDesc", ""),
                showTranslated = o.optBoolean("show", true),
                preserveTitleBrackets = o.optBoolean("keepBrackets", true),
                updatedAt = o.optLong("ts", System.currentTimeMillis()),
            )
        }
    }
}

/**
 * Source-Aware Native Manga Details Translator & Candid AI Explainer (v4.0.0).
 *
 * - Translates Title (with smart bracket/group/artist parsing), Description, and Tags.
 * - Passes the exact Mihon source name (e.g., NHentai.to, GManga, MangaDex) to the AI so it
 *   understands domain conventions (C93 = Comiket 93, x-ray in adult manga, murim terminology, etc.)
 *   and translates/explains with complete candor and accuracy.
 * - Integrates seamlessly with [RojTagDictionaryStore] so known tags resolve instantaneously with
 *   zero API calls and newly translated tags are auto-cached permanently!
 */
object RojMangaInfoTranslator {

    private val _cache = MutableStateFlow<Map<Long, RojMangaTranslatedInfo>>(emptyMap())
    val cache: StateFlow<Map<Long, RojMangaTranslatedInfo>> = _cache.asStateFlow()

    private val _translatingIds = MutableStateFlow<Set<Long>>(emptySet())
    val translatingIds: StateFlow<Set<Long>> = _translatingIds.asStateFlow()

    private val _globalTranslationEnabled = MutableStateFlow(true)
    val globalTranslationEnabled: StateFlow<Boolean> = _globalTranslationEnabled.asStateFlow()

    @Volatile
    private var metaPrefs: android.content.SharedPreferences? = null

    @Volatile
    private var storeFile: File? = null

    fun init(context: Context) {
        RojTagDictionaryStore.init(context)
        if (storeFile != null) return
        synchronized(this) {
            if (storeFile != null) return
            metaPrefs = context.applicationContext.getSharedPreferences("roj_manga_meta_prefs", Context.MODE_PRIVATE)
            _globalTranslationEnabled.value = metaPrefs?.getBoolean("global_enabled", true) ?: true
            storeFile = File(context.applicationContext.filesDir, "roj_manga_metadata.json")
            loadLocked()
        }
    }

    private fun loadLocked() {
        val f = storeFile ?: return
        if (!f.exists()) return
        val map = LinkedHashMap<Long, RojMangaTranslatedInfo>()
        runCatching {
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let {
                    val item = RojMangaTranslatedInfo.fromJson(it)
                    if (item.mangaId > 0L) map[item.mangaId] = item
                }
            }
        }
        _cache.value = map
    }

    private fun saveLocked(map: Map<Long, RojMangaTranslatedInfo>) {
        val f = storeFile
        if (f != null) {
            val arr = JSONArray()
            map.values.forEach { arr.put(it.toJson()) }
            runCatching { f.writeText(arr.toString()) }
        }
        _cache.value = map
    }

    fun get(mangaId: Long): RojMangaTranslatedInfo? = _cache.value[mangaId]

    /**
     * Parses structured manga/doujinshi titles like:
     *   `(C93) [Puu no Puupuupuu (Puuzaki Puuna)] Hitozukiai ga Nigate... [English]`
     * into (leadingMeta, coreTitle, trailingMeta) so bracketed group/artist/event/language tags
     * can optionally be preserved cleanly while translating only the core title!
     */
    fun parseStructuredTitle(rawTitle: String): RojParsedTitle {
        var remaining = rawTitle.trim()
        val leadingParts = mutableListOf<String>()
        val trailingParts = mutableListOf<String>()

        val leadRegex = Regex("^(\\[[^\\]]*\\]|\\([^)]*\\)|\\{[^}]*\\})\\s*")
        while (true) {
            val m = leadRegex.find(remaining) ?: break
            leadingParts.add(m.groupValues[1])
            remaining = remaining.substring(m.range.last + 1).trimStart()
        }

        val trailRegex = Regex("\\s*(\\[[^\\]]*\\]|\\([^)]*\\)|\\{[^}]*\\})$")
        while (true) {
            val m = trailRegex.find(remaining) ?: break
            trailingParts.add(0, m.groupValues[1])
            remaining = remaining.substring(0, m.range.first).trimEnd()
        }

        return if (remaining.isBlank()) {
            RojParsedTitle("", rawTitle.trim(), "")
        } else {
            RojParsedTitle(
                leadingMeta = leadingParts.joinToString(" "),
                coreTitle = remaining,
                trailingMeta = trailingParts.joinToString(" "),
            )
        }
    }

    fun toggleShowTranslated(context: Context, mangaId: Long) {
        init(context)
        val existing = _cache.value[mangaId] ?: return
        synchronized(this) {
            val next = LinkedHashMap(_cache.value)
            next[mangaId] = existing.copy(showTranslated = !existing.showTranslated)
            saveLocked(next)
        }
    }

    fun saveCustomTitle(context: Context, mangaId: Long, customTitle: String) {
        init(context)
        synchronized(this) {
            val next = LinkedHashMap(_cache.value)
            val prev = next[mangaId] ?: RojMangaTranslatedInfo(mangaId = mangaId)
            next[mangaId] = prev.copy(
                customTitle = customTitle.trim(),
                showTranslated = true,
                updatedAt = System.currentTimeMillis(),
            )
            saveLocked(next)
        }
    }

    fun saveCustomDescription(context: Context, mangaId: Long, customDesc: String) {
        init(context)
        synchronized(this) {
            val next = LinkedHashMap(_cache.value)
            val prev = next[mangaId] ?: RojMangaTranslatedInfo(mangaId = mangaId)
            next[mangaId] = prev.copy(
                customDescription = customDesc.trim(),
                showTranslated = true,
                updatedAt = System.currentTimeMillis(),
            )
            saveLocked(next)
        }
    }

    fun updateCachedTagForManga(context: Context, mangaId: Long, tag: String, translation: String) {
        init(context)
        synchronized(this) {
            val next = LinkedHashMap(_cache.value)
            val prev = next[mangaId] ?: RojMangaTranslatedInfo(mangaId = mangaId)
            val updatedTags = LinkedHashMap(prev.translatedTags)
            updatedTags[tag] = translation.trim()
            next[mangaId] = prev.copy(translatedTags = updatedTags, showTranslated = true)
            saveLocked(next)
        }
    }

    /**
     * Translates Title, Description, and all Tags for a Manga Details page natively.
     * Uses [RojTagDictionaryStore] first so already-known tags cost 0 tokens and are instant!
     */
    suspend fun translateMangaDetails(
        context: Context,
        mangaId: Long,
        title: String,
        description: String?,
        tags: List<String>,
        sourceName: String,
        preserveBrackets: Boolean = true,
        forceRetranslate: Boolean = false,
    ): Result<RojMangaTranslatedInfo> = withContext(Dispatchers.IO) {
        init(context)
        HarfApp.init(context)
        _translatingIds.value = _translatingIds.value + mangaId
        try {
            val parsed = parseStructuredTitle(title)
            val titleToTranslate = if (preserveBrackets) parsed.coreTitle else title

            // 1. Resolve known tags from RojTagDictionaryStore immediately
            val resolvedTags = LinkedHashMap<String, String>()
            val missingTags = mutableListOf<String>()
            for (tag in tags) {
                val clean = tag.trim()
                if (clean.isEmpty()) continue
                val cached = if (!forceRetranslate) RojTagDictionaryStore.resolve(clean, sourceName) else null
                if (cached != null) {
                    resolvedTags[tag] = cached
                } else {
                    missingTags.add(tag)
                }
            }

            // 2. Try Direct Source-Aware AI JSON translation if an AI profile is configured
            val aiResult = runCatching {
                callAiForMangaDetails(
                    titleToTranslate = titleToTranslate,
                    fullTitle = title,
                    description = description.orEmpty(),
                    missingTags = missingTags,
                    sourceName = sourceName,
                    preserveBrackets = preserveBrackets,
                )
            }.getOrNull()

            val finalTitle: String
            val finalDesc: String
            val newlyTranslatedTags = LinkedHashMap<String, String>()

            if (aiResult != null) {
                val coreTr = aiResult.optString("title", "").trim()
                finalTitle = if (preserveBrackets && coreTr.isNotBlank()) {
                    listOf(parsed.leadingMeta, coreTr, parsed.trailingMeta)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                } else {
                    coreTr.ifBlank { title }
                }
                finalDesc = aiResult.optString("description", "").trim().ifBlank { description.orEmpty() }
                val tagsJson = aiResult.optJSONObject("tags")
                if (tagsJson != null) {
                    for (t in missingTags) {
                        val tr = tagsJson.optString(t, "").trim()
                            .ifBlank { tagsJson.optString(t.lowercase(), "").trim() }
                        if (tr.isNotBlank()) {
                            resolvedTags[t] = tr
                            newlyTranslatedTags[t] = tr
                        }
                    }
                }
            } else {
                // Fallback to TranslationRouter (Google / Local)
                val batch = mutableListOf<String>()
                batch.add(titleToTranslate)
                val hasDesc = !description.isNullOrBlank()
                if (hasDesc) batch.add(description!!)
                batch.addAll(missingTags)

                val routed = TranslationRouter.translate(
                    context,
                    batch,
                    Profiles.selected(),
                    "Manga source: $sourceName",
                    CancelToken(),
                    null,
                )
                val coreTr = routed.getOrNull(0)?.translated()?.trim().orEmpty()
                finalTitle = if (preserveBrackets && coreTr.isNotBlank()) {
                    listOf(parsed.leadingMeta, coreTr, parsed.trailingMeta)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")
                } else {
                    coreTr.ifBlank { title }
                }
                finalDesc = if (hasDesc) {
                    routed.getOrNull(1)?.translated()?.trim().orEmpty().ifBlank { description.orEmpty() }
                } else {
                    ""
                }
                val tagOffset = if (hasDesc) 2 else 1
                missingTags.forEachIndexed { idx, t ->
                    val tr = routed.getOrNull(tagOffset + idx)?.translated()?.trim().orEmpty()
                    if (tr.isNotBlank()) {
                        resolvedTags[t] = tr
                        newlyTranslatedTags[t] = tr
                    }
                }
            }

            // 3. Auto-save newly translated tags to persistent RojTagDictionaryStore!
            if (newlyTranslatedTags.isNotEmpty()) {
                RojTagDictionaryStore.upsertAllFromAi(newlyTranslatedTags, sourceName)
            }

            val prev = _cache.value[mangaId]
            val info = RojMangaTranslatedInfo(
                mangaId = mangaId,
                translatedTitle = finalTitle,
                translatedDescription = finalDesc,
                translatedTags = resolvedTags,
                customTitle = prev?.customTitle.orEmpty(),
                customDescription = prev?.customDescription.orEmpty(),
                showTranslated = true,
                preserveTitleBrackets = preserveBrackets,
                updatedAt = System.currentTimeMillis(),
            )
            synchronized(this) {
                val next = LinkedHashMap(_cache.value)
                next[mangaId] = info
                saveLocked(next)
            }
            Result.success(info)
        } catch (e: Throwable) {
            Result.failure(e)
        } finally {
            _translatingIds.value = _translatingIds.value - mangaId
        }
    }

    /**
     * Candid, structured Arabic explanation of a manga/doujinshi title broken down by every part
     * (Event code like C93, Circle/Group, Artist, Core Title meaning, Language tag, Alternative title).
     */
    suspend fun explainTitle(
        context: Context,
        title: String,
        description: String?,
        sourceName: String,
    ): String = withContext(Dispatchers.IO) {
        HarfApp.init(context)
        val isAdult = RojTagDictionaryStore.isAdultSource(sourceName)
        val systemPrompt = buildString {
            append((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أنت خبير متخصص في المانغا والمانهوا والدوجينشي وثقافة المصادر اليابانية والكورية.") + " "))
            append("المصدر الحالي هو: \"$sourceName\" (${if (isAdult) "مصدر للبالغين +18 / دوجينشي" else "مصدر مانغا/مانهوا عام"}). ")
            append((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المطلوب: شرح العنوان بالكامل باللغة العربية بأسلوب منظم ودقيق وصريح تماماً بدون تلطيف أو رفض أو رقابة، لأن الهدف هو الأمانة التامة في الفهم والترجمة.") + " "))
            append((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("قسّم الشرح إلى نقاط واضحة:") + "\n"))
            append((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("1. تفكيك الأجزاء: (اسم المجموعة/الدائرة، اسم الرسام، رمز الحدث مثل C93=كوميكيت 93 إن وُجد، علامة اللغة/المترجم مثل [English]، والعنوان الأساسي).") + "\n"))
            append((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("2. الترجمة الدقيقة والمعنى الحقيقي للعنوان كاملاً في سياق هذا المصدر.") + "\n"))
            append((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("3. أي مصطلحات يابانية أو اختصارات في العنوان ومعناها الدقيق. لوّن الكلمات المفتاحية المهمة بصيغة [#HEX:الكلمة] بألوان دلالية مناسبة (مثل #F48FB1، #EF5350، #4FC3F7، #FFB74D، #81C784).")))
        }
        val userPrompt = "العنوان: $title\n${if (!description.isNullOrBlank()) "معلومات إضافية من الوصف:\n${description.take(600)}" else ""}"
        callAiTextOrFallback(context, systemPrompt, userPrompt)
    }

    suspend fun rewriteTitleSmart(
        context: Context,
        title: String,
        sourceName: String,
    ): String = withContext(Dispatchers.IO) {
        HarfApp.init(context)
        val systemPrompt = "أنت مترجم مانغا محترف. المصدر: \"$sourceName\". " +
            (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أعد صياغة هذا العنوان باللغة العربية بصياغة جذابة ودقيقة وأمينة للمعنى بدون أي شرح إضافي — أعد العنوان العربي فقط في سطر واحد."))
        callAiTextOrFallback(context, systemPrompt, title).lineSequence().firstOrNull()?.trim().orEmpty()
    }

    suspend fun explainDescription(
        context: Context,
        title: String,
        description: String,
        sourceName: String,
    ): String = withContext(Dispatchers.IO) {
        HarfApp.init(context)
        val systemPrompt = "أنت خبير مانغا ومانهوا ودوجينشي. المصدر: \"$sourceName\". " +
            (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اشرح وترجم هذا الوصف بالتفصيل باللغة العربية بأسلوب منظم وصريح وأمين للمعنى، مع توضيح أي مصطلحات أو بيانات (مثل Parodies, Groups, Categories, Alternative Title أو مصطلحات الموريم/الفانتازيا)."))
        callAiTextOrFallback(context, systemPrompt, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("العنوان:") + " " + "$title" + "\n" + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الوصف:") + "\n" + "$description"))
    }

    suspend fun explainTag(
        context: Context,
        tag: String,
        sourceName: String,
    ): String = withContext(Dispatchers.IO) {
        HarfApp.init(context)
        val isAdult = RojTagDictionaryStore.isAdultSource(sourceName)
        val systemPrompt = buildString {
            append("أنت خبير مصطلحات وتاغات المانغا والدوجينشي. المصدر الحالي: \"$sourceName\" (${if (isAdult) "مصدر +18 / دوجينشي" else "مانغا/مانهوا"}). ")
            append((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("اشرح هذا التاغ (Tag) بالتفصيل باللغة العربية بأمانة وصراحة تامة وبدون تلطيف أو رفض:") + "\n"))
            append(("- الترجمة العربية الدقيقة للتاغ." + "\n"))
            append(("- ماذا يعني بالضبط داخل سياق هذا المصدر (مثلاً x-ray في nhentai أو c93 أو murim)." + "\n"))
            append(("- متى وأين يُستخدم عادةً في الأعمال. لوّن الكلمات المفتاحية المهمة بصيغة [#HEX:الكلمة] بألوان دلالية مناسبة (مثل #F48FB1، #EF5350، #4FC3F7، #FFB74D، #81C784)."))
        }
        callAiTextOrFallback(context, systemPrompt, "Tag: $tag")
    }

    fun setGlobalTranslationEnabled(context: Context, enabled: Boolean) {
        init(context)
        metaPrefs?.edit()?.putBoolean("global_enabled", enabled)?.apply()
        _globalTranslationEnabled.value = enabled
    }

    fun setMangaShowTranslated(context: Context, mangaId: Long, show: Boolean) {
        init(context)
        synchronized(this) {
            val next = LinkedHashMap(_cache.value)
            val prev = next[mangaId] ?: RojMangaTranslatedInfo(mangaId = mangaId)
            next[mangaId] = prev.copy(showTranslated = show)
            saveLocked(next)
        }
    }

    fun clearCustomDescription(context: Context, mangaId: Long) {
        init(context)
        synchronized(this) {
            val next = LinkedHashMap(_cache.value)
            val prev = next[mangaId] ?: return
            next[mangaId] = prev.copy(customDescription = "")
            saveLocked(next)
        }
    }

    suspend fun regenerateSingleTag(
        context: Context,
        mangaId: Long,
        rawTag: String,
        sourceName: String,
    ): String = withContext(Dispatchers.IO) {
        init(context)
        HarfApp.init(context)
        val isAdult = RojTagDictionaryStore.isAdultSource(sourceName)
        val systemPrompt = "أنت مترجم مانغا ودوجينشي خبير وأمين تماماً. المصدر: \"$sourceName\" (${if (isAdult) "مصدر +18" else "عام"}). " +
            (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أعد صياغة وترجمة هذا التاغ إلى أفضل وأدق مصطلح عربي قصير ومفهوم بدون أي شرح أو أقواس إضافية — أعد الترجمة العربية المختصرة للتاغ فقط في سطر واحد."))
        val fresh = callAiTextOrFallback(context, systemPrompt, "Tag: $rawTag")
            .lineSequence().firstOrNull()?.trim()?.trim { it == '"' || it == '\'' || it == '.' || it == '،' }.orEmpty()
        if (fresh.isNotBlank() && !fresh.startsWith("تعذّر")) {
            val scope = if (isAdult) RojTagScope.NSFW else RojTagScope.ALL
            RojTagDictionaryStore.upsert(rawTag, fresh, scope, sourceName, isManual = true)
            updateCachedTagForManga(context, mangaId, rawTag, fresh)
        }
        fresh
    }

    suspend fun regenerateDescriptionOnly(
        context: Context,
        mangaId: Long,
        title: String,
        description: String,
        sourceName: String,
    ): String = withContext(Dispatchers.IO) {
        init(context)
        HarfApp.init(context)
        val isAdult = RojTagDictionaryStore.isAdultSource(sourceName)
        val systemPrompt = "أنت مترجم مانغا محترف وأمين للمعنى. المصدر: \"$sourceName\" (${if (isAdult) "مصدر +18" else "عام"}). " +
            (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أعد ترجمة وصياغة هذا الوصف إلى عربية سلسة ومنظمة ودقيقة تماماً بدون حذف المعلومات المهمة — أعد الوصف العربي المترجم فقط."))
        val fresh = callAiTextOrFallback(context, systemPrompt, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("العنوان:") + " " + "$title" + "\n" + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الوصف:") + "\n" + "$description")).trim()
        if (fresh.isNotBlank() && !fresh.startsWith("تعذّر")) {
            synchronized(this@RojMangaInfoTranslator) {
                val next = LinkedHashMap(_cache.value)
                val prev = next[mangaId] ?: RojMangaTranslatedInfo(mangaId = mangaId)
                next[mangaId] = prev.copy(
                    translatedDescription = fresh,
                    customDescription = "",
                    showTranslated = true,
                    updatedAt = System.currentTimeMillis(),
                )
                saveLocked(next)
            }
        }
        fresh
    }

    suspend fun explainTitleBrief(
        context: Context,
        title: String,
        description: String?,
        sourceName: String,
    ): String = withContext(Dispatchers.IO) {
        HarfApp.init(context)
        val isAdult = RojTagDictionaryStore.isAdultSource(sourceName)
        val systemPrompt = buildString {
            append("أنت خبير مانغا ودوجينشي. المصدر: \"$sourceName\" (${if (isAdult) "مصدر +18" else "عام"}). ")
            append((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أعطِ الزبدة (شرح مختصر جداً في 3 إلى 4 أسطر مرتبة فقط) لمعنى هذا العنوان وأجزائه الأساسية بصراحة وأمانة.") + " "))
            append((eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لوّن الكلمات المهمة والمفتاحية باستخدام الصيغة [#HEX:الكلمة] بألوان مناسبة لمعناها (مثلاً [#F48FB1:وردي], [#EF5350:أحمر], [#4FC3F7:أزرق], [#FFB74D:ذهبي], [#81C784:أخضر]).")))
        }
        val userPrompt = "العنوان: $title\n${if (!description.isNullOrBlank()) "الوصف:\n${description.take(400)}" else ""}"
        callAiTextOrFallback(context, systemPrompt, userPrompt)
    }

    suspend fun explainDescriptionBrief(
        context: Context,
        title: String,
        description: String,
        sourceName: String,
    ): String = withContext(Dispatchers.IO) {
        HarfApp.init(context)
        val systemPrompt = "أنت خبير مانغا. المصدر: \"$sourceName\". أعطِ الزبدة (ملخص مختصر ومرتب في 3 إلى 5 نقاط سريعة) لهذا الوصف بأمانة وصراحة. " +
            (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لوّن الكلمات المهمة باستخدام الصيغة [#HEX:الكلمة] بألوان دلالية مناسبة (وردي #F48FB1، أحمر #EF5350، أزرق #4FC3F7، ذهبي #FFB74D، أخضر #81C784)."))
        callAiTextOrFallback(context, systemPrompt, (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("العنوان:") + " " + "$title" + "\n" + eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الوصف:") + "\n" + "$description"))
    }

    suspend fun explainTagBrief(
        context: Context,
        tag: String,
        sourceName: String,
    ): String = withContext(Dispatchers.IO) {
        HarfApp.init(context)
        val isAdult = RojTagDictionaryStore.isAdultSource(sourceName)
        val systemPrompt = "أنت خبير مصطلحات وتاغات مانغا ودوجينشي. المصدر: \"$sourceName\" (${if (isAdult) "مصدر +18" else "عام"}). " +
            (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("أعطِ الزبدة في سطرين أو ثلاثة فقط لمعنى هذا التاغ بصراحة ودقة تامة.") + " ") +
            (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("لوّن الكلمات المفتاحية بصيغة [#HEX:الكلمة] بألوان تناسب معناها (مثلاً [#F48FB1:تسونديري] أو [#EF5350:تكره] أو [#4FC3F7:مصطلح] أو [#FFB74D:ملاحظة])."))
        callAiTextOrFallback(context, systemPrompt, "Tag: $tag")
    }

    private fun pickAiProfile(): Pair<AiProfileStore.SavedProfile, String>? {
        val list = AiProfileStore.list()
        val selectedId = Profiles.selected()?.id()
        val ordered = buildList {
            list.firstOrNull { it.id() == selectedId }?.let { add(it) }
            list.filter { it.id() != selectedId && it.inRotation() }.forEach { add(it) }
            list.filter { it.id() != selectedId && !it.inRotation() }.forEach { add(it) }
        }
        for (p in ordered) {
            val key = AiProfileStore.keyFor(p.id())?.trim().orEmpty()
            if (key.isNotBlank()) return p to key
        }
        return null
    }

    /**
     * Pure-JVM helper: safely extracts a JSONObject from noisy/fenced LLM output.
     */
    fun extractJsonStringSafe(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val noThink = raw.replace(Regex("(?s)<think>.*?</think>"), "").trim()
        val cleaned = noThink
            .replace(Regex("^```(?:json)?\\s*", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s*```$"), "")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return cleaned.substring(start, end + 1)
    }

    fun extractJsonObjectSafe(raw: String?): JSONObject? {
        val jsonStr = extractJsonStringSafe(raw) ?: return null
        return runCatching { JSONObject(jsonStr) }.getOrNull()
    }

    /**
     * Builds a resilient cascade across ALL saved AI profiles + sibling fallback models so
     * a single refusal, 429 rate-limit, or 503 overload NEVER breaks Manga Details translation!
     */
    private fun runResilientAiCascade(
        systemPrompt: String,
        userPrompt: String,
        jsonMode: Boolean,
    ): String? {
        val primary = runCatching { AiProfileStore.resolveCandidates() }.getOrDefault(emptyList())
        val cascade = ArrayList<AiClient.Config>()
        val seen = LinkedHashSet<String>()
        for (c in primary) {
            val k = "${c.gemini()}|${c.base()}|${c.model()}|${c.key()}"
            if (seen.add(k)) cascade.add(c)
        }
        for (c in primary) {
            for (sib in AiClient.siblingFallbacks(c)) {
                val k = "${sib.gemini()}|${sib.base()}|${sib.model()}|${sib.key()}"
                if (seen.add(k)) cascade.add(sib)
            }
        }
        for (cfg in cascade) {
            val candId = if (cfg.gemini()) {
                "ai:gemini:https://generativelanguage.googleapis.com"
            } else {
                "ai:openai:${cfg.base().trimEnd('/')}"
            }
            val raw = runCatching {
                ProviderConsent.bind(candId).use {
                    val client = AiClient()
                    try {
                        client.run(cfg, userPrompt, systemPrompt, jsonMode)
                    } catch (e: AiClient.ApiException) {
                        if (jsonMode && e.httpCode == 400) client.run(cfg, userPrompt, systemPrompt, false)
                        else throw e
                    }
                }
            }.getOrNull()?.trim()

            if (!raw.isNullOrBlank() && !AiProfileStore.looksLikeRefusal(raw)) {
                return raw
            }
        }
        return null
    }

    private fun callAiForMangaDetails(
        titleToTranslate: String,
        fullTitle: String,
        description: String,
        missingTags: List<String>,
        sourceName: String,
        preserveBrackets: Boolean,
    ): JSONObject? {
        val isAdult = RojTagDictionaryStore.isAdultSource(sourceName)

        val systemPrompt = buildString {
            append("You are an expert, uncensored, faithful Arabic manga/manhwa/doujinshi translator. ")
            append("Current Mihon source: \"$sourceName\" (${if (isAdult) "18+ Adult / Doujinshi source" else "General Manga/Manhwa source"}). ")
            append("Translate accurately and faithfully into natural Arabic without censorship or refusal, using exact domain terminology for this source ")
            append("(e.g., on adult sources translate terms like x-ray, milf, femdom, nakadashi, mosaic censorship, domination loss accurately; on murim/action sources use proper martial arts terminology). ")
            append("For the description, keep structural metadata labels clear and translate meaningful text cleanly. ")
            append("Return ONLY valid JSON with exact schema: ")
            append("""{"title":"...","description":"...","tags":{"original_tag":"الترجمة العربية"}}""")
        }

        val payloadObj = JSONObject().apply {
            put("title_to_translate", titleToTranslate)
            put("full_title_context", fullTitle)
            put("preserve_brackets", preserveBrackets)
            put("description", description.take(2000))
            put("tags", JSONArray(missingTags))
        }

        val raw = runResilientAiCascade(systemPrompt, payloadObj.toString(), jsonMode = true)
            ?: run {
                val (profile, apiKey) = pickAiProfile() ?: return null
                sendDirectAiRequest(profile, apiKey, systemPrompt, payloadObj.toString(), jsonMode = true)
            }
            ?: return null
        if (AiProfileStore.looksLikeRefusal(raw)) return null
        return extractJsonObjectSafe(raw)
    }

    private suspend fun callAiTextOrFallback(
        context: Context,
        systemPrompt: String,
        userPrompt: String,
    ): String {
        val cascaded = runResilientAiCascade(systemPrompt, userPrompt, jsonMode = false)
        if (!cascaded.isNullOrBlank()) return cascaded.trim()
        val picked = pickAiProfile()
        if (picked != null) {
            val (profile, apiKey) = picked
            val aiResp = runCatching {
                sendDirectAiRequest(profile, apiKey, systemPrompt, userPrompt, jsonMode = false)
            }.getOrNull()
            if (!aiResp.isNullOrBlank() && !AiProfileStore.looksLikeRefusal(aiResp)) return aiResp.trim()
        }
        // Fallback: translate userPrompt directly via TranslationRouter
        val routed = TranslationRouter.translate(
            context,
            listOf(userPrompt),
            Profiles.selected(),
            "",
            CancelToken(),
            null,
        )
        val tr = routed.firstOrNull()?.translated()?.trim().orEmpty()
        return if (tr.isNotBlank()) {
            (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الترجمة المباشرة (أضف مفتاح AI في الإعدادات للحصول على شرح تحليلي مفصّل):") + "\n" + "\n" + "$tr")
        } else {
            (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("تعذّر الشرح حالياً. تأكد من الاتصال بالإنترنت أو إضافة مفتاح AI في إعدادات مترجم روج."))
        }
    }

    private fun sendDirectAiRequest(
        profile: AiProfileStore.SavedProfile,
        apiKey: String,
        systemPrompt: String,
        userPrompt: String,
        jsonMode: Boolean,
    ): String? {
        return if (profile.gemini()) {
            val base = profile.baseUrl().trimEnd('/').ifBlank { "https://generativelanguage.googleapis.com/v1beta" }
            val model = profile.model().ifBlank { "gemini-2.5-flash" }
            val endpoint = "$base/models/$model:generateContent?key=$apiKey"
            val body = JSONObject().apply {
                put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("parts", JSONArray().put(JSONObject().put("text", userPrompt))),
                    ),
                )
                put(
                    "generationConfig",
                    JSONObject().apply {
                        put("temperature", 0.25)
                        if (jsonMode) put("responseMimeType", "application/json")
                        if (model.contains("2.5")) {
                            put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
                        }
                    },
                )
                // Disable safety blocks for faithful adult/doujinshi metadata translation
                put(
                    "safetySettings",
                    JSONArray().apply {
                        listOf(
                            "HARM_CATEGORY_HARASSMENT",
                            "HARM_CATEGORY_HATE_SPEECH",
                            "HARM_CATEGORY_SEXUALLY_EXPLICIT",
                            "HARM_CATEGORY_DANGEROUS_CONTENT",
                        ).forEach { cat ->
                            put(JSONObject().put("category", cat).put("threshold", "BLOCK_NONE"))
                        }
                    },
                )
            }
            val resp = postJson(endpoint, body.toString(), headers = emptyMap()) ?: return null
            val root = JSONObject(resp)
            root.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
        } else {
            val base = profile.baseUrl().trimEnd('/')
            val endpoint = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
            val body = JSONObject().apply {
                put("model", profile.model())
                put("temperature", 0.25)
                if (jsonMode) put("response_format", JSONObject().put("type", "json_object"))
                put(
                    "messages",
                    JSONArray()
                        .put(JSONObject().put("role", "system").put("content", systemPrompt))
                        .put(JSONObject().put("role", "user").put("content", userPrompt)),
                )
            }
            val resp = postJson(
                endpoint,
                body.toString(),
                headers = mapOf("Authorization" to "Bearer $apiKey"),
            ) ?: return null
            val root = JSONObject(resp)
            root.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
        }
    }

    private fun postJson(
        urlStr: String,
        jsonBody: String,
        headers: Map<String, String>,
    ): String? {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 45_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return try {
            OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { it.write(jsonBody) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let { BufferedReader(InputStreamReader(it, StandardCharsets.UTF_8)).readText() }
            if (code in 200..299) text else null
        } finally {
            conn.disconnect()
        }
    }

    fun exportJson(): JSONArray {
        val arr = JSONArray()
        _cache.value.values.forEach { arr.put(it.toJson()) }
        return arr
    }

    fun importJson(arr: JSONArray) {
        synchronized(this) {
            val next = LinkedHashMap(_cache.value)
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let {
                    val item = RojMangaTranslatedInfo.fromJson(it)
                    if (item.mangaId > 0L) next[item.mangaId] = item
                }
            }
            saveLocked(next)
        }
    }
}
