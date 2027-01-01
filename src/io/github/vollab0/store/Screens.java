package io.github.vollab0.store;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.text.method.PasswordTransformationMethod;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Builds the pages. Knows nothing of the network nor of the installer, so that they can be drawn on a computer too. */
final class Screens {
    interface Host {
        void refresh(); void settings(); void back(); void open(Item a, View card); void tab(int t); void updateAll();
        void install(Item a); void cancel(Item a); void launch(Item a); void uninstall(Item a); void web(String url);
        void picture(ImageView from, Bitmap b); void saveKey(EditText field, TextView answer); void forgetKey(); void notify(boolean on); void history(Item a);
        void newApp(); void create(EditText name, EditText about, Pill go, TextView answer, View plan); void copy(String text); void importSigning(); void forgetSigning(); void addSecrets(String url);
    }

    final Context c;
    final Model m;
    final Host host;
    private final float dp;
    private final Typeface bold, text;
    private final boolean tight; // narrow screen or large letters
    /** Icons already read, by file. An icon never changes: a new version has a new file. */
    static final java.util.Map<String, Bitmap> icons = new java.util.HashMap<>();
    /** What follows a download, without building the page again. */
    private final List<Runnable> live = new ArrayList<>();
    /** The screenshots on show, some of them still empty. */
    private final List<ImageView> strip = new ArrayList<>();

    Screens(Context c, Model m, Host host) {
        this.c = c; this.m = m; this.host = host;
        dp = c.getResources().getDisplayMetrics().density;
        tight = c.getResources().getConfiguration().screenWidthDp / c.getResources().getConfiguration().fontScale < 340;
        bold = c.getResources().getFont(R.font.bold); text = c.getResources().getFont(R.font.text);
    }

    void tick() { for (Runnable r : live) r.run(); }
    void forget() { live.clear(); strip.clear(); }

    // Home

    View home(int tab) {
        LinearLayout page = column(20, 16, 20, 32);
        LinearLayout head = row();
        LinearLayout names = column(0, 0, 0, 0);
        TextView title = words("GitStore", 32, true, R.color.text);
        title.setAccessibilityHeading(true);
        names.addView(title);
        TextView status = words(status(), 14, false, m.trouble != null ? R.color.bad : R.color.mute);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        names.addView(status, wide(0, 2));
        head.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        View again = round(R.drawable.refresh, "Vérifier maintenant", v -> host.refresh());
        again.setTag("again");
        if (m.looking) Motion.spin(again);
        head.addView(again, side(8));
        head.addView(round(R.drawable.tune, "Réglages", v -> host.settings()), side(8));
        page.addView(key("head", head), wide(0, 0));

        List<Item> updates = m.updates();
        if (updates.size() > 1) page.addView(key("banner", banner(updates)), wide(0, 20));

        int here = 0;
        for (Item a : m.items) if (m.installed.containsKey(a.pkg)) here++;
        if (!m.items.isEmpty()) page.addView(key("tabs", tabs(tab, m.items.size(), here, updates.size())), wide(0, 20));

        int shown = 0;
        for (Item a : m.items) {
            if (tab == 1 && !m.installed.containsKey(a.pkg) || tab == 2 && !updates.contains(a)) continue;
            page.addView(key("app:" + a.pkg, appCard(a)), wide(0, shown++ == 0 ? 16 : 12));
        }
        if (shown == 0) page.addView(key("empty" + tab + m.looking, empty(tab)), wide(0, 48));

        if (tab == 0 && !m.items.isEmpty()) page.addView(key("new", hint(R.drawable.plus, "Créer une nouvelle app", "Un nouveau dépôt GitHub, sans quitter GitStore.", v -> host.newApp())), wide(0, 12));
        if (m.keyRefused) page.addView(key("hint", hint(R.drawable.lock, "Ta clé GitHub n'est plus acceptée", "Elle a sans doute expiré. Remplace-la pour suivre tes dépôts privés.", v -> host.settings())), wide(0, 12));
        else if (!m.signedIn && !m.items.isEmpty() && tab == 0) page.addView(key("hint", hint(R.drawable.lock, "Ajouter tes dépôts privés", "Comme Band 10, avec une clé GitHub.", v -> host.settings())), wide(0, 12));
        return page;
    }

    private String status() {
        if (m.looking) return m.items.isEmpty() ? "Recherche de tes apps…" : "Vérification…";
        if (m.trouble != null) return m.trouble;
        if (m.checked == 0) return "Jamais vérifié";
        long age = System.currentTimeMillis() - m.checked;
        return age < 60_000 ? "Vérifié à l'instant" : "Vérifié " + ago(m.checked);
    }

