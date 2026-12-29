package app.harf.translation;

import java.util.*;

/**
 * ROJ Lens 8.0.0 RAM-only Chapter & Character Memory Session:
 * - Explicitly started/stopped from the floating bubble or settings.
 * - Remembers recent translated dialogue & character pronouns across pages in RAM only.
 * - Immediately wiped when stopped or when the floating bubble is closed/hidden.
 */
public final class ChapterMemory {
  private static final int MAX_PAGES = 8;
  private static final int MAX_CHARS = 2400;

  private static boolean active = false;
  private static final Deque<String> pages = new ArrayDeque<>();

  private ChapterMemory() {}

  public static synchronized void start() {
    pages.clear();
    active = true;
    TranslationCache.clear();
  }

  public static synchronized void stop() {
    active = false;
    pages.clear();
  }

  public static synchronized boolean isActive() {
    return active;
  }

  public static synchronized int pageCount() {
    return pages.size();
  }

  public static synchronized void recordPage(List<String> sources, List<String> translations) {
    if (!active || sources == null || translations == null) return;
    StringBuilder page = new StringBuilder();
    int n = Math.min(sources.size(), translations.size());
    for (int i = 0; i < n; i++) {
      String src = sources.get(i) == null ? "" : sources.get(i).trim();
      String tr = translations.get(i) == null ? "" : translations.get(i).trim();
      if (src.isEmpty() || tr.isEmpty()) continue;
      if (page.length() > 0) page.append(" | ");
      page.append(src).append(" => ").append(tr);
      if (page.length() > 420) break;
    }
    if (page.length() == 0) return;
    if (pages.size() >= MAX_PAGES) pages.removeFirst();
    pages.addLast(page.toString());
  }

  public static synchronized String promptBlock() {
    if (!active || pages.isEmpty()) return "";
    StringBuilder sb = new StringBuilder();
    int idx = 1;
    for (String p : pages) {
      sb.append("P").append(idx++).append(": ").append(p).append('\n');
    }
    String raw = sb.toString();
    if (raw.length() > MAX_CHARS) raw = raw.substring(raw.length() - MAX_CHARS);
    return "\nActive Chapter & Character Memory (RAM-only continuity — keep character names,"
        + " genders, pronouns, and tone strictly consistent with these prior pages):\n"
        + raw;
  }
}
