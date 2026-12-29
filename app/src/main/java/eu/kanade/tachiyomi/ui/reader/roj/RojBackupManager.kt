// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate as rojLabel

import android.content.Context
import app.harf.AiProfileStore
import app.harf.HarfApp
import app.harf.translation.ModeRulesStore
import org.json.JSONArray
import org.json.JSONObject

/**
 * Full Backup & Restore manager for ROJ for Mihon settings, scoped glossaries, custom rules,
 * and (optionally) AI profiles so users can preserve everything across updates or new phones.
 */
object RojBackupManager {
    private const val BACKUP_VERSION = 3

    fun exportToJsonString(context: Context, includeAiKeys: Boolean = false): String {
        HarfApp.init(context)
        RojTranslatorPreferences.init(context)
        RojGlossaryStore.init(context)

        val root = JSONObject()
        root.put("format", "roj_for_mihon_backup")
        root.put("version", BACKUP_VERSION)
        root.put("exportedAt", System.currentTimeMillis())

        // 1. ROJ Mihon UI & Gesture preferences
        val cfg = RojTranslatorPreferences.config.value
        val uiPrefs = JSONObject().apply {
            put("mode", cfg.mode.id)
            put("tapTrigger", cfg.tapTrigger.id)
            put("twoFingerHoldMs", cfg.twoFingerHoldMs)
            put("ocrScript", cfg.ocrScript)
            put("cleaningQuality", cfg.cleaningQuality)
            put("enableNeuralModels", cfg.enableNeuralModels)
            put("enableVisionAiRescue", cfg.enableVisionAiRescue)
            put("cacheRetention", cfg.cacheRetention.id)
            put("fontStyle", cfg.fontStyle.id)
            put("fontScale", cfg.fontScale.toDouble())
            put("erasePaddingScale", cfg.erasePaddingScale.toDouble())
            put("showQuickBar", cfg.showQuickBar)
            put("autoFallbackTapToNav", cfg.autoFallbackTapToNav)
            put("matchOriginalFontStyle", cfg.matchOriginalFontStyle)
            put("floatingBubbleEnabled", cfg.floatingBubbleEnabled)
            put("floatingBubbleDwellMs", cfg.floatingBubbleDwellMs)
            put("floatingBubbleRevertMode", cfg.floatingBubbleRevertMode.id)
            put("volumeShortcut", cfg.volumeShortcut.id)
            put("hideConflictNotice", cfg.hideConflictNotice)
            put("cleaningMode", cfg.cleaningMode.id)
            put("footprintExpandPct", cfg.footprintExpandPct)
            put("lineMergeStrictness", cfg.lineMergeStrictness.toDouble())
            put("lookaheadPreloadEnabled", cfg.lookaheadPreloadEnabled)
            put("cacheMaxSizeMb", cfg.cacheMaxSizeMb)
        }
        root.put("uiPrefs", uiPrefs)

        // 2. Core engine preferences (route, language, genre, prompt style, rotation mode)
        val harf = HarfApp.app
        val enginePrefs = JSONObject().apply {
            put("translation_route", harf.s("translation_route", "online"))
            put("translation_provider", harf.s("translation_provider", "google"))
            put("translation_source", harf.s("translation_source", "auto"))
            put("translation_target", harf.s("translation_target", "ar"))
            put("work_genre", harf.s("work_genre", "manga"))
            put("prompt_mode", harf.s("prompt_mode", "natural"))
            put("ocr_quality", harf.s("ocr_quality", "ultra"))
            put("rotation_mode", AiProfileStore.rotationMode())
            put("allow_external_text", harf.b("allow_external_text", true))
            put("offline_lock", harf.b("offline_lock", false))
        }
        root.put("enginePrefs", enginePrefs)

        // 3. Scoped Glossaries
        RojTagDictionaryStore.init(context)
        RojMangaInfoTranslator.init(context)
        root.put("tagDictionary", RojTagDictionaryStore.exportJson())
        root.put("mangaMetadata", RojMangaInfoTranslator.exportJson())
        root.put("glossaries", RojGlossaryStore.exportJsonArray())

        // 3b. v11.0.0 Smart Categories (incl. custom backgrounds), Progress Badge, & Merged Manga Groups
        RojProgressBadgeStore.init(context)
        RojSmartCategoryStore.init(context)
        RojMergedMangaStore.init(context)
        root.put("progressBadge", JSONObject(RojProgressBadgeStore.exportJsonString()))
        root.put("smartCategories", JSONObject(RojSmartCategoryStore.exportJsonString(includeEmbeddedImages = true)))
        root.put("mergedMangaGroups", JSONArray(RojMergedMangaStore.exportJsonString()))

        // 3c. v13–v15 Saved Filter Presets, Custom Source Order & AI Pack Metadata
        RojFilterPresetStore.init(context)
        RojSourceOrderStore.init(context)
        root.put("filterPresets", JSONObject(RojFilterPresetStore.exportJsonString()))
        root.put("sourceOrder", JSONObject(RojSourceOrderStore.exportJsonString()))
        RojAiPackManager.readActiveManifest(context)?.let { pack ->
            root.put("aiPackMeta", JSONObject().put("packVersion", pack.packVersion).put("packVersionCode", pack.packVersionCode))
        }

        // 4. Custom Mode Rules
        val rulesArr = JSONArray()
        ModeRulesStore.all().forEach { r ->
            rulesArr.put(JSONObject().put("scope", r.scope()).put("note", r.note()))
        }
        root.put("rules", rulesArr)

        // 5. Optional AI Profiles (only when user explicitly opts in)
        if (includeAiKeys) {
            val profArr = JSONArray()
            AiProfileStore.list().forEach { p ->
                profArr.put(
                    p.toJson().put("apiKey", AiProfileStore.keyFor(p.id()).orEmpty()),
                )
            }
            root.put("aiProfiles", profArr)
        }

        return root.toString(2)
    }

