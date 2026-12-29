package app.harf.translation;

import ai.onnxruntime.*;
import android.content.Context;
import java.nio.*;
import java.util.*;

/** Real quantized Transformer inference on CPU. No network calls or word translation table. */
public final class MarianEngine implements AutoCloseable {
  private final OrtEnvironment env;
  private final OrtSession encoder, decoder;
  private final UnigramTokenizer tokenizer;
  private final NllbTokenizer nllb;
  private final int heads, headSize;
  public final boolean cpuArena;

  private double[] metrics = new double[7];

  public double[] lastMetrics() {
    return metrics.clone();
  }

  public record Translation(String text, boolean limited) {}

  public MarianEngine(Context context) throws Exception {
    this(context, "opus");
  }

  public MarianEngine(Context context, String id) throws Exception {
    this(context, id, id.equals("nllb600") && app.harf.PerformancePolicy.compactNllb());
  }

  public MarianEngine(Context context, String id, boolean compact) throws Exception {
    if (!ModelInstaller.ready(context, id)) throw new IllegalStateException("MODEL_REQUIRED");
    boolean isNllb = id.equals("nllb600");
    cpuArena = !isNllb || !compact;
    tokenizer =
        isNllb ? null : new UnigramTokenizer(context.getAssets().open("translation/tokenizer.bin"));
    nllb =
        isNllb
            ? new NllbTokenizer(
                new java.io.File(ModelInstaller.directory(context, id), "tokenizer.json"))
            : null;
    env = OrtEnvironment.getEnvironment();
    env.setTelemetry(false);
    try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
      options.setIntraOpNumThreads(app.harf.PerformancePolicy.threads());
      options.setInterOpNumThreads(1);
      options.setCPUArenaAllocator(cpuArena);
      options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
      encoder =
          env.createSession(
              new java.io.File(
                      ModelInstaller.directory(context, id), "encoder_model_quantized.onnx")
                  .getAbsolutePath(),
              options);
      OrtSession next;
      try {
        next =
            env.createSession(
                new java.io.File(
                        ModelInstaller.directory(context, id),
                        "decoder_model_merged_quantized.onnx")
                    .getAbsolutePath(),
                options);
      } catch (Exception e) {
        encoder.close();
        throw e;
      }
      decoder = next;
    }
    TensorInfo shape =
        (TensorInfo)
            decoder.getInputInfo().entrySet().stream()
                .filter(e -> e.getKey().startsWith("past_key_values."))
                .findFirst()
                .orElseThrow()
                .getValue()
                .getInfo();
    heads = (int) shape.getShape()[1];
    headSize = (int) shape.getShape()[3];
  }

  public Translation translate(String source, CancelToken token) throws Exception {
    token.check();
    try (OrtSession.RunOptions run = new OrtSession.RunOptions();
        AutoCloseable hook =
            token.onCancel(
                () -> {
                  try {
                    run.setTerminate(true);
                  } catch (Exception ignored) {
                  }
                })) {
      return translateRun(source, token, run);
    } catch (OrtException failure) {
      token.check();
      throw failure;
    }
  }

  private Translation translateRun(String source, CancelToken token, OrtSession.RunOptions run)
      throws Exception {
    long started = android.os.SystemClock.elapsedRealtime();
    long[] ids = nllb == null ? tokenizer.encode(source) : nllb.encode(source);
    if (ids.length > 420) throw new IllegalArgumentException("SOURCE_TOO_LONG");
    long[] mask = new long[ids.length];
    Arrays.fill(mask, 1);
    try (OnnxTensor input =
            OnnxTensor.createTensor(env, LongBuffer.wrap(ids), new long[] {1, ids.length});
        OnnxTensor attention =
            OnnxTensor.createTensor(env, LongBuffer.wrap(mask), new long[] {1, mask.length});
        OrtSession.Result encoded =
            encoder.run(Map.of("input_ids", input, "attention_mask", attention), run)) {
      long encodedAt = android.os.SystemClock.elapsedRealtime(), firstAt = 0;
      token.check();
      Map<String, OnnxTensor> past = new HashMap<>();
      List<OnnxTensor> initial = new ArrayList<>();
      OrtSession.Result first = null, current = null;
      List<Integer> output = new ArrayList<>();
      boolean ended = false;
      try {
        for (String name : decoder.getInputNames())
          if (name.startsWith("past_key_values.")) {
            OnnxTensor empty =
                OnnxTensor.createTensor(
                    env, FloatBuffer.allocate(0), new long[] {1, heads, 0, headSize});
            past.put(name, empty);
            initial.add(empty);
          }
        int limit = Math.min(256, Math.max(24, ids.length * 3));
        for (int step = 0; step < limit; step++) {
          token.check();
          Map<String, OnnxTensor> inputs = new HashMap<>(past);
          inputs.put("encoder_attention_mask", attention);
          inputs.put("encoder_hidden_states", (OnnxTensor) encoded.get(0));
          try (OnnxTensor last =
                  OnnxTensor.createTensor(
                      env,
                      new long[][] {
                        {step == 0 ? (nllb == null ? 62801 : 2) : output.get(output.size() - 1)}
                      });
              OnnxTensor useCache = OnnxTensor.createTensor(env, new boolean[] {step > 0})) {
            inputs.put("input_ids", last);
            inputs.put("use_cache_branch", useCache);
            OrtSession.Result next = decoder.run(inputs, run);
            OrtSession.Result previous = current;
            current = next;
            if (first == null) first = next;
            FloatBuffer logits = ((OnnxTensor) next.get("logits").orElseThrow()).getFloatBuffer();
            int best = 0;
            float score = -Float.MAX_VALUE;
            int vocabulary = nllb == null ? 62802 : 256206;
            int base = logits.limit() - vocabulary;
            for (int i = 0; i < (nllb == null ? 62801 : vocabulary); i++) {
              if (nllb != null && (i == 0 || i == 1 || i >= 256001)) continue;
              float f = logits.get(base + i);
              if (f > score) {
                score = f;
                best = i;
              }
            }
            if (nllb != null && step == 0) best = 256011;
            for (var item : next) {
              String name = item.getKey();
              if (name.startsWith("present.") && (step == 0 || name.contains(".decoder.")))
                past.put(
                    name.replace("present.", "past_key_values."), (OnnxTensor) item.getValue());
            }
            if (previous != null && previous != first) previous.close();
            if (best == (nllb == null ? 0 : 2)) {
              ended = true;
              break;
            }
            output.add(best);
            if (firstAt == 0 && (nllb == null || step > 0))
              firstAt = android.os.SystemClock.elapsedRealtime();
          }
        }
        token.check();
        String result = nllb == null ? tokenizer.decode(output) : nllb.decode(output);
        if (result.isBlank()) throw new IllegalStateException("Model returned empty translation");
        long endedAt = android.os.SystemClock.elapsedRealtime();
        metrics =
            new double[] {
              0,
              encodedAt - started,
              firstAt == 0 ? 0 : firstAt - started,
              endedAt - encodedAt,
              ids.length,
              0,
              Math.max(0, output.size() - (nllb == null ? 0 : 1))
            };
        return new Translation(result, !ended);
      } finally {
        if (current != null && current != first) current.close();
        if (first != null) first.close();
        for (OnnxTensor x : initial) x.close();
      }
    }
  }

  @Override
  public void close() throws OrtException {
    try {
      decoder.close();
    } finally {
      encoder.close();
    }
  }
}
