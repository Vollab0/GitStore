package io.github.vollab0.store;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONException;

import java.io.File;
import java.io.IOException;
import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Ties it all together: one thread asks GitHub, another installs, and the model lives on the main thread. */
final class Store {
    interface Watcher {
        void changed(boolean onlyProgress);
        void confirm(Intent ask);
    }

    @SuppressLint("StaticFieldLeak") private static Store one; // application context only
    static synchronized Store get(Context c) { return one == null ? one = new Store(c.getApplicationContext()) : one; }

    final Model model = new Model();
    final SharedPreferences prefs;
    private final Context context;
    private final Vault vault;
    private final Phone phone;
    private final Catalog catalog;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService asking = Executors.newSingleThreadExecutor(), installing = Executors.newSingleThreadExecutor();
    private final java.util.Set<String> cancelled = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.Map<String, Integer> sessions = new java.util.concurrent.ConcurrentHashMap<>();
    private Watcher watcher;
    private Intent ask; // a confirmation that waits for the app to be on screen

    private Store(Context c) {
        context = c;
        prefs = c.getSharedPreferences("store", Context.MODE_PRIVATE);
        vault = new Vault(c);
        phone = new Phone(c);
        catalog = new Catalog(c.getFilesDir(), c.getCacheDir(), Build.SUPPORTED_ABIS, phone);
        model.sdk = Build.VERSION.SDK_INT;
        model.self = c.getPackageName();
        model.signedIn = vault.has(Vault.TOKEN);
        model.canSign = signing() != null;
        model.keyRefused = prefs.getBoolean("keyRefused", false);
        model.notify = prefs.getBoolean("notify", true);
        model.checked = catalog.checked;
        Model.Installed me = phone.installed(model.self);
        if (me != null) model.version = me.name;
        try { model.items = catalog.items(); } catch (JSONException e) { Log.w("GitStore", e); }
        scan();
    }

    void watch(Watcher w) {
        watcher = w;
        if (w != null && ask != null) { Intent i = ask; ask = null; w.confirm(i); }
    }

    private void tell(boolean onlyProgress) { if (watcher != null) watcher.changed(onlyProgress); }

    void confirm(Intent i) { if (watcher != null) watcher.confirm(i); else ask = i; }

    /** Looks again at what is installed. */
    void scan() {
        model.installed.clear();
        for (Item a : model.items) {
            Model.Installed i = phone.installed(a.pkg);
            if (i != null) model.installed.put(a.pkg, i);
        }
        tell(false);
    }

    private void show(List<Item> items) { model.items = items; scan(); }

