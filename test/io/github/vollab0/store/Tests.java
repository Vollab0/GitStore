package io.github.vollab0.store;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Runs the catalogue against a small fake GitHub. An "APK" here is one line of text: package code name. */
public final class Tests {
    static final Map<String, byte[]> files = new TreeMap<>();
    static final List<String> asked = new ArrayList<>();
    static final Map<String, JSONObject> repos = new TreeMap<>();
    static final Map<String, JSONArray> releases = new TreeMap<>();
    static String site; static int id = 100, limit = 0; static boolean expired; static String posted; static int late; static final Map<String, JSONObject> secrets = new TreeMap<>();

    public static void main(String[] args) throws Exception {
        notes(); pictures(); states();
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0), cdn = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        site = "http://127.0.0.1:" + s.getAddress().getPort();
        String other = "http://127.0.0.1:" + cdn.getAddress().getPort();
        GitHub.api = site + "/api"; GitHub.raw = other + "/raw";
        s.createContext("/", x -> serve(x, other)); cdn.createContext("/", x -> {
            check(x.getRequestHeaders().getFirst("Authorization") == null, "the token must not leave api.github.com");
            byte[] b = files.get(x.getRequestURI().getPath());
            send(x, b == null ? 404 : 200, b == null ? new byte[0] : b);
        });
        s.start(); cdn.start();
        try { catalogue(); } finally { s.stop(0); cdn.stop(0); }
        System.out.println("All good.");
    }

    static void catalogue() throws Exception {
        Path dir = Files.createTempDirectory("files"), cache = Files.createTempDirectory("cache");
        Catalog.Reader reader = (apk, icon) -> {
            String[] p = new String(Files.readAllBytes(apk.toPath()), StandardCharsets.UTF_8).split(" ");
            if (icon != null) Files.write(icon.toPath(), new byte[]{1});
            return new JSONObject().put("pkg", p[0]).put("code", Long.parseLong(p[1])).put("name", p[2]).put("label", p[0]).put("min", 26).put("cert", "k");
        };
        String[] abis = {"arm64-v8a", "armeabi-v7a"};
        Catalog c = new Catalog(dir.toFile(), cache.toFile(), abis, reader);
        repo("Gym", false, "2026-01-01T00:00:00Z"); release("Gym", "v1.0", "2026-01-01T00:00:00Z", false, "Gym.apk", "app.gym 1 1.0");
        repo("Secret", true, "2026-01-02T00:00:00Z"); release("Secret", "v2.0", "2026-01-02T00:00:00Z", false, "S.apk", "app.secret 2 2.0");
        repo("Site", false, "2026-01-03T00:00:00Z");
        repo("Multi", false, "2026-01-04T00:00:00Z");
        release("Multi", "v3", "2026-01-04T00:00:00Z", false, "m-x86_64.apk", "app.multi 3 3", "m-arm64-v8a.apk", "app.multi 3 3 ", "extra.apk", "app.extra 1 1", "notes.txt", "no");

        List<Item> l = c.refresh(new GitHub(null), false, false, i -> {});
        check(names(l).equals("[app.extra, app.gym, app.multi]"), "without a token: public apps only, " + names(l));
        for (Item a : l) if (a.pkg.equals("app.multi")) check(a.file.contains("arm64"), "the file for this processor");

        // nothing moved: a single request
        asked.clear();
        c = new Catalog(dir.toFile(), cache.toFile(), abis, reader);
        check(c.items().size() == 3, "kept in the file");
        c.refresh(new GitHub(null), false, false, i -> {});
        check(asked.size() == 1, "one request when nothing moved: " + asked);

        // with a token, the private one comes too
        l = c.refresh(new GitHub("tok"), false, false, i -> {});
        check(names(l).contains("app.secret"), "with the token: " + names(l));

        // a new version; drafts and betas are left out
        release("Gym", "v1.1", "2026-02-01T00:00:00Z", false, "Gym.apk", "app.gym 2 1.1");
        release("Gym", "v1.2-beta", "2026-02-02T00:00:00Z", true, "Gym.apk", "app.gym 3 1.2");
        repos.get("Gym").put("pushed_at", "2026-02-02T00:00:00Z");
        l = c.refresh(new GitHub("tok"), false, false, i -> {});
        Item gym = l.stream().filter(a -> a.pkg.equals("app.gym")).findFirst().get();
        check(gym.code == 2 && gym.releases.size() == 2 && gym.releases.get(0).version.equals("1.1"), "new version " + gym.code);
        check(new File(cache.toFile(), "apk").list().length == 5, "old files are removed");

        // refused token: public apps go on, private ones stay on show
        expired = true;
        try { c.refresh(new GitHub("tok"), false, false, i -> {}); check(false, "must be refused"); } catch (GitHub.Refused e) { check(e.code == 401, "401"); }
        l = c.refresh(new GitHub(null), false, true, i -> {});
        check(names(l).contains("app.secret"), "kept while the token is refused");
        l = c.refresh(new GitHub(null), false, true, i -> {});
        check(names(l).contains("app.secret"), "and the next time");
        expired = false;
        check(!names(c.forgetPrivate()).contains("app.secret"), "forgotten with the token");

        // damaged file: refused, and the previous version stays
        release("Gym", "v1.3", "2026-03-01T00:00:00Z", false, "Gym.apk", "app.gym 4 1.3");
        files.put("/dl/" + (id - 1), "app.gym 9 9.9".getBytes());
        try { c.refresh(new GitHub(null), true, false, i -> {}); check(false, "must fail"); } catch (IOException e) { check(e.getMessage().contains("fingerprint"), e.toString()); }
        for (Item a : c.items()) if (a.pkg.equals("app.gym")) check(a.code == 2, "previous version stays");
        files.put("/dl/" + (id - 1), "app.gym 4 1.3".getBytes());
        for (Item a : c.refresh(new GitHub(null), true, false, i -> {})) if (a.pkg.equals("app.gym")) check(a.code == 4, "then the new one");

        // limit reached in the middle: nothing is lost
        limit = 2;
        try { c.refresh(new GitHub(null), true, false, i -> {}); check(false, "must be limited"); } catch (GitHub.Refused e) { check(e.retry > 0, "when to try again"); }
        limit = 0;
        check(c.items().size() == 3, "apps kept after the limit");
        check(c.refresh(new GitHub(null), false, false, i -> {}).size() == 3, "and back to normal");

        // a new repository
        try { new GitHub(null).create("x", "", true); check(false, "needs a key"); } catch (GitHub.Refused e) { check(e.code == 404, "no key"); }
        check(new GitHub("tok").create("Mon-App", "Une  app\nà « moi »", true).equals("https://github.com/Vollab0/Mon-App"), "its address");
        JSONObject made = new JSONObject(posted);
        check(made.getBoolean("private") && made.getBoolean("auto_init") && made.getString("description").equals("Une app à « moi »"), posted);
        try { new GitHub("tok").create("Taken", "", false); check(false, "already there"); } catch (GitHub.Refused e) { check(e.code == 422, "422"); }
        // its secrets, which only GitHub can open (example made with libsodium)
        byte[] once = new byte[32]; for (int i = 0; i < 32; i++) once[i] = (byte) i;
        byte[] lock = java.util.HexFormat.of().parseHex("358072d6365880d1aeea329adf9121383851ed21a28e3b75e965d0d2cd166254");
        check(GitHub.hex(Seal.seal("Clé secrète".getBytes(StandardCharsets.UTF_8), lock, once)).equals("8f40c5adb68f25624ae5b214ea767a6ec94d829d3d7b5e1ad1ba6f3e2138285fd39cbc52b32342342f3f4675d56bc5a192a8ad705a1775be2bb390cee1"), "sealed box");
        byte[] store = new byte[600]; store[0] = 0x30;
        SigningKey key = SigningKey.read("{\"KEYSTORE_BASE64\":\"" + java.util.Base64.getEncoder().encodeToString(store) + "\\n\",\"KEYPASS\":\"abc\"}");
        check(key != null && SigningKey.read(key.toString()).pass.equals("abc"), "key file");
        check(SigningKey.read("hello") == null && SigningKey.read("{}") == null && SigningKey.read("{\"KEYSTORE_BASE64\":\"aGk=\",\"KEYPASS\":\"x\"}") == null, "other files");
        late = 2;
        new GitHub("tok").addSecrets("Vollab0/Mon-App", key);
        check(secrets.keySet().toString().equals("[KEYPASS, KEYSTORE_BASE64]") && secrets.get("KEYPASS").getString("key_id").equals("42"), "both secrets: " + secrets.keySet());
        check(java.util.Base64.getDecoder().decode(secrets.get("KEYPASS").getString("encrypted_value")).length == 48 + 3, "sealed, not readable");

        check(GitHub.slug("  Mon App préférée !! ").equals("Mon-App-preferee") && GitHub.slug("Cœur/2.0").equals("Coeur-2.0") && GitHub.slug("🎉").isEmpty() && GitHub.slug("..").isEmpty(), "names: " + GitHub.slug("Cœur/2.0"));

        // real answer of GitHub
        releases.put("Gym", new JSONArray(new String(Files.readAllBytes(Path.of("test/releases.json")), StandardCharsets.UTF_8)));
        try { c.refresh(new GitHub(null), true, false, i -> {}); } catch (IOException e) { /* its files are not served here */ }
        JSONObject kept = new JSONObject(new String(Files.readAllBytes(dir.resolve("catalog.json")), StandardCharsets.UTF_8));
        JSONObject first = kept.getJSONObject("repos").getJSONObject("Vollab0/Gym").getJSONArray("releases").getJSONObject(0);
        check(first.getString("tag").equals("v0.9.4") && first.getJSONArray("files").getJSONObject(0).getString("sha256").length() == 64, "real release");
    }

    static void notes() {
        check(Notes.clean("Download **Band10.apk** below and open it.\n\n## Changes since v0.9.3\n\n- Alarms now *follow*\n- Two\n").equals("• Alarms now *follow*\n• Two"), "own notes");
        check(Notes.clean("## What's Changed\r\n* Fix **rates** by @Vollab0 in https://github.com/Vollab0/X/pull/3\r\n\r\n## New Contributors\r\n* @a made\r\n\r\n**Full Changelog**: https://x/compare/a...b").equals("• Fix rates"), "generated notes");
        check(Notes.clean("**Full Changelog**: https://x").isEmpty() && Notes.clean(null).isEmpty(), "nothing to say");
    }

    static void pictures() {
        check(Pictures.find("<p><img src=\"docs/a.png\" width=2><img alt='x' src='./docs/b.webp?raw=true'></p> ![b](https://img.shields.io/x.png) ![c](c%20d.jpg \"t\") ![s](s.svg) ![u](../x.png) ![a](docs/a.png)")
                .toString().equals("[docs/a.png, docs/b.webp, c%20d.jpg]"), "pictures of the README");
    }

    static void states() {
        Model m = new Model(); m.sdk = 36;
        Item a = new Item(); a.pkg = "p"; a.code = 5; a.cert = "A"; a.minSdk = 26; m.items.add(a);
        check(m.state(a) == Model.State.NEW, "new");
        Model.Installed i = new Model.Installed(); i.code = 4; i.cert = "A"; m.installed.put("p", i);
        check(m.state(a) == Model.State.UPDATE && m.updates().size() == 1, "update");
        i.cert = "B"; check(m.state(a) == Model.State.OTHER_KEY && m.updates().isEmpty(), "other key");
        i.code = 5; check(m.state(a) == Model.State.CURRENT, "current");
        i.code = 4; a.minSdk = 40; check(m.state(a) == Model.State.CURRENT, "no update this phone cannot run");
        m.installed.clear(); check(m.state(a) == Model.State.TOO_OLD_ANDROID, "too old");
    }

    static String names(List<Item> l) { List<String> n = new ArrayList<>(); for (Item a : l) n.add(a.pkg); java.util.Collections.sort(n); return n.toString(); }

    static void repo(String name, boolean secret, String pushed) throws Exception {
        repos.put(name, new JSONObject().put("name", name).put("full_name", "Vollab0/" + name).put("html_url", "https://github.com/Vollab0/" + name).put("description", JSONObject.NULL)
                .put("pushed_at", pushed).put("private", secret).put("fork", false).put("owner", new JSONObject().put("login", "Vollab0")));
        releases.put(name, new JSONArray());
    }

    static void release(String repo, String tag, String date, boolean beta, String... nameAndContent) throws Exception {
        JSONArray assets = new JSONArray();
        for (int i = 0; i < nameAndContent.length; i += 2) {
            byte[] b = nameAndContent[i + 1].getBytes(StandardCharsets.UTF_8);
            files.put("/dl/" + id, b);
            assets.put(new JSONObject().put("id", id).put("name", nameAndContent[i]).put("size", b.length).put("digest", "sha256:" + GitHub.hex(MessageDigest.getInstance("SHA-256").digest(b)))
                    .put("state", "uploaded").put("url", GitHub.api + "/asset/" + id).put("browser_download_url", site + "/web/" + id));
            id++;
        }
        releases.get(repo).put(new JSONObject().put("tag_name", tag).put("published_at", date).put("body", "- x").put("draft", false).put("prerelease", beta).put("assets", assets));
    }

    static void serve(HttpExchange x, String cdn) throws IOException {
        String path = x.getRequestURI().getPath(), auth = x.getRequestHeaders().getFirst("Authorization");
        boolean api = path.startsWith("/api/"), known = "Bearer tok".equals(auth) && !expired;
        if (!api) check(auth == null, "no token for github.com");
        if (api) asked.add(path);
        try {
            if (api && auth != null && !known) { send(x, 401, new byte[0]); return; }
            if (api && limit > 0 && asked.size() > 0 && limit-- == 1) {
                limit = 1;
                x.getResponseHeaders().add("x-ratelimit-remaining", "0"); x.getResponseHeaders().add("x-ratelimit-reset", "" + (Instant.now().getEpochSecond() + 60));
                send(x, 403, new byte[0]); return;
            }
            String last = path.substring(path.lastIndexOf('/') + 1);
            if (path.startsWith("/web/") || path.startsWith("/api/asset/")) {
                if (path.startsWith("/api/asset/") && !known) { send(x, 404, new byte[0]); return; }
                x.getResponseHeaders().add("Location", cdn + "/dl/" + last); send(x, 302, new byte[0]); return;
            }
            if (path.contains("/actions/secrets/")) {
                if (!known || late-- > 0) { send(x, 404, new byte[0]); return; }
                if (x.getRequestMethod().equals("PUT")) { secrets.put(last, new JSONObject(new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8))); send(x, 201, new byte[0]); }
                else send(x, 200, "{\"key_id\":\"42\",\"key\":\"NYBy1jZYgNGu6jKa35EhODhR7SGijjt16WXQ0s0WYlQ=\"}".getBytes());
                return;
            }
            if (x.getRequestMethod().equals("POST")) {
                if (!known) { send(x, 404, new byte[0]); return; }
                posted = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                String name = new JSONObject(posted).getString("name");
                send(x, name.equals("Taken") ? 422 : 201, new JSONObject().put("html_url", "https://github.com/Vollab0/" + name).toString().getBytes(StandardCharsets.UTF_8)); return;
            }
            JSONArray out = new JSONArray();
            if (path.equals("/api/user/repos") || path.equals("/api/users/Vollab0/repos")) { for (JSONObject r : repos.values()) if (!r.getBoolean("private") || path.equals("/api/user/repos")) out.put(r); }
            else out = releases.get(path.split("/")[4]);
            send(x, 200, out.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) { e.printStackTrace(); send(x, 500, new byte[0]); }
    }

    static void send(HttpExchange x, int code, byte[] b) throws IOException { x.sendResponseHeaders(code, b.length == 0 ? -1 : b.length); if (b.length > 0) x.getResponseBody().write(b); x.close(); }
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
}
