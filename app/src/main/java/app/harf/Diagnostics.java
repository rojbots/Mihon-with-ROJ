package app.harf;

/** Opt-in, text-free last-job measurements, stored locally only. */
public final class Diagnostics {
  public static void record(String stage, long started, int regions) {
    RunMetrics.phase(stage, started, regions);
    HarfApp a = HarfApp.app;
    if (!a.b("local_diagnostics", false)) return;
    android.os.Debug.MemoryInfo info = new android.os.Debug.MemoryInfo();
    android.os.Debug.getMemoryInfo(info);
    String line =
        stage
            + " · "
            + (android.os.SystemClock.elapsedRealtime() - started)
            + " ms · "
            + regions
            + " regions · PSS "
            + info.getTotalPss() / 1024
            + " MiB · Java "
            + (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1048576
            + " MiB · "
            + android.os.Build.SUPPORTED_ABIS[0];
    String old = a.s("diagnostics_v3", "");
    String[] lines = old.split("\n");
    StringBuilder out = new StringBuilder();
    for (int i = Math.max(0, lines.length - 9); i < lines.length; i++)
      if (!lines[i].isBlank()) out.append(lines[i]).append('\n');
    out.append(line);
    a.prefs.edit().putString("diagnostics_v3", out.toString()).apply();
  }

  public static String report() {
    return HarfApp.app.s(
        "diagnostics_v3",
        HarfApp.app.t(
            "لا قياسات بعد. فعّل الخيار وشغّل ترجمة.",
            "No measurements yet. Enable and run a translation."));
  }

  public static void clear() {
    HarfApp.app.prefs.edit().remove("diagnostics_v3").apply();
  }
}
