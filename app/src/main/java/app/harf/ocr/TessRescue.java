package app.harf.ocr;

import android.content.Context;
import android.graphics.Bitmap;
import app.harf.translation.CancelToken;
import com.googlecode.tesseract.android.TessBaseAPI;
import java.io.*;
import java.util.*;

/**
 * ROJ Lens 9.0.0 TessRescue powered by tessdata_best (15 MB high-accuracy English LSTM).
 * Automatically upgrades cached eng.traineddata when the bundled asset size changes.
 */
final class TessRescue implements AutoCloseable {
  record Read(String text, float confidence) {}

  private final TessBaseAPI api = new TessBaseAPI();

  TessRescue(Context c) throws Exception {
    File base = new File(c.getFilesDir(), "ocr"),
        data = new File(base, "tessdata"),
        file = new File(data, "eng.traineddata");
    if (!data.isDirectory() && !data.mkdirs()) throw new IOException("OCR storage unavailable");
    long expectedSize = -1;
    try (var afd = c.getAssets().openFd("tessdata/eng.traineddata")) {
      expectedSize = afd.getLength();
    } catch (Exception ignored) {
    }
    if (!file.isFile() || (expectedSize > 0 && file.length() != expectedSize)) {
      File tmp = new File(data, "eng.traineddata.tmp");
      try (InputStream in = c.getAssets().open("tessdata/eng.traineddata");
          FileOutputStream out = new FileOutputStream(tmp)) {
        byte[] b = new byte[65536];
        int n;
        while ((n = in.read(b)) != -1) out.write(b, 0, n);
        out.getFD().sync();
      }
      if (!tmp.renameTo(file)) throw new IOException("Failed to install tessdata_best");
    }
    if (!api.init(base.getAbsolutePath(), "eng", TessBaseAPI.OEM_LSTM_ONLY)) {
      api.recycle();
      throw new IOException("Rescue OCR unavailable");
    }
  }

  Read read(Bitmap image, CancelToken token) throws Exception {
    token.check();
    try (AutoCloseable hook = token.onCancel(api::stop)) {
      api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SINGLE_LINE);
      api.setImage(image);
      String s = api.getUTF8Text();
      float p = api.meanConfidence() / 100f;
      api.clear();
      token.check();
      return new Read(s == null ? "" : s.trim(), p);
    }
  }

  List<RegionGrouper.Line> scan(Bitmap image, CancelToken token) throws Exception {
    token.check();
    List<RegionGrouper.Line> out = new ArrayList<>();
    try (AutoCloseable hook = token.onCancel(api::stop)) {
      api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT);
      api.setImage(image);
      api.getUTF8Text();
      var it = api.getResultIterator();
      if (it != null)
        try {
          it.begin();
          do {
            String s = it.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE);
            int[] b = it.getBoundingBox(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE);
            float p = it.confidence(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE) / 100f;
            if (s != null && b != null && OcrQuality.reliable(s, p))
              out.add(new RegionGrouper.Line(s.trim(), new Box(b[0], b[1], b[2], b[3]), p, -1));
            token.check();
          } while (it.next(TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE));
        } finally {
          it.delete();
        }
      api.clear();
      token.check();
      return out;
    }
  }

  @Override
  public void close() {
    api.recycle();
  }
}
