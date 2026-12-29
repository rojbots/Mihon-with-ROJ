package app.harf.ocr;

public record TextRegion(int id, String text, Box bounds, Box display, float confidence) {}
