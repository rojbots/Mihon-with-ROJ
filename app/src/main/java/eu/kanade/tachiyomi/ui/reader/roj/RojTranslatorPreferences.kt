// ROJ additions © 2026 ROJ (@rojbots) · https://github.com/rojbots/Mihon-with-ROJ
// SPDX-License-Identifier: Apache-2.0
package eu.kanade.tachiyomi.ui.reader.roj

import android.content.Context
import android.content.SharedPreferences
import app.harf.HarfApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class RojTranslationMode(val id: String, private val labelKey: String, private val descriptionKey: String) {
    TAP_BUBBLE(
        "tap_bubble",
        "الضغط على الفقاعة (تفاعلي)",
        "لا يترجم الصفحة كلها؛ اضغط على أي فقاعة لترجمتها للعربية واضغط مرة أخرى لإرجاعها للأصل",
    ),
    AUTO_PAGE(
        "auto_page",
        "ترجمة أثناء القراءة",
        "يترجم كل صفحة تلقائياً فور فتحها مع إمكانية الضغط على أي فقاعة لإرجاعها للأصل",
    ),
    MANUAL_PAGE(
        "manual_page",
        "صفحة بصفحة (عند الطلب)",
        "يترجم الصفحة الحالية بالكامل بضغطة زر واحدة من شريط المترجم السريع",
    ),
    BATCH_CHAPTER(
        "batch_chapter",
        "ترجمة الفصل بالكامل دفعة واحدة",
        "يترجم جميع صفحات الفصل المفتوح دفعة واحدة ويحفظها محلياً",
    ),
    ;

    val labelAr get() = RojUi.translate(labelKey)
    val descAr get() = RojUi.translate(descriptionKey)

    companion object {
        fun fromId(id: String?): RojTranslationMode =
            entries.firstOrNull { it.id == id } ?: TAP_BUBBLE
    }
}

enum class RojTapTrigger(val id: String, private val labelKey: String) {
    SINGLE_TAP("single_tap", "ضغطة واحدة"),
    DOUBLE_TAP("double_tap", "ضغطتان متتاليتان"),
    AIM("aim", "ثبّت واسحب"),
    TWO_TAP("two_tap", "نقرة بإصبعين"),
    LONG_PRESS("long_press", "ضغطة مطوّلة"),
    ;

    val labelAr get() = RojUi.translate(labelKey)

    val hold get() = this == LONG_PRESS || this == AIM

    companion object {
        fun fromId(id: String?): RojTapTrigger =
            entries.firstOrNull { it.id == id } ?: LONG_PRESS
    }
}

enum class RojFloatingRevertMode(val id: String, private val labelKey: String, private val descriptionKey: String) {
    SAME_BUBBLE_TOGGLE(
        "same_toggle",
        "نفس الفقاعة (تبديل تلقائي)",
        "مرّر الفقاعة على نص إنجليزي لترجمته، ومرّرها على نص عربي لإرجاعه للأصل",
    ),
    SECOND_REVERT_ORB(
        "second_orb",
        "فقاعة ثانية مخصّصة للإرجاع (EN)",
        "الفقاعة الرئيسية للترجمة فقط، وتظهر فقاعة ثانية خضراء/رمادية لإرجاع أي نص للأصل",
    ),
    DOUBLE_TAP_ORB_SWITCH(
        "double_tap_orb",
        "ضغطتان على الفقاعة لتبديل وضعها",
        "اضغط مرتين على الفقاعة العائمة للتبديل بين وضع الترجمة (ع) ووضع الإرجاع (EN)",
    ),
    ;

    val labelAr get() = RojUi.translate(labelKey)
    val descAr get() = RojUi.translate(descriptionKey)

    companion object {
        fun fromId(id: String?): RojFloatingRevertMode =
            entries.firstOrNull { it.id == id } ?: SAME_BUBBLE_TOGGLE
    }
}

enum class RojVolumeShortcut(val id: String, private val labelKey: String) {
    DISABLED("disabled", "معطّل"),
    DOUBLE_VOL_UP("double_vol_up", "ضغط زر رفع الصوت مرتين بسرعة"),
    DOUBLE_VOL_DOWN("double_vol_down", "ضغط زر خفض الصوت مرتين بسرعة"),
    ;

