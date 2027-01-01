package io.github.vollab0.store;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** The few things asked to GitHub. The token is only ever sent to api.github.com. */
final class GitHub {
    static final String OWNER = "Vollab0";
    static String api = "https://api.github.com", raw = "https://raw.githubusercontent.com"; // changed by the tests only
    static final String JSON = "application/vnd.github+json", RAW = "application/vnd.github.raw+json", BYTES = "application/octet-stream";

    interface Progress { void at(long done) throws IOException; }

    static final class Refused extends IOException {
        final int code; final long retry; // retry: when the hourly limit is lifted, 0 if this is not about it
        Refused(int code, long retry) { super("HTTP " + code); this.code = code; this.retry = retry; }
    }

    private final String token;
    GitHub(String token) { this.token = token == null || token.isEmpty() ? null : token; }
    boolean signedIn() { return token != null; }

    /** All the pages of a list. */
    JSONArray list(String path) throws IOException, JSONException {
        JSONArray all = new JSONArray();
        for (int page = 1; page <= 10; page++) {
            JSONArray some = new JSONArray(new String(get(api + path + (path.contains("?") ? "&" : "?") + "per_page=100&page=" + page, JSON), StandardCharsets.UTF_8));
            for (int i = 0; i < some.length(); i++) all.put(some.get(i));
            if (some.length() < 100) break;
        }
        return all;
    }

    /** A repository name made from what was typed: GitHub takes neither spaces nor accents. */
    static String slug(String typed) {
        String s = java.text.Normalizer.normalize(typed.trim(), java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+", "").replace("œ", "oe").replace("Œ", "Oe");
        s = s.replaceAll("[^A-Za-z0-9._-]+", "-").replaceAll("-{2,}", "-").replaceAll("^[-.]+|-+$", "");
        return s.length() > 100 ? s.substring(0, 100) : s;
    }

    /** Creates a repository with a README, so that it can be cloned at once. Answers its address. */
    String create(String name, String about, boolean secret) throws IOException, JSONException {
        byte[] body = new org.json.JSONObject().put("name", name).put("description", about.trim().replaceAll("\\s+", " ")).put("private", secret).put("auto_init", true)
                .toString().getBytes(StandardCharsets.UTF_8);
        HttpURLConnection c = open(api + "/user/repos", JSON, "POST", body);
        return new org.json.JSONObject(new String(read(c), StandardCharsets.UTF_8)).getString("html_url");
    }

    /** Gives a repository the two secrets its releases are signed with. GitHub never shows them again. */
    void addSecrets(String fullName, SigningKey key) throws IOException, JSONException {
        String at = api + "/repos/" + fullName + "/actions/secrets/";
        org.json.JSONObject lock = null;
        for (int i = 0; lock == null; i++) {
            try { lock = new org.json.JSONObject(new String(get(at + "public-key", JSON), StandardCharsets.UTF_8)); }
            catch (Refused e) { // a repository that was just created may take a moment to be known everywhere
                if (e.code != 404 || i == 3) throw e;
                try { Thread.sleep(700L << i); } catch (InterruptedException x) { throw new IOException(x); }
            }
        }
        byte[] to = java.util.Base64.getDecoder().decode(lock.getString("key"));
        String[][] all = {{"KEYSTORE_BASE64", key.keystore}, {"KEYPASS", key.pass}};
        for (String[] s : all) {
            String sealed = java.util.Base64.getEncoder().encodeToString(Seal.seal(s[1].getBytes(StandardCharsets.UTF_8), to));
            byte[] body = new org.json.JSONObject().put("encrypted_value", sealed).put("key_id", lock.getString("key_id")).toString().getBytes(StandardCharsets.UTF_8);
            open(at + s[0], JSON, "PUT", body).disconnect();
        }
    }

    byte[] get(String url, String accept) throws IOException { return read(open(url, accept, "GET", null)); }

    private static byte[] read(HttpURLConnection c) throws IOException {
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            for (int n; (n = in.read(b)) > 0; ) {
                out.write(b, 0, n);
                if (out.size() > 20_000_000) throw new IOException("Too big");
            }
            return out.toByteArray();
        } finally { c.disconnect(); }
    }

    /** Downloads next to the target and only moves it there once its size and fingerprint are right. */
    void download(Item app, File to, Progress progress) throws IOException {
        File part = File.createTempFile("dl-", ".part", to.getParentFile());
        HttpURLConnection c = open(app.secret ? app.apiUrl : app.webUrl, BYTES, "GET", null);
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            long done = 0;
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(part)) {
                byte[] b = new byte[65536];
                for (int n; (n = in.read(b)) > 0; ) {
                    out.write(b, 0, n); sha.update(b, 0, n); done += n;
                    progress.at(done);
                }
            }
            if (done != app.size) throw new IOException("Incomplete file");
            if (!app.sha256.isEmpty() && !app.sha256.equalsIgnoreCase(hex(sha.digest()))) throw new IOException("Wrong fingerprint");
            if (!part.renameTo(to)) throw new IOException("Cannot write " + to);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        } finally { c.disconnect(); part.delete(); }
    }

    private HttpURLConnection open(String url, String accept, String method, byte[] body) throws IOException {
        for (int hop = 0; hop < 6; hop++) {
            URL u = new URL(url);
            HttpURLConnection c = (HttpURLConnection) u.openConnection();
            c.setInstanceFollowRedirects(false); // followed here, to keep the token away from the next server
            c.setConnectTimeout(15000); c.setReadTimeout(30000); c.setUseCaches(false);
            c.setRequestProperty("User-Agent", "GitStore");
            c.setRequestProperty("Accept", accept);
            if (url.startsWith(api + "/")) {
                c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
                if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
            }
            if (body != null) {
                c.setDoOutput(true); c.setRequestMethod(method); c.setRequestProperty("Content-Type", "application/json");
                c.setFixedLengthStreamingMode(body.length);
                try (OutputStream out = c.getOutputStream()) { out.write(body); }
            }
            int code = c.getResponseCode();
            if (code == 200 || (code == 201 || code == 204) && body != null) return c;
            String next = c.getHeaderField("Location");
            long retry = 0;
            if (code == 403 || code == 429) {
                if ("0".equals(c.getHeaderField("x-ratelimit-remaining"))) retry = number(c.getHeaderField("x-ratelimit-reset")) * 1000;
                else if (c.getHeaderField("retry-after") != null) retry = System.currentTimeMillis() + number(c.getHeaderField("retry-after")) * 1000;
            }
            c.disconnect();
            if (body != null || code < 300 || code >= 400 || next == null) throw new Refused(code, retry);
            url = new URL(u, next).toString();
            if (u.getProtocol().equals("https") && !url.startsWith("https:")) throw new IOException("Unsafe redirect");
        }
        throw new IOException("Too many redirects");
    }

    private static long number(String s) { try { return Long.parseLong(s.trim()); } catch (RuntimeException e) { return 0; } }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x));
        return s.toString();
    }
}