    /** @param then told on the main thread, with true if GitHub answered */
    void refresh(boolean all, Consumer<Boolean> then) {
        if (model.looking) { if (then != null) asking.execute(() -> main.post(() -> then.accept(model.trouble == null))); return; }
        model.looking = true; model.trouble = null;
        tell(false);
        asking.execute(() -> {
            String trouble = null;
            boolean refused = false;
            List<Item> items = null;
            String token = vault.read(Vault.TOKEN);
            try {
                Catalog.Seen seen = some -> main.post(() -> show(some));
                try { items = catalog.refresh(new GitHub(token), all, vault.has(Vault.TOKEN) && token == null, seen); }
                catch (GitHub.Refused e) {
                    if (e.code != 401) throw e;
                    refused = true;
                    items = catalog.refresh(new GitHub(null), all, true, seen);
                }
                refused |= vault.has(Vault.TOKEN) && token == null;
            } catch (GitHub.Refused e) {
                trouble = e.retry > 0 ? "GitHub limite les demandes. Réessaie après " + DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(e.retry)) + "." : "GitHub a répondu par une erreur (" + e.code + ").";
            } catch (IOException e) {
                Log.w("GitStore", e);
                trouble = e instanceof java.net.UnknownHostException || e instanceof java.net.ConnectException || e instanceof java.net.SocketTimeoutException ? "Pas de connexion à GitHub." : "La vérification s'est arrêtée avant la fin. Réessaie.";
            } catch (JSONException | RuntimeException e) {
                Log.w("GitStore", e);
                trouble = "Réponse de GitHub incomprise.";
            }
            if (items == null) try { items = catalog.items(); } catch (JSONException e) { Log.w("GitStore", e); }
            String t = trouble; boolean r = refused; List<Item> found = items; long when = catalog.checked;
            main.post(() -> {
                model.looking = false; model.trouble = t; model.checked = when;
                if (t == null) { model.keyRefused = r; prefs.edit().putBoolean("keyRefused", r).apply(); }
                show(found == null ? model.items : found);
                if (then != null) then.accept(t == null);
            });
        });
    }

    void install(Item app) {
        if (model.work.containsKey(app.pkg)) return;
        Model.Work w = new Model.Work();
        model.work.put(app.pkg, w);
        model.errors.remove(app.pkg);
        cancelled.remove(app.pkg);
        tell(false);
        installing.execute(() -> {
            String problem;
            try { problem = put(app, w); }
            catch (Stop e) { problem = Installer.CANCELLED; }
            catch (GitHub.Refused e) { problem = "GitHub refuse le téléchargement (" + e.code + ")."; }
            catch (IOException | JSONException | RuntimeException e) { Log.w("GitStore", e); problem = cancelled.contains(app.pkg) ? Installer.CANCELLED : "Le téléchargement ou l'installation a échoué. Réessaie."; }
            String p = problem;
            sessions.remove(app.pkg);
            main.post(() -> {
                model.work.remove(app.pkg);
                if (p != null && !p.isEmpty()) model.errors.put(app.pkg, p);
                scan();
            });
        });
    }

    private static final class Stop extends IOException {}

    private String put(Item app, Model.Work w) throws IOException, JSONException {
        if (cancelled.contains(app.pkg)) throw new Stop();
        File apk = catalog.apk(app);
        if (!apk.exists()) {
            step(w, Model.Step.DOWNLOADING, 0);
            long[] last = {0};
            new GitHub(vault.read(Vault.TOKEN)).download(app, apk, done -> {
                if (cancelled.contains(app.pkg)) throw new Stop();
                long now = System.currentTimeMillis();
                if (now - last[0] > 80) { last[0] = now; step(w, Model.Step.DOWNLOADING, (float) done / app.size); }
            });
        }
        step(w, Model.Step.INSTALLING, 1);
        org.json.JSONObject inside = phone.read(apk, null);
        if (!inside.getString("pkg").equals(app.pkg) || inside.getLong("code") != app.code) { apk.delete(); return "Le fichier ne correspond pas à l'app attendue."; }
        return Installer.run(context, app, apk, id -> {
            sessions.put(app.pkg, id);
            if (cancelled.contains(app.pkg)) Installer.cancel(context, id);
        });
    }

    private void step(Model.Work w, Model.Step step, float progress) {
        main.post(() -> { boolean same = w.step == step; w.step = step; w.progress = progress; tell(same); });
    }

    void cancel(Item app) {
        cancelled.add(app.pkg);
        Integer id = sessions.get(app.pkg);
        if (id != null) Installer.cancel(context, id);
    }

    boolean mayInstall() { return context.getPackageManager().canRequestPackageInstalls(); }

    void setNotify(boolean on) { model.notify = on; prefs.edit().putBoolean("notify", on).apply(); tell(false); }

    /** Tries the token before keeping it. Answers null if it works, else what is wrong. */
    void signIn(String token, Consumer<String> then) {
        asking.execute(() -> {
            String wrong = null;
            try {
                new GitHub(token).list("/user/repos?affiliation=owner");
                vault.write(Vault.TOKEN, token);
            } catch (GitHub.Refused e) { wrong = e.code == 401 ? "GitHub ne reconnaît pas cette clé." : "GitHub a refusé (" + e.code + ").";
            } catch (IOException e) { wrong = "Pas de connexion à GitHub.";
            } catch (Exception e) { wrong = "Impossible de garder la clé sur ce téléphone."; }
            String w = wrong;
            main.post(() -> {
                if (w == null) { model.signedIn = true; model.keyRefused = false; refresh(true, null); }
                then.accept(w);
            });
        });
    }

    interface Created { void done(String url, String wrong, boolean right); }

    private SigningKey signing() { String s = vault.read(Vault.SIGNING); return s == null ? null : SigningKey.read(s); }

    /** Keeps the signing key found in this file. False if there is none in it. */
    boolean importSigning(String file) {
        SigningKey k = SigningKey.read(file);
        if (k == null) return false;
        try { vault.write(Vault.SIGNING, k.toString()); } catch (Exception e) { Log.w("GitStore", e.getClass().getName()); return false; }
        return model.canSign = true;
    }

    void forgetSigning() { try { vault.write(Vault.SIGNING, null); } catch (Exception e) { /* only removes */ } model.canSign = false; }

    /** @param then gets null once both secrets are there, else what is wrong */
    void addSecrets(String fullName, Consumer<String> then) {
        asking.execute(() -> {
            String wrong = null;
            try {
                SigningKey k = signing();
                if (k == null) wrong = "La clé de signature est illisible. Importe-la à nouveau dans les réglages.";
                else new GitHub(vault.read(Vault.TOKEN)).addSecrets(fullName, k);
            } catch (GitHub.Refused e) {
                wrong = e.retry == 0 && (e.code == 401 || e.code == 403 || e.code == 404) ? "Ta clé GitHub n'a pas le droit d'ajouter des secrets. Donne-lui « Secrets » (Read and write) avec « All repositories », puis réessaie." : "GitHub a refusé d'ajouter les secrets (" + e.code + ").";
            } catch (IOException e) { wrong = "La connexion à GitHub a échoué.";
            } catch (Exception e) { Log.w("GitStore", e.getClass().getName()); wrong = "Les secrets n'ont pas pu être ajoutés."; }
            String w = wrong;
            main.post(() -> then.accept(w));
        });
    }

    /** @param then gets the address, or what is wrong and whether it is only a matter of rights */
    void create(String name, String about, boolean secret, Created then) {
        asking.execute(() -> {
            String url = null, wrong = null;
            boolean right = false;
            try { url = new GitHub(vault.read(Vault.TOKEN)).create(name, about, secret); }
            catch (GitHub.Refused e) {
                right = e.retry == 0 && (e.code == 401 || e.code == 403 || e.code == 404);
                wrong = e.code == 422 ? "GitHub refuse ce nom. Tu as sans doute déjà un dépôt qui s'appelle « " + name + " »."
                        : right ? "Ta clé n'a pas le droit de créer des dépôts. Sur GitHub, donne-lui « Repository creation » (Read and write) avec « All repositories », ou remplace-la dans les réglages. En attendant, tu peux finir sur GitHub :"
                        : "GitHub a refusé (" + e.code + "). Réessaie dans un moment.";
            } catch (IOException e) { wrong = "La connexion à GitHub a échoué. Vérifie sur GitHub que le dépôt n'a pas été créé avant de réessayer.";
            } catch (Exception e) { Log.w("GitStore", e); wrong = "Réponse de GitHub incomprise. Vérifie sur GitHub si le dépôt a été créé."; }
            String u = url, w = wrong; boolean r = right;
            main.post(() -> then.done(u, w, r));
        });
    }

    void signOut() {
        asking.execute(() -> {
            try {
                vault.write(Vault.TOKEN, null);
                List<Item> left = catalog.forgetPrivate();
                main.post(() -> { model.signedIn = model.keyRefused = false; prefs.edit().remove("keyRefused").apply(); show(left); });
            } catch (Exception e) { Log.w("GitStore", e); }
        });
    }

    GitHub github() { return new GitHub(vault.read(Vault.TOKEN)); }
    File cache() { return context.getCacheDir(); }
}
