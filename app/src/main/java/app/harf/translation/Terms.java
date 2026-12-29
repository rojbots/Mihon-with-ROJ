package app.harf.translation;

import app.harf.HarfApp;
import java.util.*;
import java.util.regex.Pattern;
import org.json.*;

/** User-authored terms and exact corrections only; never automatically records translations. */
public final class Terms {
  public record Term(
      String source,
      String target,
      String aliases,
      String scope,
      String context,
      String exceptions,
      String notes,
      int priority,
      boolean possessive) {
    public Term(String source, String target, String aliases) {
      this(source, target, aliases, "*", "", "", "", 50, false);
    }

    public JSONObject json() throws JSONException {
      return new JSONObject()
          .put("source", source)
          .put("target", target)
          .put("aliases", aliases)
          .put("scope", scope)
          .put("context", context)
          .put("exceptions", exceptions)
          .put("notes", notes)
          .put("priority", priority)
          .put("possessive", possessive);
    }

    public static Term from(JSONObject o) throws JSONException {
      return new Term(
          o.getString("source"),
          o.getString("target"),
          o.optString("aliases", ""),
          o.optString("scope", "*"),
          o.optString("context", ""),
          o.optString("exceptions", ""),
          o.optString("notes", ""),
          o.optInt("priority", 50),
          o.optBoolean("possessive", false));
    }
  }

  public static List<Term> read() throws Exception {
    String raw = HarfApp.app.secrets.get("translation_terms_v2");
    List<Term> out = new ArrayList<>();
    if (raw.isEmpty()) return out;
    JSONArray a = new JSONArray(raw);
    for (int i = 0; i < a.length(); i++) {
      JSONObject o = a.getJSONObject(i);
      out.add(Term.from(o));
    }
    return out;
  }

  public static void save(List<Term> terms) throws Exception {
    if (terms.size() > 500) throw new IllegalArgumentException("Maximum 500 terms");
    for (Term t : terms)
      if (t.source().isBlank()
          || t.target().isBlank()
          || t.source().length() > 256
          || t.target().length() > 1024
          || t.aliases().length() > 4096
          || t.context().length() > 1000
          || t.exceptions().length() > 1000
          || t.notes().length() > 2000
          || t.scope().length() > 100
          || t.scope().isBlank()
          || t.priority() < 0
          || t.priority() > 1000) throw new IllegalArgumentException("Invalid term or aliases");
    JSONArray a = new JSONArray();
    for (Term t : terms) a.put(t.json());
    HarfApp.app.secrets.put("translation_terms_v2", a.toString());
    TranslationCache.clear();
  }

  public static String exact(String source) throws Exception {
    String raw = HarfApp.app.secrets.get("translation_corrections_v2");
    if (raw.isEmpty()) return null;
    return new JSONObject(raw).optString(key(source), null);
  }

  public static void correct(String source, String target) throws Exception {
    String raw = HarfApp.app.secrets.get("translation_corrections_v2");
    JSONObject o = raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
    o.put(key(source), target);
    if (o.length() > 500) throw new IllegalStateException("Correction limit: 500");
    HarfApp.app.secrets.put("translation_corrections_v2", o.toString());
    TranslationCache.clear();
  }

  public static JSONObject correctionsJson() throws Exception {
    String raw = HarfApp.app.secrets.get("translation_corrections_v2");
    return raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
  }

  public static void restoreCorrections(JSONObject value) throws Exception {
    if (value.length() > 500 || value.toString().length() > 800000)
      throw new IllegalArgumentException("Corrections file too large");
    java.util.Iterator<String> keys = value.keys();
    while (keys.hasNext()) {
      String key = keys.next();
      if (key.length() > 12000
          || !(value.get(key) instanceof String)
          || value.getString(key).length() > 12000)
        throw new IllegalArgumentException("Invalid exact correction");
    }
    HarfApp.app.secrets.put("translation_corrections_v2", value.toString());
    TranslationCache.clear();
  }

  public static void clearCorrections() throws Exception {
    HarfApp.app.secrets.put("translation_corrections_v2", "");
    TranslationCache.clear();
  }

  private static String key(String s) {
    return s.trim().replaceAll("\\s+", " ");
  }

  public static String apply(String source, String target, List<Term> custom, String domain) {
    String activeScope = domain;
    domain = domain.split("#", 2)[0];
    List<Term> terms = new ArrayList<>();
    if (domain.equals("murim")) {
      terms.add(new Term("cultivation", "صقل الطاقة", "الزراعة|زراعة"));
      terms.add(new Term("qi", "تشي", "تشى"));
      terms.add(new Term("sect", "الطائفة", "الفرقة|القطاع"));
    }
    if (domain.equals("science")) {
      terms.add(new Term("neural network", "الشبكة العصبية", "شبكة عصبية"));
      terms.add(new Term("machine learning", "تعلّم الآلة", "التعلم الآلي"));
    }
    terms.addAll(custom);
    terms.sort(Comparator.comparingInt(Term::priority).reversed());
    Set<String> handled = new HashSet<>();
    String out = target;
    for (Term term : terms)
      if (matches(source, term, activeScope)
          && handled.add(term.source().toLowerCase(Locale.ROOT))) {
        out =
            out.replaceAll(
                "(?iu)(?<![\\p{L}\\d])" + Pattern.quote(term.source()) + "(?![\\p{L}\\d])",
                java.util.regex.Matcher.quoteReplacement(inflect(source, term)));
        for (String alias : term.aliases().split("\\|"))
          if (!alias.isBlank()) {
            String inflected =
                inflect(
                    source,
                    new Term(
                        term.source(), alias.trim(), "", "*", "", "", "", 50, term.possessive()));
            if (!inflected.equals(alias.trim()))
              out =
                  out.replaceAll(
                      "(?u)(?<![\\p{L}\\d])" + Pattern.quote(inflected) + "(?![\\p{L}\\d])",
                      java.util.regex.Matcher.quoteReplacement(inflect(source, term)));
            out =
                out.replaceAll(
                    "(?u)(?<![\\p{L}\\d])" + Pattern.quote(alias.trim()) + "(?![\\p{L}\\d])",
                    java.util.regex.Matcher.quoteReplacement(inflect(source, term)));
          }
      }
    return out;
  }