    val labelAr get() = RojUi.translate(labelKey)

    companion object {
        fun fromId(id: String?): RojVolumeShortcut =
            entries.firstOrNull { it.id == id } ?: DISABLED
    }
}

enum class RojCacheRetention(val id: String, private val labelKey: String, val ttlMs: Long) {
    PAGE_EXIT("page_exit", "حذف فور الخروج من الصفحة", 0L),
    CHAPTER_EXIT("chapter_exit", "حذف فور الخروج من الفصل", -1L),
    ONE_DAY("one_day", "الاحتفاظ لمدة يوم واحد (24 ساعة)", 24L * 60L * 60L * 1000L),
    SEVEN_DAYS("seven_days", "الاحتفاظ لمدة 7 أيام", 7L * 24L * 60L * 60L * 1000L),
    THIRTY_DAYS("thirty_days", "الاحتفاظ لمدة 30 يوماً", 30L * 24L * 60L * 60L * 1000L),
    FOREVER("forever", "الاحتفاظ للأبد حتى أحذفها يدوياً", Long.MAX_VALUE),
    ;

    val labelAr get() = RojUi.translate(labelKey)

    companion object {
        fun fromId(id: String?): RojCacheRetention =
            entries.firstOrNull { it.id == id } ?: SEVEN_DAYS
    }
}

enum class RojFontStyle(val id: String, private val labelKey: String) {
    NOTO_KUFI_BOLD("noto_kufi_bold", "Noto Kufi عريض (الأفضل للمانغا)"),
    NOTO_KUFI_REGULAR("noto_kufi_regular", "Noto Kufi عادي"),
    SYSTEM_BOLD("system_bold", "خط النظام العريض"),
    ;

    val labelAr get() = RojUi.translate(labelKey)

    companion object {
        fun fromId(id: String?): RojFontStyle =
            entries.firstOrNull { it.id == id } ?: NOTO_KUFI_BOLD
    }
}

enum class RojCleaningMode(val id: String, private val labelKey: String, private val descriptionKey: String) {
    SURGICAL_LINES("surgical", "تبييض جراحي للحروف فقط (افتراضي)", "يمسح النص الإنجليزي فقط ويحافظ 100% على الرسم والفقاعات المجاورة"),
    CONTOUR_BUBBLE("contour", "تبييض الفقاعة بالكامل", "يمسح داخل حدود الفقاعة المغلقة بالكامل"),
    SOFT_CARD("soft_card", "بطاقة خلفية ناعمة", "يرسم بطاقة ناعمة بلون الخلفية خلف النص العربي"),
    ;

    val labelAr get() = RojUi.translate(labelKey)
    val descAr get() = RojUi.translate(descriptionKey)

    companion object {
        fun fromId(id: String?): RojCleaningMode =
            entries.firstOrNull { it.id == id } ?: SURGICAL_LINES
    }
}


enum class RojPanelPlacement(val id: String, private val labelKey: String) {
    ABOVE_BOTTOM_BAR("above_bottom", "أسفل"),
    TOP_START("top_start", "أعلى اليمين"),
    TOP_END("top_end", "أعلى اليسار"),
    BOTTOM_START("bottom_start", "أسفل اليمين"),
    BOTTOM_END("bottom_end", "أسفل اليسار"),
    FLOATING_SIDE_RAIL("side_rail", "وسط اليسار"),
    TOP_BAR("top_bar", "أعلى"),
    ;

    val labelAr get() = RojUi.translate(labelKey)

    companion object {
        fun fromId(id: String?): RojPanelPlacement =
            entries.firstOrNull { it.id == id } ?: ABOVE_BOTTOM_BAR
    }
}

enum class RojPanelSize(val id: String, private val labelKey: String) {
    COMPACT("compact", "مضغوط"),
    NORMAL("normal", "عادي"),
    LARGE("large", "كبير"),
    ;

    val labelAr get() = RojUi.translate(labelKey)

    companion object {
        fun fromId(id: String?): RojPanelSize =
            entries.firstOrNull { it.id == id } ?: NORMAL
    }
}

