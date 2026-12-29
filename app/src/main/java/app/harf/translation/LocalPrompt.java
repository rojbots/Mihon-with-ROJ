package app.harf.translation;

/** Stable page prefix and explicit per-region source; no personal text is persisted here. */
public final class LocalPrompt {
  public static String single(
      String text, String instructions, String glossary, String context, String hints) {
    return "Translate English into Arabic. Return only the complete translation, no analysis.\n"
        + instructions
        + (glossary.isBlank()
            ? ""
            : "\nReference terminology (do not translate this list):\n" + glossary)
        + (context.isBlank() ? "" : "\nScene context only: " + context)
        + (hints.isBlank() ? "" : "\nMeaning hints for this region: " + hints)
        + "\n[Source Text]\n"
        + text;
  }

  public static String plain(String text) {
    return "Translate the following segment into Arabic, without additional explanation.\n\n"
        + text;
  }
}
