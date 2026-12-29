package app.harf.ocr;

import ai.onnxruntime.*;
import android.content.Context;
import android.graphics.*;
import app.harf.HarfApp;
import app.harf.translation.CancelToken;
import java.io.*;
import java.nio.*;
import java.util.*;

/**
 * ROJ Lens 9.0.0 Ultra-OCR Engine:
 * - Supports 3 tiers: "fast" (mobile), "auto" (mobile v5 + tiled high-res + tessdata_best),
 *   and "ultra" (PP-OCRv5 Server 84MB + Tiled Full-Res + PP-OCRv4 Server 87MB & Tesseract Best
 *   Triple-Engine Ensemble).
 * - Eliminates the 100-box cutoff (up to 400 boxes with NMS deduplication across overlapping tiles).
 * - Uses edge-matched background padding (white padding on white bubbles) instead of dark-gray 0.0f.
 * - Tracks rescued boxes for optional OCR Debug Overlay.
 */
public final class ScreenOcr implements AutoCloseable {
  public record Rejected(Box bounds, String text, String reason) {}

  public record Page(
      List<TextRegion> regions,
      int width,
      int height,
      List<Rejected> rejected,
      List<Box> rescuedBoxes) {
    public Page(List<TextRegion> r, int w, int h) {
      this(r, w, h, List.of(), List.of());
    }

    public Page(List<TextRegion> r, int w, int h, List<Rejected> rej) {
      this(r, w, h, rej, List.of());
    }
  }

  private final OrtEnvironment env;
  private final OrtSession det, rec;
  private final OrtSession recServer; // optional 86MB server recognizer in "ultra" mode
  private final String[] alphabet;
  private final String[] serverAlphabet;
  private final Set<String> wordHints = new HashSet<>();
  private final Context context;
  private final String mode;
  private final boolean usingServerDet;
  private TessRescue rescue;
  private final Map<String, Recognition> readCache = new HashMap<>();
  private int cacheHits, readCalls;
  private OrtSession.RunOptions currentRun;
  private final Map<Box, Float> angles = new HashMap<>();

  public static boolean hasServerModels(Context c) {
    try {
      String[] list = c.getAssets().list("ocr_neural");
      if (list == null) return false;
      for (String f : list) if (f.equals("det-v5-server.onnx")) return true;
    } catch (Exception ignored) {
    }
    return false;
  }

  private TessRescue rescue() throws Exception {
    if (rescue == null) rescue = new TessRescue(context);
    return rescue;
  }

  public ScreenOcr(Context c) throws Exception {
    context = c;
    try (BufferedReader words =
        new BufferedReader(
            new InputStreamReader(
                c.getAssets().open("ocr_neural/wrap-lexicon.txt"),
                java.nio.charset.StandardCharsets.UTF_8))) {
      String word;
      while ((word = words.readLine()) != null) wordHints.add(word);
    }
    String prefMode = HarfApp.app.s("ocr_quality", "ultra");
    mode = prefMode;
    boolean wantServer =
        (mode.equals("ultra") || mode.equals("accurate")) && assetExists(c, "det-v5-server.onnx");
    usingServerDet = wantServer;

    env = OrtEnvironment.getEnvironment();
    env.setTelemetry(false);
    try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
      int cores = Runtime.getRuntime().availableProcessors();
      options.setIntraOpNumThreads(Math.min(4, Math.max(2, cores / 2)));
      options.setInterOpNumThreads(1);
      String detAsset =
          wantServer
              ? "det-v5-server.onnx"
              : (mode.equals("fast") ? "det.onnx" : "det-v5.onnx");
      det = env.createSession(asset(c, detAsset), options);
      OrtSession nextRec;
      try {
        nextRec = env.createSession(asset(c, "rec-v5.onnx"), options);
      } catch (Exception e) {
        det.close();
        throw e;
      }
      rec = nextRec;

      OrtSession srvRec = null;
      String[] srvAlpha = null;
      if (wantServer && assetExists(c, "rec-server.onnx")) {
        try {
          srvRec = env.createSession(asset(c, "rec-server.onnx"), options);
          String srvChars = srvRec.getMetadata().getCustomMetadata().get("character");
          if (srvChars != null) srvAlpha = CtcAlphabet.fromMetadata(srvChars);
        } catch (Throwable ignored) {
          if (srvRec != null) {
            try {
              srvRec.close();
            } catch (Exception ignored2) {
            }
          }
          srvRec = null;
          srvAlpha = null;
        }
      }
      recServer = srvRec;
      serverAlphabet = srvAlpha;
    }

