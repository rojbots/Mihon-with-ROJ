package app.harf;

import eu.kanade.tachiyomi.ui.reader.roj.RojUi;

import android.content.*;
import android.os.*;
import org.json.*;

/** Opt-in bounded local phase measurements. No input or generated text is recorded. */
public final class RunMetrics {
  private static final java.util.ArrayDeque<String> recent = new java.util.ArrayDeque<>();

  public static synchronized void add(String phase, String model, JSONObject data) {
    if (!HarfApp.app.b("local_diagnostics", false)) return;
    try {
      data.put("phase", phase)
          .put("model", model)
          .put("abi", Build.SUPPORTED_ABIS[0])
          .put("threads", PerformancePolicy.threads())
          .put("nllbMemoryPolicy", HarfApp.app.s("nllb_memory", "auto"))
          .put("compactNllb", PerformancePolicy.compactNllb());
      PowerManager pm = HarfApp.app.getSystemService(PowerManager.class);
      data.put("thermalStatus", pm.getCurrentThermalStatus());
      Intent b =
          HarfApp.app.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
      if (b != null)
        data.put("batteryTemperatureC", b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10d);
      data.put("pssKiB", Debug.getPss()).put("backend", "CPU");
      recent.add(data.toString());
      while (recent.size() > 40) recent.removeFirst();
      HarfApp.app
          .prefs
          .edit()
          .putString("perf_v4", String.join("\n", recent))
          .putString("perf_model_" + model, data.toString())
          .putString("perf_phase_" + phase + "_" + model, data.toString())
          .apply();
    } catch (Exception ignored) {
    }
  }

  public static void load(String model, long ms, boolean reused) {
    try {
      add("model", model, new JSONObject().put("loadMs", ms).put("reusedWeights", reused));
    } catch (Exception ignored) {
    }
  }

  public static void generation(String model, double[] v) {
    try {
      add(
          "inference",
          model,
          new JSONObject()
              .put("prefillMs", v[1])
              .put("firstTokenMs", v[2])
              .put("decodeMs", v[3])
              .put("inputTokens", v[4])
              .put("reusedTokens", v[5])
              .put("outputTokens", v[6])
              .put("tokensPerSecond", v[3] > 0 ? v[6] * 1000 / v[3] : 0));
    } catch (Exception ignored) {
    }
  }

  public static void phase(String name, long since, int count) {
    try {
      add(
          name,
          "",
          new JSONObject()
              .put("elapsedMs", SystemClock.elapsedRealtime() - since)
              .put("regions", count));
    } catch (Exception ignored) {
    }
  }

  public static String summary(String model) {
    try {
      JSONObject x = new JSONObject(HarfApp.app.s("perf_phase_inference_" + model, "{}"));
      if (!x.has("firstTokenMs"))
        return HarfApp.app.t(RojUi.translate("لم يُقس على هذا الجهاز بعد"), "Not measured on this device yet");
      return HarfApp.app.t(RojUi.translate("آخر قياس على جهازك · أول رمز "), "Last on-device sample · first token ")
          + Math.round(x.getDouble("firstTokenMs"))
          + " ms · "
          + String.format(
              java.util.Locale.ROOT,
              "%.1f tok/s · PSS %.0f MiB",
              x.optDouble("tokensPerSecond", 0),
              x.optLong("pssKiB", 0) / 1024d);
    } catch (Exception e) {
      return "";
    }
  }

  public static String report() {
    return HarfApp.app.s("perf_v4", HarfApp.app.t(RojUi.translate("لا قياسات بعد"), "No measurements yet"));
  }

  public static synchronized void clear() {
    recent.clear();
    var edit = HarfApp.app.prefs.edit().remove("perf_v4");
    for (String key : HarfApp.app.prefs.getAll().keySet())
      if (key.startsWith("perf_model_") || key.startsWith("perf_phase_")) edit.remove(key);
    edit.apply();
  }
}
