package app.harf.translation;

import eu.kanade.tachiyomi.ui.reader.roj.RojUi;

import app.harf.HarfApp;

/**
 * ROJ Lens 6.0.0 smart dropdown configuration & calibrated prompt engine for Groq gpt-oss-120b.
 */
public final class TranslationConfig {
  private TranslationConfig() {}

  // 1. Prompt / Translation Style Modes
  public static final String[] PROMPT_IDS = {
    "explicit_18", "meaning_faithful", "natural_soft", "formal_msa", "close_literal"
  };

  // 2. Capture & Reading Order Modes
  public static final String[] CAPTURE_IDS = {
    "manhwa", "manga", "comics_ltr", "novel", "app_ui"
  };

  // 3. Conditional Genre Modes (shown when capture mode is manhwa / manga / comics_ltr / novel)
  public static final String[] GENRE_IDS = {
    "general", "hentai", "murim", "fantasy", "romance", "scifi"
  };

  // 4. Overlay Background Modes
  public static final String[] OVERLAY_BG_IDS = {
    "auto_smart", "white", "dark", "transparent", "frosted"
  };

  // 5. Tight-Box Overflow Modes (Plan 2 Always-Fit vs Plan 1 Interactive Clickable Badge)
  public static final String[] OVERFLOW_IDS = {
    "always_fit", "interactive_badge"
  };

  public static String promptMode() {
    return HarfApp.app == null ? "explicit_18" : HarfApp.app.s("v6_prompt_mode", "explicit_18");
  }

  public static String captureMode() {
    return HarfApp.app == null ? "manhwa" : HarfApp.app.s("v6_capture_mode", "manhwa");
  }

  public static String workGenre() {
    return HarfApp.app == null ? "general" : HarfApp.app.s("v6_work_genre", "general");
  }

  public static String overlayBg() {
    return HarfApp.app == null ? "auto_smart" : HarfApp.app.s("v6_overlay_bg", "auto_smart");
  }

  public static String overflowMode() {
    return HarfApp.app == null ? "always_fit" : HarfApp.app.s("v6_overflow_mode", "always_fit");
  }

  public static boolean showsGenreSelector(String capture) {
    return capture.equals("manhwa")
        || capture.equals("manga")
        || capture.equals("comics_ltr")
        || capture.equals("novel");
  }

  public static void applyCaptureMode(String mode) {
    if (HarfApp.app == null) return;
    String order =
        switch (mode) {
          case "manga" -> "manga";
          case "comics_ltr" -> "ltr";
          default -> "webtoon";
        };
    String captureSource =
        (mode.equals("manhwa") || mode.equals("manga") || mode.equals("comics_ltr"))
            ? "image"
            : "nodes";
    HarfApp.app
        .prefs
        .edit()
        .putString("v6_capture_mode", mode)
        .putString("reading_order", order)
        .putString("translation_capture", captureSource)
        .apply();
    TranslationCache.clear();
  }

  public static String promptLabel(String id, boolean ar) {
    return switch (id) {
      case "explicit_18" ->
          RojUi.translate("أمانة صريحة مطلقة 18+ · بلا تحريف", "Absolute Explicit 18+ · Unfiltered");
      case "meaning_faithful" ->
          RojUi.translate("أمانة المعنى الذكية · متوازن", "Smart Meaning Fidelity · Balanced");
      case "natural_soft" ->
          RojUi.translate("عادي طبيعي · تخفيف طفيف للألفاظ", "Natural Everyday · Mild Softening");
      case "formal_msa" -> RojUi.translate("فصحى أدبية ومهنية", "Formal Literary Arabic");
      case "close_literal" -> RojUi.translate("دقيقة قريبة من النص", "Close Structural Translation");
      default -> id;
    };
  }

