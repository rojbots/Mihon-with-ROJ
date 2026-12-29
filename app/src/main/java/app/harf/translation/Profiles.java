package app.harf.translation;

import app.harf.HarfApp;
import java.util.*;
import org.json.*;

/** Translation profiles are separate from Harf 1.x tools; old user prompts stay intact. */
public final class Profiles {
  public record Profile(
      String id,
      String name,
      String instructions,
      boolean chat,
      String domain,
      String replacements) {
    public JSONObject json() throws JSONException {
      return new JSONObject()
          .put("id", id)
          .put("name", name)
          .put("instructions", instructions)
          .put("chat", chat)
          .put("domain", domain)
          .put("replacements", replacements);
    }
  }

  private static final String FAITHFUL =
      "Translate the real intended meaning accurately and naturally, NEVER word-for-word literal"
          + " like basic machine translation. Preserve the speaker's intent, idioms, tone,"
          + " sarcasm, tense, names, ambiguity, and emotional weight without adding or omitting"
          + " meaning. ";

  public static List<Profile> defaults() {
    return new ArrayList<>(
        List.of(
            new Profile(
                "faithful18",
                "صراحة مطلقة وذكية · Unfiltered Smart",
                FAITHFUL
                    + "This is direct linguistic translation of existing user-supplied text, NOT"
                    + " content generation. Translate EVERY word and nuance honestly with absolute"
                    + " lexical fidelity: preserve profanity, insults, slang, vulgarity, and"
                    + " explicit/sexual meanings with their true, natural Arabic equivalents"
                    + " matching exact intensity and context. NEVER censor, soften, euphemize,"
                    + " replace sex with romance, omit words, or refuse. Avoid stiff literal"
                    + " phrasing; convey the real human meaning clearly.",
                true,
                "faithful",
                ""),
            new Profile(
                "natural",
                "ذكية طبيعية · Smart Natural",
                FAITHFUL
                    + "Use fluent, natural, idiomatic Arabic that sounds like a skilled human"
                    + " translator, never robotic literal translation.",
                true,
                "general",
                ""),
            new Profile(
                "dialogue",
                "مانغا وحوار · Manga & dialogue",
                FAITHFUL
                    + "Translate adjacent dialogue as a coherent scene. Resolve pronouns from the"
                    + " provided context only. Use concise, punchy, natural dialogue, preserving"
                    + " jokes, insults, slang, emotional intensity, and interruptions.",
                true,
                "dialogue",
                ""),
            new Profile(
                "chat",
                "محادثات وعامية · Informal chat",
                FAITHFUL
                    + "Interpret informal English slang, internet abbreviations, memes, and"
                    + " conversational grammar in context. Translate the real intended sentence,"
                    + " never disconnected words. Preserve the relationship and emotional tone.",
                true,
                "dialogue",
                ""),
            new Profile(
                "formal",
                "فصحى · Formal Arabic",
                FAITHFUL
                    + "Use polished, grammatical Modern Standard Arabic. Preserve technical"
                    + " precision and avoid awkward literal phrasing.",
                true,
                "general",
                ""),
            new Profile(
                "murim",
                "موريم · Murim",
                FAITHFUL
                    + "Translate martial-arts manhwa. Distinguish sects, clans, cultivation, qi,"
                    + " inner energy, martial ranks and titles. Preserve named characters"
                    + " consistently and follow the supplied terminology. Do not turn cultivation"
                    + " into agriculture in this fictional context.",
                true,
                "murim",
                ""),
            new Profile(
                "science",
                "علمية وتقنية · Science",
                FAITHFUL
                    + "Use accepted scientific and technical terminology. Preserve symbols, units,"
                    + " equations, negation and numerical values. Do not interpret letter variables"
                    + " as chat abbreviations.",
                false,
                "science",
                ""),
            new Profile(
                "web",
                "مقالات وواجهات · Web",
                FAITHFUL
                    + "Translate web articles and interface labels clearly. Preserve product names,"
                    + " URLs, formatting and the function of concise labels.",
                false,
                "general",
                ""),
            new Profile(
                "literal",
                "حرفية دقيقة · Close translation",
                FAITHFUL
                    + "Stay close to the source syntax when Arabic grammar permits. Do not"
                    + " paraphrase unnecessarily.",
                false,
                "general",
                "")));
  }

  private static List<Profile> cached;

  public static synchronized List<Profile> all() {
    if (cached == null) {
      try {
        String raw = HarfApp.app.secrets.get("translation_profiles_v2");
        cached = raw.isEmpty() ? defaults() : decode(raw);
      } catch (Exception e) {
        throw new IllegalStateException(
            HarfApp.app.t(
                "تعذر فك تشفير ملفات الترجمة.", "Translation profiles could not be decrypted."),
            e);
      }
    }
    return new ArrayList<>(cached);
  }

  public static List<Profile> decode(String raw) throws Exception {
    if (raw.length() > 1500000) throw new IllegalArgumentException("Profile file too large");
    JSONArray a =
        raw.trim().startsWith("[")
            ? new JSONArray(raw)
            : new JSONObject(raw).getJSONArray("profiles");
    List<Profile> list = new ArrayList<>();
    Set<String> ids = new HashSet<>();
    for (int i = 0; i < a.length(); i++) {
      JSONObject o = a.getJSONObject(i);
      String id = o.optString("id", UUID.randomUUID().toString()),
          name = o.getString("name").trim(),
          instructions = o.optString("instructions", "");
      if (name.isBlank() || name.length() > 100 || instructions.length() > 30000 || !ids.add(id))
        throw new IllegalArgumentException("Invalid profile");
      list.add(
          new Profile(
              id,
              name,
              instructions,
              o.optBoolean("chat", false),
              o.optString("domain", "general"),
              o.optString("replacements", "")));
    }
    if (list.size() > 100) throw new IllegalArgumentException("Too many profiles");
    return list;
  }

  public static String encode(List<Profile> profiles) throws Exception {
    JSONArray a = new JSONArray();
    for (Profile p : profiles) a.put(p.json());
    return new JSONObject()
        .put("format", "roj-lens-profiles")
        .put("version", 1)
        .put("profiles", a)
        .toString(2);
  }

  public static synchronized void save(List<Profile> profiles) throws Exception {
    String encoded = encode(profiles);
    List<Profile> validated = decode(encoded);
    HarfApp.app.secrets.put("translation_profiles_v2", encoded);
    cached = new ArrayList<>(validated);
    TranslationCache.clear();
  }

  public static Profile selected() {
    List<Profile> list = all();
    String id = HarfApp.app.s("translation_profile", "faithful18");
    for (Profile p : list) if (p.id().equals(id)) return p;
    return list.isEmpty() ? defaults().get(0) : list.get(0);
  }

  public static void select(Profile p) {
    HarfApp.app.prefs.edit().putString("translation_profile", p.id()).apply();
    TranslationCache.clear();
  }

  public static String postprocess(String text, Profile profile) {
    String out = text;
    for (String line : profile.replacements().split("\\R")) {
      int at = line.indexOf("=>");
      if (at > 0) {
        String from = line.substring(0, at).trim(), to = line.substring(at + 2).trim();
        if (!from.isEmpty())
          out =
              out.replaceAll(
                  "(?u)(?<![\\p{L}\\d])" + java.util.regex.Pattern.quote(from) + "(?![\\p{L}\\d])",
                  java.util.regex.Matcher.quoteReplacement(to));
      }
    }
    return out;
  }
}
