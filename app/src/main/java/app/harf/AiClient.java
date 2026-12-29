package app.harf;

import eu.kanade.tachiyomi.ui.reader.roj.RojUi;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Privacy-hardened, ultra-fast AI client:
 * - Zero device model, OS, locale, cookie, referer, or user-ID headers/fields.
 * - Direct TLS HTTPS requests only, no caching, no analytics.
 * - Supports Gemini BLOCK_NONE safety settings, zero-thinking fast mode for Gemini 2.5 Flash,
 *   and OpenAI-compatible providers (Groq, OpenRouter, DeepSeek, xAI Grok, Together, Custom).
 */
public final class AiClient {
  public static final String GROQ_BASE = "https://api.groq.com/openai/v1";
  public static final String GROQ_DEFAULT_MODEL = "openai/gpt-oss-120b";
  public static final String GEMINI_BASE = "https://generativelanguage.googleapis.com/v1beta";
  public static final String GEMINI_DEFAULT_MODEL = "gemini-2.5-flash";

  public record Config(boolean gemini, String base, String model, String key) {}

  public static final class ApiException extends Exception {
    public final int httpCode;

    public ApiException(String s) {
      this(s, 0);
    }

    public ApiException(String s, int code) {
      super(s);
      this.httpCode = code;
    }
  }

  public static boolean isTransientHttp(int code) {
    return code == 408 || code == 429 || code == 500 || code == 502 || code == 503 || code == 504;
  }

  /** Fast sibling fallback models on the same API key when primary model hits 503/429 high demand. */
  public static List<Config> siblingFallbacks(Config cfg) {
    List<Config> out = new ArrayList<>();
    String cur = cfg.model() == null ? "" : cfg.model().trim().toLowerCase(java.util.Locale.ROOT);
    if (cfg.gemini()) {
      String[] pool = {
        "gemini-2.5-flash-lite",
        "gemini-2.0-flash",
        "gemini-2.5-flash",
        "gemini-2.0-flash-lite"
      };
      for (String m : pool) {
        if (!cur.equals(m) && !cur.equals("models/" + m)) {
          out.add(new Config(true, cfg.base(), m, cfg.key()));
        }
      }
    } else if (isGroq(cfg.base())) {
      String[] pool = {
        "llama-3.3-70b-versatile",
        "qwen/qwen3-32b",
        "meta-llama/llama-4-scout-17b-16e-instruct"
      };
      for (String m : pool) {
        if (!cur.equals(m.toLowerCase(java.util.Locale.ROOT))) {
          out.add(new Config(false, cfg.base(), m, cfg.key()));
        }
      }
    }
    return out;
  }

  private volatile HttpsURLConnection active;
  private volatile boolean cancelled;

  public static String validateBase(String value) throws Exception {
    URI u = new URI(value.trim());
    if (!"https".equalsIgnoreCase(u.getScheme())
        || u.getHost() == null
        || u.getUserInfo() != null
        || u.getQuery() != null
        || u.getFragment() != null)
      throw new ApiException("Use an HTTPS API base URL without credentials, query or fragment.");
    String s = value.trim();
    while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
    return s;
  }

  public static boolean isGroq(String base) {
    if (base == null) return false;
    return base.toLowerCase(java.util.Locale.ROOT).contains("api.groq.com");
  }

  public static String providerDisplayName() {
    HarfApp a = HarfApp.app;
    if (a == null) return "Groq · " + GROQ_DEFAULT_MODEL;
    AiProfileStore.SavedProfile saved = AiProfileStore.activeProfile();
    if (saved != null) {
      return saved.name() + " · " + shortModel(saved.model());
    }
    boolean g = a.s("provider", "openai").equals("gemini");
    if (g) {
      String model = a.s("gemini_model", GEMINI_DEFAULT_MODEL).trim();
      return "Gemini · " + shortModel(model);
    }
    String base = a.s("ai_base", GROQ_BASE);
    String model = a.s("openai_model", GROQ_DEFAULT_MODEL).trim();
    String hostName = isGroq(base) ? "Groq" : hostLabel(base);
    return hostName + " · " + shortModel(model);
  }

  public static String hostLabel(String base) {
    try {
      String host = new URI(base.trim()).getHost();
      if (host == null || host.isBlank()) return "AI";
      if (host.contains("groq.com")) return "Groq";
      if (host.contains("openai.com")) return "OpenAI";
      if (host.contains("openrouter.ai")) return "OpenRouter";
      if (host.contains("deepseek.com")) return "DeepSeek";
      if (host.contains("x.ai")) return "xAI";
      if (host.contains("together.xyz")) return "Together";
      return host;
    } catch (Exception e) {
      return "AI";
    }
  }

