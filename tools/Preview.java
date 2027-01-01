package io.github.vollab0.store;

import com.android.ide.common.rendering.api.*;
import com.android.ide.common.resources.*;
import com.android.ide.common.resources.configuration.FolderConfiguration;
import com.android.layoutlib.bridge.Bridge;
import com.android.resources.*;
import com.android.utils.StdLogger;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.kxml2.io.KXmlParser;
import org.xmlpull.v1.XmlPullParser;

import java.io.*;
import java.util.*;

/**
 * Draws the real pages of the app on a computer, with Android's own rendering library and made-up states.
 * See preview.sh. Arguments: folder of layoutlib, folder for the pictures.
 */
public final class Preview {
    static String scene; static File shots;
    static final Map<Integer, ResourceReference> names = new HashMap<>();
    static final Map<ResourceReference, Integer> ids = new HashMap<>();

    public static void main(String[] a) throws Exception {
        File lib = new File(a[0]), out = new File(a[1]); shots = new File(a[2]);
        Map<String, String> props = new HashMap<>();
        try (Scanner s = new Scanner(new File(lib, "build.prop"))) { while (s.hasNextLine()) { String[] p = s.nextLine().split("=", 2); if (p.length == 2 && !p[0].startsWith("#")) props.put(p[0], p[1]); } }
        ILayoutLog log = (ILayoutLog) java.lang.reflect.Proxy.newProxyInstance(Preview.class.getClassLoader(), new Class<?>[]{ILayoutLog.class}, (p, m, x) -> {
            if (m.getName().matches("error|warning|fidelityWarning")) { System.err.println(m.getName() + " " + Arrays.toString(x)); if (x != null) for (Object o : x) if (o instanceof Throwable) ((Throwable) o).printStackTrace(); }
            return m.getReturnType() == boolean.class ? false : null;
        });
        for (Class<?> k : R.class.getDeclaredClasses()) for (java.lang.reflect.Field f : k.getDeclaredFields()) {
            ResourceReference r = new ResourceReference(ResourceNamespace.RES_AUTO, ResourceType.fromClassName(k.getSimpleName()), f.getName());
            f.setAccessible(true); names.put(f.getInt(null), r); ids.put(r, f.getInt(null));
        }
        Bridge bridge = new Bridge();
        File data = new File(lib, "data");
        List<String> keys = new ArrayList<>();
        File[] kb = new File(data, "keyboards").listFiles(); if (kb != null) for (File f : kb) keys.add(f.getPath());
        File icu = new File(data, "icu").listFiles((d, n) -> n.endsWith(".dat"))[0];
        if (!bridge.init(props, new File(data, "fonts"), new File(data, "linux/lib64").getPath() + "/", icu.getPath(), new File(data, "hyphen-data").getPath(), keys.toArray(new String[0]), enums(new File(lib, "fw/res/values")), log)) throw new IllegalStateException("init");

        ResourceRepository framework = load(new File(lib, "fw/res"), ResourceNamespace.ANDROID), app = load(new File("res"), ResourceNamespace.RES_AUTO);
        for (String spec : a[3].split(",")) {
            String[] p = spec.split(":"); // scene:night|day:width:height[:fontScale]
            scene = p[0];
            String q = "fr-rFR-ldltr-w" + p[2] + "dp-h" + p[3] + "dp-normal-long-notround-port-" + (p[1].equals("night") ? "night" : "notnight") + "-xhdpi-finger-keysexposed-nokeys-navhidden-nonav-v36";
            FolderConfiguration config = FolderConfiguration.getConfigForQualifierString(q);
            Map<ResourceNamespace, Map<ResourceType, ResourceValueMap>> all = new HashMap<>();
            all.put(ResourceNamespace.ANDROID, ResourceRepositoryUtil.getConfiguredResources(framework, config).row(ResourceNamespace.ANDROID));
            all.put(ResourceNamespace.RES_AUTO, ResourceRepositoryUtil.getConfiguredResources(app, config).row(ResourceNamespace.RES_AUTO));
            ResourceResolver resources = ResourceResolver.create(all, new ResourceReference(ResourceNamespace.RES_AUTO, ResourceType.STYLE, "App"));
            int w = Integer.parseInt(p[2]) * 2, h = Integer.parseInt(p[3]) * 2;
            HardwareConfig hw = new HardwareConfig(w, h, Density.XHIGH, 320, 320, ScreenSize.NORMAL, ScreenOrientation.PORTRAIT, ScreenRound.NOTROUND, false);
            SessionParams sp = new SessionParams(new Parser(new StringReader("<io.github.vollab0.store.Preview.Stage xmlns:android=\"http://schemas.android.com/apk/res/android\" android:layout_width=\"match_parent\" android:layout_height=\"wrap_content\"/>")),
                    SessionParams.RenderingMode.V_SCROLL, "app", hw, resources, new Callback(), 31, 36, log);
            sp.setAssetRepository(new AssetRepository() {
                @Override public boolean isSupported() { return true; }
                @Override public InputStream openAsset(String f, int mode) throws IOException { throw new FileNotFoundException(f); }
                @Override public InputStream openNonAsset(int cookie, String f, int mode) throws IOException { return new FileInputStream(f); }
            });
            sp.setLocale("fr-FR"); sp.setForceNoDecor(); sp.setFontScale(p.length > 4 ? Float.parseFloat(p[4]) : 1); sp.setTimeout(60000);
            sp.setUiMode(p[1].equals("night") ? 0x21 : 0x11);
            RenderSession s = bridge.createSession(sp);
            if (!s.getResult().isSuccess()) { System.err.println(s.getResult().getErrorMessage()); if (s.getResult().getException() != null) s.getResult().getException().printStackTrace(); System.exit(1); }
            if (scene.startsWith("film")) { // the same page at different moments, side by side
                int[] moments = {0, 60, 130, 220, 330, 700};
                java.awt.image.BufferedImage strip = new java.awt.image.BufferedImage((w / 2 + 10) * moments.length, h / 2, java.awt.image.BufferedImage.TYPE_INT_RGB);
                long t = 1_000_000_000L;
                java.util.function.LongConsumer at = n -> { s.setSystemBootTimeNanos(n); s.setSystemTimeNanos(n); s.setElapsedFrameTimeNanos(n); s.executeCallbacks(n); s.render(true); };
                at.accept(t);
                int k = 0;
                t += 20_000_000L; // the scene starts by itself
                for (int ms = 0; ms <= 700; ms += 10) {
                    at.accept(t + ms * 1_000_000L);
                    if (k < moments.length && ms == moments[k]) try (RecyclableImage i = s.getRecyclableImage()) { strip.createGraphics().drawImage(i.getCopy().getScaledInstance(w / 2, h / 2, java.awt.Image.SCALE_SMOOTH), k++ * (w / 2 + 10), 0, null); }
                }
                javax.imageio.ImageIO.write(strip, "png", new File(out, scene + ".png"));
                s.dispose();
                continue;
            }
            try (RecyclableImage i = s.getRecyclableImage()) { javax.imageio.ImageIO.write(i.getCopy(), "png", new File(out, String.join("-", p) + ".png")); }
            s.dispose();
        }
        System.exit(0);
    }

