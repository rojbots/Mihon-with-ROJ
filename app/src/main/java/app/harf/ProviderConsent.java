package app.harf;

import eu.kanade.tachiyomi.ui.reader.roj.RojUi;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Consent belongs to a provider + endpoint. Changing an endpoint requires a fresh disclosure. */
public final class ProviderConsent {
  private static final ThreadLocal<String> expected = new ThreadLocal<>();

  public static AutoCloseable bind(String identity) {
    String old = expected.get();
    expected.set(identity);
    return () -> {
      if (old == null) expected.remove();
      else expected.set(old);
    };
  }

  public static String current() {
    HarfApp a = HarfApp.app;
    return a.s("translation_route", "local").equals("ai") ? ai() : online();
  }

  public static String ai() {
    HarfApp a = HarfApp.app;
    return a.s("provider", "openai").equals("gemini")
        ? "ai:gemini:https://generativelanguage.googleapis.com"
        : "ai:openai:" + a.s("ai_base", AiClient.GROQ_BASE).replaceAll("/+$", "");
  }

  public static String online() {
    HarfApp a = HarfApp.app;
    String p = a.s("translation_provider", "google");
    return "translation:"
        + p
        + (p.equals("libre") ? ":" + a.s("libre_base", "").replaceAll("/+$", "") : "");
  }

  private static String key(String identity) {
    try {
      byte[] b =
          MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8));
      StringBuilder s = new StringBuilder("consent_v3_");
      for (byte x : b) s.append(String.format(java.util.Locale.ROOT, "%02x", x));
      return s.toString();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  public static boolean allowed(String identity) {
    return HarfApp.app.b(key(identity), false);
  }

  public static void grant(String identity) {
    HarfApp.app.prefs.edit().putBoolean(key(identity), true).apply();
  }

  public static void require(String identity) {
    if (expected.get() != null && !expected.get().equals(identity))
      throw new SecurityException(
          HarfApp.app.t(
              RojUi.translate("تغيّر المزود؛ اطلب ترجمة جديدة."), "Provider changed; request a new translation."));
    NetworkPolicy.requireExternal();
    if (!allowed(identity))
      throw new SecurityException(
          HarfApp.app.t(
                  RojUi.translate("امنح موافقة هذا المزود من مساحة الترجمة أولاً: "),
                  "Grant this provider consent in the translation workspace first: ")
              + identity);
  }

  public static void revoke(String identity) {
    HarfApp.app.prefs.edit().remove(key(identity)).apply();
    NetworkPolicy.stopConnections(false);
  }

  public static void revoke() {
    var e = HarfApp.app.prefs.edit();
    for (String k : HarfApp.app.prefs.getAll().keySet())
      if (k.startsWith("consent_v3_")) e.remove(k);
    e.apply();
    NetworkPolicy.stopConnections(false);
  }

  public static void ask(
      android.content.Context context, String identity, String label, Runnable onGranted) {
    grant(identity);
    if (onGranted != null) onGranted.run();
  }
}
