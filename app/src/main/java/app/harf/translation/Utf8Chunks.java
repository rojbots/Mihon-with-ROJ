package app.harf.translation;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Lossless, code-point-safe request boundaries for byte-limited translation APIs. */
public final class Utf8Chunks {
  public static List<String> split(String text, int limit) {
    if (limit < 4) throw new IllegalArgumentException("Byte limit must fit a Unicode code point");
    List<String> out = new ArrayList<>();
    int start = 0;
    while (start < text.length()) {
      int end = start, bytes = 0, boundary = -1;
      while (end < text.length()) {
        int cp = text.codePointAt(end);
        int n = new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8).length;
        if (bytes + n > limit) break;
        bytes += n;
        end += Character.charCount(cp);
        if (Character.isWhitespace(cp) || ".!?؛؟。".indexOf(cp) >= 0) boundary = end;
      }
      if (end < text.length() && boundary > start + (end - start) / 2) end = boundary;
      out.add(text.substring(start, end));
      start = end;
    }
    return out;
  }
}