  public static String shortModel(String model) {
    if (model == null || model.isBlank()) return GROQ_DEFAULT_MODEL;
    int slash = model.lastIndexOf('/');
    return slash >= 0 && slash + 1 < model.length() ? model.substring(slash + 1) : model;
  }

  public static Config config() throws Exception {
    AiProfileStore.SavedProfile saved = AiProfileStore.activeProfile();
    if (saved != null) {
      String k = AiProfileStore.keyFor(saved.id());
      if (!k.isBlank()) return new Config(saved.gemini(), saved.baseUrl(), saved.model(), k);
    }
    HarfApp a = HarfApp.app;
    boolean g = a.s("provider", "openai").equals("gemini");
    String base = g ? GEMINI_BASE : validateBase(a.s("ai_base", GROQ_BASE));
    String model =
        a.s(
                g ? "gemini_model" : "openai_model",
                g ? GEMINI_DEFAULT_MODEL : GROQ_DEFAULT_MODEL)
            .trim();
    if (model.isEmpty() || !model.matches("[A-Za-z0-9._:/-]{1,180}"))
      throw new ApiException("Invalid model identifier.");
    String key = a.secrets.get(secretName(g, base));
    if (key.isBlank())
      throw new ApiException(
          a.t(
              RojUi.translate("أضف مفتاح API أولاً من استوديو الذكاء الاصطناعي."),
              "Add an API key in AI Studio first."));
    return new Config(g, base, model, key);
  }

  public static boolean hasStoredKey(boolean gemini, String base) {
    if (AiProfileStore.activeProfile() != null
        && !AiProfileStore.keyFor(AiProfileStore.activeProfile().id()).isBlank()) return true;
    try {
      String key = HarfApp.app.secrets.get(secretName(gemini, base));
      return key != null && !key.isBlank();
    } catch (Exception e) {
      return false;
    }
  }

  static String secretName(boolean gemini, String base) throws Exception {
    if (gemini) return "gemini_key";
    byte[] digest =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(validateBase(base).getBytes(StandardCharsets.UTF_8));
    StringBuilder key = new StringBuilder("provider_");
    for (byte b : digest) key.append(String.format(java.util.Locale.ROOT, "%02x", b));
    return key.toString();
  }

  public void cancel() {
    cancelled = true;
    HttpsURLConnection c = active;
    if (c != null) c.disconnect();
  }

  public String run(Config cfg, String prompt) throws Exception {
    return run(cfg, prompt, "", false);
  }

  public String run(Config cfg, String prompt, String systemInstructions) throws Exception {
    return run(cfg, prompt, systemInstructions, false);
  }

