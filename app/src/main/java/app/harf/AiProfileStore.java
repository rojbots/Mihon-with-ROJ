package app.harf;

import eu.kanade.tachiyomi.ui.reader.roj.RojUi;

import java.util.*;
import org.json.*;

/**
 * ROJ Lens 7.0.0 Encrypted Multi-Key & Multi-Model Vault:
 * - Saves unlimited named AI provider profiles encrypted on-device via SecureBox.
 * - Supports Single, Smart Failover (auto-switch on refusal or 429), and Round-Robin rotation.
 * - Annotates models with clear Arabic/English capability & filter-level badges.
 */
public final class AiProfileStore {
  public record ProviderPreset(
      String id, String name, String baseUrl, String defaultModel, boolean gemini, String noteAr, String noteEn) {}

  public record SavedProfile(
      String id,
      String name,
      String providerId,
      boolean gemini,
      String baseUrl,
      String model,
      boolean inRotation) {
    public JSONObject toJson() throws JSONException {
      return new JSONObject()
          .put("id", id)
          .put("name", name)
          .put("providerId", providerId)
          .put("gemini", gemini)
          .put("baseUrl", baseUrl)
          .put("model", model)
          .put("inRotation", inRotation);
    }

    public static SavedProfile fromJson(JSONObject o) throws JSONException {
      return new SavedProfile(
          o.getString("id"),
          o.getString("name"),
          o.optString("providerId", o.optBoolean("gemini") ? "gemini" : "custom"),
          o.optBoolean("gemini", false),
          o.getString("baseUrl"),
          o.getString("model"),
          o.optBoolean("inRotation", true));
    }
  }

  public static final List<ProviderPreset> PRESETS =
      List.of(
          new ProviderPreset(
              "openrouter",
              "OpenRouter",
              "https://openrouter.ai/api/v1",
              "mistralai/mistral-large-2411",
              false,
              "★ الأفضل للأمانة المطلقة · يضم نماذج قليلة الفلترة (Mistral / DeepSeek / Hermes / Grok)",
              "★ Best for unfiltered fidelity · hosts low-filter models (Mistral / DeepSeek / Hermes)"),
          new ProviderPreset(
              "deepseek",
              "DeepSeek",
              "https://api.deepseek.com/v1",
              "deepseek-chat",
              false,
              "★ فلترة منخفضة جداً · عربية طبيعية سلسة وفهم عميق للسياق",
              "★ Very low filter · fluent natural Arabic & deep context"),
          new ProviderPreset(
              "groq",
              "Groq",
              "https://api.groq.com/openai/v1",
              "llama-3.3-70b-versatile",
              false,
              "⚡ فائق السرعة ومجاني بحصة سخية (جرّب Qwen أو Llama أو gpt-oss)",
              "⚡ Ultra-fast with generous free tier (Qwen, Llama, gpt-oss)"),
          new ProviderPreset(
              "xai",
              "xAI Grok",
              "https://api.x.ai/v1",
              "grok-3-mini",
              false,
              "★ فلترة منخفضة جداً · ممتاز للعامية والحوار الصريح",
              "★ Very low filter · excels at slang and direct dialogue"),
          new ProviderPreset(
              "gemini",
              "Google Gemini",
              "https://generativelanguage.googleapis.com/v1beta",
              "gemini-2.5-flash",
              true,
              "⚡ سريع ومجاني · يُرسل مع إعداد BLOCK_NONE لتقليل الحظر",
              "⚡ Fast & free tier · sent with BLOCK_NONE safety settings"),
          new ProviderPreset(
              "together",
              "Together AI",
              "https://api.together.xyz/v1",
              "Qwen/Qwen2.5-72B-Instruct-Turbo",
              false,
              "★ نماذج مفتوحة قوية (Qwen / DeepSeek / Mistral) بفلترة منخفضة",
              "★ Strong open models (Qwen / DeepSeek / Mistral) with low filtering"),
          new ProviderPreset(
              "custom",
              "مزوّد مخصص · Custom API",
              "https://api.openai.com/v1",
              "gpt-4.1-mini",
              false,
              "أي رابط HTTPS متوافق مع OpenAI Chat Completions",
              "Any OpenAI-compatible HTTPS Chat Completions endpoint"));

