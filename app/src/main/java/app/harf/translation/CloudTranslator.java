package app.harf.translation;

import eu.kanade.tachiyomi.ui.reader.roj.RojUi;

import app.harf.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/** Only official translation APIs or a user-supplied LibreTranslate HTTPS endpoint. */
public final class CloudTranslator {
  public static final String[] PROVIDERS = {
    "mymemory", "google", "microsoft", "deepl", "libre", "yandex"
  };

  public static String name(String p) {
    return switch (p) {
      case "google" -> "Google Cloud Translation";
      case "microsoft" -> "Microsoft Translator";
      case "deepl" -> "DeepL";
      case "libre" -> "LibreTranslate";
      case "mymemory" -> "MyMemory · no API key";
      case "yandex" -> "Yandex Cloud Translate";
      default -> p;
    };
  }

  public static String keyName(String provider) throws Exception {
    return keyNameFor(provider, HarfApp.app.s("libre_base", "https://libretranslate.com"));
  }

  public static String keyNameFor(String provider, String endpoint) throws Exception {
    if (!provider.equals("libre")) return "translate_" + provider + "_key";
    String base = AiClient.validateBase(endpoint);
    byte[] digest =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(base.getBytes(StandardCharsets.UTF_8));
    return "translate_libre_"
        + android.util.Base64.encodeToString(digest, android.util.Base64.NO_WRAP);
  }

  public static List<String> translate(
      List<String> texts, String source, String target, CancelToken token) throws Exception {
    String identity = ProviderConsent.online();
    ProviderConsent.require(identity);
    try (AutoCloseable scope = ProviderConsent.bind(identity)) {
      return translateBound(texts, source, target, token);
    }
  }

  private static List<String> translateBound(
      List<String> texts, String source, String target, CancelToken token) throws Exception {
    ProviderConsent.require(ProviderConsent.online());
    HarfApp a = HarfApp.app;
    String provider = a.s("translation_provider", "google");
    if (provider.equals("mymemory")) return myMemory(texts, source, target, token);
    String key = a.secrets.get(keyName(provider));
    if (key.isBlank() && !provider.equals("libre"))
      throw new IllegalStateException(
          a.t(RojUi.translate("أضف مفتاح خدمة الترجمة أولاً."), "Add the translation provider's API key first."));
    JSONArray items = new JSONArray();
    for (String text : texts) items.put(text);
    Map<String, String> headers = new HashMap<>();
    Object body;
    String url;
    switch (provider) {
      case "yandex" -> {
        url = "https://translate.api.cloud.yandex.net/translate/v2/translate";
        headers.put("Authorization", "Api-Key " + key);
        JSONObject b =
            new JSONObject()
                .put("texts", items)
                .put("targetLanguageCode", target)
                .put("format", "PLAIN_TEXT");
        if (!source.equals("auto")) b.put("sourceLanguageCode", source);
        String folder = a.s("yandex_folder", "").trim();
        if (!folder.isEmpty()) b.put("folderId", folder);
        body = b;
      }
      case "google" -> {
        url = "https://translation.googleapis.com/language/translate/v2";
        headers.put("X-Goog-Api-Key", key);
        JSONObject b = new JSONObject().put("q", items).put("target", target).put("format", "text");
        if (!source.equals("auto")) b.put("source", source);
        body = b;
      }
      case "microsoft" -> {
        url =
            "https://api.cognitive.microsofttranslator.com/translate?api-version=3.0&to="
                + target
                + (!source.equals("auto") ? "&from=" + source : "");
        headers.put("Ocp-Apim-Subscription-Key", key);
        String region = a.s("microsoft_region", "").trim();
        if (!region.isEmpty()) headers.put("Ocp-Apim-Subscription-Region", region);
        JSONArray b = new JSONArray();
        for (String s : texts) b.put(new JSONObject().put("Text", s));
        body = b;
      }
      case "deepl" -> {
        url =
            (a.b("deepl_free", true) ? "https://api-free.deepl.com" : "https://api.deepl.com")
                + "/v2/translate";
        headers.put("Authorization", "DeepL-Auth-Key " + key);
        JSONObject b =
            new JSONObject().put("text", items).put("target_lang", target.toUpperCase(Locale.ROOT));
        if (!source.equals("auto")) b.put("source_lang", source.toUpperCase(Locale.ROOT));
        body = b;
      }
      case "libre" -> {
        url = AiClient.validateBase(a.s("libre_base", "https://libretranslate.com")) + "/translate";
        JSONObject b =
            new JSONObject()
                .put("q", items)
                .put("source", source)
                .put("target", target)
                .put("format", "text");
        if (!key.isEmpty()) b.put("api_key", key);
        body = b;
      }
      default -> throw new IllegalArgumentException("Unknown translation provider");
    }
    String raw = request(url, body.toString(), headers, token);
    return parseResponse(provider, raw, texts.size());
  }