  public String run(
      Config cfg, String prompt, String systemInstructions, boolean jsonObjectMode)
      throws Exception {
    ProviderConsent.require(
        cfg.gemini()
            ? "ai:gemini:https://generativelanguage.googleapis.com"
            : "ai:openai:" + cfg.base());
    if (prompt.length() + systemInstructions.length() > 60000)
      throw new ApiException(
          HarfApp.app.t(
              RojUi.translate("النص والتعليمات يتجاوزان حد 60000 محرف."),
              "Text and instructions exceed 60,000 characters."));
    JSONObject body = new JSONObject();
    String endpoint;
    if (cfg.gemini()) {
      String model = cfg.model().replaceFirst("^models/", "");
      if (!model.matches("[A-Za-z0-9._-]+"))
        throw new ApiException("Invalid Gemini model identifier.");
      endpoint = cfg.base() + "/models/" + model + ":generateContent";
      body.put(
          "contents",
          new JSONArray()
              .put(
                  new JSONObject()
                      .put("role", "user")
                      .put("parts", new JSONArray().put(new JSONObject().put("text", prompt)))));
      if (!systemInstructions.isBlank())
        body.put(
            "systemInstruction",
            new JSONObject()
                .put(
                    "parts",
                    new JSONArray().put(new JSONObject().put("text", systemInstructions))));
      JSONObject gen =
          new JSONObject()
              .put("maxOutputTokens", systemInstructions.isBlank() ? 4096 : 8192)
              .put("temperature", systemInstructions.isBlank() ? 0.45 : 0.20);
      if (jsonObjectMode) {
        gen.put("responseMimeType", "application/json");
        // Disable hidden thinking tokens on Gemini 2.5 Flash for 3x-5x faster page translation
        String ml = model.toLowerCase(java.util.Locale.ROOT);
        if (ml.contains("2.5-flash") && !ml.contains("pro")) {
          gen.put("thinkingConfig", new JSONObject().put("thinkingBudget", 0));
        }
      }
      body.put("generationConfig", gen);
      // Set BLOCK_NONE so Gemini doesn't unnecessarily block faithful literary/comic translations
      JSONArray safety = new JSONArray();
      for (String cat :
          new String[] {
            "HARM_CATEGORY_HARASSMENT",
            "HARM_CATEGORY_HATE_SPEECH",
            "HARM_CATEGORY_SEXUALLY_EXPLICIT",
            "HARM_CATEGORY_DANGEROUS_CONTENT",
            "HARM_CATEGORY_CIVIC_INTEGRITY"
          }) {
        safety.put(new JSONObject().put("category", cat).put("threshold", "BLOCK_NONE"));
      }
      body.put("safetySettings", safety);
    } else {
      endpoint = cfg.base() + "/chat/completions";
      JSONArray messages = new JSONArray();
      if (!systemInstructions.isBlank())
        messages.put(new JSONObject().put("role", "system").put("content", systemInstructions));
      messages.put(new JSONObject().put("role", "user").put("content", prompt));
      body.put("model", cfg.model()).put("messages", messages);
      body.put("temperature", systemInstructions.isBlank() ? 0.45 : 0.20);
      body.put("max_tokens", systemInstructions.isBlank() ? 4096 : 8192);
      if (jsonObjectMode) {
        body.put("response_format", new JSONObject().put("type", "json_object"));
      }
      if (isGroq(cfg.base())
          && cfg.model().toLowerCase(java.util.Locale.ROOT).contains("gpt-oss")) {
        body.put("reasoning_effort", "low");
      }
    }
    JSONObject result = request(cfg, endpoint, body);
    try {
      return parseResponse(cfg.gemini(), result);
    } catch (org.json.JSONException e) {
      throw new ApiException(
          HarfApp.app.t(
              RojUi.translate("صيغة رد المزوّد غير متوافقة مع واجهة النص المحددة."),
              "Provider response does not match the selected text API."));
    }
  }

  public String runVision(
      Config cfg, String jpegBase64, String prompt, String systemInstructions) throws Exception {
    ProviderConsent.require(
        cfg.gemini()
            ? "ai:gemini:https://generativelanguage.googleapis.com"
            : "ai:openai:" + cfg.base());
    JSONObject body = new JSONObject();
    String endpoint;
    if (cfg.gemini()) {
      String model = cfg.model().replaceFirst("^models/", "");
      if (!model.matches("[A-Za-z0-9._-]+"))
        throw new ApiException("Invalid Gemini model identifier.");
      endpoint = cfg.base() + "/models/" + model + ":generateContent";
      JSONArray parts =
          new JSONArray()
              .put(new JSONObject().put("text", prompt))
              .put(
                  new JSONObject()
                      .put(
                          "inlineData",
                          new JSONObject()
                              .put("mimeType", "image/jpeg")
                              .put("data", jpegBase64)));
      body.put("contents", new JSONArray().put(new JSONObject().put("role", "user").put("parts", parts)));
      if (!systemInstructions.isBlank())
        body.put(
            "systemInstruction",
            new JSONObject()
                .put("parts", new JSONArray().put(new JSONObject().put("text", systemInstructions))));
      JSONObject gen = new JSONObject().put("maxOutputTokens", 2048).put("temperature", 0.25);
      String ml = model.toLowerCase(java.util.Locale.ROOT);
      if (ml.contains("2.5-flash") && !ml.contains("pro")) {
        gen.put("thinkingConfig", new JSONObject().put("thinkingBudget", 0));
      }
      body.put("generationConfig", gen);
      JSONArray safety = new JSONArray();
      for (String cat :
          new String[] {
            "HARM_CATEGORY_HARASSMENT",
            "HARM_CATEGORY_HATE_SPEECH",
            "HARM_CATEGORY_SEXUALLY_EXPLICIT",
            "HARM_CATEGORY_DANGEROUS_CONTENT",
            "HARM_CATEGORY_CIVIC_INTEGRITY"
          }) {
        safety.put(new JSONObject().put("category", cat).put("threshold", "BLOCK_NONE"));
      }
      body.put("safetySettings", safety);
    } else {
      endpoint = cfg.base() + "/chat/completions";
      JSONArray messages = new JSONArray();
      if (!systemInstructions.isBlank())
        messages.put(new JSONObject().put("role", "system").put("content", systemInstructions));
      JSONArray content =
          new JSONArray()
              .put(new JSONObject().put("type", "text").put("text", prompt))
              .put(
                  new JSONObject()
                      .put("type", "image_url")
                      .put(
                          "image_url",
                          new JSONObject().put("url", "data:image/jpeg;base64," + jpegBase64)));
      messages.put(new JSONObject().put("role", "user").put("content", content));
      body.put("model", cfg.model())
          .put("messages", messages)
          .put("temperature", 0.25)
          .put("max_tokens", 2048);
    }
    JSONObject result = request(cfg, endpoint, body);
    return parseResponse(cfg.gemini(), result);
  }

