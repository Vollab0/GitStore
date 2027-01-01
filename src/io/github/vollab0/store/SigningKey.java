package io.github.vollab0.store;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Base64;

/** The key that signs the new apps, as kept in the file of the owner: the two secrets that their release workflow needs. */
final class SigningKey {
    final String keystore, pass;
    private SigningKey(String keystore, String pass) { this.keystore = keystore; this.pass = pass; }

    /** Null if this is not such a file. */
    static SigningKey read(String file) {
        try {
            JSONObject o = new JSONObject(file);
            String k = o.getString("KEYSTORE_BASE64").replaceAll("\\s", ""), p = o.getString("KEYPASS").trim();
            byte[] b = Base64.getDecoder().decode(k);
            return b.length < 500 || b[0] != 0x30 && b[0] != (byte) 0xfe || p.isEmpty() ? null : new SigningKey(k, p); // PKCS12 or JKS
        } catch (JSONException | IllegalArgumentException e) { return null; }
    }

    @Override public String toString() {
        try { return new JSONObject().put("KEYSTORE_BASE64", keystore).put("KEYPASS", pass).toString(); } catch (JSONException e) { throw new IllegalStateException(); }
    }
}
