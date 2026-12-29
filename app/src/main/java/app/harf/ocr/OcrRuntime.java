package app.harf.ocr;

import android.content.Context;
import app.harf.HarfApp;
import java.util.concurrent.*;

/** Access only on HarfApp.io; a separate timer queues eviction onto the same executor. */
public final class OcrRuntime {
  private static volatile app.harf.translation.CancelToken activeToken;
  private static ScreenOcr engine;
  private static String mode = "";
  private static long version;
  private static final ScheduledExecutorService timer =
      Executors.newSingleThreadScheduledExecutor(
          r -> {
            Thread t = new Thread(r, "roj-ocr-idle");
            t.setDaemon(true);
            return t;
          });

  public static ScreenOcr acquire(Context c, app.harf.translation.CancelToken token)
      throws Exception {
    String m = HarfApp.app.s("ocr_quality", "ultra");
    if (engine == null || !m.equals(mode)) {
      clear();
      engine = new ScreenOcr(c);
      mode = m;
    }
    version++;
    activeToken = token;
    return engine;
  }

  public static void idle() {
    activeToken = null;
    long ticket = ++version;
    timer.schedule(
        () ->
            HarfApp.app.io.execute(
                () -> {
                  if (version == ticket) clear();
                }),
        Math.max(1, Math.min(180, HarfApp.app.n("model_idle_seconds", 90))),
        TimeUnit.SECONDS);
    if (HarfApp.app.n("model_idle_seconds", 90) == 0) clear();
  }

  public static void pressure() {
    var token = activeToken;
    if (token != null) token.cancel();
    release();
  }

  public static void release() {
    HarfApp.app.io.execute(OcrRuntime::clear);
  }

  private static void clear() {
    version++;
    if (engine != null)
      try {
        engine.close();
      } catch (Exception ignored) {
      }
    engine = null;
    mode = "";
  }
}
