package app.harf;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

public final class ToolStore {
  public record Tool(String name, String prompt) {}

  private static final String[][] DEFAULTS = {
    {
      "ترجمة إلى العربية · Arabic",
      "Translate the following text into clear Arabic. Preserve formatting, names and meaning."
          + " Return only the translation.\n\n"
          + "{{text}}"
    },
    {
      "Translate to English",
      "Translate the following text into natural English. Preserve formatting and meaning. Return"
          + " only the translation.\n\n"
          + "{{text}}"
    },
    {
      "تصحيح · Proofread",
      "Correct spelling, grammar and punctuation in the original language. Preserve meaning and"
          + " tone. Return only corrected text.\n\n"
          + "{{text}}"
    },
    {
      "تلخيص · Summarize",
      "Summarize the key points concisely in the same language as the text. Do not add facts.\n\n"
          + "{{text}}"
    },
    {
      "إعادة صياغة · Rewrite",
      "Rewrite this text clearly and professionally in its original language, preserving all facts."
          + " Return only the revised text.\n\n"
          + "{{text}}"
    },
    {
      "مهام · Action items",
      "Extract actionable tasks from the text in the same language. Include deadlines only if"
          + " stated. Do not invent tasks.\n\n"
          + "{{text}}"
    }
  };

  public static List<Tool> list() {
    List<Tool> out = new ArrayList<>();
    String raw = HarfApp.app.s("tools", "");
    if (raw.isEmpty()) {
      for (String[] a : DEFAULTS) out.add(new Tool(a[0], a[1]));
      return out;
    }
    try {
      JSONArray a = new JSONArray(raw);
      for (int i = 0; i < a.length(); i++) {
        JSONObject o = a.getJSONObject(i);
        out.add(new Tool(o.getString("name"), o.getString("prompt")));
      }
    } catch (Exception e) {
      for (String[] a : DEFAULTS) out.add(new Tool(a[0], a[1]));
    }
    return out;
  }

  public static void save(List<Tool> tools) {
    JSONArray a = new JSONArray();
    try {
      for (Tool t : tools) a.put(new JSONObject().put("name", t.name()).put("prompt", t.prompt()));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
    HarfApp.app.prefs.edit().putString("tools", a.toString()).apply();
  }
}
