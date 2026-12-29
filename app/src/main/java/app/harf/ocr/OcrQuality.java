package app.harf.ocr;

import java.util.*;

/**
 * ROJ Lens 9.1.0 OCR quality scoring, English-only script filtering (blocks Japanese/Korean/Chinese
 * SFX & artwork hallucinations), and multi-engine ensemble voting.
 */
public final class OcrQuality {
  private static final Set<String> COMMON_SHORT =
      Set.of(
          "a", "i", "am", "an", "as", "at", "be", "by", "do", "go", "he", "hi", "if", "in", "is",
          "it", "me", "my", "no", "of", "oh", "ok", "on", "or", "so", "to", "uh", "um", "up", "us",
          "we", "ah", "eh", "ha", "hm", "mm", "ow", "yo", "all", "and", "are", "but", "can", "cum",
          "did", "for", "get", "got", "had", "has", "her", "hey", "him", "his", "how", "its", "let",
          "man", "not", "now", "off", "one", "our", "out", "put", "run", "saw", "say", "see", "she",
          "too", "two", "use", "was", "way", "who", "why", "yes", "yet", "you", "ugh", "huh", "wow",
          "mmm", "ngh", "ahh", "ohh", "heh", "tch", "god", "sex", "ass", "fap");

  /** Returns true if text contains any CJK, Hiragana, Katakana, or Hangul characters. */
  public static boolean containsCjkOrKana(String text) {
    if (text == null || text.isEmpty()) return false;
    for (int i = 0; i < text.length(); ) {
      int cp = text.codePointAt(i);
      i += Character.charCount(cp);
      Character.UnicodeScript script = Character.UnicodeScript.of(cp);
      if (script == Character.UnicodeScript.HAN
          || script == Character.UnicodeScript.HIRAGANA
          || script == Character.UnicodeScript.KATAKANA
          || script == Character.UnicodeScript.HANGUL) {
        return true;
      }
    }
    return false;
  }

  /** Returns true if text is valid Latin/English script (blocks Japanese/Korean/Chinese SFX). */
  public static boolean isLatinScript(String text) {
    if (text == null || text.isBlank()) return false;
    if (containsCjkOrKana(text)) return false;
    int latin = 0, otherLetters = 0;
    for (int i = 0; i < text.length(); ) {
      int cp = text.codePointAt(i);
      i += Character.charCount(cp);
      if (Character.isLetter(cp)) {
        if ((cp >= 'A' && cp <= 'Z') || (cp >= 'a' && cp <= 'z')) latin++;
        else otherLetters++;
      }
    }
    int total = latin + otherLetters;
    if (total == 0) return false;
    return latin >= total * 0.85f;
  }

  /**
   * Stricter check for text detected OUTSIDE a known speech bubble (balloon < 0) so Japanese SFX
   * strokes misread by OCR as nonsense Latin strings ("kana gilob", "zaza") are rejected.
   */
  public static boolean isPlausibleEnglishOutsideBalloon(
      String text, float confidence, Set<String> lexicon) {
    if (!isLatinScript(text)) return false;
    String s = text.trim();
    if (confidence < 0.72f) return false;
    String[] tokens = s.split("\\s+");
    int validWords = 0, totalWords = 0;
    for (String tok : tokens) {
      String clean = tok.toLowerCase(Locale.ROOT).replaceAll("[^a-z']", "");
      if (clean.isEmpty()) continue;
      totalWords++;
      String base = clean.replace("'", "");
      // Check contraction stem too (e.g. "you're" -> "you", "he's" -> "he")
      String stem = clean.contains("'") ? clean.substring(0, clean.indexOf('\'')) : clean;
      if (COMMON_SHORT.contains(clean)
          || COMMON_SHORT.contains(base)
          || COMMON_SHORT.contains(stem)
          || (lexicon != null && (lexicon.contains(clean) || lexicon.contains(base) || lexicon.contains(stem)))) {
        validWords++;
      }
    }
    if (totalWords == 0) return false;
    // Require at least one real English word, and for multi-word lines at least half recognizable
    // (or very high confidence >= 0.90 for proper nouns / character names).
    if (validWords == 0) return confidence >= 0.93f && s.length() >= 4 && s.matches(".*[AEIOUYaeiouy].*");
    return validWords * 2 >= totalWords || confidence >= 0.88f;
  }

