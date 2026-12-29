package app.harf;

import eu.kanade.tachiyomi.ui.reader.roj.RojUi;

/** One enforcement point shared by old AI tools and every new external text route. */
public final class NetworkPolicy {
  private NetworkPolicy() {}

  private static final java.util.Map<javax.net.ssl.HttpsURLConnection, Boolean> connections =
      new java.util.concurrent.ConcurrentHashMap<>();

  public static void register(javax.net.ssl.HttpsURLConnection connection, boolean text) {
    connections.put(connection, text);
    // Close the revoke-before-registration race, before callers can connect or send bytes.
    try {
      if (text) requireExternal();
      else requireDownloads();
    } catch (SecurityException blocked) {
      connections.remove(connection);
      connection.disconnect();
      throw blocked;
    }
  }

  public static void unregister(javax.net.ssl.HttpsURLConnection connection) {
    connections.remove(connection);
  }

  public static void stopConnections(boolean all) {
    for (var e : connections.entrySet()) if (all || e.getValue()) e.getKey().disconnect();
  }

  public static void lock(boolean enabled) {
    HarfApp.app.prefs.edit().putBoolean("offline_lock", enabled).apply();
    if (enabled) stopConnections(true);
  }

  public static void allowExternal(boolean enabled) {
    HarfApp.app.prefs.edit().putBoolean("allow_external_text", enabled).apply();
    if (!enabled) stopConnections(false);
  }

  public static void requireDownloads() {
    if (HarfApp.app.b("offline_lock", false))
      throw new SecurityException(
          HarfApp.app.t(
              RojUi.translate("قفل عدم الاتصال مفعّل. عطّله للسماح بتنزيل الملفات."),
              "Offline lock is enabled. Disable it to download files."));
  }

  public static void requireExternal() {
    requireDownloads();
    if (!HarfApp.app.b("allow_external_text", false))
      throw new SecurityException(
          HarfApp.app.t(
              RojUi.translate("إرسال النص للخارج معطّل. فعّله صراحةً من الخصوصية بعد قراءة الإفصاح."),
              "External text processing is disabled. Enable it explicitly in Privacy after reading"
                  + " the disclosure."));
  }
}