    /** The names that numbers have in layouts, such as orientation="vertical". */
    static Map<String, Map<String, Integer>> enums(File values) throws Exception {
        Map<String, Map<String, Integer>> out = new HashMap<>();
        for (File f : values.listFiles((d, n) -> n.startsWith("attrs"))) {
            org.w3c.dom.NodeList l = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).getElementsByTagName("attr");
            for (int i = 0; i < l.getLength(); i++) for (String kind : new String[]{"enum", "flag"}) {
                org.w3c.dom.NodeList v = ((org.w3c.dom.Element) l.item(i)).getElementsByTagName(kind);
                for (int k = 0; k < v.getLength(); k++) {
                    org.w3c.dom.Element e = (org.w3c.dom.Element) v.item(k);
                    out.computeIfAbsent(((org.w3c.dom.Element) l.item(i)).getAttribute("name"), x -> new HashMap<>()).put(e.getAttribute("name"), (int) (long) Long.decode(e.getAttribute("value")));
                }
            }
        }
        return out;
    }

    static ResourceRepository load(File dir, ResourceNamespace ns) throws Exception {
        ResourceSet set = new ResourceSet("main", ns, null, false, null);
        set.addSource(dir); set.setCheckDuplicates(false); set.setDontNormalizeQualifiers(true);
        set.loadFromFiles(new StdLogger(StdLogger.Level.ERROR));
        ResourceMerger m = new ResourceMerger(0);
        m.addDataSet(set);
        TestResourceRepository r = new TestResourceRepository(ns);
        r.update(m);
        return r;
    }

    static final class Parser extends KXmlParser implements ILayoutPullParser {
        Parser(Reader in) throws Exception { setFeature(FEATURE_PROCESS_NAMESPACES, true); setInput(in); }
        @Override public Object getViewCookie() { return null; }
        @Override public ResourceNamespace getLayoutNamespace() { return ResourceNamespace.RES_AUTO; }
    }

    static final class Callback extends LayoutlibCallback {
        int next = 0x7e000000;
        @Override public Object loadView(String n, Class[] sig, Object[] args) throws Exception {
            if (n.endsWith("Stage")) return new Stage((Context) args[0]);
            throw new ClassNotFoundException(n);
        }
        @Override public ResourceReference resolveResourceId(int id) { return names.get(id); }
        @Override public int getOrGenerateResourceId(ResourceReference r) { return ids.computeIfAbsent(r, k -> { names.put(++next, k); return next; }); }
        @Override public ILayoutPullParser getParser(ResourceValue v) { return null; }
        @Override public AdapterBinding getAdapterBinding(Object o, Map<String, String> m) { return null; }
        @Override public ActionBarCallback getActionBarCallback() { return new ActionBarCallback(); }
        @Override public String getApplicationId() { return "io.github.vollab0.store"; }
        @Override public XmlPullParser createXmlParserForPsiFile(String f) { return createXmlParserForFile(f); }
        @Override public XmlPullParser createXmlParserForFile(String f) {
            try { KXmlParser p = createXmlParser(); p.setInput(new FileInputStream(f), null); return p; } catch (Exception e) { throw new RuntimeException(e); }
        }
        @Override public KXmlParser createXmlParser() { try { KXmlParser p = new KXmlParser(); p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true); return p; } catch (Exception e) { throw new RuntimeException(e); } }
    }

    // Made-up states

    static final class Stage extends FrameLayout {
        Stage(Context c) {
            super(c);
            setBackgroundColor(c.getColor(R.color.bg));
            setPadding(0, 56, 0, 0);
            Model m = model();
            Screens s = new Screens(c, m, (Screens.Host) java.lang.reflect.Proxy.newProxyInstance(Preview.class.getClassLoader(), new Class<?>[]{Screens.Host.class}, (p, x, y) -> null));
            List<Bitmap> pics = new ArrayList<>();
            File[] f = new File(shots, "pictures").listFiles();
            if (f != null) { Arrays.sort(f); for (File x : f) pics.add(picture(x)); }
            View v = scene.startsWith("created") ? s.created("https://github.com/Vollab0/Liste-de-courses", scene.equals("created") ? "ok" : "Ta clé GitHub n'a pas le droit d'ajouter des secrets. Donne-lui « Secrets » (Read and write) avec « All repositories », puis réessaie.") : scene.startsWith("create") ? s.create() : scene.equals("settings") || scene.equals("signed") ? s.settings() : scene.startsWith("app") ? s.app(m.items.get(scene.equals("app2") ? 2 : scene.equals("app3") ? 3 : 1), pics, false) : s.home(scene.equals("updates") || scene.equals("none") ? 2 : 0);
            if (scene.startsWith("film")) { film(c, m, s, pics); return; }
            if (scene.equals("create")) { ((EditText) v.findViewById(R.id.field_name)).setText("Liste de courses"); ((EditText) v.findViewById(R.id.field_about)).setText("Une liste partagée, qui se trie par rayon."); }
            if (!scene.startsWith("pull")) { addView(v, new FrameLayout.LayoutParams(-1, -2)); return; }
            android.widget.ScrollView scroll = new android.widget.ScrollView(c);
            scroll.addView(v);
            pull = new Pull(c, scroll, () -> asked++);
            addView(pull, new FrameLayout.LayoutParams(-1, 1700));
        }

        android.widget.ScrollView scroll; Runnable then;
        /** What is on show first, then what the film is about. */
        void film(Context c, Model m, Screens s, List<Bitmap> pics) {
            scroll = new android.widget.ScrollView(c); scroll.setFillViewport(true);
            addView(scroll, new FrameLayout.LayoutParams(-1, 1744));
            if (scene.equals("filmtabs")) { scroll.addView(s.home(0)); then = () -> Motion.swap(scroll, (android.view.ViewGroup) s.home(2), 1, false); }
            if (scene.equals("filmstart")) then = () -> Motion.swap(scroll, (android.view.ViewGroup) s.home(0), 0, true);
            if (scene.equals("filmdone")) { scroll.addView(s.home(2)); then = () -> { have(m, "app.seances", 22, "2.2.0"); Motion.swap(scroll, (android.view.ViewGroup) s.home(2), 0, false); }; }
            if (scene.equals("filmnone")) { scroll.addView(s.app(m.items.get(3), null, false)); then = () -> Motion.swap(scroll, (android.view.ViewGroup) s.app(m.items.get(3), new ArrayList<>(), false), 0, false); }
            if (scene.equals("filmpics")) { scroll.addView(s.app(m.items.get(1), new ArrayList<>(Collections.nCopies(4, (Bitmap) null)), false)); then = () -> { for (int i = 0; i < 3; i++) { int n = i; later(1 + i * 90, () -> s.fill(n, pics.get(n == 2 ? 3 : n))); } }; }
            if (scene.equals("filmopen")) { scroll.addView(s.home(0)); then = () -> {
                View card = scroll.findViewWithTag("app:app.seances");
                android.widget.ScrollView page = new android.widget.ScrollView(c); page.setBackgroundColor(c.getColor(R.color.bg)); page.addView(s.app(m.items.get(1), pics, false));
                addView(page, new FrameLayout.LayoutParams(-1, 1744));
                page.measure(View.MeasureSpec.makeMeasureSpec(824, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1744, View.MeasureSpec.EXACTLY)); page.layout(0, 56, 824, 1800);
                Motion.unfold(page, new float[]{card.getLeft(), card.getTop(), card.getRight(), card.getBottom()}, 52, true, null);
            }; }
            later(1, then);
            android.animation.ValueAnimator frames = android.animation.ValueAnimator.ofInt(0, 1); // what the system does before each frame
            frames.setDuration(100).setRepeatCount(-1);
            frames.addUpdateListener(x -> {
                if (!scroll.isAttachedToWindow() || scroll.getWidth() == 0) return;
                for (int i = 0; i < getChildCount(); i++) { View v = getChildAt(i); v.measure(View.MeasureSpec.makeMeasureSpec(824, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1744, View.MeasureSpec.EXACTLY)); v.layout(0, 56, 824, 1800); }
                getViewTreeObserver().dispatchOnPreDraw();
            });
            frames.start();
        }
        /** Handlers do not run here, animations do. */
        static void later(long ms, Runnable does) {
            android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(0, 1);
            a.addListener(new android.animation.AnimatorListenerAdapter() { @Override public void onAnimationEnd(android.animation.Animator x) { does.run(); } });
            a.setDuration(ms).start();
        }

        Pull pull; int asked; boolean played;
        /** A real finger on the page: pull holds it, pulled lets go, and two gestures that must do nothing come first. */
        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            if (pull == null || played) return;
            played = true;
            drag(400, 600, 0, 60, true); check(asked == 0, "a short pull does nothing");
            drag(400, 900, 0, -400, true); check(asked == 0, "scrolling up does nothing");
            ((View) pull.getChildAt(0)).scrollTo(0, 0);
            drag(400, 600, 300, 100, true); check(asked == 0, "sideways does nothing");
            drag(400, 600, 20, 420, scene.equals("pulled")); check(asked == (scene.equals("pulled") ? 1 : 0), "only when let go: " + asked);
        }
        void drag(float x, float y, float dx, float dy, boolean letGo) {
            long now = android.os.SystemClock.uptimeMillis();
            send(now, android.view.MotionEvent.ACTION_DOWN, x, y);
            for (int i = 1; i <= 20; i++) send(now, android.view.MotionEvent.ACTION_MOVE, x + dx * i / 20, y + dy * i / 20);
            if (letGo) send(now, android.view.MotionEvent.ACTION_UP, x + dx, y + dy);
        }
        void send(long at, int what, float x, float y) { android.view.MotionEvent e = android.view.MotionEvent.obtain(at, at, what, x, y, 0); pull.dispatchTouchEvent(e); e.recycle(); }
        static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); System.out.println("ok: " + what); }
    }

    static Model model() {
        Model m = new Model();
        m.sdk = 36; m.canSign = scene.equals("signed") || scene.equals("create"); m.version = "1.0.0"; m.checked = System.currentTimeMillis() - 3 * 60_000;
        m.signedIn = !scene.equals("settings") && !scene.equals("createnokey") && !scene.equals("public");
        if (scene.equals("first")) { m.looking = true; m.signedIn = false; m.checked = 0; return m; }
        if (scene.equals("offline")) { m.trouble = "Pas de connexion à GitHub."; return m; }
        long h = 3600_000, now = System.currentTimeMillis();
        item(m, "Band10", "Band 10", "io.github.vollab0.band", 15, "0.9.4", 519654, 34, now - 2 * h, true, "Xiaomi Smart Band 10 without Mi Fitness: sleep, heart rate, steps, workouts, watch faces and widgets. No internet access.",
                "0.9.4", "• Alarms turned off, changed or deleted on the band now follow in the app", "0.9.3", "• Alarms: saving or deleting one no longer crashes, and changing the first one no longer adds a copy");
        item(m, "GymSession", "Gym Session", "app.seances", 22, "2.2.0", 518953, 26, now - 52 * h, false, "Log a workout in a few taps: sets, reps, weights, muscles worked, suggested sessions and widgets.",
                "2.2.0", "• Calories from the Band 10\n• A widget with the calories of the day", "2.1.9", "• Glass background for the four widgets", "2.1.8", "• Faster start", "2.1.7", "");
        item(m, "AirpodsAndroidWidget", "AirPods Battery", "app.ecouteurs.batterie", 9, "1.8", 255242, 26, now - 60 * h, false, "AirPods Pro 2 battery on your Android home screen.", "1.8", "");
        item(m, "CurrencyConverterWidget", "Currency Converter", "io.github.vollab0.currencyconverter", 5, "1.2.2", 402219, 26, now - 61 * h, false, "An Android widget that converts currencies in two seconds.", "1.2.2", "");
        if (scene.equals("public")) m.items.remove(0);
        if (scene.equals("none")) { have(m, "app.seances", 22, "2.2.0"); return m; }
        have(m, "io.github.vollab0.band", 14, "0.9.3"); have(m, "app.seances", 20, "2.1.8"); have(m, "io.github.vollab0.currencyconverter", 5, "1.2.2");
        if (scene.equals("busy")) {
            work(m, "io.github.vollab0.band", Model.Step.INSTALLING, 1); work(m, "app.seances", Model.Step.DOWNLOADING, .42f);
            m.errors.put("app.ecouteurs.batterie", "Installation bloquée par le téléphone (Play Protect ou un réglage).");
        }
        if (scene.equals("app3")) { m.installed.get("io.github.vollab0.currencyconverter").code = 3; m.installed.get("io.github.vollab0.currencyconverter").cert = "other"; }
        return m;
    }
    static void work(Model m, String p, Model.Step s, float f) { Model.Work w = new Model.Work(); w.step = s; w.progress = f; m.work.put(p, w); }
    static void have(Model m, String p, long code, String name) { Model.Installed i = new Model.Installed(); i.code = code; i.name = name; i.cert = "k"; i.opens = true; m.installed.put(p, i); }
    static void item(Model m, String repo, String label, String pkg, long code, String name, long size, int min, long date, boolean secret, String about, String... notes) {
        Item a = new Item(); a.repo = repo; a.label = label; a.pkg = pkg; a.code = code; a.name = name; a.size = size; a.minSdk = min; a.date = date; a.secret = secret; a.about = about; a.cert = "k"; a.page = ""; a.icon = new File(shots, repo + ".png").getPath();
        for (int i = 0; i < notes.length; i += 2) { Item.Release r = new Item.Release(); r.version = notes[i]; r.notes = notes[i + 1]; r.date = date - i * 20L * 3600_000; a.releases.add(r); }
        m.items.add(a);
        Screens.icons.computeIfAbsent(a.icon, f -> picture(new File(f)));
    }
    static Bitmap picture(File f) {
        try {
            java.awt.image.BufferedImage i = javax.imageio.ImageIO.read(f);
            return Bitmap.createBitmap(i.getRGB(0, 0, i.getWidth(), i.getHeight(), null, 0, i.getWidth()), i.getWidth(), i.getHeight(), Bitmap.Config.ARGB_8888);
        } catch (IOException e) { throw new RuntimeException(e); }
    }
}
