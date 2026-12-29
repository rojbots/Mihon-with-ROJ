package app.harf.translation;

import android.content.Context;
import app.harf.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.ReentrantLock;

/** One model, one owner. Idle retention holds weights, never prompts/KV. */
public final class LocalRuntime {
  private static final ReentrantLock lock = new ReentrantLock();
  private static final ScheduledExecutorService timer =
      Executors.newSingleThreadScheduledExecutor(
          r -> {
            Thread t = new Thread(r, "roj-model-idle");
            t.setDaemon(true);
            return t;
          });
  private static volatile CancelToken activeToken;
  private static GgufEngine gguf;
  private static MarianEngine opus;
  private static volatile String current = "";
  private static int threads, context;
  private static long generation;
  private static boolean compact;

  public static Lease acquire(Context c, String id) throws Exception {
    lock.lockInterruptibly();
    try {
      int requested = PerformancePolicy.threads();
      boolean requestedCompact = id.equals("nllb600") && PerformancePolicy.compactNllb();
      boolean reused =
          id.equals(current)
              && (gguf != null || threads == requested)
              && context == HarfApp.app.n("local_context", 2048)
              && compact == requestedCompact;
      long started = android.os.SystemClock.elapsedRealtime();
      if (!reused) {
        dispose();
        if (ModelCatalog.onnx(id)) opus = new MarianEngine(c, id, requestedCompact);
        else gguf = new GgufEngine(ModelCatalog.weights(c, id), requested, id);
        compact = requestedCompact;
        current = id;
        threads = requested;
        context = HarfApp.app.n("local_context", 2048);
      }
      if (reused && gguf != null && threads != requested) {
        gguf.setThreads(requested);
        threads = requested;
      }
      generation++;
      return new Lease(
          gguf, opus, reused, reused ? 0 : android.os.SystemClock.elapsedRealtime() - started);
    } catch (Exception | Error e) {
      dispose();
      lock.unlock();
      throw e;
    }
  }

  public static final class Lease implements AutoCloseable {
    public final GgufEngine gguf;
    public final MarianEngine opus;
    public final boolean reused;
    public final long loadMs;
    private boolean closed;

    private Lease(GgufEngine g, MarianEngine m, boolean r, long l) {
      gguf = g;
      opus = m;
      reused = r;
      loadMs = l;
    }

    public void bind(CancelToken token) {
      activeToken = token;
    }

    public void close() {
      if (closed) return;
      closed = true;
      activeToken = null;
      try {
        if (gguf != null) gguf.clearSensitive();
        long ticket = ++generation;
        int ttl = HarfApp.app.n("model_idle_seconds", 90);
        if (ttl <= 0) dispose();
        else timer.schedule(() -> expire(ticket), Math.min(180, ttl), TimeUnit.SECONDS);
      } finally {
        lock.unlock();
      }
    }
  }

  private static void expire(long ticket) {
    if (!lock.tryLock()) return;
    try {
      if (ticket == generation) {
        dispose();
        TranslationCache.clear();
      }
    } finally {
      lock.unlock();
    }
  }

  private static void dispose() {
    if (gguf != null) gguf.close();
    if (opus != null)
      try {
        opus.close();
      } catch (Exception ignored) {
      }
    gguf = null;
    opus = null;
    current = "";
    threads = 0;
  }

  public static void pressure() {
    CancelToken token = activeToken;
    if (token != null) token.cancel();
    release();
  }

  public static void releaseNow() {
    lock.lock();
    try {
      generation++;
      dispose();
      TranslationCache.clear();
    } finally {
      lock.unlock();
    }
  }

  public static void release() {
    timer.execute(
        () -> {
          lock.lock();
          try {
            generation++;
            dispose();
            TranslationCache.clear();
          } finally {
            lock.unlock();
          }
        });
  }

  public static String status() {
    return current.isEmpty() ? HarfApp.app.t("لا نموذج مقيم", "No resident model") : current;
  }
}