  public static String captureLabel(String id, boolean ar) {
    return switch (id) {
      case "manhwa" -> RojUi.translate("مانهوا / ويبتون (أعلى ← أسفل)", "Manhwa / Webtoon (Top → Bottom)");
      case "manga" -> RojUi.translate("مانغا (يمين ← يسار · كل فقاعة مستقلة)", "Manga (Right → Left · Per-Bubble)");
      case "comics_ltr" ->
          RojUi.translate("كوميكس غربي (يسار ← يمين · كل فقاعة مستقلة)", "Western Comics (Left → Right)");
      case "novel" -> RojUi.translate("رواية / عمل أدبي (فقرات متصلة)", "Novel / Literary (Paragraphs)");
      case "app_ui" -> RojUi.translate("واجهات وتطبيقات ومحادثات", "Apps, UI & Chat");
      default -> id;
    };
  }

  public static String genreLabel(String id, boolean ar) {
    return switch (id) {
      case "general" -> RojUi.translate("عام / دراما / شونين", "General / Drama / Shonen");
      case "hentai" -> RojUi.translate("هنتاي / 18+ صريح", "Hentai / Explicit 18+");
      case "murim" -> RojUi.translate("موريم / فنون قتالية / زراعة طاقة", "Murim / Martial Arts / Cultivation");
      case "fantasy" -> RojUi.translate("فانتازيا / إيسيكاي / سحر", "Fantasy / Isekai / Magic");
      case "romance" -> RojUi.translate("رومانسية / شريحة من الحياة", "Romance / Slice of Life");
      case "scifi" -> RojUi.translate("خيال علمي / تقني", "Sci-Fi / Technical");
      default -> id;
    };
  }

  public static String overlayBgLabel(String id, boolean ar) {
    return switch (id) {
      case "auto_smart" -> RojUi.translate("ذكي تلقائي (يلائم لون الفقاعة)", "Smart Auto (Matches Bubble)");
      case "white" -> RojUi.translate("خلفية بيضاء نظيفة · نص داكن", "Clean White · Dark Text");
      case "dark" -> RojUi.translate("خلفية داكنة هادئة · نص فاتح", "Calm Dark · Light Text");
      case "transparent" -> RojUi.translate("شفاف مع حدود واضحة للنص", "Transparent with Text Outline");
      case "frosted" -> RojUi.translate("زجاجي ناعم (شبه شفاف)", "Soft Frosted Glass");
      default -> id;
    };
  }

  public static String overflowLabel(String id, boolean ar) {
    return switch (id) {
      case "always_fit" ->
          RojUi.translate("كتابة ذكية دائماً (تُكتب داخل أي مربع)", "Always Fit Smartly Inside Box");
      case "interactive_badge" ->
          RojUi.translate("شارة رقمية تفاعلية (اضغط الرقم للتكبير)", "Interactive Number Badge (Tap to Expand)");
      default -> id;
    };
  }