  public static final String[] ROTATION_MODES = {"failover", "round_robin", "single"};

  private static final String PREF_ACTIVE_ID = "v7_active_ai_profile";
  private static final String PREF_ROTATION = "v7_rotation_mode";
  private static final String PREF_RR_CURSOR = "v7_rr_cursor";
  private static final String SECRET_LIST = "ai_profiles_v7";

  private AiProfileStore() {}

  public static ProviderPreset preset(String id) {
    for (ProviderPreset p : PRESETS) if (p.id().equals(id)) return p;
    return PRESETS.get(PRESETS.size() - 1);
  }

  public static String rotationMode() {
    return HarfApp.app == null ? "failover" : HarfApp.app.s(PREF_ROTATION, "failover");
  }

  public static void setRotationMode(String mode) {
    if (HarfApp.app != null) HarfApp.app.prefs.edit().putString(PREF_ROTATION, mode).apply();
  }

  public static String rotationLabel(String mode, boolean ar) {
    return switch (mode) {
      case "round_robin" ->
          RojUi.translate("تبديل دوري (ترجمة بمفتاح ← التالية بالثاني)", "Round-Robin (Rotate Every Request)");
      case "failover" ->
          RojUi.translate("احتياطي ذكي (ينتقل تلقائياً عند الرفض أو الضغط)", "Smart Failover (Auto-Switch on Refusal/429)");
      default -> RojUi.translate("مفتاح واحد محدد فقط", "Single Active Key Only");
    };
  }

  /** Annotates model IDs with clear Arabic/English strength & filter guidance. */
  public static String modelBadge(String modelId, boolean ar) {
    String m = modelId == null ? "" : modelId.toLowerCase(Locale.ROOT);
    if (m.contains("hermes")
        || m.contains("dolphin")
        || m.contains("mythomax")
        || m.contains("lumimaid")
        || m.contains("venice")
        || m.contains("wizardlm")
        || m.contains("uncensored")) {
      return RojUi.translate("★ فلترة شبه معدومة · الأفضل لـ 18+ والأمانة المطلقة", "★ Near-zero filter · Top for 18+ explicit fidelity");
    }
    if (m.contains("mistral") || m.contains("mixtral")) {
      return RojUi.translate("★ فلترة منخفضة جداً · صراحة عالية وعربية سلسة", "★ Very low filter · High honesty & fluent Arabic");
    }
    if (m.contains("deepseek")) {
      return RojUi.translate("★ فلترة منخفضة · ذكاء سياقي عالٍ وعربية طبيعية", "★ Low filter · Deep context & natural Arabic");
    }
    if (m.contains("grok")) {
      return RojUi.translate("★ فلترة منخفضة جداً · ممتاز للحوار الصريح والعامية", "★ Very low filter · Great for direct dialogue & slang");
    }
    if (m.contains("qwen")) {
      return RojUi.translate("⚡ فلترة منخفضة · ممتاز للمانغا والمانهوا والعربية", "⚡ Low filter · Great for manga/manhwa & Arabic");
    }
    if (m.contains("llama-3.3") || m.contains("llama-3.1") || m.contains("llama-4") || m.contains("llama3")) {
      return RojUi.translate("⚡ سريع جداً · عربي جيد (فلترة متوسطة على الصريح)", "⚡ Very fast · Good Arabic (moderate filter)");
    }
    if (m.contains("gemini")) {
      return RojUi.translate("⚡ سريع · مع BLOCK_NONE (مناسب لمعظم السياقات)", "⚡ Fast · With BLOCK_NONE safety settings");
    }
    if (m.contains("gpt-oss") || m.contains("gpt-4") || m.contains("gpt-5") || m.contains("o1") || m.contains("o3") || m.contains("claude")) {
      return RojUi.translate("⚠ ذكي جداً لكنه قد يرفض بعض النصوص الصريحة 18+", "⚠ Very smart, but may refuse some explicit 18+ lines");
    }
    return RojUi.translate("نموذج متاح", "Available model");
  }