    data class ImportSummary(
        val glossariesCount: Int,
        val rulesCount: Int,
        val aiProfilesCount: Int,
    )

    fun importFromJsonString(context: Context, rawJson: String): ImportSummary {
        HarfApp.init(context)
        RojTranslatorPreferences.init(context)
        RojGlossaryStore.init(context)

        val root = JSONObject(rawJson)
        if (root.optString("format") != "roj_for_mihon_backup") {
            throw IllegalArgumentException(rojLabel("ملف النسخة الاحتياطية غير صالح (ليس ملف ROJ for Mihon)"))
        }

        // 1. Restore UI & Gesture preferences
        root.optJSONObject("uiPrefs")?.let { u ->
            RojTranslatorPreferences.setMode(RojTranslationMode.fromId(u.optString("mode")))
            RojTranslatorPreferences.setTapTrigger(RojTapTrigger.fromId(u.optString("tapTrigger")))
            if (u.has("twoFingerHoldMs")) RojTranslatorPreferences.setTwoFingerHoldMs(u.optLong("twoFingerHoldMs", 1600L))
            if (u.has("ocrScript")) RojTranslatorPreferences.setScript(u.getString("ocrScript"))
            if (u.has("cleaningQuality")) RojTranslatorPreferences.setQuality(u.getString("cleaningQuality"))
            if (u.has("enableNeuralModels")) RojTranslatorPreferences.setEnableNeuralModels(u.getBoolean("enableNeuralModels"))
            if (u.has("enableVisionAiRescue")) RojTranslatorPreferences.setEnableVisionAiRescue(u.getBoolean("enableVisionAiRescue"))
            RojTranslatorPreferences.setCacheRetention(RojCacheRetention.fromId(u.optString("cacheRetention")))
            RojTranslatorPreferences.setFontStyle(RojFontStyle.fromId(u.optString("fontStyle")))
            if (u.has("fontScale")) RojTranslatorPreferences.setFontScale(u.optDouble("fontScale", 1.0).toFloat())
            if (u.has("erasePaddingScale")) RojTranslatorPreferences.setErasePaddingScale(u.optDouble("erasePaddingScale", 1.0).toFloat())
            if (u.has("showQuickBar")) RojTranslatorPreferences.setShowQuickBar(u.optBoolean("showQuickBar", true))
            if (u.has("autoFallbackTapToNav")) RojTranslatorPreferences.setAutoFallbackTapToNav(u.optBoolean("autoFallbackTapToNav", true))
            if (u.has("matchOriginalFontStyle")) RojTranslatorPreferences.setMatchOriginalFontStyle(u.optBoolean("matchOriginalFontStyle", true))
            if (u.has("floatingBubbleEnabled")) RojTranslatorPreferences.setFloatingBubbleEnabled(u.optBoolean("floatingBubbleEnabled", false))
            if (u.has("floatingBubbleDwellMs")) RojTranslatorPreferences.setFloatingBubbleDwellMs(u.optLong("floatingBubbleDwellMs", 900L))
            if (u.has("floatingBubbleRevertMode")) {
                RojTranslatorPreferences.setFloatingBubbleRevertMode(
                    RojFloatingRevertMode.fromId(u.optString("floatingBubbleRevertMode")),
                )
            }
            if (u.has("volumeShortcut")) {
                RojTranslatorPreferences.setVolumeShortcut(RojVolumeShortcut.fromId(u.optString("volumeShortcut")))
            }
            if (u.has("hideConflictNotice")) RojTranslatorPreferences.setHideConflictNotice(u.optBoolean("hideConflictNotice", false))
            if (u.has("cleaningMode")) RojTranslatorPreferences.setCleaningMode(RojCleaningMode.fromId(u.optString("cleaningMode")))
            if (u.has("footprintExpandPct")) RojTranslatorPreferences.setFootprintExpandPct(u.optInt("footprintExpandPct", 6))
            if (u.has("lineMergeStrictness")) RojTranslatorPreferences.setLineMergeStrictness(u.optDouble("lineMergeStrictness", 0.5).toFloat())
            if (u.has("lookaheadPreloadEnabled")) RojTranslatorPreferences.setLookaheadPreloadEnabled(u.optBoolean("lookaheadPreloadEnabled", true))
            if (u.has("cacheMaxSizeMb")) RojTranslatorPreferences.setCacheMaxSizeMb(u.optInt("cacheMaxSizeMb", 150))
        }

        // 2. Restore Engine preferences
        root.optJSONObject("enginePrefs")?.let { e ->
            HarfApp.app.prefs.edit().apply {
                if (e.has("translation_route")) putString("translation_route", e.optString("translation_route"))
                if (e.has("translation_provider")) putString("translation_provider", e.optString("translation_provider"))
                if (e.has("translation_source")) putString("translation_source", e.optString("translation_source"))
                if (e.has("translation_target")) putString("translation_target", e.optString("translation_target"))
                if (e.has("work_genre")) putString("work_genre", e.optString("work_genre"))
                if (e.has("prompt_mode")) putString("prompt_mode", e.optString("prompt_mode"))
                if (e.has("ocr_quality")) putString("ocr_quality", e.optString("ocr_quality"))
                if (e.has("allow_external_text")) putBoolean("allow_external_text", e.optBoolean("allow_external_text", true))
                if (e.has("offline_lock")) putBoolean("offline_lock", e.optBoolean("offline_lock", false))
            }.apply()
            if (e.has("rotation_mode")) {
                AiProfileStore.setRotationMode(e.optString("rotation_mode"))
            }
        }

        // 3. Restore Scoped Glossaries
        var gCount = 0
        RojTagDictionaryStore.init(context)
        RojMangaInfoTranslator.init(context)
        root.optJSONArray("tagDictionary")?.let { RojTagDictionaryStore.importJson(it, merge = true) }
        root.optJSONArray("mangaMetadata")?.let { RojMangaInfoTranslator.importJson(it) }
        RojProgressBadgeStore.init(context)
        RojSmartCategoryStore.init(context)
        RojMergedMangaStore.init(context)
        root.optJSONObject("progressBadge")?.let { RojProgressBadgeStore.importJsonString(it.toString()) }
        root.optJSONObject("smartCategories")?.let { RojSmartCategoryStore.importJsonString(it.toString(), includeEmbeddedImages = true) }
        root.optJSONArray("mergedMangaGroups")?.let { RojMergedMangaStore.importJsonString(it.toString()) }

        root.optJSONArray("glossaries")?.let { arr ->
            gCount = arr.length()
            RojGlossaryStore.importJsonArray(arr, merge = true)
        }

        // 4. Restore Custom Rules
        var rCount = 0
        root.optJSONArray("rules")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val scope = o.optString("scope", "global")
                val note = o.optString("note", "").trim()
                if (note.isNotBlank()) {
                    runCatching { ModeRulesStore.add(scope, note) }
                    rCount++
                }
            }
        }

        // 5. Restore AI Profiles if present
        var pCount = 0
        root.optJSONArray("aiProfiles")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val key = o.optString("apiKey", "").trim()
                if (key.isNotBlank()) {
                    runCatching {
                        AiProfileStore.upsert(
                            null,
                            o.optString("name", "AI Profile"),
                            o.optString("providerId", "custom"),
                            o.optBoolean("gemini", false),
                            o.optString("baseUrl", ""),
                            o.optString("model", ""),
                            key,
                            o.optBoolean("inRotation", true),
                            false,
                        )
                        pCount++
                    }
                }
            }
        }

        return ImportSummary(gCount, rCount, pCount)
    }
}