  public static float score(String text, float confidence) {
    String s = text == null ? "" : text.trim();
    if (s.isEmpty()) return 0;
    if (containsCjkOrKana(s)) return 0;
    int letters = 0;
    for (int i = 0; i < s.length(); ) {
      int cp = s.codePointAt(i);
      i += Character.charCount(cp);
      if ((cp >= 'A' && cp <= 'Z') || (cp >= 'a' && cp <= 'z')) letters++;
    }
    float value = confidence;

    boolean shortValid =
        s.matches("(?i)^(I|A)[.!?…'\"]*$") || s.matches("^[0-9]+[.!?%]*$");
    if (letters < 2 && !shortValid) value -= .30f;

    if (s.matches("(?s).*([A-Za-z])\\1{6,}.*")) value -= .30f;

    int bad = 0, words = 0;
    for (String w : s.split("\\s+")) {
      String clean = w.replaceAll("[^A-Za-z0-9]", "");
      if (clean.isEmpty()) continue;
      words++;
      if (clean.length() > 5
          && clean.matches("(?i)[bcdfghjklmnpqrstvwxz]+")
          && !clean.equals(clean.toUpperCase(Locale.ROOT))) bad++;
      if (clean.matches("(?i).*[a-z][0-9][a-z].*") && !clean.equals(clean.toUpperCase(Locale.ROOT)))
        bad++;
      if (clean.length() > 24) bad++;
    }
    if (words > 0) value -= Math.min(.35f, bad * .30f / words);
    if (letters < s.length() * .40f && !s.matches(".*[0-9].*") && !shortValid) value -= .22f;
    return Math.max(0, Math.min(1, value));
  }

  public static boolean reliable(String text, float confidence) {
    String s = text == null ? "" : text.trim();
    if (s.isEmpty() || !isLatinScript(s)) return false;
    return score(s, confidence) >= .56f;
  }

  public static boolean shouldAdoptAlternative(
      String primaryText, float primaryConf, String altText, float altConf) {
    if (altText == null || altText.isBlank() || !isLatinScript(altText)) return false;
    if (primaryText == null || primaryText.isBlank() || !isLatinScript(primaryText)) {
      return score(altText, altConf) >= .50f;
    }
    float pScore = score(primaryText, primaryConf);
    float aScore = score(altText, altConf);
    float agr = agreement(primaryText, altText);
    if (agr >= .90f) {
      int pSpaces = primaryText.trim().split("\\s+").length;
      int aSpaces = altText.trim().split("\\s+").length;
      if (aSpaces > pSpaces && aScore >= pScore - .05f) return true;
      return false;
    }
    return aScore > pScore + .08f;
  }

  public static float agreement(String a, String b) {
    String x = a.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", ""),
        y = b.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    if (x.isEmpty() || y.isEmpty()) return 0;
    int[] d = new int[y.length() + 1];
    for (int j = 0; j < d.length; j++) d[j] = j;
    for (int i = 1; i <= x.length(); i++) {
      int prev = d[0];
      d[0] = i;
      for (int j = 1; j <= y.length(); j++) {
        int old = d[j];
        d[j] =
            Math.min(
                Math.min(d[j] + 1, d[j - 1] + 1),
                prev + (x.charAt(i - 1) == y.charAt(j - 1) ? 0 : 1));
        prev = old;
      }
    }
    return 1 - (float) d[y.length()] / Math.max(x.length(), y.length());
  }
}