enum class RojMangaAutoTranslateMode(val id: String, private val labelKey: String) {
    MANUAL("manual", "يدوي (عند الضغط فقط)"),
    KNOWN_TAGS_ONLY("known_tags_only", "ترجمة التاغات المعروفة من القاموس فقط"),
    AUTO_FULL("auto_full", "ترجمة كاملة تلقائية عند الفتح"),
    ;

    val labelAr get() = RojUi.translate(labelKey)

    companion object {
        fun fromId(id: String?): RojMangaAutoTranslateMode =
            entries.firstOrNull { it.id == id } ?: MANUAL
    }
}

enum class RojWatchButtonPosition(val id: String, private val labelKey: String) {
    CHAPTER_HEADER("chapter_header", "بجانب عدد الفصول (افتراضي)"),
    BELOW_TAGS("below_tags", "أسفل التاغات"),
    HIDDEN("hidden", "مخفي"),
    ;

    val labelAr get() = RojUi.translate(labelKey)

    companion object {
        fun fromId(id: String?): RojWatchButtonPosition =
            entries.firstOrNull { it.id == id } ?: CHAPTER_HEADER
    }
}

data class RojTranslatorConfig(
    val mode: RojTranslationMode = RojTranslationMode.TAP_BUBBLE,
    val tapTrigger: RojTapTrigger = RojTapTrigger.LONG_PRESS,
    val pressMs: Long = 450L,
    val tolerance: Int = 1,
    val onlyTranslate: Boolean = false,
    val panelStyle: String = "status",
    val panelTone: String = "theme",
    val panelAlpha: Float = .90f,
    val twoFingerHoldMs: Long = 1600L,
    val cacheRetention: RojCacheRetention = RojCacheRetention.SEVEN_DAYS,
    val fontStyle: RojFontStyle = RojFontStyle.NOTO_KUFI_BOLD,
    val fontScale: Float = 1.0f,
    val erasePaddingScale: Float = 1.0f,
    val showQuickBar: Boolean = true,
    val autoFallbackTapToNav: Boolean = true,
    val matchOriginalFontStyle: Boolean = true,
    val floatingBubbleEnabled: Boolean = false,
    val floatingBubbleDwellMs: Long = 650L,
    val floatingBubbleRevertMode: RojFloatingRevertMode = RojFloatingRevertMode.SAME_BUBBLE_TOGGLE,
    val volumeShortcut: RojVolumeShortcut = RojVolumeShortcut.DISABLED,
    val hideConflictNotice: Boolean = false,
    val cleaningMode: RojCleaningMode = RojCleaningMode.SURGICAL_LINES,
    val footprintExpandPct: Int = 6,
    val lineMergeStrictness: Float = 0.5f,
    val panelPlacement: RojPanelPlacement = RojPanelPlacement.ABOVE_BOTTOM_BAR,
    val panelVisibility: String = "work",
    val panelSize: RojPanelSize = RojPanelSize.NORMAL,
    val panelButtonsOrder: String = DEFAULT_PANEL_BUTTONS,
    val mangaAutoTranslateMode: RojMangaAutoTranslateMode = RojMangaAutoTranslateMode.MANUAL,
    val watchButtonPosition: RojWatchButtonPosition = RojWatchButtonPosition.CHAPTER_HEADER,
    val showOriginalFab: Boolean = true,
    val showChapterTranslateIcon: Boolean = true,
    val enableNeuralModels: Boolean = true,
    val enableVisionAiRescue: Boolean = false,
    val ocrScript: String = "latin",
    val cleaningQuality: String = "balanced",
    val lookaheadPreloadEnabled: Boolean = false,
    val cacheMaxSizeMb: Int = 150,
) {
    fun orderedPanelButtons(): List<String> =
        panelButtonsOrder.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    companion object {
        const val DEFAULT_PANEL_BUTTONS = "page,chapter,glossary,list,save,revert,settings,auto"
        val ALL_PANEL_BUTTON_LABELS: List<Pair<String, String>> = listOf(
            "auto" to RojUi.translate("ترجمة تلقائية"),
            "page" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ترجمة الصفحة")),
            "chapter" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("ترجمة الفصل")),
            "glossary" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("المسرد")),
            "list" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("عرض الترجمات")),
            "save" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("حفظ النسخة المترجمة")),
            "revert" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("الأصل")),
            "settings" to (eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate("إعدادات")),
        )
    }
}

