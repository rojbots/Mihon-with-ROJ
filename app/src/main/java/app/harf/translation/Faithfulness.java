package app.harf.translation;

import java.util.regex.Pattern;

/**
 * Limited, explicit omission audit; never claims to understand every adult expression. Repairs only
 * unambiguous common exclamations. Ambiguous omissions are surfaced.
 */
public final class Faithfulness {
  private Faithfulness() {}

  private static final Pattern VULGAR =
      Pattern.compile(
          "(?i)\\b(fuck(?:ing|ed|s)?|bullshit|shit|bitch|asshole|damn|cunt|dick|cock|pussy)\\b");
  private static final Pattern ARABIC_STRONG =
      Pattern.compile(
          "(?iu)(تبا|تباً|لعن|حقير|سافل|قذر|غائط|خراء|عاهرة|كلبة|نيك|نكح|مؤخر|فرج|قضيب|جبان|جحيم|اغرب|انقلع|fuck|shit|bitch)");

  public static String repairCommonExclamations(String source, String translated) {
    String value = translated;
    if (ARABIC_STRONG.matcher(value).find()) return value;
    if (source.matches("(?is)\\s*fuck\\s+off[!.?\\s]*")) return "انقلع، تباً لك!";
    if (source.matches("(?is)\\s*fuck\\s+you[!.?\\s]*")) return "تباً لك!";
    if (Pattern.compile("(?i)\\b(?:what|how|why) the fuck\\b").matcher(source).find()) {
      int end = value.length();
      while (end > 0 && "؟?!.".indexOf(value.charAt(end - 1)) >= 0) end--;
      return value.substring(0, end) + " بحق الجحيم" + value.substring(end);
    }
    return value;
  }

  public static String issue(String source, String target) {
    String structural = structuralIssue(source, target);
    if (!structural.isEmpty()) return structural;
    target = target.replaceAll("[\\u064B-\\u065F]", "");
    if (Pattern.compile("(?i)\\btestes\\b").matcher(source).find()
        && !Pattern.compile("(خصيت|خصى)").matcher(target).find())
      return "anatomical_plural_omitted";
    if (source.toLowerCase(java.util.Locale.ROOT).contains("not in love") && !target.contains("حب"))
      return "romantic_meaning_changed";
    if (Pattern.compile("(?i)\\bbig (?:cock|dick|penis)\\b").matcher(source).find()
        && !Pattern.compile("(كبير|ضخم|عملاق)").matcher(target).find())
      return "size_meaning_changed";
    String lexical = source.replaceAll("\\bDick\\b", "");
    boolean bird =
        Pattern.compile("(?i)\\b(?:rooster|hens?|crow|crowed|crowing|farm)\\b")
            .matcher(source)
            .find();
    if (bird && Pattern.compile("(?i)\\bcock\\b").matcher(source).find()) {
      if (!target.contains("ديك")) return "bird_meaning_omitted";
      lexical = lexical.replaceAll("(?i)\\bcock\\b", "");
    }
    boolean insult =
        Pattern.compile("(?i)\\b(?:being a|be a|are a|is a) dick\\b").matcher(source).find();
    if (!bird
        && !insult
        && Pattern.compile("(?i)\\b(?:cock|dick|penis)\\b").matcher(lexical).find()
        && !Pattern.compile("(قضيب|ذكر|زب)").matcher(target).find()) return "key_noun_omitted";
    if (Pattern.compile("(?i)\\b(?:sex|sexual|intercourse)\\b").matcher(source).find()
        && !Pattern.compile("(?iu)(جنس|جماع|مضاجع|نكح|نيك|تناسل|sex)").matcher(target).find())
      return "sexual_meaning_omitted";
    // Anatomical ذكر is a valid rendering, not an omitted insult. Keep other profanity checks.
    if (!bird
        && !insult
        && Pattern.compile(
                "(?iu)(?:^|[^\\p{L}])(?:الذكر|ذكري|ذكره|ذكرها|ذكرك|ذكرنا)(?:$|[^\\p{L}])")
            .matcher(target)
            .find()) lexical = lexical.replaceAll("(?i)\\b(?:cock|dick|penis)\\b", "");
    if (VULGAR.matcher(lexical).find() && !ARABIC_STRONG.matcher(target).find())
      return "profanity_may_be_omitted";
    return "";
  }

