package app.harf;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;

public final class HistoryStore extends SQLiteOpenHelper {
  public record Entry(long id, String text, long time, boolean star) {}

  private final SecureBox box;

  public HistoryStore(Context c, SecureBox box) {
    super(c, "history.db", null, 1);
    this.box = box;
  }

  @Override
  public void onCreate(SQLiteDatabase db) {
    db.execSQL(
        "CREATE TABLE clips (id INTEGER PRIMARY KEY AUTOINCREMENT, body TEXT NOT NULL, created"
            + " INTEGER NOT NULL, star INTEGER NOT NULL DEFAULT 0)");
  }

  @Override
  public void onUpgrade(SQLiteDatabase db, int old, int next) {
    throw new IllegalStateException("Unsupported database migration");
  }

  public synchronized void save(String text) throws Exception {
    if (text.isBlank()) return;
    ContentValues v = new ContentValues();
    v.put("body", box.encrypt(text));
    v.put("created", System.currentTimeMillis());
    getWritableDatabase().insertOrThrow("clips", null, v);
    prune();
  }

  public synchronized void prune() {
    int days = HarfApp.app.n("retention", 30);
    SQLiteDatabase d = getWritableDatabase();
    if (days > 0)
      d.delete(
          "clips",
          "star=0 AND created<?",
          new String[] {Long.toString(System.currentTimeMillis() - days * 86400000L)});
    d.execSQL(
        "DELETE FROM clips WHERE star=0 AND id NOT IN (SELECT id FROM clips WHERE star=0 ORDER BY"
            + " id DESC LIMIT 100)");
  }

  public synchronized List<Entry> list(String query, boolean starred) throws Exception {
    prune();
    List<Entry> result = new ArrayList<>();
    try (Cursor c =
        getReadableDatabase()
            .rawQuery("SELECT id,body,created,star FROM clips ORDER BY star DESC,id DESC", null)) {
      while (c.moveToNext()) {
        String text = box.decrypt(c.getString(1));
        if ((!starred || c.getInt(3) == 1)
            && text.toLowerCase(java.util.Locale.ROOT)
                .contains(query.toLowerCase(java.util.Locale.ROOT)))
          result.add(new Entry(c.getLong(0), text, c.getLong(2), c.getInt(3) == 1));
      }
    }
    return result;
  }

  public synchronized void star(long id, boolean yes) {
    ContentValues v = new ContentValues();
    v.put("star", yes ? 1 : 0);
    getWritableDatabase().update("clips", v, "id=?", new String[] {Long.toString(id)});
  }

  public synchronized void delete(long id) {
    getWritableDatabase().delete("clips", "id=?", new String[] {Long.toString(id)});
  }

  public synchronized void clear() {
    getWritableDatabase().delete("clips", null, null);
  }
}
