package app.harf.ocr;

public record Box(float left, float top, float right, float bottom) {
  public float width() {
    return Math.max(0, right - left);
  }

  public float height() {
    return Math.max(0, bottom - top);
  }

  public float area() {
    return width() * height();
  }

  public float cx() {
    return (left + right) / 2;
  }

  public float cy() {
    return (top + bottom) / 2;
  }

  public Box union(Box b) {
    return new Box(
        Math.min(left, b.left),
        Math.min(top, b.top),
        Math.max(right, b.right),
        Math.max(bottom, b.bottom));
  }

  public Box expand(float n, float w, float h) {
    return new Box(
        Math.max(0, left - n),
        Math.max(0, top - n),
        Math.min(w, right + n),
        Math.min(h, bottom + n));
  }

  public float overlapX(Box b) {
    return Math.max(0, Math.min(right, b.right) - Math.max(left, b.left));
  }

  public float overlapY(Box b) {
    return Math.max(0, Math.min(bottom, b.bottom) - Math.max(top, b.top));
  }
}
