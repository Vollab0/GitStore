package io.github.vollab0.store;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One window: the list, and a page that slides over it. */
public final class MainActivity extends Activity implements Screens.Host, Store.Watcher {
    private static final ExecutorService painter = Executors.newSingleThreadExecutor();
    private Store store;
    private Screens homeScreens, pageScreens;
    private FrameLayout root;
    private ScrollView home, page;
    private Pull pull;
    private ImageView picture, thumb; // a screenshot in full, and the small one it comes from
    private int tab, drawnTab;
    private String openApp;      // package of the app on show
    private String form;         // "settings" or "create", when one of them is on show
    private boolean allNotes, fresh; // fresh: just started, the list makes its entrance
    private volatile int visits;
    private List<Bitmap> pictures;
    private Object onBack;       // OnBackInvokedCallback, from Android 13
    private BroadcastReceiver packages;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        store = Store.get(this);
        homeScreens = new Screens(this, store.model, this);
        pageScreens = new Screens(this, store.model, this);
        getWindow().setDecorFitsSystemWindows(false);
        root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.bg));
        home = scroll();
        pull = new Pull(this, home, this::refresh);
        root.addView(pull);
        setContentView(root);
        if (saved != null) {
            tab = saved.getInt("tab"); openApp = saved.getString("app"); form = saved.getString("form"); allNotes = saved.getBoolean("notes");
        }
        drawnTab = tab;
        fresh = saved == null;
        draw();
        if (openApp != null && find(openApp) == null) openApp = null;
        if (openApp != null || form != null) { show(null, false); if (openApp != null) loadPictures(find(openApp)); }

        packages = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { store.scan(); } };
        IntentFilter f = new IntentFilter();
        for (String a : new String[]{Intent.ACTION_PACKAGE_ADDED, Intent.ACTION_PACKAGE_REMOVED, Intent.ACTION_PACKAGE_REPLACED}) f.addAction(a);
        f.addDataScheme("package");
        registerReceiver(packages, f);
        CheckJob.plan(this);
        Installer.clean(this);
        if (saved == null && Build.VERSION.SDK_INT >= 33 && !store.prefs.getBoolean("asked", false)) {
            store.prefs.edit().putBoolean("asked", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putInt("tab", tab); b.putString("app", openApp); b.putString("form", form); b.putBoolean("notes", allNotes);
    }

    @Override protected void onDestroy() { unregisterReceiver(packages); super.onDestroy(); }

    @Override protected void onResume() {
        super.onResume();
        CheckJob.clear(this);
        store.scan();
        store.watch(this);
        draw();
        pull.busy(store.model.looking);
        resumeWanted();
        if (System.currentTimeMillis() - store.model.checked > Catalog.HOUR / 4) store.refresh(false, null);
    }

    @Override protected void onPause() { store.watch(null); super.onPause(); }

    // Drawing

    private ScrollView scroll() {
        ScrollView s = new ScrollView(this);
        s.setFillViewport(true); s.setClipToPadding(false); s.setVerticalScrollBarEnabled(false);
        s.setBackgroundColor(getColor(R.color.bg));
        s.setOnApplyWindowInsetsListener((v, in) -> {
            android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(i.left, i.top, i.right, i.bottom);
            return in;
        });
        return s;
    }

    private void draw() {
        homeScreens.forget();
        Motion.swap(home, (ViewGroup) homeScreens.home(tab), Integer.signum(tab - drawnTab), fresh);
        drawnTab = tab;
        if (page == null || form != null) return; // something may be being typed
        Item a = find(openApp);
        if (a == null) { back(); return; }
        pageScreens.forget();
        // the pictures keep their place when the page is drawn again
        View old = page.findViewWithTag("pictures");
        int x = old == null ? 0 : old.getScrollX();
        Motion.swap(page, (ViewGroup) pageScreens.app(a, pictures, allNotes), 0, false);
        View now = page.findViewWithTag("pictures");
        if (now != null && x > 0) now.post(() -> now.scrollTo(x, 0));
    }

    private Item find(String pkg) {
        for (Item a : store.model.items) if (a.pkg.equals(pkg)) return a;
        return null;
    }

    /** @param card what was touched, if the page opens out of it */
    private void show(View card, boolean moving) {
        if (page != null) root.removeView(page);
        page = scroll();
        page.setClickable(true);
        pageScreens.forget();
        page.addView(form != null ? form.equals("create") ? pageScreens.create() : pageScreens.settings() : pageScreens.app(find(openApp), pictures, allNotes), new FrameLayout.LayoutParams(-1, -2));
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));
        page.requestApplyInsets();
        home.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if (card != null && Motion.on()) Motion.unfold(page, place(card), 26 * getResources().getDisplayMetrics().density, true, null);
        else if (moving) {
            page.setTranslationX(root.getWidth() / 4f); page.setAlpha(0);
            page.animate().translationX(0).alpha(1).setDuration(220).setInterpolator(new DecelerateInterpolator(2));
        }
        holdBack(true);
    }

    /** Left, top, right, bottom of a view inside the window, without the shrinking under the finger. */
    private float[] place(View v) {
        int[] a = new int[2], b = new int[2];
        v.getLocationInWindow(a); root.getLocationInWindow(b);
        float x = a[0] - b[0] - (1 - v.getScaleX()) * v.getWidth() / 2, y = a[1] - b[1] - (1 - v.getScaleY()) * v.getHeight() / 2;
        return new float[]{x, y, x + v.getWidth(), y + v.getHeight()};
    }

    @Override public void back() {
        if (picture != null) { closePicture(); return; }
        if (page == null) return;
        ScrollView gone = page;
        View card = openApp != null ? home.findViewWithTag("app:" + openApp) : "create".equals(form) ? home.findViewWithTag("new") : null;
        gone.setOnTouchListener((v, e) -> true); // no more taps while it leaves
        page = null; openApp = null; form = null; pictures = null; allNotes = false;
        pageScreens.forget();
        android.view.inputmethod.InputMethodManager ime = getSystemService(android.view.inputmethod.InputMethodManager.class);
        ime.hideSoftInputFromWindow(root.getWindowToken(), 0);
        home.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        float[] to = card == null ? null : place(card);
        if (to != null && Motion.on() && to[3] > 0 && to[1] < root.getHeight()) Motion.unfold(gone, to, 26 * getResources().getDisplayMetrics().density, false, () -> root.removeView(gone));
        else gone.animate().translationX(root.getWidth() / 4f).alpha(0).setDuration(160).withEndAction(() -> root.removeView(gone));
        holdBack(false);
    }

    private void holdBack(boolean hold) {
        if (Build.VERSION.SDK_INT < 33) return;
        if (onBack == null) onBack = (OnBackInvokedCallback) this::back;
        getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((OnBackInvokedCallback) onBack);
        if (hold) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, (OnBackInvokedCallback) onBack);
    }

    @Override public void onBackPressed() { if (page != null) back(); else super.onBackPressed(); } // Android 12

    // From the store

    @Override public void changed(boolean onlyProgress) {
        if (onlyProgress) { homeScreens.tick(); pageScreens.tick(); return; }
        draw();
        pull.busy(store.model.looking);
    }

    @Override public void confirm(Intent ask) {
        try { startActivity(ask); } catch (RuntimeException e) { Log.w("GitStore", e); say("Android n'a pas pu afficher la confirmation."); }
    }

    // From the pages

    @Override public void refresh() { store.refresh(true, null); }
    @Override public void tab(int t) { tab = t; draw(); }

    @Override public void settings() { if (page != null) return; form = "settings"; show(null, true); }

    @Override public void open(Item a, View card) {
        if (page != null) return;
        openApp = a.pkg; allNotes = false;
        int known = Pictures.known(a, store.cache());
        pictures = known < 0 ? null : places(known);
        show(card, true);
        loadPictures(a);
    }

    @Override public void history(Item a) { allNotes = true; draw(); }

    private static List<Bitmap> places(int n) { return new ArrayList<>(java.util.Collections.nCopies(n, (Bitmap) null)); }

    /** One at a time, each shown as soon as it is there. */
    private void loadPictures(Item a) {
        int visit = ++visits; // leaving the page, or opening another, makes what follows useless
        painter.execute(() -> {
            try {
                List<String> paths = Pictures.list(store.github(), a, store.cache());
                runOnUiThread(() -> { if (here(visit) && (pictures == null || pictures.size() != paths.size())) { pictures = places(paths.size()); draw(); } });
                for (int i = 0; i < paths.size() && visit == visits; i++) {
                    File f = Pictures.one(store.github(), a, store.cache(), i, paths.get(i));
                    Bitmap b = f == null ? null : read(f);
                    int n = i;
                    if (b != null) runOnUiThread(() -> { if (here(visit)) { pictures.set(n, b); pageScreens.fill(n, b); } });
                }
            } catch (Exception e) { Log.w("GitStore", e); } // the page does without
            runOnUiThread(() -> {
                if (!here(visit)) return;
                if (pictures == null) pictures = places(0);
                if (pictures.removeIf(b -> b == null) || pictures.isEmpty()) draw(); // places left empty
            });
        });
    }

    private boolean here(int visit) { return visit == visits && openApp != null && page != null && !isDestroyed(); }

    private static Bitmap read(File f) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        o.inSampleSize = 1;
        while (o.outWidth / o.inSampleSize > 1600 || o.outHeight / o.inSampleSize > 3200) o.inSampleSize *= 2;
        o.inJustDecodeBounds = false;
        return BitmapFactory.decodeFile(f.getPath(), o);
    }

    @Override public void picture(ImageView from, Bitmap b) {
        if (picture != null) return;
        ImageView v = new ImageView(this);
        android.graphics.Insets bars = root.getRootWindowInsets().getInsets(WindowInsets.Type.systemBars());
        v.setImageBitmap(b); v.setPadding(0, bars.top, 0, bars.bottom);
        v.setBackgroundColor(0xff000000);
        v.setContentDescription("Fermer l'image");
        v.setOnClickListener(x -> back());
        picture = v; thumb = from;
        root.addView(v, new FrameLayout.LayoutParams(-1, -1));
        zoom(v, from, true, null);
    }

    private void closePicture() {
        ImageView v = picture;
        v.setOnClickListener(null);
        picture = null;
        zoom(v, thumb != null && thumb.isAttachedToWindow() ? thumb : null, false, () -> root.removeView(v));
        thumb = null;
    }

    /** Between the small picture and the whole screen. */
    private void zoom(ImageView v, View small, boolean open, Runnable then) {
        float[] at = small == null ? null : place(small);
        float k = at == null ? .9f : Math.max((at[2] - at[0]) / root.getWidth(), .2f);
        float x = at == null ? 0 : (at[0] + at[2]) / 2 - root.getWidth() / 2f, y = at == null ? 0 : (at[1] + at[3]) / 2 - root.getHeight() / 2f;
        if (open) { v.setScaleX(k); v.setScaleY(k); v.setTranslationX(x); v.setTranslationY(y); v.setAlpha(0); }
        v.animate().scaleX(open ? 1 : k).scaleY(open ? 1 : k).translationX(open ? 0 : x).translationY(open ? 0 : y).alpha(open ? 1 : 0)
                .setDuration(open ? 300 : 220).setInterpolator(Motion.SOFT).withEndAction(then);
    }

    @Override public void install(Item a) { start(List.of(a)); }
    @Override public void updateAll() { start(store.model.updates()); }

    private void start(List<Item> apps) {
        if (store.mayInstall()) { for (Item a : apps) store.install(a); return; }
        // Android may close the app when this is allowed: what was wanted is kept to go on afterwards
        StringBuilder wanted = new StringBuilder();
        for (Item a : apps) wanted.append(a.pkg).append(' ');
        store.prefs.edit().putString("wanted", wanted.toString()).putLong("wantedAt", System.currentTimeMillis()).apply();
        say("Autorise GitStore à installer des apps, puis reviens ici.");
        go(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
    }

    private void resumeWanted() {
        String wanted = store.prefs.getString("wanted", "");
        if (wanted.isEmpty()) return;
        boolean recent = System.currentTimeMillis() - store.prefs.getLong("wantedAt", 0) < Catalog.HOUR / 6;
        store.prefs.edit().remove("wanted").remove("wantedAt").apply();
        if (!recent || !store.mayInstall()) return;
        List<String> names = Arrays.asList(wanted.trim().split(" "));
        for (Item a : store.model.items) if (names.contains(a.pkg) && !a.pkg.equals(store.model.self)) store.install(a);
        if (names.contains(store.model.self) && find(store.model.self) != null) store.install(find(store.model.self));
    }

    @Override public void cancel(Item a) { store.cancel(a); }

    @Override public void launch(Item a) {
        Intent i = getPackageManager().getLaunchIntentForPackage(a.pkg);
        if (i != null) go(i); else store.scan();
    }

    @Override public void uninstall(Item a) { go(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg))); }
    @Override public void web(String url) { go(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }

    @Override public void saveKey(EditText field, TextView answer) {
        String key = field.getText().toString().trim();
        answer.setVisibility(View.VISIBLE);
        if (!key.matches("[A-Za-z0-9_]{20,255}")) { answer.setText("Ça ne ressemble pas à une clé GitHub : elle commence par « github_pat_ »."); return; }
        answer.setText("Vérification…");
        store.signIn(key, wrong -> {
            if (wrong == null) { field.setText(""); say("Clé enregistrée"); if ("settings".equals(form)) back(); } else answer.setText(wrong);
        });
    }

    @Override public void newApp() { if (page != null) return; form = "create"; show(home.findViewWithTag("new"), true); }

    @Override public void create(EditText name, EditText about, Pill go, TextView answer, View plan) {
        if (go.getText().toString().endsWith("…")) return; // already on its way
        ScrollView here = page;
        go.look("Création…", false);
        answer.setVisibility(View.GONE); plan.setVisibility(View.GONE);
        store.create(GitHub.slug(name.getText().toString()), about.getText().toString(), store.model.draftSecret, (url, wrong, right) -> {
            if (url != null) {
                if (page == here && here != null) {
                    getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(root.getWindowToken(), 0);
                    here.scrollTo(0, 0);
                    Motion.swap(here, (ViewGroup) pageScreens.created(url, store.model.canSign ? "" : null), 1, true);
                } else say("Dépôt créé : " + url.replace("https://", ""));
                if (store.model.canSign) secrets(url, here);
                return;
            }
            go.look("Créer le dépôt", true);
            answer.setText(wrong); answer.setVisibility(View.VISIBLE);
            plan.setVisibility(right ? View.VISIBLE : View.GONE);
        });
    }

    private void secrets(String url, ScrollView here) {
        store.addSecrets(url.replace("https://github.com/", ""), wrong -> {
            if (page == here && here != null) Motion.swap(here, (ViewGroup) pageScreens.created(url, wrong == null ? "ok" : wrong), 0, true);
            else if (wrong != null) say("Secrets non ajoutés. " + wrong);
        });
    }

    @Override public void addSecrets(String url) {
        Motion.swap(page, (ViewGroup) pageScreens.created(url, ""), 0, true);
        secrets(url, page);
    }

    @Override public void importSigning() {
        try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 2); }
        catch (ActivityNotFoundException e) { say("Aucune app ne peut ouvrir de fichier."); }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (request != 2 || result != RESULT_OK || data == null || data.getData() == null) return;
        String file = "";
        try (java.io.InputStream in = getContentResolver().openInputStream(data.getData())) {
            byte[] b = new byte[200_000]; // far more than such a file holds
            int size = 0;
            for (int n; size < b.length && (n = in.read(b, size, b.length - size)) > 0; ) size += n;
            file = new String(b, 0, size, java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException | RuntimeException e) { Log.w("GitStore", e); }
        if (!store.importSigning(file)) { say("Ce fichier ne contient pas de clé de signature."); return; }
        say("Clé de signature enregistrée");
        settingsAgain();
    }

    @Override public void forgetSigning() { store.forgetSigning(); settingsAgain(); }

    private void settingsAgain() { if (page != null && "settings".equals(form)) Motion.swap(page, (ViewGroup) pageScreens.settings(), 0, false); }

    @Override public void copy(String text) {
        getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("GitStore", text));
        if (Build.VERSION.SDK_INT < 33) say("Lien copié"); // newer versions say it themselves
    }

    @Override public void forgetKey() { store.signOut(); back(); }

    @Override public void notify(boolean on) {
        store.setNotify(on);
        if (on && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            if (shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
            else go(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        }
    }

    private void go(Intent i) { try { startActivity(i); } catch (ActivityNotFoundException | SecurityException e) { say("Impossible d'ouvrir cette page."); } }
    private void say(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
