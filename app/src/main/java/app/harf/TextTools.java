package app.harf;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TextTools {
  private TextTools() {}

  public static String clean(String s) {
    return s.replace('\u00a0', ' ')
        .replaceAll("[\\t ]+", " ")
        .replaceAll(" *\\n *", "\n")
        .replaceAll("\\n{3,}", "\n\n")
        .trim();
  }

  public static String join(String s) {
    return s.replaceAll("(?<!\\n)\\n(?!\\n)", " ").replaceAll("[\\t ]+", " ").trim();
  }

  public static String diacritics(String s) {
    return s.replaceAll("[\u0610-\u061A\u064B-\u065F\u0670\u06D6-\u06ED\u0640]", "");
  }

  public static String uniqueLines(String s) {
    Set<String> lines = new LinkedHashSet<>();
    for (String l : s.split("\\R")) if (!l.trim().isEmpty()) lines.add(l.trim());
    return String.join("\n", lines);
  }

  public static String extract(String s, int mode) {
    String regex =
        mode == 0
            ? "https?://[^\\s<>\"\\u060C]+"
            : mode == 1
                ? "[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"
                : "(?<![\\p{L}\\d])\\+?[\\d\u0660-\u0669][\\d\u0660-\u0669"
                    + " ()-]{5,}[\\d\u0660-\u0669]";
    Set<String> matches = new LinkedHashSet<>();
    Matcher m = Pattern.compile(regex).matcher(s);
    while (m.find()) matches.add(m.group().replaceAll("[.,;!?]+$", ""));
    return String.join("\n", matches);
  }

  public static int words(String s) {
    return s.trim().isEmpty() ? 0 : s.trim().split("\\s+").length;
  }

  public static String prompt(String template, String text) {
    return template.contains("{{text}}")
        ? template.replace("{{text}}", text)
        : template + "\n\n" + text;
  }

  public static String transform(String s, int mode) {
    return switch (mode) {
      case 0 -> clean(s);
      case 1 -> join(s);
      case 2 -> uniqueLines(s);
      case 3 -> diacritics(s);
      case 4 -> s.toUpperCase(Locale.ROOT);
      case 5 -> s.toLowerCase(Locale.ROOT);
      case 6 -> extract(s, 0);
      case 7 -> extract(s, 1);
      case 8 -> extract(s, 2);
      default -> s;
    };
  }
}
