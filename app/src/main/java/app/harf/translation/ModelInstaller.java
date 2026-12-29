package app.harf.translation;

import android.content.Context;
import app.harf.*;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/**
 * Explicit, resumable model download; checks pinned SHA-256 before atomic install. No source text
 * or API credentials are ever included in these requests.
 */
public final class ModelInstaller {
  public static File directory(Context c) {
    return directory(c, "opus");
  }

  public static JSONObject manifest(Context c) throws Exception {
    return manifest(c, "opus");
  }

  public static boolean ready(Context c) {
    return ready(c, "opus");
  }

  public static long total(Context c) {
    return total(c, "opus");
  }

  public static void verify(Context c, CancelToken t, Progress p) throws Exception {
    verify(c, "opus", t, p);
  }

  public static void download(Context c, CancelToken t, Progress p) throws Exception {
    download(c, "opus", t, p);
  }

  public static void delete(Context c) throws IOException {
    delete(c, "opus");
  }

  public interface Progress {
    void update(long done, long total, String stage);
  }

  public static File directory(Context c, String id) {
    return new File(
        c.getFilesDir(),
        id.equals("opus")
            ? "translation/opus-en-ar-int8-v1"
            : "translation/" + ModelCatalog.find(id).id());
  }

  public static JSONObject manifest(Context c, String id) throws Exception {
    if (!id.equals("opus")) return ModelCatalog.ggufManifest(id);
    try (InputStream in = c.getAssets().open("translation/model.json");
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      byte[] b = new byte[8192];
      int n;
      while ((n = in.read(b)) != -1) out.write(b, 0, n);
      return new JSONObject(out.toString("UTF-8"));
    }
  }

  public static boolean ready(Context c, String id) {
    try {
      JSONObject m = manifest(c, id);
      JSONArray files = m.getJSONArray("files");
      File d = directory(c, id);
      File marker = new File(d, "verified.ready");
      if (!marker.isFile() || marker.length() > 100) return false;
      String installed =
          new String(
                  java.nio.file.Files.readAllBytes(marker.toPath()),
                  java.nio.charset.StandardCharsets.UTF_8)
              .trim();
      if (!installed.equals(m.getString("revision"))) return false;
      for (int i = 0; i < files.length(); i++) {
        JSONObject o = files.getJSONObject(i);
        File f = new File(d, o.getString("name"));
        if (f.length() != o.getLong("size")) return false;
      }
      return true;
    } catch (Exception e) {
      return false;
    }
  }

  public static long total(Context c, String id) {
    try {
      long size = 0;
      JSONArray files = manifest(c, id).getJSONArray("files");
      for (int i = 0; i < files.length(); i++) size += files.getJSONObject(i).getLong("size");
      return size;
    } catch (Exception e) {
      return 239401178L;
    }
  }

  private static String sha(File f, CancelToken token) throws Exception {
    MessageDigest md = MessageDigest.getInstance("SHA-256");
    try (InputStream in = new BufferedInputStream(new FileInputStream(f))) {
      byte[] b = new byte[65536];
      int n;
      while ((n = in.read(b)) != -1) {
        token.check();
        md.update(b, 0, n);
      }
    }
    StringBuilder s = new StringBuilder();
    for (byte b : md.digest()) s.append(String.format(java.util.Locale.ROOT, "%02x", b));
    return s.toString();
  }

  public static void verify(Context c, String id, CancelToken token, Progress progress)
      throws Exception {
    JSONObject m = manifest(c, id);
    long done = 0, total = total(c, id);
    JSONArray files = m.getJSONArray("files");
    for (int i = 0; i < files.length(); i++) {
      JSONObject o = files.getJSONObject(i);
      File f = new File(directory(c, id), o.getString("name"));
      progress.update(done, total, "verify");
      if (f.length() != o.getLong("size") || !sha(f, token).equals(o.getString("sha256")))
        throw new IOException("Model integrity verification failed");
      done += f.length();
    }
    File marker = new File(directory(c, id), "verified.ready");
    try (FileOutputStream out = new FileOutputStream(marker)) {
      out.write(m.getString("revision").getBytes(java.nio.charset.StandardCharsets.UTF_8));
      out.getFD().sync();
    }
  }