/**
 * Central preferences store for ROJ for Mihon v2.0.0 translator settings.
 */
object RojTranslatorPreferences {
    private const val PREFS_NAME = "roj_mihon_translator_prefs"
    private const val KEY_CLEANING_MODE = "roj_cleaning_mode"
    private const val KEY_FOOTPRINT_EXPAND = "roj_footprint_expand"
    private const val KEY_LINE_STRICTNESS = "roj_line_strictness"
    private const val KEY_PANEL_PLACEMENT = "roj_panel_placement"
    private const val KEY_PANEL_SIZE = "roj_panel_size"
    private const val KEY_PANEL_BUTTONS = "roj_panel_buttons_order"
    private const val KEY_MANGA_AUTO_TR = "roj_manga_auto_translate_mode"
    private const val KEY_WATCH_BTN_POS = "roj_watch_button_pos"
    private const val KEY_SHOW_ORIG_FAB = "roj_show_original_fab"
    private const val KEY_SHOW_CH_TR_ICON = "roj_show_chapter_tr_icon"
    private const val KEY_ENABLE_NEURAL = "roj_enable_neural_models"
    private const val KEY_ENABLE_VISION_RESCUE = "roj_enable_vision_ai_rescue"
    private const val KEY_LOOKAHEAD_PRELOAD = "roj_lookahead_preload"
    private const val KEY_CACHE_MAX_MB = "roj_cache_max_mb"

    private const val KEY_MODE = "roj_mode"
    private const val KEY_TAP_TRIGGER = "roj_tap_trigger"
    private const val KEY_TWO_FINGER_HOLD_MS = "roj_two_finger_hold_ms"
    private const val KEY_CACHE_RETENTION = "roj_cache_retention"
    private const val KEY_FONT_STYLE = "roj_font_style"
    private const val KEY_FONT_SCALE = "roj_font_scale"
    private const val KEY_ERASE_PADDING = "roj_erase_padding"
    private const val KEY_SHOW_QUICK_BAR = "roj_show_quick_bar"
    private const val KEY_FALLBACK_NAV = "roj_fallback_nav"
    private const val KEY_MATCH_FONT_STYLE = "roj_match_font_style"
    private const val KEY_FLOATING_BUBBLE = "roj_floating_bubble"
    private const val KEY_FLOATING_DWELL_MS = "roj_floating_dwell_ms"
    private const val KEY_FLOATING_REVERT = "roj_floating_revert"
    private const val KEY_VOLUME_SHORTCUT = "roj_volume_shortcut"
    private const val KEY_HIDE_CONFLICT_NOTICE = "roj_hide_conflict_notice"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _config = MutableStateFlow(RojTranslatorConfig())
    val config: StateFlow<RojTranslatorConfig> = _config.asStateFlow()

    fun init(context: Context) {
        if (prefs == null) {
            synchronized(this) {
                if (prefs == null) {
                    prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    reload()
                }
            }
        }
    }

    private fun ensurePrefs(context: Context? = null): SharedPreferences {
        prefs?.let { return it }
        val ctx = context ?: HarfApp.app ?: error("RojTranslatorPreferences not initialized")
        init(ctx)
        return prefs!!
    }