  public static String direct(String source, List<Term> terms, String domain) {
    List<Term> ordered = new ArrayList<>(terms);
    ordered.sort(Comparator.comparingInt(Term::priority).reversed());
    for (Term t : ordered)
      if (matches(source, t, domain)) {
        String s = source.trim().replaceAll("[.!?]+$", "");
        if (s.equalsIgnoreCase(t.source())) return t.target();
        if (t.possessive()
            && Pattern.compile(
                    "(?iu)^(my|your|his|her|our|their)\\s+" + Pattern.quote(t.source()) + "$")
                .matcher(s)
                .matches()) return inflect(s, t);
      }
    return null;
  }

  public static boolean contains(String s, String q) {
    return !q.isBlank()
        && Pattern.compile("(?iu)(?<![\\p{L}\\d])" + Pattern.quote(q) + "(?![\\p{L}\\d])")
            .matcher(s)
            .find();
  }

  public static boolean matches(String source, Term t, String domain) {
    String[] scope = domain.split("#", 2);
    if (!t.scope().equals("*")
        && !t.scope().equals(scope[0])
        && !(scope.length > 1 && t.scope().equals("@" + scope[1]))) return false;
    if (!contains(source, t.source())) return false;
    if (!t.exceptions().isBlank())
      for (String e : t.exceptions().split("\\|"))
        if (e.trim().startsWith("=")
            ? Pattern.compile(
                    "(?<![\\p{L}\\d])" + Pattern.quote(e.trim().substring(1)) + "(?![\\p{L}\\d])")
                .matcher(source)
                .find()
            : contains(source, e.trim())) return false;
    if (!t.context().isBlank()) {
      boolean found = false;
      for (String k : t.context().split("\\|")) found |= contains(source, k.trim());
      if (!found) return false;
    }
    return true;
  }

  public static String guidance(String source, List<Term> terms, String domain) {
    List<Term> applicable = new ArrayList<>();
    for (Term t : terms) if (matches(source, t, domain)) applicable.add(t);
    applicable.sort(Comparator.comparingInt(Term::priority).reversed());
    Set<String> used = new HashSet<>();
    StringBuilder b =
        new StringBuilder(
            "Treat these entries as conceptual and stylistic preferences rather than rigid literal"
                + " substitutions: adapt wording naturally to fit sentence logic and Arabic"
                + " grammar. Higher numeric priority wins. Do not substitute a person's name"
                + " with a common noun.\n");
    int remaining = 3600;
    for (Term t : applicable) {
      if (!used.add(t.source().toLowerCase(Locale.ROOT))) continue;
      String line = t.source() + " → " + inflect(source, t) + ". " + t.notes() + "\n";
      if (line.length() < remaining) {
        b.append(line);
        remaining -= line.length();
      }
    }
    if (!used.contains("cock")
        && !used.contains("hen")
        && Pattern.compile("(?i)\\b(?:hens?|rooster|crowed|crowing)\\b").matcher(source).find())
      b.append(
          "In this context cock = ديك (a male bird); hens = دجاجات. Preserve the animals and their"
              + " actions.\n");
    if (source.matches("(?s).*\\bDick\\b.*"))
      b.append(
          "Dick is a person's name here; transliterate it as ديك, never as an anatomical word.\n");
    return b.toString();
  }

  public static String inflect(String source, Term t) {
    if (!t.possessive() || t.target().contains(" ")) return t.target();
    String suffix = "";
    for (String[] p :
        new String[][] {
          {"my", "ي"}, {"your", "ك"}, {"his", "ه"}, {"her", "ها"}, {"our", "نا"}, {"their", "هم"}
        })
      if (Pattern.compile("(?iu)\\b" + p[0] + "\\s+" + Pattern.quote(t.source()) + "\\b")
          .matcher(source)
          .find()) {
        suffix = p[1];
        break;
      }
    if (suffix.isEmpty()) return t.target();
    String stem = t.target().startsWith("ال") ? t.target().substring(2) : t.target();
    if (stem.endsWith("ة")) stem = stem.substring(0, stem.length() - 1) + "ت";
    return stem + suffix;
  }

  public static String instructions(List<Term> terms) {
    StringBuilder b = new StringBuilder();
    for (Term t : terms)
      b.append(t.source())
          .append(" → ")
          .append(t.target())
          .append(
              " [scope: "
                  + t.scope()
                  + "; context: "
                  + t.context()
                  + "; exceptions: "
                  + t.exceptions()
                  + "] "
                  + t.notes())
          .append('\n');
    return b.toString();
  }
}
