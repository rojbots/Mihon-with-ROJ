package app.harf.translation;

import app.harf.HarfApp;
import java.nio.charset.StandardCharsets;

/** Exactly one requested batch owns this engine; model and KV memory close after the job. */
public final class GgufEngine implements AutoCloseable {
  static {
    System.loadLibrary("roj_local");
  }

  private long handle;
  private long serial, activeRequest;

  private final int format;
  private final String modelId;

  public GgufEngine(java.io.File model) throws Exception {
    this(model, app.harf.PerformancePolicy.threads(), "hy-mt2-q4");
  }

  public GgufEngine(java.io.File model, int threads, String id) throws Exception {
    modelId = id;
    format = ModelCatalog.format(id);
    handle = open(model.getAbsolutePath(), threads, HarfApp.app.n("local_context", 2048));
  }

  public void setThreads(int n) {
    if (handle != 0) threads(handle, n);
  }

  private static native void threads(long p, int n);

  public void clearSensitive() {
    if (handle != 0) clear(handle);
  }

  public double[] lastMetrics() {
    return metrics(handle);
  }

  public String raw(String prompt, CancelToken token) throws Exception {
    token.check();
    final long ticket;
    synchronized (this) {
      ticket = ++serial;
      activeRequest = ticket;
    }
    try (AutoCloseable hook =
        token.onCancel(
            () -> {
              synchronized (this) {
                if (handle != 0 && activeRequest == ticket) cancel(handle);
              }
            })) {
      String out =
          StandardCharsets.UTF_8
              .newDecoder()
              .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
              .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
              .decode(
                  java.nio.ByteBuffer.wrap(
                      generate(handle, prompt.getBytes(StandardCharsets.UTF_8), 768, format)))
              .toString()
              .trim();
      token.check();
      return out;
    } finally {
      synchronized (this) {
        if (activeRequest == ticket) activeRequest = 0;
      }
    }
  }

  public String translate(
      String text, String instructions, String glossary, String context, CancelToken token)
      throws Exception {
    return translate(text, instructions, glossary, context, "", token);
  }

  public String translate(
      String text,
      String instructions,
      String glossary,
      String context,
      String hints,
      CancelToken token)
      throws Exception {
    token.check();
    return raw(
        modelId.equals("hy15")
            ? LocalPrompt.plain(text)
            : LocalPrompt.single(text, instructions, glossary, context, hints),
        token);
  }

  @Override
  public synchronized void close() {
    if (handle != 0) {
      release(handle);
      handle = 0;
    }
  }

  private static native long open(String path, int threads, int context) throws java.io.IOException;

  private static native byte[] generate(long handle, byte[] prompt, int max, int format)
      throws java.io.IOException;

  private static native void clear(long handle);

  private static native double[] metrics(long handle);

  private static native void cancel(long handle);

  private static native void release(long handle);
}
