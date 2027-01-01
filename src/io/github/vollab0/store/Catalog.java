package io.github.vollab0.store;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Finds the apps by itself: every repository of the owner whose latest release has an APK.
 * Kept in a file, to show the list at once and to ask GitHub only for what moved. One thread at a time.
 */
final class Catalog {
    static final long HOUR = 3600_000;

    /** What an APK says about itself. Android reads it on the phone, the tests have their own way. */
    interface Reader { JSONObject read(File apk, File icon) throws IOException, JSONException; }
    interface Seen { void changed(List<Item> items); }

    private final File dir, apks;
    private final Reader reader;
    private final String[] abis;
    private JSONObject repos = new JSONObject(), info = new JSONObject();
    long checked;

    Catalog(File dir, File cache, String[] abis, Reader reader) {
        this.dir = dir; this.apks = new File(cache, "apk"); this.abis = abis; this.reader = reader;
        try {
            JSONObject all = new JSONObject(new String(Files.readAllBytes(new File(dir, "catalog.json").toPath()), StandardCharsets.UTF_8));
            repos = all.getJSONObject("repos"); info = all.getJSONObject("apks"); checked = all.getLong("checked");
        } catch (IOException | JSONException e) { /* first start */ }
    }

    File apk(Item app) { apks.mkdirs(); return new File(apks, app.asset + ".apk"); }

    /**
     * @param all ask again for every app, even if its repository did not move
     * @param keepPrivate the token no longer works: keep what is known of the private repositories
     */
    List<Item> refresh(GitHub gh, boolean all, boolean keepPrivate, Seen seen) throws IOException, JSONException {
        long now = System.currentTimeMillis();
        JSONArray found = gh.list(gh.signedIn() ? "/user/repos?affiliation=owner" : "/users/" + GitHub.OWNER + "/repos?type=owner");
        Map<String, JSONObject> next = new LinkedHashMap<>();
        for (int i = 0; i < found.length(); i++) add(next, found.getJSONObject(i));
        if (gh.signedIn()) { // a token limited to some repositories may leave the public ones out
            JSONArray open = gh.list("/users/" + GitHub.OWNER + "/repos?type=owner");
            for (int i = 0; i < open.length(); i++) add(next, open.getJSONObject(i));
        }
        JSONObject fresh = new JSONObject();
        for (Map.Entry<String, JSONObject> e : next.entrySet()) {
            JSONObject repo = e.getValue(), old = repos.optJSONObject(e.getKey());
            if (old != null) { repo.put("releases", old.getJSONArray("releases")); repo.put("fetched", old.getLong("fetched")); }
            fresh.put(e.getKey(), repo);
        }
        JSONObject before = repos;
        if (keepPrivate) for (String name : names(before))
            if (before.getJSONObject(name).getBoolean("private")) fresh.put(name, before.getJSONObject(name));
        repos = fresh;
        IOException trouble = null;
        for (String name : next.keySet()) {
            JSONObject repo = fresh.getJSONObject(name), old = before.optJSONObject(name);
            if (old == null || stale(repo, old, now) || all && repo.getJSONArray("releases").length() > 0) {
                try {
                    repo.put("releases", releases(gh.list("/repos/" + name + "/releases")));
                    repo.put("fetched", now);
                } catch (GitHub.Refused e) {
                    if (!repo.has("releases")) { repo.put("releases", new JSONArray()); repo.put("fetched", 0); }
                    if (e.retry > 0) { trouble = e; break; } // no point in asking more
                    if (e.code != 404) trouble = e;
                }
            }
        }
        for (String name : next.keySet()) // after a break, the repositories not reached yet
            if (!fresh.getJSONObject(name).has("releases")) fresh.getJSONObject(name).put("releases", new JSONArray()).put("fetched", 0);
        for (Item app : latest()) {
            if (app.secret && !gh.signedIn()) continue;
            if (info.has("" + app.asset) && (app.icon == null || new File(app.icon).exists())) continue;
            try {
                File file = apk(app);
                if (!file.exists()) gh.download(app, file, done -> {});
                info.put("" + app.asset, reader.read(file, new File(dir, "icon-" + app.asset + ".png")));
                seen.changed(items());
            } catch (IOException e) { trouble = e; }
        }
        if (trouble == null) checked = now;
        save();
        if (trouble != null) throw trouble;
        return items();
    }

