package app.harf;

import app.harf.ocr.Box;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.*;

/** Deterministic copy helpers. No network, guesses, translation or persistent text cache. */
public final class CopyText {
  public static boolean privateRegion(Unit unit, List<Box> privateBoxes) {
    for (Box b : privateBoxes) {
      float intersection =
          Math.max(0, Math.min(b.right(), unit.box.right()) - Math.max(b.left(), unit.box.left()))
              * Math.max(
                  0, Math.min(b.bottom(), unit.box.bottom()) - Math.max(b.top(), unit.box.top()));
      if (intersection > 0 && intersection >= area(unit.box) * .4f) return true;
    }
    return false;
  }

  /** Explicit preview only: pattern-based contact removal is not full anonymisation. */
  public static String redactContacts(String text) {
    String result = text;
    for (String email : extract(text, Kind.EMAILS)) result = result.replace(email, "[EMAIL]");
    for (String phone : extract(result, Kind.PHONES)) result = result.replace(phone, "[PHONE]");
    return result;
  }

  public record Unit(String text, Box box, boolean image, int confidence, boolean description) {
    public Unit(String text, Box box, boolean image, int confidence) {
      this(text, box, image, confidence, false);
    }
  }

  public static boolean maskable(Unit unit, float pageArea) {
    return !unit.image
        && !unit.description
        && !unit.text.contains("\uFFFC")
        && area(unit.box) <= pageArea * .20f;
  }

  public enum Kind {
    LINKS,
    EMAILS,
    PHONES
  }

  private static final Pattern LINKS =
      Pattern.compile("(?i)\\b(?:https?://|www\\.)[^\\s<>\\\"\\p{Cntrl}]+");
  private static final Pattern EMAILS =
      Pattern.compile(
          "(?i)(?<![\\w.+-])[\\w.!#$%&'*+/=?^`{|}~-]+@[\\p{L}\\p{N}](?:[\\p{L}\\p{N}.-]*[\\p{L}\\p{N}])?\\.[\\p{L}]{2,}(?![\\w-]|\\.[\\p{L}\\p{N}])");
  private static final Pattern PHONES =
      Pattern.compile(
          "(?<![\\p{L}\\p{N}])\\+?[\\p{Nd}](?:[\\p{Nd} ()\\-‐‑–.]{4,}[\\p{Nd}])(?![\\p{L}\\p{N}])");

  public static String normalized(String s) {
    return Normalizer.normalize(s, Normalizer.Form.NFKC)
        .replaceAll("\\s+", " ")
        .trim()
        .toLowerCase(Locale.ROOT);
  }

  private static float overlap(Box a, Box b) {
    return Math.max(0, Math.min(a.right(), b.right()) - Math.max(a.left(), b.left()))
        * Math.max(0, Math.min(a.bottom(), b.bottom()) - Math.max(a.top(), b.top()));
  }

  private static float area(Box a) {
    return Math.max(0, a.width()) * Math.max(0, a.height());
  }

  private static boolean samePlace(Unit a, Unit b) {
    return overlap(a.box, b.box) >= .7f * Math.max(1, Math.min(area(a.box), area(b.box)));
  }