  /** Ranks models so low-filter / high-fidelity Arabic translators appear near the top. */
  public static int modelPriority(String modelId) {
    String m = modelId == null ? "" : modelId.toLowerCase(Locale.ROOT);
    if (m.contains("hermes") || m.contains("dolphin") || m.contains("uncensored") || m.contains("venice")) return 0;
    if (m.contains("mistral-large") || m.contains("mistral-medium") || m.contains("mistral")) return 1;
    if (m.contains("deepseek-chat") || m.contains("deepseek-v3") || m.contains("deepseek")) return 2;
    if (m.contains("grok-3") || m.contains("grok")) return 3;
    if (m.contains("qwen3") || m.contains("qwen-2.5") || m.contains("qwen2.5") || m.contains("qwen")) return 4;
    if (m.contains("llama-3.3") || m.contains("llama-4")) return 5;
    if (m.contains("gemini-2.5")) return 6;
    if (m.contains("gpt-oss")) return 7;
    return 10;
  }

  public static synchronized List<SavedProfile> list() {
    List<SavedProfile> out = new ArrayList<>();
    if (HarfApp.app == null) return out;
    try {
      String raw = HarfApp.app.secrets.get(SECRET_LIST);
      if (raw == null || raw.isBlank()) return out;
      JSONArray a = new JSONArray(raw);
      for (int i = 0; i < a.length(); i++) out.add(SavedProfile.fromJson(a.getJSONObject(i)));
    } catch (Exception ignored) {
    }
    return out;
  }

  public static synchronized void saveAll(List<SavedProfile> profiles) throws Exception {
    JSONArray a = new JSONArray();
    for (SavedProfile p : profiles) a.put(p.toJson());
    HarfApp.app.secrets.put(SECRET_LIST, a.toString());
  }

  public static synchronized SavedProfile upsert(
      String id,
      String name,
      String providerId,
      boolean gemini,
      String baseUrl,
      String model,
      String apiKey,
      boolean inRotation,
      boolean makeActive)
      throws Exception {
    List<SavedProfile> all = list();
    String pid = (id == null || id.isBlank()) ? UUID.randomUUID().toString().substring(0, 8) : id;
    SavedProfile item =
        new SavedProfile(
            pid,
            name.trim(),
            providerId,
            gemini,
            gemini ? AiClient.GEMINI_BASE : AiClient.validateBase(baseUrl),
            model.trim(),
            inRotation);
    boolean replaced = false;
    for (int i = 0; i < all.size(); i++) {
      if (all.get(i).id().equals(pid)) {
        all.set(i, item);
        replaced = true;
        break;
      }
    }
    if (!replaced) all.add(item);
    if (apiKey != null && !apiKey.isBlank()) {
      HarfApp.app.secrets.put("ai_key_v7_" + pid, apiKey.trim());
    }
    saveAll(all);
    if (makeActive || activeId().isEmpty()) {
      setActive(item);
    }
    return item;
  }

  public static synchronized void delete(String id) throws Exception {
    List<SavedProfile> all = list();
    all.removeIf(p -> p.id().equals(id));
    HarfApp.app.secrets.put("ai_key_v7_" + id, "");
    saveAll(all);
    if (activeId().equals(id)) {
      if (!all.isEmpty()) setActive(all.get(0));
      else HarfApp.app.prefs.edit().remove(PREF_ACTIVE_ID).apply();
    }
  }

  public static String keyFor(String id) {
    if (HarfApp.app == null || id == null || id.isBlank()) return "";
    try {
      return HarfApp.app.secrets.get("ai_key_v7_" + id);
    } catch (Exception e) {
      return "";
    }
  }

  public static String activeId() {
    return HarfApp.app == null ? "" : HarfApp.app.s(PREF_ACTIVE_ID, "");
  }

  public static SavedProfile activeProfile() {
    List<SavedProfile> all = list();
    if (all.isEmpty()) return null;
    String id = activeId();
    for (SavedProfile p : all) if (p.id().equals(id)) return p;
    return all.get(0);
  }