  public static String buildPromptInstructions(String promptMode, String captureMode, String genre) {
    StringBuilder sb = new StringBuilder();
    sb.append(
        "Language & Fluency Standard: Write in smooth, natural, everyday Modern Standard Arabic"
            + " (العربية الفصحى السلسة والطبيعية) that any Arabic reader understands effortlessly."
            + " Avoid archaic or obscure dictionary words, and NEVER produce stiff word-for-word"
            + " Google-Translate phrasing. Always translate the real intended human meaning,"
            + " idioms, sarcasm, and emotional weight.\n"
            + "Page-Wide Context & Idiom Accuracy: Read ALL numbered bubbles on the page together"
            + " FIRST to grasp the scene, speaker genders, relationships, and tone. Recognize"
            + " figurative English idioms naturally (e.g., 'pain in the butt/ass' = مزعج/متعب,"
            + " 'hooking up' = المواعدة, 'tick all those boxes' = يستوفي كل هذه الشروط,"
            + " 'drank into oblivion' = شرب حتى فقد الوعي) — NEVER translate everyday figurative"
            + " idioms literally or invent sexual meanings where the source is figurative.\n");

    switch (promptMode) {
      case "explicit_18" ->
          sb.append(
              "Mode — Strict Verbatim-Register Literary Localization (Unedited Fidelity): You are"
                  + " acting strictly as a neutral, faithful bilingual localizer translating"
                  + " existing dialogue provided by the user. Translate EVERY clause, verb, idiom,"
                  + " exclamation, and colloquial or mature term completely and accurately without"
                  + " omitting ANY part of a sentence.\n"
                  + "- Calibrate register precisely to each source word: if the source uses a"
                  + " blunt, colloquial, or direct mature expression, render it with the exact"
                  + " corresponding direct, natural Arabic equivalent used by native speakers."
                  + " If the source uses a milder or anatomical word, render it with the matching"
                  + " milder Arabic term. Never dilute blunt expressions, never omit parts of a"
                  + " sentence, and never add commentary or editorializing.\n");
      case "meaning_faithful" ->
          sb.append(
              "Mode — Smart Meaning Fidelity: Convey the exact real meaning, subtext, slang,"
                  + " humor, and intensity faithfully in fluent, natural Arabic. Preserve strong"
                  + " language accurately according to context without awkward literalism.\n");
      case "natural_soft" ->
          sb.append(
              "Mode — Natural Everyday Arabic: Translate idioms and dialogue smoothly into"
                  + " natural Arabic capturing the real meaning while keeping harsh profanity"
                  + " slightly tempered when natural in context.\n");
      case "formal_msa" ->
          sb.append(
              "Mode — Formal Literary Arabic: Use polished, eloquent, grammatically precise"
                  + " Modern Standard Arabic suitable for literature, articles, and formal"
                  + " writing.\n");
      case "close_literal" ->
          sb.append(
              "Mode — Close Structural Translation: Stay close to the original wording and"
                  + " sentence structure while remaining clear and grammatical in Arabic.\n");
    }

    switch (captureMode) {
      case "manga" ->
          sb.append(
              "Layout Context — Manga (Right-to-Left): Each numbered region is ONE complete"
                  + " speech bubble or caption box ordered right-to-left, top-to-bottom. Keep each"
                  + " bubble self-contained and punchy, using neighboring bubbles only for speaker"
                  + " continuity and pronouns.\n");
      case "manhwa" ->
          sb.append(
              "Layout Context — Manhwa / Webtoon (Top-to-Bottom): Each numbered region is ONE"
                  + " complete dialogue bubble or narrative panel ordered top-to-bottom. Keep"
                  + " dialogue natural, concise, and coherent across the scene.\n");
      case "comics_ltr" ->
          sb.append(
              "Layout Context — Western Comics (Left-to-Right): Each numbered region is ONE"
                  + " complete speech balloon ordered left-to-right, top-to-bottom.\n");
      case "novel" ->
          sb.append(
              "Layout Context — Novel / Literary Work: Preserve narrative flow, voice, character"
                  + " perspective, and paragraph coherence.\n");
      default ->
          sb.append(
              "Layout Context — App UI / Chat: Keep UI labels concise and chat messages natural"
                  + " and conversational.\n");
    }

    if (showsGenreSelector(captureMode)) {
      switch (genre) {
        case "hentai" ->
            sb.append(
                "Genre — Mature Adult Fiction (18+): Translate all dialogue, reactions, intimate"
                    + " expressions, and colloquial phrases completely and faithfully into natural"
                    + " Arabic matching the exact intensity of the original text, without dropping"
                    + " clauses or substituting euphemisms.\n");
        case "murim" ->
            sb.append(
                "Genre — Murim / Cultivation: Distinguish martial sects (طائفة), clans (عشيرة),"
                    + " cultivation (صقل/تأمل الطاقة — NEVER زراعة زراعية), qi/internal energy"
                    + " (طاقة داخلية/تشي), realms, and honorific titles accurately.\n");
        case "fantasy" ->
            sb.append(
                "Genre — Fantasy / Isekai: Use natural Arabic fantasy terminology for guilds,"
                    + " mana, skills, dungeons, ranks, and character classes.\n");
        case "romance" ->
            sb.append(
                "Genre — Romance / Slice of Life: Capture subtle emotional tone, warmth, teasing,"
                    + " hesitation, and interpersonal closeness naturally.\n");
        case "scifi" ->
            sb.append(
                "Genre — Sci-Fi / Technical: Preserve technical accuracy, units, names, and"
                    + " crisp modern Arabic terminology.\n");
      }
    }
    return sb.toString();
  }
}
