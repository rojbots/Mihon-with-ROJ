package app.harf;

import android.app.ActivityManager;
import android.os.PowerManager;

/** Conservative on-device policy; no claimed device benchmark or GPU offload. */
public final class PerformancePolicy {
  public static boolean compactNllb(String mode, long totalBytes) {
    if (mode.equals("compact")) return true;
    if (mode.equals("speed")) return false;
    return totalBytes <= (8L << 30);
  }

  public static boolean compactNllb() {
    ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
    HarfApp.app.getSystemService(ActivityManager.class).getMemoryInfo(m);
    return compactNllb(HarfApp.app.s("nllb_memory", "auto"), m.totalMem);
  }

  public static int threads() {
    HarfApp a = HarfApp.app;
    int cores = Runtime.getRuntime().availableProcessors();
    if (!a.b("performance_auto", true))
      return Math.max(1, Math.min(8, Math.min(cores, a.n("local_threads", 4))));
    PowerManager p = a.getSystemService(PowerManager.class);
    if (p.isPowerSaveMode() || p.getCurrentThermalStatus() >= PowerManager.THERMAL_STATUS_MODERATE)
      return Math.min(2, cores);
    ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
    a.getSystemService(ActivityManager.class).getMemoryInfo(m);
    return m.lowMemory ? 1 : Math.min(4, cores);
  }
}
