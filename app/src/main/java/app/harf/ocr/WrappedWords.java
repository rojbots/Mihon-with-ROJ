package app.harf.ocr;

import java.util.*;
import java.util.regex.*;

/** Rejoins only known line-wrapped fragments; keeps unknown names/compounds and interruptions. */
public final class WrappedWords {
  private static final Pattern first = Pattern.compile("^([A-Za-z]+)(.*)$", Pattern.DOTALL);

  public static void append(StringBuilder previous, String next, Set<String> hints) {
    if (previous.length() == 0) {
      previous.append(next);
      return;
    }
    String old = previous.toString();
    var right = first.matcher(next);
    int end = old.length() - 1;
    if (end > 1
        && old.charAt(end) == '-'
        && Character.isLetter(old.charAt(end - 1))
        && right.matches()) {
      int start = end - 1;
      while (start > 0 && Character.isLetter(old.charAt(start - 1))) start--;
      String left = old.substring(start, end), tail = right.group(1);
      String joined = (left + tail).toLowerCase(Locale.ROOT);
      boolean suffix = tail.matches("(?i)(ing|ed|ly|tion|tions|ment|ments|ness|able|ity|ply)");
      if (tail.length() <= 5
          && hints.contains(joined)
          && (suffix
              || !hints.contains(left.toLowerCase(Locale.ROOT))
              || !hints.contains(tail.toLowerCase(Locale.ROOT)))) previous.deleteCharAt(end);
      previous.append(next);
      return;
    }
    previous.append(' ').append(next);
  }
}
