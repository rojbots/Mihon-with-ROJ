package app.harf;

import android.graphics.text.LineBreaker;
import android.text.*;

/** Measures every glyph and every line; prevents mid-word Arabic breaks and silent clipping. */
public final class OverlayTextFitter {
  public record Fit(StaticLayout layout, float size, boolean fits) {}

  public static Fit fit(
      String value,
      TextPaint paint,
      int width,
      int height,
      float minimum,
      float maximum,
      float spacing) {
    if (width < 1 || height < 1) return new Fit(null, minimum, false);
    float lo = minimum, hi = Math.max(minimum, maximum);
    StaticLayout smallest = layout(value, paint, width, minimum, spacing);
    if (!fits(smallest, value, height, width, false)) return new Fit(smallest, minimum, false);
    for (int i = 0; i < 10; i++) {
      float mid = (lo + hi) / 2;
      StaticLayout test = layout(value, paint, width, mid, spacing);
      if (fits(test, value, height, width, true)) lo = mid;
      else hi = mid;
    }
    StaticLayout finalLayout = layout(value, paint, width, lo, spacing);
    return new Fit(finalLayout, lo, fits(finalLayout, value, height, width, false));
  }

  private static boolean fits(
      StaticLayout l, String text, int h, int w, boolean rejectMidWordSplit) {
    if (l.getHeight() > h || l.getLineEnd(l.getLineCount() - 1) != text.length()) return false;
    int lines = l.getLineCount();
    for (int i = 0; i < lines; i++) {
      if (l.getLineWidth(i) > w + .5f) return false;
      if (rejectMidWordSplit && i < lines - 1) {
        int end = l.getLineEnd(i);
        if (end > 0 && end < text.length()) {
          char before = text.charAt(end - 1);
          char after = text.charAt(end);
          if (Character.isLetterOrDigit(before) && Character.isLetterOrDigit(after)) {
            return false;
          }
        }
      }
    }
    return true;
  }

  private static StaticLayout layout(
      String value, TextPaint p, int width, float size, float spacing) {
    p.setTextSize(size);
    return StaticLayout.Builder.obtain(value, 0, value.length(), p, width)
        .setAlignment(Layout.Alignment.ALIGN_CENTER)
        .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_RTL)
        .setIncludePad(true)
        .setLineSpacing(0, spacing)
        .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
        .setBreakStrategy(LineBreaker.BREAK_STRATEGY_HIGH_QUALITY)
        .build();
  }
}
