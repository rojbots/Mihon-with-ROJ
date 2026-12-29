package app.harf.translation;

import android.content.Context;
import app.harf.HarfApp;
import java.io.File;
import java.util.*;
import org.json.*;

/**
 * Immutable pinned independent packs. No guessed URLs, unverified revisions or automatic downloads.
 */
public final class ModelCatalog {
  public record Pack(
      String id,
      String name,
      long bytes,
      boolean instructions,
      String description,
      int format,
      String license,
      String licenseUrl) {}

  private static final Map<String, JSONObject> manifests = new LinkedHashMap<>();
  public static final List<Pack> PACKS;

  static {
    try {
      JSONArray all =
          new JSONArray("[{\"id\":\"hy-mt2-q4\",\"name\":\"Hy-MT2 · 1.8B Q4_K_M\",\"bytes\":1133080448,\"instructions\":true,\"format\":0,\"license\":\"Apache 2.0\",\"licenseUrl\":\"https://huggingface.co/tencent/Hy-MT2-1.8B-GGUF\",\"description\":\"جودة محلية وتعليمات وسياق · Local quality, instructions & context · 1.13 GB\",\"revision\":\"hy-mt2-q4-dc5f44fc-v1\",\"files\":[{\"name\":\"model.gguf\",\"size\":1133080448,\"sha256\":\"dc5f44fcf1fa496ee7ad725982c0c8c553a4de00259b53af84c4b89fb0c06699\",\"url\":\"https://huggingface.co/tencent/Hy-MT2-1.8B-GGUF/resolve/a0c709d9fac510f2c807aa3af52872340dc37a4a/Hy-MT2-1.8B-Q4_K_M.gguf\"}]},{\"id\":\"opus\",\"name\":\"OPUS-MT · EN → AR INT8\",\"bytes\":239401178,\"instructions\":false,\"format\":-1,\"license\":\"CC BY 4.0\",\"licenseUrl\":\"https://huggingface.co/Helsinki-NLP/opus-mt-en-ar\",\"description\":\"الأصغر المحفوظ من Harf · Small retained fast fallback · no instruction following\",\"revision\":\"legacy\",\"files\":[]},{\"id\":\"nllb600\",\"name\":\"NLLB · Distilled 600M INT8\",\"bytes\":911957478,\"instructions\":false,\"format\":-2,\"license\":\"CC BY-NC 4.0 · noncommercial / غير تجاري\",\"licenseUrl\":\"https://huggingface.co/facebook/nllb-200-distilled-600M\",\"description\":\"ترجمة متخصصة؛ قد تتطلب عدة GB من RAM · Specialized translation; may need several GB RAM · no free-form prompts · English→Arabic\",\"revision\":\"nllb600-261c31d1-v1\",\"files\":[{\"name\":\"decoder_model_merged_quantized.onnx\",\"size\":475505771,\"sha256\":\"dd66608c2a4194e78f95548fa0e64f24302303698c5b09fa8e1f9e16ec00676b\",\"url\":\"https://huggingface.co/Xenova/nllb-200-distilled-600M/resolve/261c31d1a5732c67cdd16d80e8d6088507c7ccea/onnx/decoder_model_merged_quantized.onnx\"},{\"name\":\"encoder_model_quantized.onnx\",\"size\":419120483,\"sha256\":\"5cde664eacba07a62f198857ec6c06e09572b1ebb77c8137f1fa99ac604a3a28\",\"url\":\"https://huggingface.co/Xenova/nllb-200-distilled-600M/resolve/261c31d1a5732c67cdd16d80e8d6088507c7ccea/onnx/encoder_model_quantized.onnx\"},{\"name\":\"tokenizer.json\",\"size\":17331224,\"sha256\":\"8ac789ad7dabea44d41537822d48c516ba358374c51813e2cba78c006e150c94\",\"url\":\"https://huggingface.co/Xenova/nllb-200-distilled-600M/resolve/261c31d1a5732c67cdd16d80e8d6088507c7ccea/tokenizer.json\"}]},{\"id\":\"gemma4\",\"name\":\"Gemma 3 · 4B Q4_K_M\",\"bytes\":2489757856,\"instructions\":true,\"format\":3,\"license\":\"gemma\",\"licenseUrl\":\"https://huggingface.co/ggml-org/gemma-3-4b-it-GGUF\",\"description\":\"تعليمات وسياق وتخصيص · Instructions & context · not recommended for ambiguous explicit wording\",\"revision\":\"gemma4-882e8d2d-v1\",\"files\":[{\"name\":\"model.gguf\",\"size\":2489757856,\"sha256\":\"882e8d2db44dc554fb0ea5077cb7e4bc49e7342a1f0da57901c0802ea21a0863\",\"url\":\"https://huggingface.co/ggml-org/gemma-3-4b-it-GGUF/resolve/d0976223747697cb51e056d85c532013931fe52e/gemma-3-4b-it-Q4_K_M.gguf\"}]},{\"id\":\"aya335\",\"name\":\"Tiny Aya Global · 3.35B Q4_K_M\",\"bytes\":2143977056,\"instructions\":true,\"format\":6,\"license\":\"cc-by-nc-4.0\",\"licenseUrl\":\"https://huggingface.co/CohereLabs/tiny-aya-global-GGUF\",\"description\":\"حوارات وسياق متعدد اللغات · Dialogue & context · higher memory\",\"revision\":\"aya335-d01d9952-v1\",\"files\":[{\"name\":\"model.gguf\",\"size\":2143977056,\"sha256\":\"d01d995272af305b2b843efcff8a10cf9869cf53e764cb72b0e91b777484570a\",\"url\":\"https://huggingface.co/CohereLabs/tiny-aya-global-GGUF/resolve/a602ea7eeec3a4ad6f77a1b8cf6a53512824922b/tiny-aya-global-q4_k_m.gguf\"}]},{\"id\":\"hy15\",\"name\":\"HY-MT1.5 · 1.8B Q4_K_M\",\"bytes\":1133080512,\"instructions\":false,\"format\":0,\"license\":\"Tencent HY community licence · territorial restrictions / قيود إقليمية\",\"licenseUrl\":\"https://huggingface.co/tencent/HY-MT1.5-1.8B-GGUF\",\"description\":\"إصدار ترجمة مستقل أقدم · Separate older translation checkpoint\",\"revision\":\"hy15-4383ac0c-v1\",\"files\":[{\"name\":\"model.gguf\",\"size\":1133080512,\"sha256\":\"4383ac0c3c8e476de98ff979c2a3f069f8c4fb385e7860cf2d28da896cc477c7\",\"url\":\"https://huggingface.co/tencent/HY-MT1.5-1.8B-GGUF/resolve/265b2e615a7dc9b06c435dc878829ad99a512ba2/HY-MT1.5-1.8B-Q4_K_M.gguf\"}]},{\"id\":\"hy15-7b-q4\",\"name\":\"HY-MT1.5-7B · Q4_K_M\",\"bytes\":4624649312,\"instructions\":false,\"format\":0,\"license\":\"Tencent HY community licence · territorial restrictions / قيود إقليمية\",\"licenseUrl\":\"https://huggingface.co/tencent/HY-MT1.5-7B-GGUF\",\"description\":\"Offline · 4.62 GB · High RAM\",\"revision\":\"hy15-7b-q4-fc87637e-v1\",\"files\":[{\"name\":\"model.gguf\",\"size\":4624649312,\"sha256\":\"fc87637e4dd29547811a28170770c2ac17725fb7690b7c4aafa4f463c3e77568\",\"url\":\"https://huggingface.co/tencent/HY-MT1.5-7B-GGUF/resolve/126325496bc8e3575f1d8615b8ca951d8483f206/HY-MT1.5-7B-Q4_K_M.gguf\"}]},{\"id\":\"hy-mt2-q8\",\"name\":\"Hy-MT2-1.8B · Q8_0\",\"bytes\":1908528192,\"instructions\":true,\"format\":0,\"license\":\"Apache 2.0\",\"licenseUrl\":\"https://huggingface.co/tencent/Hy-MT2-1.8B-GGUF\",\"description\":\"Offline · 1.91 GB · 8-bit\",\"revision\":\"hy-mt2-q8-5c3fe0b1-v1\",\"files\":[{\"name\":\"model.gguf\",\"size\":1908528192,\"sha256\":\"5c3fe0b1408a5ceb0143184ef247b11b579c525f4b02b060e6c851bb76fef1a4\",\"url\":\"https://huggingface.co/tencent/Hy-MT2-1.8B-GGUF/resolve/6c541cd9ceb0f6ae60efb2c29fb597a498203db1/Hy-MT2-1.8B-Q8_0.gguf\"}]}]");
      List<Pack> packs = new ArrayList<>();
      for (int i = 0; i < all.length(); i++) {
        JSONObject x = all.getJSONObject(i);
        manifests.put(x.getString("id"), x);
        packs.add(
            new Pack(
                x.getString("id"),
                x.getString("name"),
                x.getLong("bytes"),
                x.getBoolean("instructions"),
                x.getString("description"),
                x.getInt("format"),
                x.getString("license"),
                x.getString("licenseUrl")));
      }
      PACKS = Collections.unmodifiableList(packs);
    } catch (Exception e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  public static Pack find(String id) {
    return PACKS.stream()
        .filter(p -> p.id().equals(id))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Unknown local model"));
  }

  static final ThreadLocal<String> temporary = new ThreadLocal<>();

  public static boolean onnx(String id) {
    return find(id).format() < 0;
  }

  public static int format(String id) {
    return find(id).format();
  }

  public static String selected() {
    if (temporary.get() != null) return temporary.get();
    String rawId = HarfApp.app.s("local_model", "hy-mt2-q4");
    String stored = PACKS.stream().anyMatch(p -> p.id().equals(rawId)) ? rawId : "hy-mt2-q4";
    if (!HarfApp.app.b("local_auto", false)) return stored;
    List<Pack> ready = new ArrayList<>();
    for (Pack p : PACKS) if (ModelInstaller.ready(HarfApp.app, p.id())) ready.add(p);
    String source = HarfApp.app.s("translation_source","auto");
    if (!HarfApp.app.s("translation_target","ar").equals("ar") || !(source.equals("auto") || source.equals("en")))
      ready.removeIf(p -> onnx(p.id()));
    if (ready.isEmpty()) return stored;
    if (HarfApp.app.s("model_goal", "balanced").equals("speed")) {
      Pack measured = null;
      long fastest = Long.MAX_VALUE;
      for (Pack p : ready) {
        long ms = HarfApp.app.prefs.getLong("benchmark_ms_" + p.id(), Long.MAX_VALUE);
        if (ms < fastest) {
          fastest = ms;
          measured = p;
        }
      }
      if (measured != null) return measured.id();
      for (String id : List.of("opus", "nllb600", "hy15"))
        for (Pack p : ready) if (p.id().equals(id)) return id;
    }
    boolean faithful =
        HarfApp.app.b("faithful_mode", Profiles.selected().domain().equals("faithful"));
    String[] rank =
        faithful || HarfApp.app.s("model_goal", "balanced").equals("quality")
            ? new String[] {"hy15-7b-q4", "hy-mt2-q8", "hy-mt2-q4", "hy15", "aya335", "gemma4", "nllb600", "opus"}
            : new String[] {"nllb600", "hy-mt2-q4", "hy15", "aya335", "gemma4", "opus"};
    for (String id : rank) for (Pack p : ready) if (p.id().equals(id)) return id;
    return ready.get(0).id();
  }

  public static boolean ready(Context c) {
    return ModelInstaller.ready(c, selected());
  }

  public static File weights(Context c, String id) {
    return new File(ModelInstaller.directory(c, id), "model.gguf");
  }

  public static JSONObject ggufManifest(String id) throws JSONException {
    find(id);
    return new JSONObject(manifests.get(id).toString());
  }
}