    /** Forgets the private repositories, when the token is removed. */
    List<Item> forgetPrivate() throws JSONException, IOException {
        for (String name : names(repos)) if (repos.getJSONObject(name).getBoolean("private")) repos.remove(name);
        save();
        return items();
    }

    private static void add(Map<String, JSONObject> to, JSONObject r) throws JSONException {
        if (r.optBoolean("fork") || !GitHub.OWNER.equalsIgnoreCase(r.getJSONObject("owner").getString("login"))) return;
        JSONObject o = new JSONObject();
        for (String k : new String[]{"name", "full_name", "html_url"}) o.put(k, r.getString(k));
        o.put("about", r.isNull("description") ? "" : r.optString("description"));
        o.put("pushed", r.isNull("pushed_at") ? "" : r.optString("pushed_at"));
        o.put("private", r.optBoolean("private"));
        to.put(r.getString("full_name"), o);
    }

    /** A new release creates a tag, which counts as a push. Its files may arrive a little after, hence the margin. */
    private static boolean stale(JSONObject repo, JSONObject old, long now) throws JSONException {
        long fetched = old.getLong("fetched");
        return !repo.getString("pushed").equals(old.getString("pushed")) || fetched < time(repo.getString("pushed")) + HOUR / 2 || now - fetched > 24 * HOUR;
    }

    private static JSONArray releases(JSONArray from) throws JSONException {
        List<JSONObject> list = new ArrayList<>();
        for (int i = 0; i < from.length(); i++) {
            JSONObject r = from.getJSONObject(i);
            if (r.optBoolean("draft") || r.optBoolean("prerelease")) continue;
            JSONArray files = new JSONArray();
            JSONArray assets = r.getJSONArray("assets");
            for (int k = 0; k < assets.length(); k++) {
                JSONObject a = assets.getJSONObject(k);
                if (!a.getString("name").toLowerCase(java.util.Locale.ROOT).endsWith(".apk") || !"uploaded".equals(a.optString("state", "uploaded"))) continue;
                String digest = a.isNull("digest") ? "" : a.optString("digest");
                files.put(new JSONObject().put("id", a.getLong("id")).put("name", a.getString("name")).put("size", a.getLong("size"))
                        .put("sha256", digest.startsWith("sha256:") ? digest.substring(7) : "")
                        .put("api", a.getString("url")).put("web", a.getString("browser_download_url")));
            }
            list.add(new JSONObject().put("tag", r.getString("tag_name")).put("date", time(r.optString("published_at")))
                    .put("body", r.isNull("body") ? "" : r.optString("body")).put("files", files));
        }
        list.sort((a, b) -> Long.compare(b.optLong("date"), a.optLong("date")));
        return new JSONArray(list.size() > 30 ? list.subList(0, 30) : list);
    }

    /** The apps to show. While a new release is not read yet, the previous one stays. */
    List<Item> items() throws JSONException {
        Map<String, Item> byPackage = new HashMap<>();
        for (String name : names(repos)) {
            JSONArray releases = repos.getJSONObject(name).getJSONArray("releases");
            for (int i = 0; i < releases.length(); i++) {
                boolean read = false;
                for (Item app : files(name, i)) {
                    if (app.pkg == null) continue;
                    read = true;
                    Item other = byPackage.get(app.pkg);
                    if (other == null || better(app, other)) byPackage.put(app.pkg, app);
                }
                if (read) break;
            }
        }
        List<Item> out = new ArrayList<>(byPackage.values());
        out.sort((a, b) -> Long.compare(b.date, a.date));
        return out;
    }