  /** Preserve tree order, prefer exact semantic text; merge only spatially supported duplicates. */
  public static List<Unit> merge(List<Unit> semantic, List<Unit> image) {
    List<Unit> out = new ArrayList<>();
    for (Unit u : semantic)
      if (valid(u)
          && out.stream()
              .noneMatch(v -> samePlace(u, v) && normalized(u.text).equals(normalized(v.text))))
        out.add(u);
    for (Unit u : image) {
      if (!valid(u)) continue;
      String n = normalized(u.text);
      boolean duplicate =
          out.stream()
              .anyMatch(
                  v ->
                      samePlace(u, v)
                          && (normalized(v.text).equals(n)
                              || (!v.image
                                  && overlap(u.box, v.box) >= .9f * area(u.box)
                                  && containsWords(normalized(v.text), n))));
      if (!duplicate) out.add(u);
    }
    // Eliminate a tree container only when its entire text is reproduced by contained children.
    Set<Unit> parents = Collections.newSetFromMap(new IdentityHashMap<>());
    for (Unit p : out) {
      if (p.image) continue;
      List<Unit> children = new ArrayList<>();
      for (Unit c : out)
        if (c != p
            && !c.image
            && area(c.box) < area(p.box) * .9f
            && overlap(c.box, p.box) >= .95f * area(c.box)) children.add(c);
      if (children.size() > 1 && normalized(join(children, " ")).equals(normalized(p.text)))
        parents.add(p);
    }
    out.removeIf(parents::contains);
    // Pure image results use physical line order. Hybrid preserves exact tree order and inserts
    // image lines spatially.
    if (!semantic.isEmpty())
      for (int i = 0; i < out.size(); i++)
        if (out.get(i).image) {
          Unit u = out.remove(i);
          int at = 0;
          while (at < i && out.get(at).box.top() <= u.box.top()) at++;
          out.add(at, u);
        }
    return List.copyOf(out);
  }

  private static boolean containsWords(String s, String part) {
    int at = s.indexOf(part);
    while (at >= 0) {
      int end = at + part.length();
      if ((at == 0 || !Character.isLetterOrDigit(s.codePointBefore(at)))
          && (end == s.length() || !Character.isLetterOrDigit(s.codePointAt(end)))) return true;
      at = s.indexOf(part, at + 1);
    }
    return false;
  }

  private static boolean valid(Unit u) {
    return u != null && !u.text.isBlank() && area(u.box) > 0;
  }

  public static String join(List<Unit> units, String separator) {
    return String.join(
        separator, units.stream().map(Unit::text).collect(java.util.stream.Collectors.toList()));
  }

  public static List<String> extract(String text, Kind kind) {
    Matcher m = (kind == Kind.LINKS ? LINKS : kind == Kind.EMAILS ? EMAILS : PHONES).matcher(text);
    LinkedHashSet<String> out = new LinkedHashSet<>();
    while (m.find()) {
      String s = m.group();
      if (kind == Kind.LINKS) {
        while (!s.isEmpty() && ".,;:!?،؛。".indexOf(s.charAt(s.length() - 1)) >= 0)
          s = s.substring(0, s.length() - 1);
        while (s.endsWith(")")
            && s.chars().filter(c -> c == ')').count() > s.chars().filter(c -> c == '(').count())
          s = s.substring(0, s.length() - 1);
      }
      if (kind == Kind.PHONES) {
        long digits = s.codePoints().filter(Character::isDigit).count();
        if (digits < 7 || digits > 15 || s.matches("[0-9]{4}[-.][0-9]{2}[-.][0-9]{2}")) continue;
      }
      if (!s.isBlank()) out.add(s);
    }
    return List.copyOf(out);
  }

  /**
   * Explicit preview-only transformation: keep paragraphs, lists and punctuation; no spelling
   * guesses.
   */
  public static String unwrap(String text) {
    String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
    StringBuilder out = new StringBuilder();
    String previous = "";
    for (String raw : lines) {
      String line = raw.strip();
      if (out.length() > 0) {
        boolean paragraph =
            line.isEmpty()
                || previous.isEmpty()
                || line.matches("^(?:[-*•]|[0-9٠-٩]+[.)])\\s+.*")
                || previous.matches(".*[.!?؟:؛]$");
        out.append(paragraph ? '\n' : ' ');
      }
      out.append(line);
      previous = line;
    }
    return out.toString().strip();
  }

  public static BitSet within(List<Unit> units, Box selection) {
    BitSet bits = new BitSet();
    for (int i = 0; i < units.size(); i++) {
      Box b = units.get(i).box;
      if (overlap(b, selection) >= .25f * area(b)) bits.set(i);
    }
    return bits;
  }
}