    String chars = rec.getMetadata().getCustomMetadata().get("character");
    if (chars == null) {
      try (InputStream in = c.getAssets().open("ocr_neural/rec-v5-alphabet.json")) {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = in.read(chunk)) != -1) bytes.write(chunk, 0, n);
        org.json.JSONArray a = new org.json.JSONArray(bytes.toString("UTF-8"));
        alphabet = new String[a.length()];
        for (int i = 0; i < a.length(); i++) alphabet[i] = a.getString(i);
      }
    } else alphabet = CtcAlphabet.fromMetadata(chars);
    TensorInfo output = (TensorInfo) rec.getOutputInfo().values().iterator().next().getInfo();
    long[] dimensions = output.getShape();
    if (dimensions[dimensions.length - 1] != alphabet.length) {
      close();
      throw new IOException("OCR character dictionary mismatch");
    }
  }

  private static boolean assetExists(Context c, String name) {
    try (InputStream ignored = c.getAssets().open("ocr_neural/" + name)) {
      return true;
    } catch (Exception e) {
      return false;
    }
  }

  private static byte[] asset(Context c, String name) throws IOException {
    try (InputStream in = c.getAssets().open("ocr_neural/" + name);
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      byte[] b = new byte[16384];
      int n;
      while ((n = in.read(b)) != -1) out.write(b, 0, n);
      return out.toByteArray();
    }
  }

  public Page recognize(Bitmap bitmap, CancelToken token, String order) throws Exception {
    long started = android.os.SystemClock.elapsedRealtime();
    readCache.clear();
    angles.clear();
    cacheHits = readCalls = 0;
    try (OrtSession.RunOptions run = new OrtSession.RunOptions();
        AutoCloseable hook =
            token.onCancel(
                () -> {
                  try {
                    run.setTerminate(true);
                  } catch (Exception ignored) {
                  }
                })) {
      currentRun = run;
      return recognizePage(bitmap, token, order);
    } finally {
      currentRun = null;
      readCache.clear();
      angles.clear();
      try {
        app.harf.RunMetrics.add(
            "ocr-passes",
            usingServerDet ? "UltraServer5" : "Paddle5",
            new org.json.JSONObject()
                .put("elapsedMs", android.os.SystemClock.elapsedRealtime() - started)
                .put("recognitionRuns", readCalls)
                .put("duplicateCropHits", cacheHits));
      } catch (Exception ignored) {
      }
    }
  }

  private Page recognizePage(Bitmap bitmap, CancelToken token, String order) throws Exception {
    token.check();
    List<Rejected> rejected = new ArrayList<>();
    List<Box> rescuedBoxes = new ArrayList<>();
    int rescued = 0;

    // Tiled High-Res Detection on tall screens so small/lower manga text is NEVER downscaled away.
    List<Box> boxes = detectTiled(bitmap, token);
    BalloonMap balloons = new BalloonMap(bitmap);
    List<RegionGrouper.Line> lines = new ArrayList<>();
    boxes.sort(Comparator.comparing(Box::top));

    boolean ultraOrAccurate = mode.equals("ultra") || mode.equals("accurate");
    int maxBoxes = mode.equals("fast") ? 140 : 400;
    int rescueBudget =
        ultraOrAccurate ? 120 : HarfApp.app.n("ocr_rescue_budget", 16);

    int count = 0;
    for (Box b : boxes) {
      token.check();
      if (++count > maxBoxes) break;
      int l = Math.max(0, (int) b.left()),
          t = Math.max(0, (int) b.top()),
          w = Math.min(bitmap.getWidth() - l, Math.max(1, (int) b.width())),
          h = Math.min(bitmap.getHeight() - t, Math.max(1, (int) b.height()));
      if (w < 4 || h < 4) continue;
      boolean englishOnly = HarfApp.app.b("v9_english_only", true);
      // Skip narrow vertical strips (Japanese/Korean SFX like ミーン / あはは) when vertical OCR is off
      if (englishOnly && !HarfApp.app.b("ocr_vertical", false) && h > w * 1.55f) {
        rejected.add(new Rejected(b, "", "Vertical SFX skipped"));
        continue;
      }
      Bitmap crop = Bitmap.createBitmap(bitmap, l, t, w, h);
      Recognition result;
      boolean wasRescued = false;
      try {
        try {
          result = read(crop, rec, alphabet);
        } catch (Throwable cropErr) {
          result = new Recognition("", 0f);
        }
        float angle = angles.getOrDefault(b, 0f);
        if (Math.abs(angle) >= 3
            && Math.abs(angle) <= 30
            && w > h * 1.5f
            && !mode.equals("fast")) {
          Matrix tilt = new Matrix();
          tilt.postRotate(-angle);
          Bitmap transformed = Bitmap.createBitmap(crop, 0, 0, w, h, tilt, true);
          Bitmap flattened =
              Bitmap.createBitmap(
                  transformed.getWidth(), transformed.getHeight(), Bitmap.Config.ARGB_8888);
          Canvas target = new Canvas(flattened);
          target.drawColor(Color.WHITE);
          target.drawBitmap(transformed, 0, 0, null);
          try {
            Recognition candidate = read(flattened, rec, alphabet);
            if (OcrQuality.score(candidate.text(), candidate.confidence())
                > OcrQuality.score(result.text(), result.confidence())) {
              result = candidate;
              wasRescued = true;
            }
          } finally {
            flattened.recycle();
            transformed.recycle();
          }
        }
        if (h > w * 1.35f && HarfApp.app.b("ocr_vertical", false)) {
          for (int rotation : new int[] {90, 270}) {
            Matrix m = new Matrix();
            m.postRotate(rotation);
            Bitmap rotated = Bitmap.createBitmap(crop, 0, 0, w, h, m, true);
            try {
              Recognition candidate = read(rotated, rec, alphabet);
              if (OcrQuality.score(candidate.text(), candidate.confidence())
                  > OcrQuality.score(result.text(), result.confidence())) {
                result = candidate;
                wasRescued = true;
              }
            } finally {
              rotated.recycle();
            }
          }
        }
        float quality = OcrQuality.score(result.text(), result.confidence());
        float rescueThreshold = ultraOrAccurate ? 0.90f : 0.80f;
        if (!mode.equals("fast")
            && quality < rescueThreshold
            && h <= w * 1.4f
            && rescued++ < rescueBudget) {
          token.check();
          // 1) Try upscaled contrast-enhanced crop with primary recognizer.
          int scale = Math.min(3, Math.max(2, 64 / Math.max(1, h)));
          Bitmap enhanced = Bitmap.createBitmap(w * scale, h * scale, Bitmap.Config.ARGB_8888);
          Canvas canvas = new Canvas(enhanced);
          Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
          ColorMatrix contrast =
              new ColorMatrix(
                  new float[] {
                    1.45f, 0, 0, 0, -35,
                    0, 1.45f, 0, 0, -35,
                    0, 0, 1.45f, 0, -35,
                    0, 0, 0, 1, 0
                  });
          paint.setColorFilter(new ColorMatrixColorFilter(contrast));
          canvas.drawBitmap(
              crop, null, new Rect(0, 0, enhanced.getWidth(), enhanced.getHeight()), paint);
          try {
            Recognition enhancedRead = read(enhanced, rec, alphabet);
            if (OcrQuality.score(enhancedRead.text(), enhancedRead.confidence()) > quality + .04f) {
              result = enhancedRead;
              quality = OcrQuality.score(result.text(), result.confidence());
              wasRescued = true;
            }
            // 2) Try PP-OCRv4 Server Recognizer (87 MB) if loaded in Ultra mode.
            if (recServer != null && serverAlphabet != null && quality < 0.86f) {
              try {
                Recognition srvRead = readUncached(enhanced, recServer, serverAlphabet);
                if (OcrQuality.shouldAdoptAlternative(
                    result.text(), result.confidence(), srvRead.text(), srvRead.confidence())) {
                  result = srvRead;
                  quality = OcrQuality.score(result.text(), result.confidence());
                  wasRescued = true;
                }
              } catch (Exception ignored) {
              }
            }
            // 3) Try Tesseract Best (tessdata_best 15 MB) Ensemble Voting.
            if (quality < 0.88f) {
              try {
                TessRescue.Read alt = rescue().read(enhanced, token);
                float agreement = OcrQuality.agreement(result.text(), alt.text());
                if (agreement > .86f && !result.text().isBlank()) {
                  result = new Recognition(result.text(), Math.min(1, result.confidence() + .06f));
                } else if (OcrQuality.shouldAdoptAlternative(
                    result.text(), result.confidence(), alt.text(), alt.confidence())) {
                  result = new Recognition(alt.text(), alt.confidence());
                  wasRescued = true;
                }
              } catch (InterruptedException interrupted) {
                throw interrupted;
              } catch (Exception unavailable) {
                token.check();
              }
            }
          } finally {
            enhanced.recycle();
          }
        }
      } catch (InterruptedException interrupted) {
        throw interrupted;
      } catch (Exception failedRegion) {
        rejected.add(new Rejected(b, "", "OCR error"));
        continue;
      } finally {
        if (crop != bitmap) crop.recycle();
      }

      int balloonId = balloons.match(b);
      boolean scriptOk = !englishOnly || OcrQuality.isLatinScript(result.text());
      boolean qualityOk =
          !result.text().isBlank()
              && scriptOk
              && (HarfApp.app.b("ignore_unreliable_ocr", true)
                  ? OcrQuality.reliable(result.text(), result.confidence())
                  : result.confidence() >= .38f);
      if (qualityOk
          && englishOnly
          && balloonId < 0
          && !OcrQuality.isPlausibleEnglishOutsideBalloon(
              result.text(), result.confidence(), wordHints)) {
        qualityOk = false;
        rejected.add(new Rejected(b, result.text(), "Non-English SFX / art filtered"));
      } else if (qualityOk) {
        lines.add(new RegionGrouper.Line(result.text(), b, result.confidence(), balloonId));
        if (wasRescued) rescuedBoxes.add(b);
      } else {
        rejected.add(
            new Rejected(
                b,
                result.text(),
                String.format(
                    Locale.US,
                    "Low score %.2f (conf %.2f)",
                    OcrQuality.score(result.text(), result.confidence()),
                    result.confidence())));
      }
    }

    // Full-page Tesseract Best safety net when Ultra/Accurate or when neural detector found nothing.
    if (ultraOrAccurate || (lines.isEmpty() && !mode.equals("fast"))) {
      try {
        for (var line : rescue().scan(bitmap, token)) {
          boolean covered = false;
          for (var known : lines)
            if (known.box().overlapX(line.box()) * known.box().overlapY(line.box())
                > line.box().area() * .35f) {
              covered = true;
              break;
            }
          if (!covered) {
            int bId = balloons.match(line.box());
            boolean engOnly = HarfApp.app.b("v9_english_only", true);
            if (!engOnly
                || (OcrQuality.isLatinScript(line.text())
                    && (bId >= 0
                        || OcrQuality.isPlausibleEnglishOutsideBalloon(
                            line.text(), line.confidence(), wordHints)))) {
              lines.add(new RegionGrouper.Line(line.text(), line.box(), line.confidence(), bId));
              rescuedBoxes.add(line.box());
            }
          }
        }
      } catch (InterruptedException interrupted) {
        throw interrupted;
      } catch (Exception unavailable) {
        token.check();
      }
    }
    token.check();
    return new Page(
        RegionGrouper.group(
            lines, balloons.boxes, order, bitmap.getWidth(), bitmap.getHeight(), wordHints),
        bitmap.getWidth(),
        bitmap.getHeight(),
        rejected,
        rescuedBoxes);
  }

  /**
   * Overlapping Tiled High-Res Detection:
   * On tall phone screens (e.g., 1080x2400), splits vertically into overlapping tiles
   * so each tile is detected at near-native resolution, then merges via NMS.
   */
  private List<Box> detectTiled(Bitmap bitmap, CancelToken token) throws Exception {
    boolean tiledEnabled =
        !mode.equals("fast") && HarfApp.app.b("v9_tiled_ocr", true);
    int bw = bitmap.getWidth(), bh = bitmap.getHeight();
    if (!tiledEnabled || bh <= bw * 1.45f) {
      return detectSingle(bitmap, 0, token);
    }

    int tileH = Math.min(bh, Math.max(bw, Math.round(bw * 1.30f)));
    int overlap = Math.max(120, Math.round(tileH * 0.18f));
    int step = Math.max(200, tileH - overlap);
    List<Box> all = new ArrayList<>();

    for (int y = 0; y < bh; y += step) {
      token.check();
      int h = Math.min(tileH, bh - y);
      if (h < 64) break;
      Bitmap tile = Bitmap.createBitmap(bitmap, 0, y, bw, h);
      try {
        all.addAll(detectSingle(tile, y, token));
      } finally {
        if (tile != bitmap) tile.recycle();
      }
      if (y + h >= bh) break;
    }
    return deduplicateBoxes(all);
  }

  static List<Box> deduplicateBoxes(List<Box> boxes) {
    if (boxes.size() <= 1) return boxes;
    // Prefer larger/more complete boxes when tiles overlap.
    List<Box> sorted = new ArrayList<>(boxes);
    sorted.sort((a, b) -> Float.compare(b.area(), a.area()));
    List<Box> kept = new ArrayList<>();
    for (Box cand : sorted) {
      boolean dup = false;
      for (Box existing : kept) {
        float inter = cand.overlapX(existing) * cand.overlapY(existing);
        if (inter <= 0) continue;
        float minArea = Math.min(cand.area(), existing.area());
        float unionArea = cand.area() + existing.area() - inter;
        if (inter / Math.max(1f, minArea) > 0.62f || inter / Math.max(1f, unionArea) > 0.45f) {
          dup = true;
          break;
        }
      }
      if (!dup) kept.add(cand);
    }
    return kept;
  }

  private List<Box> detectSingle(Bitmap bitmap, int yOffset, CancelToken token) throws Exception {
    int defaultMax = mode.equals("ultra") ? 1600 : (mode.equals("fast") ? 960 : 1440);
    int max = Math.max(defaultMax, HarfApp.app.n("screen_ocr_resolution", defaultMax));
    if (mode.equals("fast")) max = Math.min(max, 960);
    float scale = Math.min(1f, (float) max / Math.max(bitmap.getWidth(), bitmap.getHeight()));
    int w = Math.max(32, Math.round(bitmap.getWidth() * scale / 32) * 32),
        h = Math.max(32, Math.round(bitmap.getHeight() * scale / 32) * 32);
    Bitmap resized = Bitmap.createScaledBitmap(bitmap, w, h, true);
    FloatBuffer buffer = rgb(resized, true, w, 0f);
    if (resized != bitmap) resized.recycle();
    try (OnnxTensor image = OnnxTensor.createTensor(env, buffer, new long[] {1, 3, h, w});
        OrtSession.Result result = det.run(Map.of("x", image), currentRun)) {
      token.check();
      OnnxTensor out = (OnnxTensor) result.get(0);
      long[] shape = out.getInfo().getShape();
      int mh = (int) shape[shape.length - 2], mw = (int) shape[shape.length - 1];
      FloatBuffer probability = out.getFloatBuffer();
      boolean[] used = new boolean[mw * mh];
      int[] queue = new int[used.length];
      List<Box> boxes = new ArrayList<>();
      for (int i = 0; i < used.length; i++)
        if (!used[i] && probability.get(i) > .30f) {
          int head = 0, tail = 0;
          queue[tail++] = i;
          used[i] = true;
          int l = i % mw, r = l, t = i / mw, b = t;
          while (head < tail) {
            int at = queue[head++], x = at % mw, y = at / mw;
            l = Math.min(l, x);
            r = Math.max(r, x);
            t = Math.min(t, y);
            b = Math.max(b, y);
            for (int dy = -1; dy <= 1; dy++)
              for (int dx = -1; dx <= 1; dx++) {
                int px = x + dx, py = y + dy;
                if (px < 0 || py < 0 || px >= mw || py >= mh) continue;
                int q = py * mw + px;
                if (!used[q] && probability.get(q) > .30f) {
                  used[q] = true;
                  queue[tail++] = q;
                }
              }
          }
          int bw = r - l + 1, bh = b - t + 1;
          if (bw < 3 || bh < 3 || bw * bh > mw * mh * .5f) continue;
          float score = 0, sumX = 0, sumY = 0;
          for (int j = 0; j < tail; j++) {
            int q = queue[j];
            score += probability.get(q);
            sumX += q % mw;
            sumY += q / mw;
          }
          score /= tail;
          float meanX = sumX / tail, meanY = sumY / tail, xx = 0, yy = 0, xy = 0;
          for (int j = 0; j < tail; j++) {
            float dx = queue[j] % mw - meanX, dy = queue[j] / mw - meanY;
            xx += dx * dx;
            yy += dy * dy;
            xy += dx * dy;
          }
          float angle = (float) Math.toDegrees(.5 * Math.atan2(2 * xy, xx - yy));
          if (score < .42f) continue;
          float expand = Math.max(2.2f, tail * 1.55f / (2 * (bw + bh)));
          Box localBox =
              new Box(
                      (l - expand) * bitmap.getWidth() / mw,
                      (t - expand) * bitmap.getHeight() / mh,
                      (r + 1 + expand) * bitmap.getWidth() / mw,
                      (b + 1 + expand) * bitmap.getHeight() / mh)
                  .expand(0, bitmap.getWidth(), bitmap.getHeight());
          Box globalBox =
              new Box(
                  localBox.left(),
                  localBox.top() + yOffset,
                  localBox.right(),
                  localBox.bottom() + yOffset);
          boxes.add(globalBox);
          angles.put(globalBox, angle);
        }
      return boxes;
    }
  }

  private record Recognition(String text, float confidence) {}

  private Recognition read(Bitmap bitmap, OrtSession session, String[] dict) throws Exception {
    int[] pixels = new int[bitmap.getWidth() * bitmap.getHeight()];
    bitmap.getPixels(pixels, 0, bitmap.getWidth(), 0, 0, bitmap.getWidth(), bitmap.getHeight());
    java.security.MessageDigest hash = java.security.MessageDigest.getInstance("SHA-256");
    ByteBuffer bytes = ByteBuffer.allocate(pixels.length * 4 + 8);
    bytes.putInt(bitmap.getWidth()).putInt(bitmap.getHeight());
    for (int pixel : pixels) bytes.putInt(pixel);
    String key =
        android.util.Base64.encodeToString(hash.digest(bytes.array()), android.util.Base64.NO_WRAP);
    Recognition cached = readCache.get(key);
    if (cached != null) {
      cacheHits++;
      return cached;
    }
    Recognition result = readUncached(bitmap, session, dict);
    if (readCache.size() < 256) readCache.put(key, result);
    return result;
  }

  private Recognition readUncached(Bitmap bitmap, OrtSession session, String[] dict)
      throws Exception {
    readCalls++;
    int realWidth =
            Math.max(8, Math.min(1200, Math.round(bitmap.getWidth() * 48f / bitmap.getHeight()))),
        width = Math.max(320, (realWidth + 7) / 8 * 8);
    Bitmap resized = Bitmap.createScaledBitmap(bitmap, realWidth, 48, true);
    // Edge-matched padding: sample corner pixels so white manga bubbles pad with +1.0f (white)
    // and dark bubbles pad with -1.0f (black) instead of confusing gray 0.0f!
    float padNorm = sampleBorderNormalized(resized);
    FloatBuffer buffer = rgb(resized, false, width, padNorm);
    if (resized != bitmap) resized.recycle();
    try (OnnxTensor image = OnnxTensor.createTensor(env, buffer, new long[] {1, 3, 48, width});
        OrtSession.Result result = session.run(Map.of("x", image), currentRun)) {
      OnnxTensor output = (OnnxTensor) result.get(0);
      long[] shape = output.getInfo().getShape();
      int classes = (int) shape[shape.length - 1], steps = (int) shape[shape.length - 2];
      FloatBuffer values = output.getFloatBuffer();
      if (classes != dict.length) throw new IOException("OCR character dictionary mismatch");
      StringBuilder text = new StringBuilder();
      float total = 0;
      int chars = 0, previous = -1;
      for (int at = 0; at < steps; at++) {
        int best = 0;
        float value = -Float.MAX_VALUE;
        for (int j = 0; j < classes; j++) {
          float p = values.get(at * classes + j);
          if (p > value) {
            value = p;
            best = j;
          }
        }
        if (best != 0 && best != previous) {
          text.append(dict[best]);
          total += value;
          chars++;
        }
        previous = best;
      }
      return new Recognition(text.toString().trim(), chars == 0 ? 0 : total / chars);
    }
  }

  private static float sampleBorderNormalized(Bitmap bmp) {
    int w = bmp.getWidth(), h = bmp.getHeight();
    int[] pts = {
      bmp.getPixel(0, 0),
      bmp.getPixel(w - 1, 0),
      bmp.getPixel(0, h - 1),
      bmp.getPixel(w - 1, h - 1)
    };
    float sum = 0;
    for (int c : pts) {
      int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
      sum += (r + g + b) / (3f * 255f);
    }
    float avg = sum / pts.length;
    return (avg - 0.5f) / 0.5f;
  }

  private FloatBuffer rgb(Bitmap bitmap, boolean detector, int targetWidth, float padValue) {
    int w = bitmap.getWidth(), h = bitmap.getHeight();
    int[] pixels = new int[w * h];
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h);
    float[] data = new float[3 * h * targetWidth];
    if (!detector && padValue != 0f) Arrays.fill(data, padValue);
    float[] mean = {.485f, .456f, .406f}, std = {.229f, .224f, .225f};
    for (int y = 0; y < h; y++)
      for (int x = 0; x < w; x++) {
        int color = pixels[y * w + x];
        for (int channel = 0; channel < 3; channel++) {
          float p = ((color >> (8 * channel)) & 255) / 255f;
          data[channel * h * targetWidth + y * targetWidth + x] =
              detector ? (p - mean[channel]) / std[channel] : (p - .5f) / .5f;
        }
      }
    return FloatBuffer.wrap(data);
  }

  @Override
  public void close() throws OrtException {
    try {
      if (rescue != null) rescue.close();
      if (recServer != null) recServer.close();
      rec.close();
    } finally {
      det.close();
    }
  }
}