  public static List<String> parseResponse(String provider, String raw, int expected)
      throws Exception {
    List<String> out = new ArrayList<>();
    switch (provider) {
      case "google" -> {
        JSONArray a1 = new JSONObject(raw).getJSONObject("data").getJSONArray("translations");
        for (int i = 0; i < a1.length(); i++)
          out.add(
              android.text.Html.fromHtml(
                      a1.getJSONObject(i).getString("translatedText"),
                      android.text.Html.FROM_HTML_MODE_LEGACY)
                  .toString());
      }
      case "microsoft" -> {
        JSONArray a1 = new JSONArray(raw);
        for (int i = 0; i < a1.length(); i++)
          out.add(
              a1.getJSONObject(i).getJSONArray("translations").getJSONObject(0).getString("text"));
      }
      case "deepl", "yandex" -> {
        JSONArray a1 = new JSONObject(raw).getJSONArray("translations");
        for (int i = 0; i < a1.length(); i++) out.add(a1.getJSONObject(i).getString("text"));
      }
      case "libre" -> {
        Object result = new JSONObject(raw).get("translatedText");
        if (result instanceof JSONArray a1) {
          for (int i = 0; i < a1.length(); i++) out.add(a1.getString(i));
        } else if (expected == 1) out.add(String.valueOf(result));
      }
    }
    if (out.size() != expected || out.stream().anyMatch(v -> v.trim().isEmpty()))
      throw new IOException("Translation response is incomplete or incompatible.");
    return out;
  }

  private static List<String> myMemory(
      List<String> texts, String source, String target, CancelToken token) throws Exception {
    if (source.equals("auto"))
      throw new IllegalArgumentException(
          HarfApp.app.t(
              RojUi.translate("MyMemory يحتاج لغة مصدر محددة؛ اختر الإنجليزية مثلاً."),
              "MyMemory needs an explicit source language, such as English."));
    List<List<String>> chunks = new ArrayList<>();
    int requests = 0;
    for (String text : texts) {
      List<String> parts = Utf8Chunks.split(text, 480);
      chunks.add(parts);
      requests += parts.size();
    }
    if (requests > 40)
      throw new IOException(
          "MyMemory: too much text for one request session; select a smaller area.");
    List<String> out = new ArrayList<>();
    for (List<String> parts : chunks) {
      StringBuilder translated = new StringBuilder();
      for (String part : parts) {
        token.check();
        if (part.isBlank()) {
          translated.append(part);
          continue;
        }
        String url =
            "https://api.mymemory.translated.net/get?q="
                + URLEncoder.encode(part.strip(), "UTF-8")
                + "&langpair="
                + URLEncoder.encode(source + "|" + target, "UTF-8");
        String value = parseMyMemory(request(url, null, Map.of(), token));
        if (translated.length() > 0) translated.append(part.startsWith("\n") ? "\n" : " ");
        translated.append(value);
      }
      out.add(translated.toString());
    }
    return out;
  }

  public static String parseMyMemory(String raw) throws Exception {
    JSONObject response = new JSONObject(raw);
    if (response.optInt("responseStatus", 0) != 200 || response.optBoolean("quotaFinished", false))
      throw new IOException(
          "MyMemory: quota exceeded, unsupported language or service unavailable. No automatic"
              + " provider fallback.");
    String value = response.getJSONObject("responseData").getString("translatedText");
    if (value.isBlank()) throw new IOException("MyMemory returned an empty translation");
    return value;
  }

  public static String request(
      String url, String json, Map<String, String> headers, CancelToken token) throws Exception {
    ProviderConsent.require(ProviderConsent.online());
    token.check();
    HttpsURLConnection c = (HttpsURLConnection) new URL(url).openConnection();
    NetworkPolicy.register(c, true);
    AutoCloseable cancellation = token.onCancel(c::disconnect);
    try {
      c.setConnectTimeout(20000);
      c.setReadTimeout(60000);
      c.setInstanceFollowRedirects(false);
      c.setRequestMethod(json == null ? "GET" : "POST");
      c.setUseCaches(false);
      c.setRequestProperty("User-Agent", "ROJ-Lens");
      c.setRequestProperty("Cookie", "");
      c.setDoOutput(json != null);
      c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
      c.setRequestProperty("Accept", "application/json");
      for (var h : headers.entrySet()) c.setRequestProperty(h.getKey(), h.getValue());
      byte[] bytes = json == null ? new byte[0] : json.getBytes(StandardCharsets.UTF_8);
      if (bytes.length > 150000) throw new IOException("Translation request is too large");
      if (json != null) c.setFixedLengthStreamingMode(bytes.length);
      token.check();
      ProviderConsent.require(ProviderConsent.online());
      if (json != null)
        try (OutputStream out = c.getOutputStream()) {
          out.write(bytes);
        }
      token.check();
      ProviderConsent.require(ProviderConsent.online());
      int code = c.getResponseCode();
      if (code < 200 || code >= 300)
        throw new IOException(
            "HTTP "
                + code
                + " · "
                + switch (code) {
                  case 401, 403 -> "Key or access denied";
                  case 429 -> "Quota or rate limit";
                  case 400, 404 -> "Check provider, language and endpoint";
                  default -> "Translation provider request failed";
                });
      try (InputStream in = c.getInputStream();
          ByteArrayOutputStream out = new ByteArrayOutputStream()) {
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) != -1) {
          token.check();
          ProviderConsent.require(ProviderConsent.online());
          if (out.size() + n > 2097152) throw new IOException("Response too large");
          out.write(b, 0, n);
        }
        return out.toString("UTF-8");
      }
    } finally {
      cancellation.close();
      NetworkPolicy.unregister(c);
      c.disconnect();
    }
  }
}
