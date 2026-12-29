package app.harf;

import app.harf.ocr.Box;

/** Clip the placement area, never the string. Offscreen/degenerate regions use the full reader. */
public final class OverlayPlacement {
  public static Box visible(Box b, float screenWidth, float screenHeight, float top, float bottom) {
    float left = Math.max(0, Math.min(screenWidth, b.left()));
    float right = Math.max(left, Math.min(screenWidth, b.right()));
    float y1 = Math.max(top, Math.min(screenHeight - bottom, b.top()));
    float y2 = Math.max(y1, Math.min(screenHeight - bottom, b.bottom()));
    return new Box(left, y1, right, y2);
  }
}
