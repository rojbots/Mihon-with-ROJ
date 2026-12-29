package app.harf.translation;

import java.io.*;
import java.text.Normalizer;
import java.util.*;

/**
 * SentencePiece unigram Viterbi tokenizer for the pinned OPUS model. Vocabulary/scores are compiled
 * unchanged from source.spm and vocab.json. Uses NFKC, whitespace normalization and the
 * SentencePiece boundary marker.
 */
public final class UnigramTokenizer {
  private static final class Node {
    Map<Character, Node> children;
    int id = -1;
    float score;

    Node child(char c, boolean create) {
      if (children == null) {
        if (!create) return null;
        children = new HashMap<>();
      }
      return create ? children.computeIfAbsent(c, k -> new Node()) : children.get(c);
    }
  }

  private final Node root = new Node();
  private final String[] target;
  private float unknownScore;

  public UnigramTokenizer(InputStream input) throws IOException {
    try (DataInputStream in = new DataInputStream(new BufferedInputStream(input))) {
      byte[] magic = new byte[8];
      in.readFully(magic);
      if (!Arrays.equals(magic, new byte[] {82, 79, 74, 83, 80, 77, 49, 0}))
        throw new IOException("Tokenizer version mismatch");
      int count = in.readInt();
      if (count < 100 || count > 100000) throw new IOException("Invalid vocabulary");
      float lowest = 0;
      for (int i = 0; i < count; i++) {
        int id = in.readInt();
        float score = in.readFloat();
        int type = in.readUnsignedByte();
        String piece = read(in);
        if (type != 1 && type != 4) continue;
        Node node = root;
        for (int c = 0; c < piece.length(); c++) node = node.child(piece.charAt(c), true);
        node.id = id;
        node.score = score;
        lowest = Math.min(lowest, score);
      }
      unknownScore = lowest - 10;
      int size = in.readInt();
      if (size != 62802) throw new IOException("Wrong model vocabulary");
      target = new String[size];
      for (int i = 0; i < size; i++) target[i] = read(in);
    }
  }

  private static String read(DataInputStream in) throws IOException {
    int n = in.readInt();
    if (n < 0 || n > 100000) throw new IOException("Invalid token size");
    byte[] b = new byte[n];
    in.readFully(b);
    return new String(b, java.nio.charset.StandardCharsets.UTF_8);
  }

  public long[] encode(String raw) {
    String normalized =
        Normalizer.normalize(raw, Normalizer.Form.NFKC)
            .replaceAll("[\\p{Z}\\s]+", " ")
            .replace("\u200B", "")
            .replace("\u00AD", "")
            .trim();
    String s = normalized.isEmpty() ? "" : "▁" + normalized.replace(' ', '▁');
    int length = s.length();
    double[] best = new double[length + 1];
    Arrays.fill(best, Double.NEGATIVE_INFINITY);
    best[0] = 0;
    int[] back = new int[length + 1], ids = new int[length + 1];
    Arrays.fill(back, -1);
    for (int at = 0; at < length; at++)
      if (best[at] != Double.NEGATIVE_INFINITY) {
        Node node = root;
        boolean single = false;
        for (int end = at; end < length; end++) {
          node = node.child(s.charAt(end), false);
          if (node == null) break;
          if (node.id >= 0) {
            int next = end + 1;
            if (next - at == Character.charCount(s.codePointAt(at))) single = true;
            double score = best[at] + node.score;
            if (score > best[next]) {
              best[next] = score;
              back[next] = at;
              ids[next] = node.id;
            }
          }
        }
        if (!single) {
          int next = at + Character.charCount(s.codePointAt(at));
          double score = best[at] + unknownScore;
          if (score > best[next]) {
            best[next] = score;
            back[next] = at;
            ids[next] = 1;
          }
        }
      }
    List<Long> result = new ArrayList<>();
    for (int i = length; i > 0; ) {
      if (back[i] < 0) throw new IllegalStateException("Tokenizer path missing");
      result.add((long) ids[i]);
      i = back[i];
    }
    Collections.reverse(result);
    List<Long> merged = new ArrayList<>();
    for (long id : result)
      if (id != 1 || merged.isEmpty() || merged.get(merged.size() - 1) != 1) merged.add(id);
    merged.add(0L);
    long[] out = new long[merged.size()];
    for (int i = 0; i < out.length; i++) out[i] = merged.get(i);
    return out;
  }

  public String decode(List<Integer> ids) {
    StringBuilder b = new StringBuilder();
    for (int id : ids)
      if (id > 1 && id < target.length - 1) b.append(target[id]);
      else if (id == 1) b.append('�');
    return b.toString().replace('▁', ' ').trim();
  }
}
