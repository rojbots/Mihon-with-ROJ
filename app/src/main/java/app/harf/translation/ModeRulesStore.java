package app.harf.translation;

import app.harf.HarfApp;
import java.util.*;
import org.json.*;

/**
 * ROJ Lens 8.0.0 Scoped Custom AI Rules & Notes:
 * Lets the user attach short translation notes/overrides strictly to a chosen Mode or Genre
 * (e.g. Hentai-only phrasing rules that NEVER leak into other modes).
 */
public final class ModeRulesStore {
  public record Rule(String id, String scope, String note) {
    public JSONObject toJson() throws JSONException {
      return new JSONObject().put("id", id).put("scope", scope).put("note", note);
    }

    public static Rule fromJson(JSONObject o) throws JSONException {
      return new Rule(
          o.optString("id", UUID.randomUUID().toString().substring(0, 8)),
          o.getString("scope"),
          o.getString("note"));
    }
  }

  public static final String[] SCOPES = {
    "genre:hentai",
    "mode:explicit_18",
    "genre:murim",
    "genre:fantasy",
    "genre:romance",
    "genre:scifi",
    "mode:meaning_faithful",
    "mode:natural_soft",
    "global"
  };

  private static final String SECRET_KEY = "ai_scoped_rules_v8";

  private ModeRulesStore() {}

  public static String scopeLabel(String scope, boolean ar) {
    return switch (scope) {
      case "genre:hentai" -> ar ? "تصنيف: هنتاي / 18+ صريح فقط" : "Genre: Hentai / 18+ Only";
      case "genre:murim" -> ar ? "تصنيف: موريم وفنون قتالية فقط" : "Genre: Murim Only";
      case "genre:fantasy" -> ar ? "تصنيف: فانتازيا وإيسيكاي فقط" : "Genre: Fantasy Only";
      case "genre:romance" -> ar ? "تصنيف: رومانسية فقط" : "Genre: Romance Only";
      case "genre:scifi" -> ar ? "تصنيف: خيال علمي وتقني فقط" : "Genre: Sci-Fi Only";
      case "mode:explicit_18" -> ar ? "أسلوب: أمانة صريحة مطلقة 18+ فقط" : "Mode: Explicit 18+ Only";
      case "mode:meaning_faithful" -> ar ? "أسلوب: أمانة المعنى فقط" : "Mode: Meaning Fidelity Only";
      case "mode:natural_soft" -> ar ? "أسلوب: عادي طبيعي فقط" : "Mode: Natural Soft Only";
      case "global" -> ar ? "عام (يطبق على جميع الأوضاع)" : "Global (All Modes)";
      default -> scope;
    };
  }

  public static synchronized List<Rule> all() {
    List<Rule> out = new ArrayList<>();
    if (HarfApp.app == null) return out;
    try {
      String raw = HarfApp.app.secrets.get(SECRET_KEY);
      if (raw == null || raw.isBlank()) return out;
      JSONArray a = new JSONArray(raw);
      for (int i = 0; i < a.length(); i++) out.add(Rule.fromJson(a.getJSONObject(i)));
    } catch (Exception ignored) {
    }
    return out;
  }

  public static synchronized void saveAll(List<Rule> rules) throws Exception {
    JSONArray a = new JSONArray();
    for (Rule r : rules) a.put(r.toJson());
    HarfApp.app.secrets.put(SECRET_KEY, a.toString());
    TranslationCache.clear();
  }

  public static synchronized void add(String scope, String note) throws Exception {
    String clean = note == null ? "" : note.trim();
    if (clean.isEmpty()) throw new IllegalArgumentException("Note cannot be empty");
    List<Rule> list = all();
    list.add(new Rule(UUID.randomUUID().toString().substring(0, 8), scope, clean));
    saveAll(list);
  }

  public static synchronized void delete(String id) throws Exception {
    List<Rule> list = all();
    list.removeIf(r -> r.id().equals(id));
    saveAll(list);
  }

  /** Pure helper for deterministic unit testing and runtime prompt assembly. */
  public static String filterRulesBlock(
      List<Rule> rules, String promptMode, String captureMode, String genre) {
    if (rules == null || rules.isEmpty()) return "";
    boolean story = TranslationConfig.showsGenreSelector(captureMode);
    String activeModeScope = "mode:" + promptMode;
    String activeGenreScope = story ? ("genre:" + genre) : "";
    StringBuilder sb = new StringBuilder();
    for (Rule r : rules) {
      String sc = r.scope();
      if ("global".equals(sc) || activeModeScope.equals(sc) || (!activeGenreScope.isEmpty() && activeGenreScope.equals(sc))) {
        if (sb.length() == 0) {
          sb.append("\nUser Custom Translation Notes (STRICTLY follow these exact preferences):\n");
        }
        sb.append("- ").append(r.note()).append('\n');
      }
    }
    return sb.toString();
  }

  public static String activeRulesBlock(String promptMode, String captureMode, String genre) {
    return filterRulesBlock(all(), promptMode, captureMode, genre);
  }
}
