package app.harf.translation;

import java.util.*;
import java.util.regex.*;

/**
 * Optional conversational normalization, before a real sentence translation model. No
 * sentence-specific translation table. Ambiguous technical text can disable it.
 */
public final class EnglishNormalizer {
  private static final LinkedHashMap<String, String> SHORT = new LinkedHashMap<>();

  static {
    SHORT.put("idk", "I do not know");
    SHORT.put("ikr", "I know, right");
    SHORT.put("imo", "in my opinion");
    SHORT.put("imho", "in my humble opinion");
    SHORT.put("tbh", "to be honest");
    SHORT.put("btw", "by the way");
    SHORT.put("brb", "I will be right back");
    SHORT.put("rn", "right now");
    SHORT.put("asap", "as soon as possible");
    SHORT.put("plz", "please");
    SHORT.put("pls", "please");
    SHORT.put("thx", "thanks");
    SHORT.put("ty", "thank you");
    SHORT.put("cuz", "because");
    SHORT.put("coz", "because");
    SHORT.put("bc", "because");
    SHORT.put("bcs", "because");
    SHORT.put("wanna", "want to");
    SHORT.put("gonna", "going to");
    SHORT.put("gotta", "have to");
    SHORT.put("lemme", "let me");
    SHORT.put("gimme", "give me");
    SHORT.put("lov", "love");
    SHORT.put("luv", "love");
    SHORT.put("u", "you");
    SHORT.put("r", "are");
    SHORT.put("ya", "you");
    SHORT.put("im", "I am");
    SHORT.put("dont", "do not");
    SHORT.put("doesnt", "does not");
    SHORT.put("cant", "cannot");
    SHORT.put("wont", "will not");
    SHORT.put("isnt", "is not");
    SHORT.put("wasnt", "was not");
    SHORT.put("didnt", "did not");
    SHORT.put("ive", "I have");
  }

  private EnglishNormalizer() {}

  private static final Set<String> ACRONYMS =
      Set.of(
          "AI", "API", "CPU", "GPU", "DNA", "RNA", "NASA", "URL", "HTTP", "HTTPS", "USB", "HIV",
          "UK", "USA", "EU", "UN", "ATP", "ADP");

  /** ALL-CAPS comic OCR can badly degrade Marian; preserve original UI text and known acronyms. */
  public static String sentenceCase(String text) {
    long letters = text.chars().filter(c -> c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z').count();
    long capitals = text.chars().filter(c -> c >= 'A' && c <= 'Z').count();
    Matcher words = Pattern.compile("[A-Za-z]+(?:'[A-Za-z]+)?").matcher(text);
    int count = 0;
    while (words.find()) count++;
    if (letters < 8 || capitals < letters * .65 || count < 3) return text;
    List<int[]> protectedSpans = new ArrayList<>();
    Matcher spans =
        Pattern.compile("https?://\\S+|[\\w.+-]+@[\\w.-]+\\.\\w+|`[^`]*`|\\b[A-Z]-?\\d+\\b")
            .matcher(text);
    while (spans.find()) protectedSpans.add(new int[] {spans.start(), spans.end()});
    words.reset();
    StringBuffer out = new StringBuffer();
    int previous = 0;
    boolean first = true;
    while (words.find()) {
      String value = words.group();
      boolean protectedWord = false;
      for (int[] span : protectedSpans)
        if (words.start() >= span[0] && words.end() <= span[1]) {
          protectedWord = true;
          break;
        }
      if (!protectedWord && !ACRONYMS.contains(value)) {
        value = value.toLowerCase(Locale.ROOT);
        if (value.equals("i")) value = "I";
        else if (first || text.substring(previous, words.start()).matches("(?s).*[.!?]\\s*"))
          value = Character.toUpperCase(value.charAt(0)) + value.substring(1);
      }
      words.appendReplacement(out, Matcher.quoteReplacement(value));
      previous = words.end();
      first = false;
    }
    words.appendTail(out);
    return out.toString();
  }

  public static String normalize(String text) {
    List<String> keep = new ArrayList<>();
    Matcher m =
        Pattern.compile("https?://\\S+|[\\w.+-]+@[\\w.-]+\\.\\w+|`[^`]*`|\\b[A-Z]-?\\d+\\b")
            .matcher(text);
    StringBuffer protectedText = new StringBuffer();
    while (m.find()) {
      String marker = "ROJKEEPTOKEN" + keep.size() + "X";
      keep.add(m.group());
      m.appendReplacement(protectedText, marker);
    }
    m.appendTail(protectedText);
    String s = protectedText.toString();
    s =
        s.replaceAll(
                "(?i)\\bur(?=\\s+(?:happy|sad|right|wrong|late|ready|welcome|beautiful|cute|sure)\\b)",
                "you are")
            .replaceAll("(?i)\\bur\\b", "your");
    for (var e : SHORT.entrySet())
      s =
          s.replaceAll(
              "(?i)(?<![\\p{L}\\d_])" + Pattern.quote(e.getKey()) + "(?![\\p{L}\\d_])",
              Matcher.quoteReplacement(e.getValue()));
    s =
        s.replaceAll(
            "(?i)\\b(?:are|am|is)\\s+(love|like|hate|know|want|need)\\s+(me|you|him|her|us|them)\\b",
            "$1 $2");
    s = s.replaceAll("\\bi\\b", "I").replaceAll("[ \\t]+", " ").trim();
    for (int i = 0; i < keep.size(); i++) s = s.replace("ROJKEEPTOKEN" + i + "X", keep.get(i));
    return s;
  }
}