  public static void download(Context c, String id, CancelToken token, Progress progress)
      throws Exception {
    NetworkPolicy.requireDownloads();
    File d = directory(c, id);
    if (!d.isDirectory() && !d.mkdirs()) throw new IOException("Cannot create model directory");
    JSONObject m = manifest(c, id);
    JSONArray files = m.getJSONArray("files");
    long total = total(c, id), done = 0;
    long remaining = 0;
    for (int i = 0; i < files.length(); i++) {
      JSONObject f = files.getJSONObject(i);
      File finalFile = new File(d, f.getString("name"));
      if (finalFile.length() != f.getLong("size"))
        remaining +=
            Math.max(0, f.getLong("size") - new File(d, f.getString("name") + ".part").length());
    }
    if (d.getUsableSpace() < remaining + 60000000L)
      throw new IOException(
          HarfApp.app.t(
              "مساحة التخزين غير كافية لحزمة الترجمة.",
              "Insufficient storage for the translation pack."));
    for (int i = 0; i < files.length(); i++) {
      token.check();
      NetworkPolicy.requireDownloads();
      JSONObject o = files.getJSONObject(i);
      File f = new File(d, o.getString("name"));
      long expected = o.getLong("size");
      if (f.length() == expected && sha(f, token).equals(o.getString("sha256"))) {
        done += expected;
        continue;
      }
      File part = new File(d, f.getName() + ".part");
      if (part.length() > expected && !part.delete())
        throw new IOException("Cannot reset partial model");
      if (part.length() == expected) {
        if (sha(part, token).equals(o.getString("sha256"))) {
          if (!part.renameTo(f)) throw new IOException("Cannot install completed download");
          done += expected;
          continue;
        }
        if (!part.delete()) throw new IOException("Cannot reset corrupted partial model");
      }
      long offset = part.length();
      String location = o.getString("url");
      HttpsURLConnection connection = null;
      java.util.concurrent.atomic.AtomicReference<HttpsURLConnection> current =
          new java.util.concurrent.atomic.AtomicReference<>();
      AutoCloseable cancellation =
          token.onCancel(
              () -> {
                HttpsURLConnection active = current.get();
                if (active != null) active.disconnect();
              });
      try {
        for (int redirects = 0; redirects < 8; redirects++) {
          URL url = new URL(location);
          if (!url.getProtocol().equals("https"))
            throw new IOException("Only HTTPS model URLs are allowed");
          connection = (HttpsURLConnection) url.openConnection();
          current.set(connection);
          NetworkPolicy.register(connection, false);
          token.check();
          connection.setConnectTimeout(20000);
          connection.setReadTimeout(30000);
          connection.setInstanceFollowRedirects(false);
          if (offset > 0) connection.setRequestProperty("Range", "bytes=" + offset + "-");
          int code = connection.getResponseCode();
          if (code >= 300 && code < 400) {
            String next = connection.getHeaderField("Location");
            NetworkPolicy.unregister(connection);
            connection.disconnect();
            if (next == null) throw new IOException("Invalid model redirect");
            location = new URL(url, next).toString();
            continue;
          }
          if (code != 200 && code != 206) throw new IOException("Model download HTTP " + code);
          if (code == 200) offset = 0;
          else if (connection.getHeaderField("Content-Range") == null
              || !connection.getHeaderField("Content-Range").startsWith("bytes " + offset + "-"))
            throw new IOException("Invalid resume response");
          break;
        }
        if (connection == null || connection.getResponseCode() >= 300)
          throw new IOException("Too many model redirects");
        long count = offset, last = 0;
        try (InputStream in = connection.getInputStream();
            FileOutputStream out = new FileOutputStream(part, offset > 0)) {
          byte[] b = new byte[65536];
          int n;
          while ((n = in.read(b)) != -1) {
            token.check();
            NetworkPolicy.requireDownloads();
            count += n;
            if (count > expected) throw new IOException("Unexpected model size");
            out.write(b, 0, n);
            long now = System.currentTimeMillis();
            if (now - last > 200) {
              progress.update(done + count, total, "download");
              last = now;
            }
          }
          out.getFD().sync();
        }
        progress.update(done + count, total, "verify");
        if (count != expected || !sha(part, token).equals(o.getString("sha256"))) {
          part.delete();
          throw new IOException("Model checksum mismatch; please retry");
        }
        if (!part.renameTo(f)) throw new IOException("Cannot install verified model");
        done += expected;
      } finally {
        cancellation.close();
        if (connection != null) {
          NetworkPolicy.unregister(connection);
          connection.disconnect();
        }
      }
    }
    verify(c, id, token, progress);
    progress.update(total, total, "ready");
  }

  public static void delete(Context c, String id) throws IOException {
    // Deletions run on the serialized translation executor; invalidate the retained engine first.
    LocalRuntime.releaseNow();
    File[] files = directory(c, id).listFiles();
    if (files != null)
      for (File f : files) if (!f.delete()) throw new IOException("Cannot remove model file");
    TranslationCache.clear();
  }
}