    private View banner(List<Item> updates) {
        LinearLayout b = card(null);
        if (!tight) { b.setOrientation(LinearLayout.HORIZONTAL); b.setGravity(Gravity.CENTER_VERTICAL); }
        b.addView(words(updates.size() + " mises à jour", 17, true, R.color.text), tight ? wide(0, 4) : new LinearLayout.LayoutParams(0, -2, 1));
        boolean busy = true;
        for (Item a : updates) busy &= m.work.containsKey(a.pkg);
        Pill p = new Pill(c).look(busy ? "En cours…" : "Tout mettre à jour", !busy);
        if (!busy) p.setOnClickListener(v -> host.updateAll());
        b.addView(p, tight ? wide(0, 4) : side(12));
        b.setPadding(px(18), px(8), px(12), px(8));
        return b;
    }

    private View tabs(int tab, int all, int here, int updates) {
        Selector t = new Selector(c, tab);
        t.setGravity(Gravity.CENTER_VERTICAL); t.setBaselineAligned(false);
        t.setBackground(shape(R.color.soft, 0, 24));
        t.setPadding(px(4), px(4), px(4), px(4));
        String[] names = {"Toutes", "Installées", "À mettre à jour"};
        int[] counts = {all, here, updates};
        for (int i = 0; i < 3; i++) {
            TextView one = words(names[i] + "  " + counts[i], 14, true, i == tab ? R.color.text : R.color.mute);
            one.setGravity(Gravity.CENTER); one.setMaxLines(1);
            one.setAutoSizeTextTypeUniformWithConfiguration(9, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            one.setPadding(px(4), 0, px(4), 0);
            one.setSelected(i == tab);
            int n = i;
            one.setOnClickListener(v -> host.tab(n));
            t.addView(one, new LinearLayout.LayoutParams(0, px(42), new float[]{.85f, 1.05f, 1.5f}[i]));
        }
        return t;
    }

    private View appCard(Item a) {
        LinearLayout card = card(v -> host.open(a, v));
        LinearLayout top = row();
        top.addView(icon(a, 54));
        LinearLayout names = column(0, 0, 0, 0);
        LinearLayout first = row();
        TextView name = words(a.label, 18, true, R.color.text);
        name.setMaxLines(2); name.setEllipsize(TextUtils.TruncateAt.END);
        first.addView(name, new LinearLayout.LayoutParams(-2, -2, 0));
        names.addView(first);
        names.addView(version(a), wide(0, 2));
        LinearLayout.LayoutParams mid = new LinearLayout.LayoutParams(0, -2, 1);
        mid.leftMargin = px(14); mid.rightMargin = px(10);
        top.addView(names, mid);
        if (!tight) top.addView(action(a));
        card.addView(top, wide(0, 0));
        String error = m.errors.get(a.pkg);
        if (error != null) card.addView(words(error, 14, false, R.color.bad), wide(0, 10));
        else if (!a.about.isEmpty()) {
            TextView about = words(a.about, 14, false, R.color.mute);
            about.setMaxLines(2); about.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(about, wide(0, 10));
        }
        if (tight) card.addView(action(a), wide(0, 8));
        return card;
    }

    private TextView version(Item a) {
        Model.Installed i = m.installed.get(a.pkg);
        switch (m.state(a)) {
            case UPDATE: return words(i.name + " → " + a.name, 14, true, R.color.accent);
            case OTHER_KEY: return words("Mise à jour impossible", 14, false, R.color.bad);
            case CURRENT: return words(i.name + " · installée", 14, false, R.color.good);
            default: return words(a.name + " · " + size(a.size), 14, false, R.color.mute);
        }
    }

    /** The button that says what can be done now, and how it is going. */
    private Pill action(Item a) {
        Pill p = new Pill(c);
        p.setTag("pill");
        Model.Installed i = m.installed.get(a.pkg);
        Model.State s = m.state(a);
        if (m.work.containsKey(a.pkg)) {
            Runnable follow = () -> {
                Model.Work w = m.work.get(a.pkg);
                if (w == null) return;
                p.progress(w.step == Model.Step.WAITING ? "En attente" : w.step == Model.Step.DOWNLOADING ? (int) (w.progress * 100) + " %" : "Installation…", w.step == Model.Step.WAITING ? 0 : w.progress);
            };
            follow.run();
            live.add(follow);
            p.setContentDescription("Annuler l'installation de " + a.label);
            p.setOnClickListener(v -> host.cancel(a));
        } else if (s == Model.State.NEW) {
            p.look("Installer", true).setOnClickListener(v -> host.install(a));
            p.setContentDescription("Installer " + a.label);
        } else if (s == Model.State.UPDATE) {
            p.look("Mettre à jour", true).setOnClickListener(v -> host.install(a));
            p.setContentDescription("Mettre à jour " + a.label);
        } else if (s == Model.State.TOO_OLD_ANDROID) {
            p.look(android(a.minSdk) + " requis", false).setEnabled(false);
            p.setAlpha(.6f);
        } else if (i.opens && !a.pkg.equals(m.self)) {
            p.look("Ouvrir", false).setOnClickListener(v -> host.launch(a));
            p.setContentDescription("Ouvrir " + a.label);
        } else p.setVisibility(View.GONE);
        return p;
    }

    private View empty(int tab) {
        String big, small;
        if (m.looking) { big = "Un instant…"; small = "Je cherche les apps publiées sur ton GitHub."; }
        else if (m.items.isEmpty() && m.trouble != null) { big = "Impossible de charger tes apps"; small = m.trouble; }
        else if (m.items.isEmpty()) { big = "Aucune app trouvée"; small = "Une app apparaît ici dès qu'un de tes dépôts GitHub a une release avec un fichier APK."; }
        else if (tab == 1) { big = "Aucune app installée"; small = "Installe-en une depuis l'onglet Toutes."; }
        else { big = "Tout est à jour"; small = "Tes apps installées ont la dernière version."; }
        LinearLayout e = column(24, 0, 24, 0);
        TextView t = words(big, 20, true, R.color.text), s = words(small, 15, false, R.color.mute);
        t.setGravity(Gravity.CENTER); s.setGravity(Gravity.CENTER);
        e.addView(t, wide(0, 0)); e.addView(s, wide(0, 6));
        if (!m.looking && m.items.isEmpty()) {
            Pill p = new Pill(c).look("Réessayer", true);
            p.setOnClickListener(v -> host.refresh());
            LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-2, -2); at.gravity = Gravity.CENTER_HORIZONTAL; at.topMargin = px(14);
            e.addView(p, at);
        }
        return e;
    }