    fun reload() {
        val p = prefs ?: return
        _config.value = RojTranslatorConfig(
            mode = RojTranslationMode.fromId(p.getString(KEY_MODE, RojTranslationMode.TAP_BUBBLE.id)),
            tapTrigger = RojTapTrigger.fromId(p.getString(KEY_TAP_TRIGGER, RojTapTrigger.LONG_PRESS.id)),
            twoFingerHoldMs = p.getLong(KEY_TWO_FINGER_HOLD_MS, 1600L).coerceIn(800L, 3000L),
            cacheRetention = RojCacheRetention.fromId(
                p.getString(KEY_CACHE_RETENTION, RojCacheRetention.SEVEN_DAYS.id),
            ),
            fontStyle = RojFontStyle.fromId(p.getString(KEY_FONT_STYLE, RojFontStyle.NOTO_KUFI_BOLD.id)),
            fontScale = p.getFloat(KEY_FONT_SCALE, 1.0f).coerceIn(0.7f, 1.5f),
            erasePaddingScale = p.getFloat(KEY_ERASE_PADDING, 1.0f).coerceIn(0.7f, 1.5f),
            showQuickBar = p.getBoolean(KEY_SHOW_QUICK_BAR, true),
            autoFallbackTapToNav = p.getBoolean(KEY_FALLBACK_NAV, true),
            matchOriginalFontStyle = p.getBoolean(KEY_MATCH_FONT_STYLE, true),
            floatingBubbleEnabled = p.getBoolean(KEY_FLOATING_BUBBLE, false),
            floatingBubbleDwellMs = p.getLong(KEY_FLOATING_DWELL_MS, 650L).coerceIn(300L, 2500L),
            floatingBubbleRevertMode = RojFloatingRevertMode.fromId(
                p.getString(KEY_FLOATING_REVERT, RojFloatingRevertMode.SAME_BUBBLE_TOGGLE.id),
            ),
            volumeShortcut = RojVolumeShortcut.fromId(
                p.getString(KEY_VOLUME_SHORTCUT, RojVolumeShortcut.DISABLED.id),
            ),
            hideConflictNotice = p.getBoolean(KEY_HIDE_CONFLICT_NOTICE, false),
            cleaningMode = RojCleaningMode.fromId(p.getString(KEY_CLEANING_MODE, RojCleaningMode.SURGICAL_LINES.id)),
            footprintExpandPct = p.getInt(KEY_FOOTPRINT_EXPAND, 6).coerceIn(0, 15),
            lineMergeStrictness = p.getFloat(KEY_LINE_STRICTNESS, 0.5f).coerceIn(0f, 1f),
            panelPlacement = RojPanelPlacement.fromId(p.getString(KEY_PANEL_PLACEMENT, RojPanelPlacement.ABOVE_BOTTOM_BAR.id)),
            panelVisibility = p.getString("roj_visibility17", "work")?.let { if (it == "dot") "always" else it } ?: "work",
            pressMs = p.getLong("press25", 450L).coerceIn(250L, 900L),
            tolerance = p.getInt("tolerance25", 1).coerceIn(0, 2),
            onlyTranslate = p.getBoolean("onlyTranslate25", false),
            panelStyle = p.getString("style25", null) ?: when (p.getString("roj_visibility17", null)) {
                "dot" -> "dot"
                "always", "menu" -> "tools"
                else -> "status"
            },
            panelTone = p.getString("tone25", "theme") ?: "theme",
            panelAlpha = p.getFloat("alpha25", .90f).coerceIn(.25f, 1f),
            panelSize = RojPanelSize.fromId(p.getString(KEY_PANEL_SIZE, RojPanelSize.NORMAL.id)),
            panelButtonsOrder = p.getString(KEY_PANEL_BUTTONS, RojTranslatorConfig.DEFAULT_PANEL_BUTTONS) ?: RojTranslatorConfig.DEFAULT_PANEL_BUTTONS,
            mangaAutoTranslateMode = RojMangaAutoTranslateMode.fromId(p.getString(KEY_MANGA_AUTO_TR, RojMangaAutoTranslateMode.MANUAL.id)),
            watchButtonPosition = RojWatchButtonPosition.fromId(p.getString(KEY_WATCH_BTN_POS, RojWatchButtonPosition.CHAPTER_HEADER.id)),
            showOriginalFab = p.getBoolean(KEY_SHOW_ORIG_FAB, true),
            showChapterTranslateIcon = p.getBoolean(KEY_SHOW_CH_TR_ICON, true),
            enableNeuralModels = p.getBoolean(KEY_ENABLE_NEURAL, true),
            enableVisionAiRescue = p.getBoolean(KEY_ENABLE_VISION_RESCUE, false),
            ocrScript = p.getString("roj_script", "latin") ?: "latin",
            cleaningQuality = p.getString("roj_quality", "balanced") ?: "balanced",
            lookaheadPreloadEnabled = p.getBoolean(KEY_LOOKAHEAD_PRELOAD, false),
            cacheMaxSizeMb = p.getInt(KEY_CACHE_MAX_MB, 150).coerceIn(50, 500),
        )
    }

