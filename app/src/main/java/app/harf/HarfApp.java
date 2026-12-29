package app.harf;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import app.harf.ocr.OcrRuntime;
import app.harf.translation.LocalRuntime;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Bridge singleton hosting the ROJ Lens v10.0.0 engine inside ROJ for Mihon.
 * Extends ContextWrapper so all ported app.harf.* classes can call getAssets(),
 * getFilesDir(), getCacheDir(), getSharedPreferences(), etc. transparently.
 */
public final class HarfApp extends ContextWrapper {
  public static volatile HarfApp app;
  public final ExecutorService io = Executors.newSingleThreadExecutor();
  public final ExecutorService translation = Executors.newSingleThreadExecutor();
  public final ExecutorService network = Executors.newSingleThreadExecutor();
  public final SharedPreferences prefs;
  public final SecureBox secrets;
  public final HistoryStore history;

  private HarfApp(Context base) {
    super(base.getApplicationContext());
    prefs = getSharedPreferences("roj_harf_preferences", MODE_PRIVATE);
    secrets = new SecureBox(this);
    history = new HistoryStore(this, secrets);
    if (!prefs.contains("roj_mihon_initialized")) {
      prefs
          .edit()
          .putBoolean("roj_mihon_initialized", true)
          .putString("language", "ar")
          .putString("translation_route", "online")
          .putString("translation_provider", "google")
          .putString("translation_source", "auto")
          .putString("translation_target", "ar")
          .putString("work_genre", "manga")
          .putString("capture_mode", "manga")
          .putString("prompt_mode", "natural")
          .putBoolean("allow_external_text", true)
          .putBoolean("offline_lock", false)
          .putBoolean("sensitive_clipboard", false)
          .apply();
    }
  }

  public static synchronized void init(Context context) {
    if (app == null && context != null) {
      app = new HarfApp(context);
    }
  }

  public static void handleTrimMemory(int level) {
    if (app == null) return;
    if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
        || level == android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        || level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
      LocalRuntime.pressure();
      OcrRuntime.pressure();
      OcrEngine.instance.release();
    }
  }

  public static void handleLowMemory() {
    if (app == null) return;
    LocalRuntime.pressure();
    OcrRuntime.pressure();
    OcrEngine.instance.release();
  }

  public boolean arabic() {
    return "ar".equals(getResources().getConfiguration().getLocales().get(0).getLanguage());
  }

  public String t(String ar, String en) {
    return eu.kanade.tachiyomi.ui.reader.roj.RojUi.translate(ar, en);
  }

  public String s(String key, String fallback) {
    return prefs.getString(key, fallback);
  }

  public boolean b(String key, boolean fallback) {
    return prefs.getBoolean(key, fallback);
  }

  public int n(String key, int fallback) {
    return prefs.getInt(key, fallback);
  }
}