  static String parseResponse(boolean gemini, JSONObject result) throws Exception {
    String text;
    boolean truncated = false;
    if (gemini) {
      JSONArray candidates = result.optJSONArray("candidates");
      if (candidates == null || candidates.length() == 0)
        throw new ApiException(
            HarfApp.app.t(
                RojUi.translate("رفض المزوّد إرجاع نص لهذا المقطع."),
                "Provider refused to return text for this region."));
      JSONObject candidate = candidates.getJSONObject(0);
      JSONArray parts =
          candidate.optJSONObject("content") == null
              ? null
              : candidate.getJSONObject("content").optJSONArray("parts");
      StringBuilder b = new StringBuilder();
      if (parts != null)
        for (int i = 0; i < parts.length(); i++)
          if (!parts.getJSONObject(i).optBoolean("thought"))
            b.append(parts.getJSONObject(i).optString("text", ""));
      text = b.toString();
      truncated = "MAX_TOKENS".equals(candidate.optString("finishReason"));
    } else {
      JSONArray choices = result.optJSONArray("choices");
      if (choices == null || choices.length() == 0)
        throw new ApiException("Provider returned no choices.");
      JSONObject choice = choices.getJSONObject(0);
      JSONObject message = choice.optJSONObject("message");
      text = message == null ? "" : message.optString("content", "");
      if (text == null) text = "";
      text = text.replaceAll("(?s)<think>.*?</think>", "").trim();
      truncated = "length".equals(choice.optString("finish_reason"));
    }
    if (text.isBlank())
      throw new ApiException(
          HarfApp.app.t(RojUi.translate("الرد فارغ أو لا يحتوي نصاً."), "Response contains no text."));
    if (truncated)
      text += HarfApp.app.t("\n\n[توقّف الرد عند حد الإخراج]", "\n\n[Output limit reached]");
    return text;
  }

  public List<String> models(Config cfg) throws Exception {
    ProviderConsent.require(
        cfg.gemini()
            ? "ai:gemini:https://generativelanguage.googleapis.com"
            : "ai:openai:" + cfg.base());
    List<String> out = new ArrayList<>();
    String token = "";
    int pages = 0;
    do {
      String url =
          cfg.base()
              + "/models"
              + (cfg.gemini()
                  ? "?pageSize=100"
                      + (!token.isEmpty()
                          ? "&pageToken=" + java.net.URLEncoder.encode(token, "UTF-8")
                          : "")
                  : "");
      JSONObject root = request(cfg, url, null);
      JSONArray a = root.optJSONArray(cfg.gemini() ? "models" : "data");
      if (a != null)
        for (int i = 0; i < a.length(); i++) {
          JSONObject m = a.getJSONObject(i);
          if (cfg.gemini()) {
            JSONArray methods = m.optJSONArray("supportedGenerationMethods");
            if (methods == null || !methods.toString().contains("generateContent")) continue;
          }
          String id = m.optString(cfg.gemini() ? "name" : "id", "").replaceFirst("^models/", "");
          if (!id.isEmpty()) out.add(id);
        }
      token = cfg.gemini() ? root.optString("nextPageToken", "") : "";
    } while (!token.isEmpty() && ++pages < 10);
    out.sort(
        java.util.Comparator.comparingInt(AiProfileStore::modelPriority)
            .thenComparing(String::compareToIgnoreCase));
    return out;
  }