    private List<Item> latest() throws JSONException {
        List<Item> out = new ArrayList<>();
        for (String name : names(repos)) {
            JSONArray releases = repos.getJSONObject(name).getJSONArray("releases");
            for (int i = 0; i < releases.length(); i++) {
                List<Item> files = files(name, i);
                if (!files.isEmpty()) { out.addAll(files); break; }
            }
        }
        return out;
    }

    /** The same app twice: the newest, else the one made for this phone's processor. */
    private boolean better(Item a, Item b) {
        if (a.code != b.code) return a.code > b.code;
        return rank(a.file) < rank(b.file);
    }

    private int rank(String file) {
        for (int i = 0; i < abis.length; i++) if (file.contains(abis[i])) return i;
        return file.matches(".*(arm64|armeabi|x86).*") ? 1000 : 500;
    }

    private List<Item> files(String name, int release) throws JSONException {
        JSONObject repo = repos.getJSONObject(name);
        JSONArray releases = repo.getJSONArray("releases"), files = releases.getJSONObject(release).getJSONArray("files");
        List<Item> out = new ArrayList<>();
        for (int i = 0; i < files.length(); i++) {
            JSONObject f = files.getJSONObject(i);
            Item a = new Item();
            a.repo = repo.getString("name"); a.fullName = name; a.about = repo.getString("about"); a.page = repo.getString("html_url");
            a.pushed = repo.getString("pushed"); a.secret = repo.getBoolean("private");
            a.asset = f.getLong("id"); a.file = f.getString("name"); a.size = f.getLong("size"); a.sha256 = f.getString("sha256");
            a.apiUrl = f.getString("api"); a.webUrl = f.getString("web"); a.date = releases.getJSONObject(release).getLong("date");
            for (int k = release; k < releases.length(); k++) {
                JSONObject r = releases.getJSONObject(k);
                Item.Release e = new Item.Release();
                e.version = r.getString("tag").replaceFirst("^[vV](?=\\d)", ""); e.date = r.getLong("date"); e.notes = Notes.clean(r.getString("body"));
                a.releases.add(e);
            }
            JSONObject x = info.optJSONObject("" + a.asset);
            if (x != null) {
                a.pkg = x.getString("pkg"); a.label = x.getString("label"); a.name = x.getString("name"); a.cert = x.getString("cert");
                a.code = x.getLong("code"); a.minSdk = x.getInt("min"); a.icon = new File(dir, "icon-" + a.asset + ".png").getPath();
            }
            out.add(a);
        }
        return out;
    }

    private void save() throws IOException, JSONException {
        Set<String> used = new HashSet<>();
        for (Item a : latest()) used.add("" + a.asset);
        for (Item a : items()) used.add("" + a.asset);
        for (String id : names(info)) if (!used.contains(id)) { info.remove(id); new File(dir, "icon-" + id + ".png").delete(); }
        File[] old = apks.listFiles();
        if (old != null) for (File f : old) if (f.getName().endsWith(".apk") && !used.contains(f.getName().replace(".apk", ""))) f.delete();
        File part = new File(dir, "catalog.part");
        try (FileOutputStream out = new FileOutputStream(part)) {
            out.write(new JSONObject().put("repos", repos).put("apks", info).put("checked", checked).toString().getBytes(StandardCharsets.UTF_8));
        }
        Files.move(part.toPath(), new File(dir, "catalog.json").toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    private static List<String> names(JSONObject o) {
        List<String> out = new ArrayList<>();
        for (java.util.Iterator<String> i = o.keys(); i.hasNext(); ) out.add(i.next());
        return out;
    }

    static long time(String iso) { try { return Instant.parse(iso).toEpochMilli(); } catch (RuntimeException e) { return 0; } }
}
