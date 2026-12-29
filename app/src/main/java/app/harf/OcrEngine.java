package app.harf;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import app.harf.ocr.Box;
import app.harf.translation.CancelToken;
import com.googlecode.tesseract.android.TessBaseAPI;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.ReentrantLock;

/**
 * One local OCR handle, language-aware, idle-evicted; image/text native buffers cleared after each
 * run.
 */
public final class OcrEngine {
  public record Result(
      String text,
      int confidence,
      List<CopyText.Unit> lines,
      List<CopyText.Unit> words,
      long loadMs,
      long recognitionMs,
      boolean warm) {
    public Result(String text, int confidence) {
      this(text, confidence, List.of(), List.of(), 0, 0, false);
    }
  }

  public static final OcrEngine instance = new OcrEngine();
  private final ReentrantLock serial = new ReentrantLock();
  private final Object state = new Object();
  private TessBaseAPI api;
  private String language = "";
  private CancelToken active, legacy;
  private long generation;
  private final ScheduledExecutorService timer =
      Executors.newSingleThreadScheduledExecutor(
          r -> {
            Thread t = new Thread(r, "roj-copy-ocr-idle");
            t.setDaemon(true);
            return t;
          });

  public void cancel() {
    synchronized (state) {
      if (legacy != null) legacy.cancel();
    }
  }

  public void release() {
    synchronized (state) {
      generation++;
      if (active != null) active.cancel();
    }
    timer.execute(this::releaseIdle);
  }

  private void releaseIdle() {
    serial.lock();
    try {
      synchronized (state) {
        dispose();
        generation++;
      }
    } finally {
      serial.unlock();
    }
  }

  private void dispose() {
    if (api != null) api.recycle();
    api = null;
    language = "";
  }

  public static Bitmap decode(Context c, Uri uri) throws Exception {
    return ImageDecoder.decodeBitmap(
        ImageDecoder.createSource(c.getContentResolver(), uri),
        (decoder, info, source) -> {
          int w = info.getSize().getWidth(), h = info.getSize().getHeight();
          double scale = Math.min(1, 2560.0 / Math.max(w, h));
          decoder.setTargetSize(Math.max(1, (int) (w * scale)), Math.max(1, (int) (h * scale)));
          decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
  }

  private static void models(Context c, String language) throws IOException {
    File data = new File(c.getFilesDir(), "ocr/tessdata");
    if (!data.isDirectory() && !data.mkdirs()) throw new IOException("OCR storage unavailable");
    for (String lang : language.split("\\+")) {
      if (!Set.of("eng", "ara").contains(lang)) throw new IOException("Unsupported OCR language");
      File target = new File(data, lang + ".traineddata");
      try (var afd = c.getAssets().openFd("tessdata/" + lang + ".traineddata")) {
        if (target.isFile() && target.length() == afd.getLength()) continue;
      }
      File temp = new File(data, lang + ".tmp");
      try (InputStream in = c.getAssets().open("tessdata/" + lang + ".traineddata");
          FileOutputStream out = new FileOutputStream(temp)) {
        byte[] chunk = new byte[65536];
        int n;
        while ((n = in.read(chunk)) != -1) out.write(chunk, 0, n);
        out.getFD().sync();
      }
      if (!temp.renameTo(target)) throw new IOException("OCR model installation failed");
    }
  }

  public Result recognize(Context c, Bitmap bitmap) throws Exception {
    CancelToken token = new CancelToken();
    synchronized (state) {
      legacy = token;
    }
    try {
      return recognize(c, bitmap, token);
    } finally {
      synchronized (state) {
        if (legacy == token) legacy = null;
      }
    }
  }

  public Result recognize(Context c, Bitmap bitmap, CancelToken token) throws Exception {
    token.check();
    serial.lockInterruptibly();
    long started = android.os.SystemClock.elapsedRealtime();
    boolean cancelled = false;
    try {
      token.check();
      String requested = HarfApp.app.s("ocr_language", "ara+eng");
      boolean warm;
      synchronized (state) {
        generation++;
        active = token;
        warm = api != null && language.equals(requested);
      }
      if (!warm) {
        synchronized (state) {
          dispose();
        }
        models(c, requested);
        token.check();
        TessBaseAPI next = new TessBaseAPI();
        try {
          if (!next.init(
              new File(c.getFilesDir(), "ocr").getAbsolutePath(),
              requested,
              TessBaseAPI.OEM_LSTM_ONLY)) throw new IOException("OCR initialization failed");
        } catch (Exception | Error e) {
          next.recycle();
          throw e;
        }
        synchronized (state) {
          api = next;
          language = requested;
        }
      }
      token.check();
      TessBaseAPI current = api;
      long load = warm ? 0 : android.os.SystemClock.elapsedRealtime() - started;
      try (AutoCloseable hook = token.onCancel(current::stop)) {
        current.setPageSegMode(HarfApp.app.n("ocr_layout", 11));
        current.setVariable("preserve_interword_spaces", "1");
        current.setImage(bitmap);
        String text = current.getUTF8Text();
        token.check();
        int confidence = current.meanConfidence();
        List<CopyText.Unit> lines =
            units(current, TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE, token, bitmap);
        List<CopyText.Unit> words =
            units(current, TessBaseAPI.PageIteratorLevel.RIL_WORD, token, bitmap);
        token.check();
        return new Result(
            text == null ? "" : text.trim(),
            confidence,
            lines,
            words,
            load,
            android.os.SystemClock.elapsedRealtime() - started - load,
            warm);
      }
    } catch (InterruptedException e) {
      cancelled = true;
      throw e;
    } finally {
      try {
        synchronized (state) {
          if (active == token) active = null;
          cancelled |= token.cancelled();
          if (api != null) {
            try {
              api.clear();
            } catch (RuntimeException failure) {
              cancelled = true;
            }
            if (cancelled) dispose();
          }
          long ticket = ++generation;
          timer.schedule(
              () -> {
                if (!serial.tryLock()) return;
                try {
                  synchronized (state) {
                    if (generation == ticket && active == null) dispose();
                  }
                } finally {
                  serial.unlock();
                }
              },
              90,
              TimeUnit.SECONDS);
        }
      } finally {
        serial.unlock();
      }
    }
  }

  private static List<CopyText.Unit> units(
      TessBaseAPI api, int level, CancelToken token, Bitmap image) throws Exception {
    List<CopyText.Unit> out = new ArrayList<>();
    var it = api.getResultIterator();
    if (it == null) return List.of();
    try {
      it.begin();
      do {
        token.check();
        String text = it.getUTF8Text(level);
        int[] b = it.getBoundingBox(level);
        if (text != null && !text.isBlank() && b != null) {
          Box box =
              new Box(
                  Math.max(0, b[0]),
                  Math.max(0, b[1]),
                  Math.min(image.getWidth(), b[2]),
                  Math.min(image.getHeight(), b[3]));
          if (box.width() > 0 && box.height() > 0)
            out.add(new CopyText.Unit(text.strip(), box, true, Math.round(it.confidence(level))));
        }
        if (out.size() >= 4000) break;
      } while (it.next(level));
    } finally {
      it.delete();
    }
    return List.copyOf(out);
  }
}
