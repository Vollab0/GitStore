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
    private View picture;
    private int tab;
    private String openApp;      // package of the app on show
    private boolean inSettings, allNotes;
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
            tab = saved.getInt("tab"); openApp = saved.getString("app"); inSettings = saved.getBoolean("settings"); allNotes = saved.getBoolean("notes");
        }
        draw();
        if (openApp != null && find(openApp) == null) openApp = null;
        if (openApp != null || inSettings) { show(false); if (openApp != null) loadPictures(find(openApp)); }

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
        b.putInt("tab", tab); b.putString("app", openApp); b.putBoolean("settings", inSettings); b.putBoolean("notes", allNotes);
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
        put(home, homeScreens.home(tab));
        if (page == null || inSettings) return; // the settings may hold a key being typed
        Item a = find(openApp);
        if (a == null) { back(); return; }
        pageScreens.forget();
        // the pictures keep their place when the page is drawn again
        View old = page.findViewWithTag("pictures");
        int x = old == null ? 0 : old.getScrollX();
        put(page, pageScreens.app(a, pictures, allNotes));
        View now = page.findViewWithTag("pictures");
        if (now != null && x > 0) now.post(() -> now.scrollTo(x, 0));
    }

    private static void put(ScrollView s, View content) {
        int y = s.getScrollY();
        s.removeAllViews();
        s.addView(content, new FrameLayout.LayoutParams(-1, -2));
        if (y > 0) s.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() { s.getViewTreeObserver().removeOnPreDrawListener(this); s.scrollTo(0, y); return true; }
        });
    }

    private Item find(String pkg) {
        for (Item a : store.model.items) if (a.pkg.equals(pkg)) return a;
        return null;
    }

    private void show(boolean moving) {
        if (page != null) root.removeView(page);
        page = scroll();
        page.setClickable(true);
        pageScreens.forget();
        put(page, inSettings ? pageScreens.settings() : pageScreens.app(find(openApp), pictures, allNotes));
        root.addView(page, new FrameLayout.LayoutParams(-1, -1));
        page.requestApplyInsets();
        home.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if (moving) {
            page.setTranslationX(root.getWidth() / 4f); page.setAlpha(0);
            page.animate().translationX(0).alpha(1).setDuration(220).setInterpolator(new DecelerateInterpolator(2));
        }
        holdBack(true);
    }

    @Override public void back() {
        if (picture != null) { root.removeView(picture); picture = null; return; }
        if (page == null) return;
        View gone = page;
        page = null; openApp = null; inSettings = false; pictures = null; allNotes = false;
        pageScreens.forget();
        android.view.inputmethod.InputMethodManager ime = getSystemService(android.view.inputmethod.InputMethodManager.class);
        ime.hideSoftInputFromWindow(root.getWindowToken(), 0);
        home.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        gone.animate().translationX(root.getWidth() / 4f).alpha(0).setDuration(160).withEndAction(() -> root.removeView(gone));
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

    @Override public void settings() { if (page != null) return; inSettings = true; show(true); }

    @Override public void open(Item a) {
        if (page != null) return;
        openApp = a.pkg; pictures = null; allNotes = false;
        show(true);
        loadPictures(a);
    }

    @Override public void history(Item a) { allNotes = true; draw(); }

    private void loadPictures(Item a) {
        painter.execute(() -> {
            List<Bitmap> out = new ArrayList<>();
            try {
                for (File f : Pictures.load(store.github(), a, store.cache())) {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(f.getPath(), o);
                    o.inSampleSize = 1;
                    while (o.outWidth / o.inSampleSize > 1600 || o.outHeight / o.inSampleSize > 3200) o.inSampleSize *= 2;
                    o.inJustDecodeBounds = false;
                    Bitmap b = BitmapFactory.decodeFile(f.getPath(), o);
                    if (b != null) out.add(b);
                }
            } catch (Exception e) { Log.w("GitStore", e); } // the page does without
            runOnUiThread(() -> { if (a.pkg.equals(openApp)) { pictures = out; if (!out.isEmpty()) draw(); } });
        });
    }

    @Override public void picture(Bitmap b) {
        ImageView v = new ImageView(this);
        v.setBackgroundColor(0xf2000000); v.setImageBitmap(b); v.setPadding(0, root.getRootWindowInsets().getInsets(WindowInsets.Type.systemBars()).top, 0, root.getRootWindowInsets().getInsets(WindowInsets.Type.systemBars()).bottom);
        v.setContentDescription("Fermer l'image");
        v.setOnClickListener(x -> back());
        picture = v;
        root.addView(v, new FrameLayout.LayoutParams(-1, -1));
        v.setAlpha(0); v.animate().alpha(1).setDuration(150);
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
            if (wrong == null) { field.setText(""); say("Clé enregistrée"); if (inSettings) back(); } else answer.setText(wrong);
        });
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
