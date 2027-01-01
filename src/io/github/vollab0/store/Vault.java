package io.github.vollab0.store;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Keeps the GitHub token and the signing key of the new apps, encrypted with a key that never leaves the phone's secure hardware. */
final class Vault {
    private static final String ALIAS = "github";
    static final String TOKEN = "token", SIGNING = "signing";
    private final SharedPreferences prefs;
    Vault(Context c) { prefs = c.getSharedPreferences("vault", Context.MODE_PRIVATE); }

    boolean has(String name) { return prefs.contains(name); }

    String read(String name) {
        String kept = prefs.getString(name, null);
        if (kept == null) return null;
        try {
            byte[] all = Base64.decode(kept, Base64.NO_WRAP);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, all, 0, 12));
            return new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
        } catch (Exception e) { return null; }
    }

    void write(String name, String value) throws Exception {
        if (value == null) { prefs.edit().remove(name).apply(); return; }
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key());
        byte[] iv = c.getIV(), body = c.doFinal(value.getBytes(StandardCharsets.UTF_8)), all = new byte[12 + body.length];
        if (iv.length != 12) throw new GeneralSecurityException("IV");
        System.arraycopy(iv, 0, all, 0, 12);
        System.arraycopy(body, 0, all, 12, body.length);
        prefs.edit().putString(name, Base64.encodeToString(all, Base64.NO_WRAP)).apply();
    }

    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        SecretKey k = (SecretKey) ks.getKey(ALIAS, null);
        if (k != null) return k;
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return g.generateKey();
    }
}
