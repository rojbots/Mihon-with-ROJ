package app.harf.ocr;

/** Pinned Paddle English model: CTC blank, raw dictionary, then use_space_char training suffix. */
public final class CtcAlphabet {
  private CtcAlphabet() {}

  public static String[] fromMetadata(String metadata) {
    String[] rows = metadata.split("\n");
    String[] alphabet = new String[rows.length + 2];
    alphabet[0] = "";
    System.arraycopy(rows, 0, alphabet, 1, rows.length);
    // The model's training/export appends a space class even if the raw dictionary has one.
    alphabet[alphabet.length - 1] = " ";
    return alphabet;
  }
}