    fun setScript(script: String) {
        ensurePrefs().edit().putString("roj_script", script).apply()
        reload()
    }
    fun setQuality(quality: String) {
        ensurePrefs().edit().putString("roj_quality", quality).apply()
        reload()
    }
    fun followReading(enabled: Boolean) {
        val prev = _config.value.mode
        if (enabled && prev != RojTranslationMode.AUTO_PAGE) {
            ensurePrefs().edit().putString("roj_previous_mode", prev.id).apply()
        }
        setMode(if (enabled) RojTranslationMode.AUTO_PAGE else
            RojTranslationMode.fromId(ensurePrefs().getString("roj_previous_mode", "tap_bubble")))
    }

    fun setMode(mode: RojTranslationMode) {
        ensurePrefs().edit().putString(KEY_MODE, mode.id).apply()
        reload()
    }

    private fun update(change: android.content.SharedPreferences.Editor.() -> Unit) {
        ensurePrefs().edit().apply(change).apply()
        reload()
    }

    fun press(ms: Long) = update { putLong("press25", ms) }
    fun tolerance(value: Int) = update { putInt("tolerance25", value) }
    fun onlyTranslate(value: Boolean) = update { putBoolean("onlyTranslate25", value) }
    fun style(value: String) = update { putString("style25", value) }
    fun tone(value: String) = update { putString("tone25", value) }
    fun alpha(value: Float) = update { putFloat("alpha25", value) }

    fun setTapTrigger(trigger: RojTapTrigger) {
        ensurePrefs().edit().putString(KEY_TAP_TRIGGER, trigger.id).apply()
        reload()
    }

    fun setTwoFingerHoldMs(ms: Long) {
        ensurePrefs().edit().putLong(KEY_TWO_FINGER_HOLD_MS, ms.coerceIn(800L, 3000L)).apply()
        reload()
    }

    fun setCacheRetention(retention: RojCacheRetention) {
        ensurePrefs().edit().putString(KEY_CACHE_RETENTION, retention.id).apply()
        reload()
    }

    fun setFontStyle(style: RojFontStyle) {
        ensurePrefs().edit().putString(KEY_FONT_STYLE, style.id).apply()
        reload()
    }

    fun setFontScale(scale: Float) {
        ensurePrefs().edit().putFloat(KEY_FONT_SCALE, scale.coerceIn(0.7f, 1.5f)).apply()
        reload()
    }

    fun setErasePaddingScale(scale: Float) {
        ensurePrefs().edit().putFloat(KEY_ERASE_PADDING, scale.coerceIn(0.7f, 1.5f)).apply()
        reload()
    }

    fun setShowQuickBar(show: Boolean) {
        ensurePrefs().edit().putBoolean(KEY_SHOW_QUICK_BAR, show).apply()
        reload()
    }

    fun setAutoFallbackTapToNav(enabled: Boolean) {
        ensurePrefs().edit().putBoolean(KEY_FALLBACK_NAV, enabled).apply()
        reload()
    }

    fun setMatchOriginalFontStyle(enabled: Boolean) {
        ensurePrefs().edit().putBoolean(KEY_MATCH_FONT_STYLE, enabled).apply()
        reload()
    }

    fun setFloatingBubbleEnabled(enabled: Boolean) {
        ensurePrefs().edit().putBoolean(KEY_FLOATING_BUBBLE, enabled).apply()
        reload()
    }

    fun setFloatingBubbleDwellMs(ms: Long) {
        ensurePrefs().edit().putLong(KEY_FLOATING_DWELL_MS, ms.coerceIn(300L, 2500L)).apply()
        reload()
    }

    fun setFloatingBubbleRevertMode(mode: RojFloatingRevertMode) {
        ensurePrefs().edit().putString(KEY_FLOATING_REVERT, mode.id).apply()
        reload()
    }

