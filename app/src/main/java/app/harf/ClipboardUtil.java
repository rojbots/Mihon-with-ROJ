package app.harf;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.PersistableBundle;

final class ClipboardUtil {
  private ClipboardUtil() {}

  static void copy(Context context, String text) {
    tryCopy(context, text);
  }

  static boolean tryCopy(Context context, String text) {
    try {
      ClipData clip = ClipData.newPlainText("Harf", text);
      if (HarfApp.app.b("sensitive_clipboard", false)) {
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
        clip.getDescription().setExtras(extras);
      }
      context.getSystemService(ClipboardManager.class).setPrimaryClip(clip);
      return true;
    } catch (RuntimeException error) {
      android.widget.Toast.makeText(
              context,
              HarfApp.app.t(
                  "تعذر وضع النص في الحافظة؛ افتحه في المحرر وصدّره كملف إذا كان كبيراً.",
                  "Clipboard unavailable; use the editor and export a file for large text."),
              android.widget.Toast.LENGTH_LONG)
          .show();
      return false;
    }
  }
}
