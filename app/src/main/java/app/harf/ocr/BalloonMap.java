package app.harf.ocr;

import android.graphics.Bitmap;
import java.util.*;

/**
 * ROJ Lens 9.1.0 BalloonMap:
 * Strictly rejects giant white panel backgrounds (max 15% screen area, max 62% width)
 * so translation overlays NEVER inflate to cover whole manga panels.
 */
final class BalloonMap {
  private final int width, height;
  private final float sx, sy;
  private final int[] labels;
  final Map<Integer, Box> boxes = new HashMap<>();

  BalloonMap(Bitmap image) {
    width = Math.max(1, image.getWidth() / 4);
    height = Math.max(1, image.getHeight() / 4);
    sx = (float) image.getWidth() / width;
    sy = (float) image.getHeight() / height;
    Bitmap scaled = Bitmap.createScaledBitmap(image, width, height, true);
    int[] pixels = new int[width * height];
    scaled.getPixels(pixels, 0, width, 0, 0, width, height);
    if (scaled != image) scaled.recycle();

    boolean[] lightMask = new boolean[pixels.length];
    boolean[] darkMask = new boolean[pixels.length];
    for (int i = 0; i < pixels.length; i++) {
      int c = pixels[i];
      int r = (c >> 16) & 255, g = (c >> 8) & 255, b = c & 255;
      int lum = (r * 299 + g * 587 + b * 114) / 1000;
      int spread = Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
      lightMask[i] = lum > 205 && spread < 40;
      darkMask[i] = lum < 32 && spread < 24;
    }

    labels = new int[pixels.length];
    int[] queue = new int[pixels.length];
    int next = 0;
    next = extractComponents(lightMask, labels, queue, next, true);
    extractComponents(darkMask, labels, queue, next, false);
  }

  private int extractComponents(
      boolean[] mask, int[] labels, int[] queue, int nextId, boolean isLight) {
    int[] steps = {-1, 1, -width, width};
    // Strict caps so white manga artwork backgrounds are NEVER treated as a speech bubble.
    float maxAreaFrac = isLight ? 0.15f : 0.12f;
    for (int i = 0; i < mask.length; i++) {
      if (labels[i] != 0 || !mask[i]) continue;
      int id = ++nextId, head = 0, tail = 0;
      queue[tail++] = i;
      labels[i] = id;
      int l = i % width, r = l, t = i / width, b = t;
      boolean touchesLeft = false, touchesRight = false, touchesTop = false, touchesBottom = false;
      while (head < tail) {
        int at = queue[head++], x = at % width, y = at / width;
        if (x < l) l = x;
        if (x > r) r = x;
        if (y < t) t = y;
        if (y > b) b = y;
        if (x == 0) touchesLeft = true;
        if (x == width - 1) touchesRight = true;
        if (y == 0) touchesTop = true;
        if (y == height - 1) touchesBottom = true;
        for (int d : steps) {
          int q = at + d;
          if (q < 0 || q >= mask.length || (d == -1 && x == 0) || (d == 1 && x == width - 1))
            continue;
          if (labels[q] == 0 && mask[q]) {
            labels[q] = id;
            queue[tail++] = q;
          }
        }
      }
      int bw = r - l + 1, bh = b - t + 1;
      int boxArea = bw * bh;
      int edgeCount =
          (touchesLeft ? 1 : 0)
              + (touchesRight ? 1 : 0)
              + (touchesTop ? 1 : 0)
              + (touchesBottom ? 1 : 0);
      // Reject panel backgrounds or page margins touching multiple screen edges or too wide.
      if (edgeCount >= 2 || bw > width * 0.62f || bh > height * 0.45f) continue;
      if (tail > 16 && boxArea < mask.length * maxAreaFrac && tail > boxArea * 0.34f) {
        boxes.put(id, new Box(l * sx, t * sy, (r + 1) * sx, (b + 1) * sy));
      }
    }
    return nextId;
  }

  int match(Box text) {
    int x = Math.max(0, Math.min(width - 1, (int) (text.cx() / sx))),
        y = Math.max(0, Math.min(height - 1, (int) (text.cy() / sy)));
    for (int radius = 0; radius <= 6; radius++)
      for (int dy = -radius; dy <= radius; dy++)
        for (int dx = -radius; dx <= radius; dx++) {
          int px = x + dx, py = y + dy;
          if (px < 0 || py < 0 || px >= width || py >= height) continue;
          int id = labels[py * width + px];
          Box b = boxes.get(id);
          if (b != null
              && b.left() < text.left() + sx * 2.5f
              && b.right() > text.right() - sx * 2.5f
              && b.top() < text.top() + sy * 2.5f
              && b.bottom() > text.bottom() - sy * 2.5f) return id;
        }
    return -1;
  }
}
