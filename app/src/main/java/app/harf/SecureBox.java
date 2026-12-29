package app.harf;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Hardware-backed where available; neither keys nor plaintext enter backups. */
public final class SecureBox {
  private final SharedPreferences prefs;
  private static final String ALIAS = "harf.private.v1";

  public SecureBox(Context c) {
    prefs = c.getSharedPreferences("vault", Context.MODE_PRIVATE);
  }

  private synchronized SecretKey key() throws Exception {
    KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
    ks.load(null);
    if (!ks.containsAlias(ALIAS)) {
      KeyGenerator kg =
          KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
      kg.init(
          new KeyGenParameterSpec.Builder(
                  ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
              .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
              .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
              .setRandomizedEncryptionRequired(true)
              .build());
      kg.generateKey();
    }
    return (SecretKey) ks.getKey(ALIAS, null);
  }

  public String encrypt(String text) throws Exception {
    Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
    c.init(Cipher.ENCRYPT_MODE, key());
    return Base64.encodeToString(c.getIV(), Base64.NO_WRAP)
        + ":"
        + Base64.encodeToString(c.doFinal(text.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
  }

  public String decrypt(String data) throws Exception {
    String[] p = data.split(":", 2);
    if (p.length != 2) throw new IllegalArgumentException("Invalid encrypted data");
    Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
    c.init(
        Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(p[0], Base64.NO_WRAP)));
    return new String(c.doFinal(Base64.decode(p[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
  }

  public void put(String name, String value) throws Exception {
    boolean saved =
        value.isEmpty()
            ? prefs.edit().remove(name).commit()
            : prefs.edit().putString(name, encrypt(value)).commit();
    if (!saved) throw new java.io.IOException("Secure preference write failed");
  }

  public String get(String name) throws Exception {
    String s = prefs.getString(name, null);
    return s == null ? "" : decrypt(s);
  }
}
