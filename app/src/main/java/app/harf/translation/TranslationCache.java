package app.harf.translation;

import java.util.*;

/** Bounded, short-lived RAM cache. No disk or automatic history. */
public final class TranslationCache {
  private record Item(String value, long time) {}

  private static final LinkedHashMap<String, Item> cache = new LinkedHashMap<>(32, .75f, true);

  public static synchronized String get(String key) {
    Item x = cache.get(key);
    if (x == null) return null;
    if (System.currentTimeMillis() - x.time() > 300000) {
      cache.remove(key);
      return null;
    }
    return x.value();
  }

  public static synchronized void put(String key, String value) {
    if (key.length() > 16000 || value.length() > 16000) return;
    cache.put(key, new Item(value, System.currentTimeMillis()));
    while (cache.size() > 160) cache.remove(cache.keySet().iterator().next());
  }

  public static synchronized void clear() {
    cache.clear();
  }
}