  private JSONObject request(Config cfg, String url, JSONObject body) throws Exception {
    ProviderConsent.require(
        cfg.gemini()
            ? "ai:gemini:https://generativelanguage.googleapis.com"
            : "ai:openai:" + cfg.base());
    if (cancelled) throw new InterruptedException();
    java.net.Proxy proxy = null;
    if (HarfApp.app != null && HarfApp.app.b("v8_proxy_enabled", false)) {
      String host = HarfApp.app.s("v8_proxy_host", "").trim();
      int port = HarfApp.app.n("v8_proxy_port", 0);
      if (!host.isEmpty() && port > 0 && port <= 65535) {
        java.net.Proxy.Type pType =
            HarfApp.app.s("v8_proxy_type", "HTTP").equalsIgnoreCase("SOCKS")
                ? java.net.Proxy.Type.SOCKS
                : java.net.Proxy.Type.HTTP;
        proxy = new java.net.Proxy(pType, new java.net.InetSocketAddress(host, port));
      }
    }
    HttpsURLConnection c =
        (HttpsURLConnection) (proxy != null ? new URL(url).openConnection(proxy) : new URL(url).openConnection());
    active = c;
    NetworkPolicy.register(c, true);
    try {
      c.setConnectTimeout(12000);
      c.setReadTimeout(35000);
      c.setInstanceFollowRedirects(false);
      c.setUseCaches(false);
      // Maximum Privacy Shield: strip device/app/locale/cookie/referer telemetry
      c.setRequestProperty("User-Agent", "Mozilla/5.0");
      c.setRequestProperty("Cookie", "");
      c.setRequestProperty("Cache-Control", "no-store");
      c.setRequestProperty("Pragma", "no-cache");
      c.setRequestProperty(
          cfg.gemini() ? "x-goog-api-key" : "Authorization",
          cfg.gemini() ? cfg.key() : "Bearer " + cfg.key());
      c.setRequestProperty("Accept", "application/json");
      if (body != null) {
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        byte[] b = body.toString().getBytes(StandardCharsets.UTF_8);
        c.setFixedLengthStreamingMode(b.length);
        ProviderConsent.require(
            cfg.gemini()
                ? "ai:gemini:https://generativelanguage.googleapis.com"
                : "ai:openai:" + cfg.base());
        if (cancelled) throw new InterruptedException();
        try (var out = c.getOutputStream()) {
          out.write(b);
        }
      }
      ProviderConsent.require(
          cfg.gemini()
              ? "ai:gemini:https://generativelanguage.googleapis.com"
              : "ai:openai:" + cfg.base());
      int code = c.getResponseCode();
      if (cancelled) throw new InterruptedException();
      if (code < 200 || code >= 300) {
        String detail = readErrorDetail(c);
        String hint =
            switch (code) {
              case 401, 403 -> "API key or access denied";
              case 404 -> "Model or endpoint not found";
              case 429 -> "Quota or rate limit reached";
              case 503 -> "Model temporarily overloaded";
              default -> "Provider request failed";
            };
        throw new ApiException(
            "HTTP " + code + " · " + hint + (detail.isEmpty() ? "" : " (" + detail + ")"), code);
      }
      try (InputStream in = c.getInputStream();
          ByteArrayOutputStream out = new ByteArrayOutputStream()) {
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) != -1) {
          if (cancelled) throw new InterruptedException();
          ProviderConsent.require(
              cfg.gemini()
                  ? "ai:gemini:https://generativelanguage.googleapis.com"
                  : "ai:openai:" + cfg.base());
          if (out.size() + n > 2097152) throw new ApiException("Response exceeds 2 MB.");
          out.write(b, 0, n);
        }
        return new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
      }
    } finally {
      active = null;
      NetworkPolicy.unregister(c);
      c.disconnect();
    }
  }

  private static String readErrorDetail(HttpsURLConnection c) {
    try (InputStream err = c.getErrorStream()) {
      if (err == null) return "";
      byte[] buf = new byte[2048];
      int n = err.read(buf);
      if (n <= 0) return "";
      String raw = new String(buf, 0, n, StandardCharsets.UTF_8).trim();
      JSONObject obj = new JSONObject(raw);
      JSONObject e = obj.optJSONObject("error");
      String msg = e != null ? e.optString("message", "") : obj.optString("message", "");
      msg = msg.replaceAll("\\s+", " ").trim();
      return msg.length() > 160 ? msg.substring(0, 160) : msg;
    } catch (Exception ignored) {
      return "";
    }
  }
}