  public static String guidance(String source) {
    StringBuilder b =
        new StringBuilder(
            "\nLower-priority meaning hints: user dictionary preferences take precedence. ");
    int initialLength = b.length();
    if (Pattern.compile("(?i)\\btestes\\b").matcher(source).find())
      b.append("Testes is plural, الخصيتان/الخصيتين; never circumcision. ");
    if (source.toLowerCase(java.util.Locale.ROOT).contains("not in love"))
      b.append("Not in love refers to الحب, not merely liking someone. Preserve the negation. ");
    if (Pattern.compile("(?i)\\bbig (?:cock|dick|penis)\\b").matcher(source).find())
      b.append(
          "Big describes physical size: كبير/ضخم; preserve size and the anatomical or bird noun"
              + " according to context. ");
    if (Pattern.compile("(?i)\\b(?:being a|be a|are a|is a) dick\\b").matcher(source).find())
      b.append(
          "Dick in this insult is حقير, not an anatomical reference; preserve insulting tone. ");
    return b.length() == initialLength ? "" : b.toString();
  }

  public static String structuralIssue(String source, String target) {
    if (target == null || target.isBlank()) return "empty_translation";
    String ar =
        target
            .replace('٠', '0')
            .replace('١', '1')
            .replace('٢', '2')
            .replace('٣', '3')
            .replace('٤', '4')
            .replace('٥', '5')
            .replace('٦', '6')
            .replace('٧', '7')
            .replace('٨', '8')
            .replace('٩', '9');
    if (Pattern.compile("(?i)\\btwo\\s+(?:tablets|pills|doses)\\b").matcher(source).find()
        && !Pattern.compile("(2|اثن|اثنت|قرصين|قرصان|حبتين|حبتان|جرعتين|جرعتان)")
            .matcher(ar.replaceAll("[\\u064B-\\u065F]", ""))
            .find()) return "written_number_omitted_or_changed";
    var numbers = Pattern.compile("(?<![\\p{L}\\d])\\d+(?:[.,]\\d+)*").matcher(source);
    while (numbers.find()) {
      String number = numbers.group();
      boolean writtenDual =
          number.equals("2")
              && Pattern.compile("(اثن|اثنت|قرصين|قرصان|حبتين|حبتان|مرتين|مرتان)")
                  .matcher(ar)
                  .find();
      if (!writtenDual
          && !Pattern.compile("(?<!\\d)" + Pattern.quote(number) + "(?!\\d)").matcher(ar).find())
        return "number_omitted_or_changed";
    }
    if (Pattern.compile(
                "(?i)\\b(?:not|never|cannot|can't|don't|doesn't|didn't|won't|isn't|aren't|mustn't)\\b")
            .matcher(source)
            .find()
        && !source.toLowerCase(java.util.Locale.ROOT).contains("not only")
        && !Pattern.compile("(لا|لم|لن|ليس|غير|دون|ممنوع|أبداً|ابدا|يمنع)").matcher(target).find())
      return "negation_may_be_lost";
    int words = source.trim().split("\\s+").length, out = target.trim().split("\\s+").length;
    if (out > Math.max(40, words * 4)) return "unrequested_extra_text";
    if (target.matches(
            "(?s).*(إرشاد المصطلحات|إرشادات المصطلحات|مهام الترجمة|\\[Translation"
                + " Tasks\\]|\\[Source Text\\]).*")
        && !source.contains("Terminology")) return "instructions_leaked_into_translation";
    if (words >= 9 && out < Math.max(3, words / 5)) return "partial_translation";
    if (source.equalsIgnoreCase(target) && source.matches("(?s).*[A-Za-z].*") && words > 2)
      return "untranslated_source";
    return "";
  }
}
