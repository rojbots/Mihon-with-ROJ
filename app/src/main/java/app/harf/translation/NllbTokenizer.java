package app.harf.translation;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;

/** SentencePiece-style BPE for the pinned NLLB tokenizer. Input normalization targets English. */
final class NllbTokenizer {
  private final Map<String, Integer> vocab = new HashMap<>(), ranks = new HashMap<>();
  private final String[] reverse;

  NllbTokenizer(File file) throws Exception {
    reverse = new String[256206];
    try (android.util.JsonReader in =
        new android.util.JsonReader(
            new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
      in.beginObject();
      while (in.hasNext()) {
        if (!in.nextName().equals("model")) {
          in.skipValue();
          continue;
        }
        in.beginObject();
        while (in.hasNext()) {
          String name = in.nextName();
          if (name.equals("vocab")) {
            in.beginObject();
            while (in.hasNext()) {
              String piece = in.nextName();
              int id = in.nextInt();
              if (id < 0 || id >= reverse.length) throw new IOException("Wrong NLLB vocabulary");
              vocab.put(piece, id);
              reverse[id] = piece;
            }
            in.endObject();
          } else if (name.equals("merges")) {
            in.beginArray();
            int rank = 0;
            while (in.hasNext()) ranks.put(in.nextString().replace(' ', '\0'), rank++);
            in.endArray();
          } else in.skipValue();
        }
        in.endObject();
      }
      in.endObject();
    }
    if (vocab.size() < 250000 || ranks.size() < 200000)
      throw new IOException("Incomplete NLLB tokenizer");
  }

  long[] encode(String input) {
    String normalized =
        Normalizer.normalize(input, Normalizer.Form.NFKC)
            .replace("\u200B", " ")
            .replaceAll("[\\p{Z}\\s]+", " ")
            .trim();
    List<Long> ids = new ArrayList<>();
    ids.add(256047L);
    for (String word : normalized.split(" ")) {
      if (word.isEmpty()) continue;
      List<String> p = new ArrayList<>();
      ("▁" + word).codePoints().forEach(c -> p.add(new String(Character.toChars(c))));
      while (p.size() > 1) {
        int best = Integer.MAX_VALUE, at = -1;
        for (int i = 0; i < p.size() - 1; i++) {
          Integer r = ranks.get(p.get(i) + '\0' + p.get(i + 1));
          if (r != null && r < best) {
            best = r;
            at = i;
          }
        }
        if (at < 0) break;
        p.set(at, p.get(at) + p.remove(at + 1));
      }
      for (String piece : p) {
        long n = vocab.getOrDefault(piece, 3);
        if (n != 3 || ids.get(ids.size() - 1) != 3) ids.add(n);
      }
    }
    ids.add(2L);
    long[] out = new long[ids.size()];
    for (int i = 0; i < out.length; i++) out[i] = ids.get(i);
    return out;
  }

  String decode(List<Integer> ids) {
    StringBuilder out = new StringBuilder();
    for (int id : ids)
      if (id > 3 && id < 256001 && id < reverse.length) out.append(reverse[id]);
      else if (id == 3) out.append('�');
    return out.toString().replace('▁', ' ').trim();
  }
}