    fun setVolumeShortcut(shortcut: RojVolumeShortcut) {
        ensurePrefs().edit().putString(KEY_VOLUME_SHORTCUT, shortcut.id).apply()
        reload()
    }

    fun setHideConflictNotice(hide: Boolean) {
        ensurePrefs().edit().putBoolean(KEY_HIDE_CONFLICT_NOTICE, hide).apply()
        reload()
    }

    fun setCleaningMode(mode: RojCleaningMode) {
        prefs?.edit()?.putString(KEY_CLEANING_MODE, mode.id)?.apply()
        _config.value = _config.value.copy(cleaningMode = mode)
    }

    fun setFootprintExpandPct(pct: Int) {
        val clamped = pct.coerceIn(0, 15)
        prefs?.edit()?.putInt(KEY_FOOTPRINT_EXPAND, clamped)?.apply()
        _config.value = _config.value.copy(footprintExpandPct = clamped)
    }

    fun setLineMergeStrictness(value: Float) {
        val clamped = value.coerceIn(0f, 1f)
        prefs?.edit()?.putFloat(KEY_LINE_STRICTNESS, clamped)?.apply()
        _config.value = _config.value.copy(lineMergeStrictness = clamped)
    }

    fun setPanelPlacement(v: RojPanelPlacement) {
        ensurePrefs().edit().putString(KEY_PANEL_PLACEMENT, v.id).apply()
        reload()
    }

    fun setVisibilityMode(mode: String) {
        ensurePrefs().edit().putString("roj_visibility17", mode).apply()
        reload()
    }

    fun setPanelSize(v: RojPanelSize) {
        ensurePrefs().edit().putString(KEY_PANEL_SIZE, v.id).apply()
        reload()
    }

    fun setPanelButtonsOrder(order: String) {
        ensurePrefs().edit().putString(KEY_PANEL_BUTTONS, order).apply()
        reload()
    }

    fun togglePanelButton(buttonId: String) {
        val list = _config.value.orderedPanelButtons().toMutableList()
        if (list.contains(buttonId)) {
            if (list.size > 1) list.remove(buttonId)
        } else {
            list.add(buttonId)
        }
        setPanelButtonsOrder(list.joinToString(","))
    }

    fun movePanelButton(buttonId: String, delta: Int) {
        val list = _config.value.orderedPanelButtons().toMutableList()
        val idx = list.indexOf(buttonId)
        if (idx >= 0) {
            val target = (idx + delta).coerceIn(0, list.lastIndex)
            if (target != idx) {
                val item = list.removeAt(idx)
                list.add(target, item)
                setPanelButtonsOrder(list.joinToString(","))
            }
        }
    }

    fun setMangaAutoTranslateMode(v: RojMangaAutoTranslateMode) {
        ensurePrefs().edit().putString(KEY_MANGA_AUTO_TR, v.id).apply()
        reload()
    }

    fun setWatchButtonPosition(v: RojWatchButtonPosition) {
        ensurePrefs().edit().putString(KEY_WATCH_BTN_POS, v.id).apply()
        reload()
    }

    fun setShowOriginalFab(v: Boolean) {
        ensurePrefs().edit().putBoolean(KEY_SHOW_ORIG_FAB, v).apply()
        reload()
    }

    fun setShowChapterTranslateIcon(v: Boolean) {
        ensurePrefs().edit().putBoolean(KEY_SHOW_CH_TR_ICON, v).apply()
        reload()
    }

    fun setEnableNeuralModels(v: Boolean) {
        ensurePrefs().edit().putBoolean(KEY_ENABLE_NEURAL, v).apply()
        reload()
    }

    fun setEnableVisionAiRescue(v: Boolean) {
        ensurePrefs().edit().putBoolean(KEY_ENABLE_VISION_RESCUE, v).apply()
        reload()
    }

    fun setLookaheadPreloadEnabled(v: Boolean) {
        ensurePrefs().edit().putBoolean(KEY_LOOKAHEAD_PRELOAD, v).apply()
        reload()
    }

    fun setCacheMaxSizeMb(mb: Int) {
        ensurePrefs().edit().putInt(KEY_CACHE_MAX_MB, mb.coerceIn(50, 500)).apply()
        reload()
    }
}