    private View hint(int glyph, String title, String more, View.OnClickListener does) {
        LinearLayout h = card(does);
        h.setOrientation(LinearLayout.HORIZONTAL); h.setGravity(Gravity.CENTER_VERTICAL);
        h.addView(glyph(glyph, R.color.mute, 24));
        LinearLayout t = column(0, 0, 0, 0);
        t.addView(words(title, 16, true, R.color.text));
        t.addView(words(more, 14, false, R.color.mute), wide(0, 1));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1); p.leftMargin = px(14); p.rightMargin = px(8);
        h.addView(t, p);
        h.addView(glyph(R.drawable.chevron, R.color.mute, 20));
        return h;
    }

    // One app

    /** @param pictures null while their number is unknown, with empty places for those still on their way */
    View app(Item a, List<Bitmap> pictures, boolean allNotes) {
        LinearLayout page = column(0, 12, 0, 32);
        page.addView(round(R.drawable.back, "Retour", v -> host.back()), at(20, 0));
        page.getChildAt(0).setTag("back");
        Model.Installed i = m.installed.get(a.pkg);
        Model.State s = m.state(a);

        LinearLayout head = row();
        head.addView(icon(a, 84));
        LinearLayout names = column(0, 0, 0, 0);
        TextView title = words(a.label, 25, true, R.color.text);
        title.setAccessibilityHeading(true);
        names.addView(title);
        names.addView(version(a), wide(0, 2));
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, -2, 1); np.leftMargin = px(18);
        head.addView(names, np);
        page.addView(key("head", head), wide(20, 18));

        LinearLayout buttons = row();
        Pill main = action(a);
        boolean removable = i != null && !m.work.containsKey(a.pkg) && !a.pkg.equals(m.self);
        buttons.addView(main, new LinearLayout.LayoutParams(0, px(54), 1));
        if (s == Model.State.UPDATE && i.opens && removable) {
            Pill open = new Pill(c).look("Ouvrir", false);
            open.setOnClickListener(v -> host.launch(a));
            LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(-2, px(54)); op.leftMargin = px(10);
            buttons.addView(open, op);
        }
        page.addView(key("buttons", buttons), wide(20, 16));

        String error = m.errors.get(a.pkg);
        if (error != null) page.addView(key("error", words(error, 15, false, R.color.bad)), wide(20, 12));
        if (s == Model.State.OTHER_KEY) {
            LinearLayout w = card(null);
            w.addView(words("La version installée vient d'une autre source", 16, true, R.color.text));
            w.addView(words("Elle n'est pas signée avec la même clé que celle de GitHub, donc Android refuse la mise à jour. Il faut la désinstaller, puis l'installer d'ici. Ses données seront effacées : exporte-les avant si l'app le permet.", 14, false, R.color.mute), wide(0, 4));
            page.addView(key("other", w), wide(20, 16));
        }

        LinearLayout facts = row();
        facts.setGravity(Gravity.TOP);
        facts.addView(fact(a.name, "Version"), new LinearLayout.LayoutParams(0, -2, 1));
        facts.addView(fact(size(a.size), "Taille"), new LinearLayout.LayoutParams(0, -2, 1));
        facts.addView(fact(DateFormat.getDateInstance(DateFormat.SHORT, Locale.FRANCE).format(new Date(a.date)), "Publiée"), new LinearLayout.LayoutParams(0, -2, 1));
        facts.addView(fact(android(a.minSdk).replace("Android ", "") + "+", "Android"), new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(key("facts", facts), wide(16, 20));

        if (pictures == null || !pictures.isEmpty()) page.addView(pictures(a, pictures), wide(0, 22));

        if (!a.about.isEmpty()) {
            page.addView(key("about", heading("À propos")), wide(20, 24));
            page.addView(key("about2", words(a.about, 15, false, R.color.mute)), wide(20, 4));
        }

        page.addView(key("news", heading("Nouveautés")), wide(20, 24));
        int n = 0;
        boolean since = true;
        for (Item.Release r : a.releases) {
            if (i != null && r.version.equals(i.name)) since = false;
            if (!allNotes && n == 3) break;
            n++;
            LinearLayout line = row();
            line.addView(words(r.version, 16, true, i != null && since && s == Model.State.UPDATE ? R.color.accent : R.color.text), new LinearLayout.LayoutParams(0, -2, 1));
            line.addView(words(ago(r.date), 13, false, R.color.mute));
            page.addView(key("v" + r.version, line), wide(20, n == 1 ? 8 : 16));
            page.addView(key("n" + r.version, words(r.notes.isEmpty() ? "Pas de détail pour cette version." : r.notes, 15, false, R.color.mute)), wide(20, 2));
        }
        if (!allNotes && a.releases.size() > 3) page.addView(key("all", link("Voir tout l'historique", v -> host.history(a))), at(20, 6));

        LinearLayout end = card(null);
        end.setPadding(px(18), px(4), px(18), px(4));
        end.addView(link(a.secret ? "Voir sur GitHub (dépôt privé)" : "Voir sur GitHub", v -> host.web(a.page)), wide(0, 0));
        if (removable) {
            TextView out = link("Désinstaller", v -> host.uninstall(a));
            out.setTextColor(c.getColor(R.color.bad));
            end.addView(out, wide(0, 0));
        }
        page.addView(key("end", end), wide(20, 26));
        return page;
    }

    private View fact(String value, String name) {
        LinearLayout f = column(0, 0, 0, 0);
        TextView v = words(value, 16, true, R.color.text), n = words(name, 13, false, R.color.mute);
        v.setGravity(Gravity.CENTER); n.setGravity(Gravity.CENTER); v.setSingleLine(true); v.setFallbackLineSpacing(false); n.setFallbackLineSpacing(false);
        f.addView(v, wide(0, 0)); f.addView(n, wide(0, 1));
        return f;
    }

    /** A screenshot has arrived: it takes its place without moving the page. */
    void fill(int n, Bitmap b) {
        if (n >= strip.size()) return;
        ImageView v = strip.get(n);
        Motion.calm(v);
        int from = v.getLayoutParams().width, to = put(v, b);
        v.setAlpha(1f);
        if (!Motion.on()) { v.getLayoutParams().width = to; v.requestLayout(); return; }
        v.setImageAlpha(0);
        v.setScaleX(.95f); v.setScaleY(.95f);
        v.animate().scaleX(1).scaleY(1).setDuration(380).setInterpolator(Motion.SOFT);
        android.animation.ValueAnimator show = android.animation.ValueAnimator.ofFloat(0, 1);
        show.setDuration(380); show.setInterpolator(Motion.SOFT);
        show.addUpdateListener(x -> {
            float k = (float) x.getAnimatedValue();
            v.setImageAlpha((int) (255 * k));
            if (from != to) { v.getLayoutParams().width = Math.round(from + (to - from) * k); v.requestLayout(); }
        });
        show.start();
    }

    /** Fits a screenshot in its frame and answers the width it needs. */
    private int put(ImageView v, Bitmap b) {
        int h = px(300), w = Math.round(h * (float) b.getWidth() / b.getHeight());
        w = Math.min(px(300), Math.max(w, Math.round(h * .46f))); // very tall: its top is enough here
        float k = b.getWidth() > b.getHeight() ? Math.min((float) w / b.getWidth(), (float) h / b.getHeight()) : (float) w / b.getWidth();
        android.graphics.Matrix fit = new android.graphics.Matrix();
        fit.setScale(k, k);
        if (k * b.getHeight() < h) fit.postTranslate((w - k * b.getWidth()) / 2, (h - k * b.getHeight()) / 2);
        v.setImageBitmap(b);
        v.setImageMatrix(fit);
        v.setOnClickListener(x -> host.picture(v, b));
        return w;
    }

    private View pictures(Item a, List<Bitmap> pictures) {
        HorizontalScrollView s = new HorizontalScrollView(c);
        s.setTag("pictures"); s.setHorizontalScrollBarEnabled(false); s.setClipToPadding(false); s.setPadding(px(20), 0, px(20), 0);
        LinearLayout r = new LinearLayout(c);
        for (int n = 0; n < (pictures == null ? 3 : pictures.size()); n++) {
            Bitmap b = pictures == null ? null : pictures.get(n);
            ImageView v = new ImageView(c);
            v.setScaleType(ImageView.ScaleType.MATRIX);
            v.setBackground(shape(R.color.card, R.color.line, 18));
            clip(v, 18);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(px(138), px(300));
            if (n > 0) p.leftMargin = px(10);
            r.addView(v, p);
            v.setContentDescription("Capture " + (n + 1) + " de " + a.label);
            strip.add(v);
            if (b == null) Motion.pulse(v); else p.width = put(v, b);
        }
        s.addView(r);
        return s;
    }

    // Settings

    static final String NEW_KEY = "https://github.com/settings/personal-access-tokens/new?name=GitStore&description=Lecture+des+apps&contents=read&secrets=write&expires_in=365";

    View settings() {
        LinearLayout page = column(20, 12, 20, 32);
        page.addView(round(R.drawable.back, "Retour", v -> host.back()), at(0, 0));
        TextView title = words("Réglages", 30, true, R.color.text);
        title.setAccessibilityHeading(true);
        page.addView(title, wide(0, 16));

        LinearLayout n = card(null);
        n.setOrientation(LinearLayout.HORIZONTAL); n.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout nt = column(0, 0, 0, 0);
        nt.addView(words("Me prévenir des mises à jour", 16, true, R.color.text));
        nt.addView(words("Vérification environ 4 fois par jour", 14, false, R.color.mute), wide(0, 1));
        n.addView(nt, new LinearLayout.LayoutParams(0, -2, 1));
        Switch sw = new Switch(c);
        sw.setChecked(m.notify);
        sw.setContentDescription("Me prévenir des mises à jour");
        sw.setOnCheckedChangeListener((v, on) -> host.notify(on));
        n.addView(sw, side(12));
        page.addView(n, wide(0, 18));

        LinearLayout k = card(null);
        k.addView(words("Dépôts privés", 18, true, R.color.text));
        if (m.signedIn && !m.keyRefused) {
            k.addView(words("Ta clé GitHub est active.", 15, false, R.color.good), wide(0, 4));
            k.addView(words("Elle est chiffrée sur ce téléphone et n'est envoyée qu'à GitHub.", 14, false, R.color.mute), wide(0, 2));
            TextView out = link("Retirer la clé", v -> host.forgetKey());
            out.setTextColor(c.getColor(R.color.bad));
            k.addView(out, wide(0, 4));
        } else {
            k.addView(words(m.keyRefused ? "GitHub n'accepte plus ta clé. Crées-en une nouvelle :" : "Pour voir les apps de tes dépôts privés, comme Band 10, il faut une clé GitHub :", 15, false, m.keyRefused ? R.color.bad : R.color.mute), wide(0, 4));
            String[] steps = {"Ouvre la page de création sur GitHub.", "Dans « Repository access », choisis tes dépôts privés ou « All repositories ».", "Dans les permissions, vérifie « Contents » en lecture seule (Read-only).", "Pour créer des dépôts depuis GitStore, choisis « All repositories », vérifie « Secrets » et ajoute « Repository creation », tous deux en Read and write. Aucun des deux ne permet de supprimer un dépôt.", "Crée la clé, copie-la et colle-la ici."};
            for (int i = 0; i < steps.length; i++) {
                LinearLayout l = row();
                l.setGravity(Gravity.TOP);
                l.addView(words(i + 1 + ".", 15, true, R.color.text), new LinearLayout.LayoutParams(px(22), -2));
                l.addView(words(steps[i], 15, false, R.color.text), new LinearLayout.LayoutParams(0, -2, 1));
                k.addView(l, wide(0, i == 0 ? 12 : 6));
            }
            Pill go = new Pill(c).look("Créer la clé sur GitHub", false);
            go.setOnClickListener(v -> host.web(NEW_KEY));
            k.addView(go, wide(0, 12));
            EditText field = field("Colle la clé ici");
            field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            field.setTransformationMethod(PasswordTransformationMethod.getInstance()); field.setTypeface(text);
            k.addView(field, wide(0, 8));
            TextView answer = words("", 14, false, R.color.bad);
            answer.setVisibility(View.GONE); answer.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            k.addView(answer, wide(0, 8));
            Pill save = new Pill(c).look("Enregistrer la clé", true);
            save.setOnClickListener(v -> host.saveKey(field, answer));
            k.addView(save, wide(0, 6));
        }
        page.addView(k, wide(0, 12));

        LinearLayout g = card(null);
        g.addView(words("Signature des nouvelles apps", 18, true, R.color.text));
        if (m.canSign) {
            g.addView(words("Ta clé de signature est en place.", 15, false, R.color.good), wide(0, 4));
            g.addView(words("Chaque dépôt créé ici reçoit ses secrets tout seul. Garde quand même le fichier de la clé en lieu sûr : c'est ta seule sauvegarde.", 14, false, R.color.mute), wide(0, 2));
            TextView out = link("Retirer la clé de ce téléphone", v -> host.forgetSigning());
            out.setTextColor(c.getColor(R.color.bad));
            g.addView(out, wide(0, 4));
        } else {
            g.addView(words("Importe le fichier de ta clé une seule fois : chaque dépôt créé ici recevra ensuite ses secrets tout seul.", 15, false, R.color.mute), wide(0, 4));
            Pill pick = new Pill(c).look("Importer la clé", false);
            pick.setOnClickListener(v -> host.importSigning());
            g.addView(pick, wide(0, 10));
        }
        page.addView(key("signing" + m.canSign, g), wide(0, 12));
        TextView v = words("GitStore " + m.version + "\nLes apps viennent des releases de github.com/" + GitHub.OWNER, 13, false, R.color.mute);
        v.setGravity(Gravity.CENTER);
        page.addView(v, wide(0, 22));
        return page;
    }

    // A new app

    View create() {
        LinearLayout page = column(20, 12, 20, 32);
        page.addView(round(R.drawable.back, "Retour", v -> host.back()), at(0, 0));
        TextView title = words("Nouvelle app", 30, true, R.color.text);
        title.setAccessibilityHeading(true);
        page.addView(title, wide(0, 16));

        LinearLayout k = card(null);
        k.setPadding(px(18), px(16), px(18), px(16));
        k.addView(words("Nom", 16, true, R.color.text));
        EditText name = field("Mon app");
        name.setId(R.id.field_name);
        name.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        name.setTypeface(text);
        k.addView(name, wide(0, 8));
        TextView where = words("", 13, false, R.color.mute);
        k.addView(where, wide(0, 6));
        k.addView(words("Description", 16, true, R.color.text), wide(0, 16));
        EditText about = field("Ce que fait l'app, en une phrase");
        about.setId(R.id.field_about);
        about.setSingleLine(false); about.setMaxLines(5); about.setPadding(px(16), px(14), px(16), px(14)); about.setGravity(Gravity.TOP); about.setMinLines(2);
        about.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        about.setTypeface(text);
        about.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(350)}); // GitHub's own limit
        k.addView(about, wide(0, 8));

        k.addView(words("Visibilité", 16, true, R.color.text), wide(0, 16));
        TextView who = words("", 13, false, R.color.mute);
        Runnable explain = () -> who.setText(m.draftSecret ? "Toi seul peux voir le code. Pour la voir ici, ta clé doit avoir accès à tous tes dépôts." : "Tout le monde peut voir le code et télécharger l'app.");
        Selector s = new Selector(c, m.draftSecret ? 0 : 1);
        s.setGravity(Gravity.CENTER_VERTICAL);
        s.setBackground(shape(R.color.soft, 0, 24)); s.setPadding(px(4), px(4), px(4), px(4));
        String[] choices = {"Privé", "Public"};
        for (int i = 0; i < 2; i++) {
            TextView one = words(choices[i], 14, true, R.color.mute);
            one.setGravity(Gravity.CENTER);
            one.setSelected(m.draftSecret == (i == 0));
            int n = i;
            one.setOnClickListener(v -> {
                if (m.draftSecret == (n == 0)) return;
                m.draftSecret = n == 0; s.choose(n); explain.run();
                for (int x = 0; x < 2; x++) s.getChildAt(x).setSelected(x == n);
            });
            s.addView(one, new LinearLayout.LayoutParams(0, px(42), 1));
        }
        explain.run();
        k.addView(s, wide(0, 8));
        k.addView(who, wide(0, 6));
        page.addView(k, wide(0, 16));

        TextView answer = words("", 14, false, R.color.bad);
        answer.setVisibility(View.GONE); answer.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        Pill go = new Pill(c).look(m.signedIn && !m.keyRefused ? "Créer le dépôt" : "Continuer sur GitHub", true);
        Pill plan = new Pill(c).look("Continuer sur GitHub", false);
        plan.setVisibility(View.GONE);
        plan.setOnClickListener(v -> host.web(draft(name, about)));
        go.setOnClickListener(v -> { if (m.signedIn && !m.keyRefused) host.create(name, about, go, answer, plan); else host.web(draft(name, about)); });
        page.addView(go, new LinearLayout.LayoutParams(-1, px(56)));
        ((LinearLayout.LayoutParams) go.getLayoutParams()).topMargin = px(12);
        page.addView(answer, wide(4, 8));
        page.addView(plan, wide(0, 4));
        if (m.signedIn && !m.keyRefused) page.addView(words(m.canSign ? "Les secrets de signature seront ajoutés au dépôt." : "Sans clé de signature importée dans les réglages, tu devras ajouter les secrets à la main.", 14, false, R.color.mute), wide(4, 6));
        if (!m.signedIn || m.keyRefused) page.addView(words("Sans clé GitHub, la page de création s'ouvre déjà remplie : il reste à appuyer sur « Create repository ». Pour tout faire d'ici, ajoute une clé dans les réglages.", 14, false, R.color.mute), wide(4, 6));

        Runnable check = () -> {
            String slug = GitHub.slug(name.getText().toString());
            where.setText("github.com/" + GitHub.OWNER + "/" + (slug.isEmpty() ? "…" : slug));
            go.setEnabled(!slug.isEmpty()); go.setAlpha(slug.isEmpty() ? .5f : 1);
        };
        name.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence x, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence x, int a, int b, int d) {}
            @Override public void afterTextChanged(android.text.Editable e) { check.run(); }
        });
        check.run();
        return page;
    }

    /** GitHub's own page, already filled in. */
    private String draft(EditText name, EditText about) {
        return new android.net.Uri.Builder().scheme("https").authority("github.com").path("new").appendQueryParameter("owner", GitHub.OWNER)
                .appendQueryParameter("name", GitHub.slug(name.getText().toString())).appendQueryParameter("description", about.getText().toString().trim())
                .appendQueryParameter("visibility", m.draftSecret ? "private" : "public").build().toString();
    }

    /**
     * @param secrets null if there are none to add, "" while they are on their way, "ok", or what is wrong
     */
    View created(String url, String secrets) {
        LinearLayout page = column(20, 12, 20, 32);
        page.addView(round(R.drawable.back, "Retour", v -> host.back()), at(0, 0));
        TextView title = words("C'est créé", 30, true, R.color.text);
        title.setAccessibilityHeading(true);
        page.addView(key("title", title), wide(0, 16));
        page.addView(key("url", words(url.replace("https://", ""), 16, true, R.color.accent)), wide(0, 6));
        page.addView(key("more", words("Ton dépôt est prêt, avec un README. L'app apparaîtra dans GitStore dès sa première release avec un fichier APK.", 15, false, R.color.mute)), wide(0, 10));
        if (secrets != null) {
            LinearLayout b = card(null);
            b.setPadding(px(18), px(14), px(18), px(14));
            boolean ok = secrets.equals("ok"), busy = secrets.isEmpty();
            TextView t = words(ok ? "Secrets de signature ajoutés" : busy ? "Ajout des secrets de signature…" : "Secrets non ajoutés", 16, true, ok ? R.color.good : busy ? R.color.text : R.color.bad);
            t.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            if (busy) Motion.pulse(t);
            b.addView(t);
            if (!ok && !busy) {
                b.addView(words(secrets, 14, false, R.color.mute), wide(0, 4));
                Pill again = new Pill(c).look("Réessayer", false);
                again.setOnClickListener(v -> host.addSecrets(url));
                b.addView(again, wide(0, 8));
            }
            page.addView(key("secrets" + (ok ? 1 : busy ? 0 : 2), b), wide(0, 18));
        }
        Pill copy = new Pill(c).look("Copier le lien", true), open = new Pill(c).look("Voir sur GitHub", false);
        copy.setOnClickListener(v -> host.copy(url));
        open.setOnClickListener(v -> host.web(url));
        page.addView(key("copy", copy), new LinearLayout.LayoutParams(-1, px(56)));
        ((LinearLayout.LayoutParams) copy.getLayoutParams()).topMargin = px(18);
        page.addView(key("open", open), new LinearLayout.LayoutParams(-1, px(56)));
        return page;
    }

    // Bricks

    private EditText field(String hint) {
        EditText f = new EditText(c);
        f.setHint(hint); f.setHintTextColor(c.getColor(R.color.mute)); f.setTextColor(c.getColor(R.color.text));
        f.setTypeface(text); f.setTextSize(16); f.setSingleLine(true);
        f.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        f.setBackground(shape(R.color.bg, R.color.line, 16)); f.setPadding(px(16), 0, px(16), 0); f.setMinHeight(px(52));
        return f;
    }

    int px(float v) { return Math.round(v * dp); }

    private static View key(String name, View v) { v.setTag(name); return v; }

    private LinearLayout row() { LinearLayout l = new LinearLayout(c); l.setGravity(Gravity.CENTER_VERTICAL); l.setBaselineAligned(false); return l; }

    private LinearLayout column(int l, int t, int r, int b) {
        LinearLayout v = new LinearLayout(c);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setPadding(px(l), px(t), px(r), px(b));
        return v;
    }

    private LinearLayout.LayoutParams wide(int side, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.leftMargin = p.rightMargin = px(side); p.topMargin = px(top);
        return p;
    }

    private LinearLayout.LayoutParams at(int left, int top) { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2); p.leftMargin = px(left); p.topMargin = px(top); return p; }
    private LinearLayout.LayoutParams side(int left) { return at(left, 0); }

    private TextView words(String s, float size, boolean strong, int color) {
        TextView t = new TextView(c);
        t.setText(s); t.setTextSize(size); t.setTypeface(strong ? bold : text); t.setTextColor(c.getColor(color));
        t.setLineSpacing(0, 1.08f);
        return t;
    }

    private TextView heading(String s) { TextView t = words(s, 19, true, R.color.text); t.setAccessibilityHeading(true); return t; }

    private TextView link(String s, View.OnClickListener does) {
        TextView t = words(s, 15, true, R.color.accent);
        t.setGravity(Gravity.CENTER_VERTICAL); t.setMinHeight(px(48)); t.setOnClickListener(does);
        return t;
    }

    private GradientDrawable shape(int fill, int edge, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(c.getColor(fill)); g.setCornerRadius(radius * dp);
        if (edge != 0) g.setStroke(Math.max(1, px(.8f)), c.getColor(edge));
        return g;
    }

    private LinearLayout card(View.OnClickListener does) {
        LinearLayout l = column(18, 16, 14, 16);
        GradientDrawable g = shape(R.color.card, R.color.line, 26);
        if (does == null) l.setBackground(g);
        else { l.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22808080), g, null)); l.setOnClickListener(does); Motion.press(l); }
        return l;
    }

    private View round(int glyph, String says, View.OnClickListener does) {
        ImageView v = glyph(glyph, R.color.text, 48);
        v.setPadding(px(12), px(12), px(12), px(12));
        GradientDrawable g = shape(R.color.card, R.color.line, 24);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33808080), g, null));
        v.setContentDescription(says);
        v.setOnClickListener(does);
        Motion.press(v);
        return v;
    }

    private ImageView glyph(int id, int color, int size) {
        ImageView v = new ImageView(c);
        v.setImageResource(id); v.setImageTintList(ColorStateList.valueOf(c.getColor(color)));
        v.setLayoutParams(new LinearLayout.LayoutParams(px(size), px(size)));
        v.setMinimumWidth(px(size)); v.setMinimumHeight(px(size));
        return v;
    }

    private View icon(Item a, int size) {
        ImageView v = new ImageView(c);
        Bitmap b = a.icon == null ? null : icons.computeIfAbsent(a.icon, BitmapFactory::decodeFile);
        if (b != null) v.setImageBitmap(b); else v.setBackground(shape(R.color.soft, 0, size / 4f));
        v.setLayoutParams(new LinearLayout.LayoutParams(px(size), px(size)));
        return v;
    }

    private void clip(View v, float radius) {
        v.setClipToOutline(true);
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View x, Outline o) { o.setRoundRect(0, 0, x.getWidth(), x.getHeight(), radius * dp); }
        });
    }

    static String size(long bytes) { return bytes < 1_000_000 ? Math.max(1, bytes / 1000) + " Ko" : String.format(Locale.FRANCE, "%.1f Mo", bytes / 1e6); }

    static String ago(long when) {
        long min = Math.max(0, System.currentTimeMillis() - when) / DateUtils.MINUTE_IN_MILLIS;
        if (min < 1) return "à l'instant";
        if (min < 60) return "il y a " + min + " min";
        if (min < 24 * 60) return "il y a " + min / 60 + " h";
        long days = min / (24 * 60);
        if (days < 30) return days == 1 ? "il y a 1 jour" : "il y a " + days + " jours";
        return "le " + DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.FRANCE).format(new Date(when));
    }

    static String android(int sdk) {
        switch (sdk) {
            case 26: return "Android 8"; case 27: return "Android 8.1"; case 28: return "Android 9"; case 29: return "Android 10"; case 30: return "Android 11";
            case 31: return "Android 12"; case 32: return "Android 12L"; default: return sdk < 26 ? "Android 7" : "Android " + (sdk - 20);
        }
    }
}
