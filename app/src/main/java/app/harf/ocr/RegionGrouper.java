package app.harf.ocr;

import java.util.*;

/**
 * ROJ Lens 10.0.0 RegionGrouper:
 * - Joins vertical manga bubble lines cleanly (including edge lines whose oval curve missed
 *   BalloonMap) so top/bottom lines like "WAIT A" or "WEREN'T YOU?" are NEVER orphaned.
 * - Isolates horizontally separated dialogue columns inside connected/linked multi-bubbles so
 *   adjacent speech bubbles NEVER collapse into one giant slab.
 * - Strictly bounds display box near actual text bounds (never inflates to cover panel art).
 */
public final class RegionGrouper {
  public record Line(String text, Box box, float confidence, int balloon) {}

  public static List<TextRegion> group(
      List<Line> input, Map<Integer, Box> balloons, String order, float width, float height) {
    return group(input, balloons, order, width, height, Set.of());
  }

  public static List<TextRegion> group(
      List<Line> input,
      Map<Integer, Box> balloons,
      String order,
      float width,
      float height,
      Set<String> wordHints) {
    int n = input.size();
    int[] parents = new int[n];
    int[] compBalloon = new int[n];
    for (int i = 0; i < n; i++) {
      parents[i] = i;
      compBalloon[i] = input.get(i).balloon();
    }
    for (int i = 0; i < n; i++)
      for (int j = i + 1; j < n; j++) {
        int ri = root(parents, i), rj = root(parents, j);
        if (ri == rj) continue;
        int bi = compBalloon[ri], bj = compBalloon[rj];
        if (bi >= 0 && bj >= 0 && bi != bj) continue;

        Line a = input.get(i), b = input.get(j);
        boolean sameBalloon = a.balloon() >= 0 && a.balloon() == b.balloon();

        float lineH = Math.max(a.box().height(), b.box().height());
        float minH = Math.min(a.box().height(), b.box().height());
        float gap =
            Math.max(a.box().top(), b.box().top()) - Math.min(a.box().bottom(), b.box().bottom());
        float minW = Math.min(a.box().width(), b.box().width());
        float maxW = Math.max(a.box().width(), b.box().width());
        float overlapX = a.box().overlapX(b.box());
        float centerDx = Math.abs(a.box().cx() - b.box().cx());

        boolean similarHeight = minH >= lineH * 0.42f;
        boolean alignedX =
            overlapX > minW * 0.20f || (overlapX > 0 && centerDx < maxW * 0.65f);
        boolean verticalNear =
            similarHeight && gap >= -lineH * 0.45f && gap < lineH * 1.50f && alignedX;

        float overlapY = a.box().overlapY(b.box());
        float gapX =
            Math.max(a.box().left(), b.box().left()) - Math.min(a.box().right(), b.box().right());
        boolean sameLineNear =
            overlapY > minH * 0.55f && gapX >= -lineH * 0.2f && gapX < lineH * 1.10f;

        // Connected multi-bubbles share one flood-filled balloon ID; keep separate horizontal
        // dialogue columns isolated instead of merging 4-5 adjacent bubbles into one giant box.
        boolean sameBalloonAdjacent =
            sameBalloon
                && (verticalNear
                    || sameLineNear
                    || (overlapX > minW * 0.15f && gap >= -lineH * 0.5f && gap < lineH * 2.1f));

        // Edge lines (top/bottom of oval bubbles) sometimes miss BalloonMap (-1) while their
        // neighbor matched the balloon; rescue ONLY when the actual balloon Box overlaps it.
        boolean edgeRescue = false;
        if (a.balloon() >= 0 ^ b.balloon() >= 0) {
          int knownId = a.balloon() >= 0 ? a.balloon() : b.balloon();
          Box unkBox = a.balloon() < 0 ? a.box() : b.box();
          Box bBox = balloons.get(knownId);
          if (bBox != null
              && similarHeight
              && gap >= -lineH * 0.40f
              && gap < lineH * 1.25f
              && (overlapX > minW * 0.30f || (overlapX > 0 && centerDx < maxW * 0.50f))
              && bBox.overlapX(unkBox) > unkBox.width() * 0.35f
              && bBox.overlapY(unkBox) > -lineH * 0.45f) {
            edgeRescue = true;
          }
        }

        if (sameBalloonAdjacent
            || edgeRescue
            || (a.balloon() < 0 && b.balloon() < 0 && (verticalNear || sameLineNear))) {
          parents[rj] = ri;
          if (compBalloon[ri] < 0 && compBalloon[rj] >= 0) compBalloon[ri] = compBalloon[rj];
        }
      }

    Map<Integer, List<Line>> grouped = new LinkedHashMap<>();
    for (int i = 0; i < n; i++)
      grouped.computeIfAbsent(root(parents, i), k -> new ArrayList<>()).add(input.get(i));

    List<TextRegion> regions = new ArrayList<>();
    for (List<Line> lines : grouped.values()) {
      lines.sort(
          (x, y) -> {
            float minH = Math.min(x.box().height(), y.box().height());
            if (x.box().overlapY(y.box()) > minH * 0.5f) {
              return Float.compare(x.box().left(), y.box().left());
            }
            return Float.compare(x.box().top(), y.box().top());
          });

      StringBuilder text = new StringBuilder();
      Box bounds = lines.get(0).box();
      float confidence = 0;
      int balloon = -1;
      for (Line line : lines) {
        WrappedWords.append(text, line.text().trim(), wordHints);
        bounds = bounds.union(line.box());
        confidence += line.confidence();
        if (line.balloon() >= 0) balloon = line.balloon();
      }

      // Tight, proportional padding around actual detected text bounds (max 10px).
      float pad = Math.min(10f, Math.max(4f, Math.min(bounds.width(), bounds.height()) * 0.05f));
      Box paddedBounds = bounds.expand(pad, width, height);
      Box display = paddedBounds;
      Box candidate = balloons.get(balloon);
      if (candidate != null) {
        float px = Math.max(6f, candidate.width() * 0.14f);
        float py = Math.max(6f, candidate.height() * 0.14f);
        Box inside =
            new Box(
                candidate.left() + px,
                candidate.top() + py,
                candidate.right() - px,
                candidate.bottom() - py);
        // STRICT ANTI-INFLATION GUARD:
        // Never allow display box to exceed 1.32x text width/height or 1.85x text area!
        if (inside.width() > 0
            && inside.height() > 0
            && inside.width() <= bounds.width() * 1.32f
            && inside.height() <= bounds.height() * 1.32f
            && inside.area() <= bounds.area() * 1.85f) {
          display = inside.union(paddedBounds).expand(0, width, height);
        }
      }
      regions.add(
          new TextRegion(0, text.toString(), bounds, display, confidence / lines.size()));
    }

    regions.sort(Comparator.comparing(r -> r.bounds().top()));
    if (order.equals("manga") || order.equals("rtl") || order.equals("ltr")) {
      boolean rtl = !order.equals("ltr");
      List<List<TextRegion>> rows = new ArrayList<>();
      List<Box> anchors = new ArrayList<>();
      for (TextRegion region : regions) {
        int row = -1;
        for (int i = 0; i < anchors.size(); i++) {
          Box anchor = anchors.get(i), box = region.bounds();
          if (anchor.overlapY(box) > Math.min(anchor.height(), box.height()) * 0.25f) {
            row = i;
            break;
          }
        }
        if (row < 0) {
          rows.add(new ArrayList<>());
          anchors.add(region.bounds());
          row = rows.size() - 1;
        }
        rows.get(row).add(region);
      }
      regions.clear();
      for (List<TextRegion> row : rows) {
        Comparator<TextRegion> cmp = Comparator.comparing((TextRegion r) -> r.bounds().cx());
        row.sort(rtl ? cmp.reversed() : cmp);
        regions.addAll(row);
      }
    }
    List<TextRegion> result = new ArrayList<>();
    for (int i = 0; i < regions.size(); i++) {
      TextRegion x = regions.get(i);
      result.add(new TextRegion(i, x.text(), x.bounds(), x.display(), x.confidence()));
    }
    return result;
  }

  private static int root(int[] p, int i) {
    while (p[i] != i) {
      p[i] = p[p[i]];
      i = p[i];
    }
    return i;
  }
}