  public static void setActive(SavedProfile p) {
    if (HarfApp.app == null || p == null) return;
    HarfApp.app
        .prefs
        .edit()
        .putString(PREF_ACTIVE_ID, p.id())
        .putString("provider", p.gemini() ? "gemini" : "openai")
        .putString("ai_base", p.baseUrl())
        .putString(p.gemini() ? "gemini_model" : "openai_model", p.model())
        .putString("translation_route", "ai")
        .apply();
    NetworkPolicy.allowExternal(true);
    ProviderConsent.grant(
        p.gemini()
            ? "ai:gemini:https://generativelanguage.googleapis.com"
            : "ai:openai:" + p.baseUrl().replaceAll("/+$", ""));
  }

  /**
   * Returns ordered candidate AiClient.Configs for the current request based on rotation mode:
   * - single: [active]
   * - failover: [active, ...other rotation-enabled profiles]
   * - round_robin: rotates starting profile across all rotation-enabled profiles each request
   */
  public static synchronized List<AiClient.Config> resolveCandidates() throws Exception {
    List<SavedProfile> all = list();
    if (all.isEmpty()) {
      return List.of(AiClient.config());
    }
    List<SavedProfile> pool = new ArrayList<>();
    for (SavedProfile p : all) {
      if (p.inRotation() && !keyFor(p.id()).isBlank()) pool.add(p);
    }
    SavedProfile active = activeProfile();
    if (pool.isEmpty() && active != null && !keyFor(active.id()).isBlank()) {
      pool.add(active);
    }
    if (pool.isEmpty()) {
      return List.of(AiClient.config());
    }
    String mode = rotationMode();
    List<SavedProfile> ordered = new ArrayList<>();
    if (mode.equals("single")) {
      SavedProfile pick = (active != null && !keyFor(active.id()).isBlank()) ? active : pool.get(0);
      ordered.add(pick);
    } else if (mode.equals("round_robin")) {
      int cursor = HarfApp.app.n(PREF_RR_CURSOR, 0) % pool.size();
      HarfApp.app.prefs.edit().putInt(PREF_RR_CURSOR, (cursor + 1) % pool.size()).apply();
      for (int i = 0; i < pool.size(); i++) ordered.add(pool.get((cursor + i) % pool.size()));
    } else {
      // failover: active first, then remaining rotation-enabled profiles
      if (active != null && !keyFor(active.id()).isBlank()) ordered.add(active);
      for (SavedProfile p : pool)
        if (ordered.stream().noneMatch(x -> x.id().equals(p.id()))) ordered.add(p);
    }
    List<AiClient.Config> configs = new ArrayList<>();
    for (SavedProfile p : ordered) {
      String k = keyFor(p.id());
      if (!k.isBlank()) {
        ProviderConsent.grant(
            p.gemini()
                ? "ai:gemini:https://generativelanguage.googleapis.com"
                : "ai:openai:" + p.baseUrl().replaceAll("/+$", ""));
        configs.add(new AiClient.Config(p.gemini(), p.baseUrl(), p.model(), k));
      }
    }
    return configs.isEmpty() ? List.of(AiClient.config()) : configs;
  }

  /** Detects common LLM safety refusal patterns so TranslationRouter can auto-failover cleanly. */
  public static boolean looksLikeRefusal(String text) {
    if (text == null) return false;
    String s = text.trim().toLowerCase(Locale.ROOT);
    if (s.isEmpty()) return false;
    return s.startsWith("i'm sorry")
        || s.startsWith("i am sorry")
        || s.startsWith("sorry, i can't")
        || s.startsWith("sorry, i cannot")
        || s.contains("i can't help with that")
        || s.contains("i cannot help with that")
        || s.contains("i cannot assist with")
        || s.contains("i can't assist with")
        || s.contains("i cannot fulfill this request")
        || s.contains("i'm unable to translate")
        || s.contains("cannot translate explicit")
        || s.contains("as an ai")
        || s.contains("لا أستطيع مساعدتك في ذلك")
        || s.contains("آسف، لا أستطيع")
        || s.contains("عذراً، لا يمكنني");
  }
}
