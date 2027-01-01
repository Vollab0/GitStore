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
        void refresh(); void settings(); void back(); void open(Item a); void tab(int t); void updateAll();
        void install(Item a); void cancel(Item a); void launch(Item a); void uninstall(Item a); void web(String url);
        void picture(Bitmap b); void saveKey(EditText field, TextView answer); void forgetKey(); void notify(boolean on); void history(Item a);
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

    Screens(Context c, Model m, Host host) {
        this.c = c; this.m = m; this.host = host;
        dp = c.getResources().getDisplayMetrics().density;
        tight = c.getResources().getConfiguration().screenWidthDp / c.getResources().getConfiguration().fontScale < 340;
        bold = c.getResources().getFont(R.font.bold); text = c.getResources().getFont(R.font.text);
    }

    void tick() { for (Runnable r : live) r.run(); }
    void forget() { live.clear(); }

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
        if (m.looking) again.setAlpha(.45f);
        head.addView(again, side(8));
        head.addView(round(R.drawable.tune, "Réglages", v -> host.settings()), side(8));
        page.addView(head, wide(0, 0));

        List<Item> updates = m.updates();
        if (updates.size() > 1) page.addView(banner(updates), wide(0, 20));

        int here = 0;
        for (Item a : m.items) if (m.installed.containsKey(a.pkg)) here++;
        if (!m.items.isEmpty()) page.addView(tabs(tab, m.items.size(), here, updates.size()), wide(0, 20));

        int shown = 0;
        for (Item a : m.items) {
            if (tab == 1 && !m.installed.containsKey(a.pkg) || tab == 2 && !updates.contains(a)) continue;
            page.addView(appCard(a), wide(0, shown++ == 0 ? 16 : 12));
        }
        if (shown == 0) page.addView(empty(tab), wide(0, 48));

        if (m.keyRefused) page.addView(hint("Ta clé GitHub n'est plus acceptée", "Elle a sans doute expiré. Remplace-la pour suivre tes dépôts privés."), wide(0, 12));
        else if (!m.signedIn && !m.items.isEmpty() && tab == 0) page.addView(hint("Ajouter tes dépôts privés", "Comme Band 10, avec une clé GitHub."), wide(0, 12));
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
        LinearLayout t = row();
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
            if (i == tab) one.setBackground(shape(R.color.card, 0, 20));
            int n = i;
            one.setOnClickListener(v -> host.tab(n));
            t.addView(one, new LinearLayout.LayoutParams(0, px(42), new float[]{.85f, 1.05f, 1.5f}[i]));
        }
        return t;
    }

    private View appCard(Item a) {
        LinearLayout card = card(v -> host.open(a));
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

    private View hint(String title, String more) {
        LinearLayout h = card(v -> host.settings());
        h.setOrientation(LinearLayout.HORIZONTAL); h.setGravity(Gravity.CENTER_VERTICAL);
        h.addView(glyph(R.drawable.lock, R.color.mute, 24));
        LinearLayout t = column(0, 0, 0, 0);
        t.addView(words(title, 16, true, R.color.text));
        t.addView(words(more, 14, false, R.color.mute), wide(0, 1));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1); p.leftMargin = px(14); p.rightMargin = px(8);
        h.addView(t, p);
        h.addView(glyph(R.drawable.chevron, R.color.mute, 20));
        return h;
    }

    // One app

    /** @param pictures null while they load */
    View app(Item a, List<Bitmap> pictures, boolean allNotes) {
        LinearLayout page = column(0, 12, 0, 32);
        page.addView(round(R.drawable.back, "Retour", v -> host.back()), at(20, 0));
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
        page.addView(head, wide(20, 18));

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
        page.addView(buttons, wide(20, 16));

        String error = m.errors.get(a.pkg);
        if (error != null) page.addView(words(error, 15, false, R.color.bad), wide(20, 12));
        if (s == Model.State.OTHER_KEY) {
            LinearLayout w = card(null);
            w.addView(words("La version installée vient d'une autre source", 16, true, R.color.text));
            w.addView(words("Elle n'est pas signée avec la même clé que celle de GitHub, donc Android refuse la mise à jour. Il faut la désinstaller, puis l'installer d'ici. Ses données seront effacées : exporte-les avant si l'app le permet.", 14, false, R.color.mute), wide(0, 4));
            page.addView(w, wide(20, 16));
        }

        LinearLayout facts = row();
        facts.setGravity(Gravity.TOP);
        facts.addView(fact(a.name, "Version"), new LinearLayout.LayoutParams(0, -2, 1));
        facts.addView(fact(size(a.size), "Taille"), new LinearLayout.LayoutParams(0, -2, 1));
        facts.addView(fact(DateFormat.getDateInstance(DateFormat.SHORT, Locale.FRANCE).format(new Date(a.date)), "Publiée"), new LinearLayout.LayoutParams(0, -2, 1));
        facts.addView(fact(android(a.minSdk).replace("Android ", "") + "+", "Android"), new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(facts, wide(16, 20));

        if (pictures != null && !pictures.isEmpty()) page.addView(pictures(a, pictures), wide(0, 22));

        if (!a.about.isEmpty()) {
            page.addView(heading("À propos"), wide(20, 24));
            page.addView(words(a.about, 15, false, R.color.mute), wide(20, 4));
        }

        page.addView(heading("Nouveautés"), wide(20, 24));
        int n = 0;
        boolean since = true;
        for (Item.Release r : a.releases) {
            if (i != null && r.version.equals(i.name)) since = false;
            if (!allNotes && n == 3) break;
            n++;
            LinearLayout line = row();
            line.addView(words(r.version, 16, true, i != null && since && s == Model.State.UPDATE ? R.color.accent : R.color.text), new LinearLayout.LayoutParams(0, -2, 1));
            line.addView(words(ago(r.date), 13, false, R.color.mute));
            page.addView(line, wide(20, n == 1 ? 8 : 16));
            page.addView(words(r.notes.isEmpty() ? "Pas de détail pour cette version." : r.notes, 15, false, R.color.mute), wide(20, 2));
        }
        if (!allNotes && a.releases.size() > 3) page.addView(link("Voir tout l'historique", v -> host.history(a)), at(20, 6));

        LinearLayout end = card(null);
        end.setPadding(px(18), px(4), px(18), px(4));
        end.addView(link(a.secret ? "Voir sur GitHub (dépôt privé)" : "Voir sur GitHub", v -> host.web(a.page)), wide(0, 0));
        if (removable) {
            TextView out = link("Désinstaller", v -> host.uninstall(a));
            out.setTextColor(c.getColor(R.color.bad));
            end.addView(out, wide(0, 0));
        }
        page.addView(end, wide(20, 26));
        return page;
    }

    private View fact(String value, String name) {
        LinearLayout f = column(0, 0, 0, 0);
        TextView v = words(value, 16, true, R.color.text), n = words(name, 13, false, R.color.mute);
        v.setGravity(Gravity.CENTER); n.setGravity(Gravity.CENTER); v.setSingleLine(true); v.setFallbackLineSpacing(false); n.setFallbackLineSpacing(false);
        f.addView(v, wide(0, 0)); f.addView(n, wide(0, 1));
        return f;
    }

    private View pictures(Item a, List<Bitmap> pictures) {
        HorizontalScrollView s = new HorizontalScrollView(c);
        s.setTag("pictures"); s.setHorizontalScrollBarEnabled(false); s.setClipToPadding(false); s.setPadding(px(20), 0, px(20), 0);
        LinearLayout r = new LinearLayout(c);
        int n = 0;
        for (Bitmap b : pictures) {
            ImageView v = new ImageView(c);
            int h = px(300), w = Math.round(h * (float) b.getWidth() / b.getHeight());
            if (w < h * .46f) w = Math.round(h * .46f); // very tall: its top is enough here
            if (w > px(300)) { w = px(300); }
            v.setImageBitmap(b);
            v.setScaleType(ImageView.ScaleType.MATRIX);
            float k = b.getWidth() > b.getHeight() ? Math.min((float) w / b.getWidth(), (float) h / b.getHeight()) : (float) w / b.getWidth();
            android.graphics.Matrix fit = new android.graphics.Matrix();
            fit.setScale(k, k);
            if (k * b.getHeight() < h) fit.postTranslate((w - k * b.getWidth()) / 2, (h - k * b.getHeight()) / 2);
            v.setImageMatrix(fit);
            v.setBackground(shape(R.color.card, R.color.line, 18));
            clip(v, 18);
            v.setContentDescription("Capture " + (n + 1) + " de " + a.label);
            v.setOnClickListener(x -> host.picture(b));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
            if (n++ > 0) p.leftMargin = px(10);
            r.addView(v, p);
        }
        s.addView(r);
        return s;
    }

    // Settings

    static final String NEW_KEY = "https://github.com/settings/personal-access-tokens/new?name=GitStore&description=Lecture+des+apps&contents=read&expires_in=365";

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
            k.addView(words(m.keyRefused ? "GitHub n'accepte plus ta clé. Crées-en une nouvelle :" : "Pour voir les apps de tes dépôts privés, comme Band 10, il faut une clé GitHub en lecture seule :", 15, false, m.keyRefused ? R.color.bad : R.color.mute), wide(0, 4));
            String[] steps = {"Ouvre la page de création sur GitHub.", "Dans « Repository access », choisis tes dépôts privés ou « All repositories ».", "Dans les permissions, vérifie « Contents » en lecture seule (Read-only).", "Crée la clé, copie-la et colle-la ici."};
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
            EditText field = new EditText(c);
            field.setHint("Colle la clé ici"); field.setHintTextColor(c.getColor(R.color.mute)); field.setTextColor(c.getColor(R.color.text));
            field.setTypeface(text); field.setTextSize(16); field.setSingleLine(true);
            field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            field.setTransformationMethod(PasswordTransformationMethod.getInstance()); field.setTypeface(text);
            field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            field.setBackground(shape(R.color.bg, R.color.line, 16)); field.setPadding(px(16), 0, px(16), 0); field.setMinHeight(px(52));
            k.addView(field, wide(0, 8));
            TextView answer = words("", 14, false, R.color.bad);
            answer.setVisibility(View.GONE); answer.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            k.addView(answer, wide(0, 8));
            Pill save = new Pill(c).look("Enregistrer la clé", true);
            save.setOnClickListener(v -> host.saveKey(field, answer));
            k.addView(save, wide(0, 6));
        }
        page.addView(k, wide(0, 12));
        TextView v = words("GitStore " + m.version + "\nLes apps viennent des releases de github.com/" + GitHub.OWNER, 13, false, R.color.mute);
        v.setGravity(Gravity.CENTER);
        page.addView(v, wide(0, 22));
        return page;
    }

    // Bricks

    int px(float v) { return Math.round(v * dp); }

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
        else { l.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22808080), g, null)); l.setOnClickListener(does); }
        return l;
    }

    private View round(int glyph, String says, View.OnClickListener does) {
        ImageView v = glyph(glyph, R.color.text, 48);
        v.setPadding(px(12), px(12), px(12), px(12));
        GradientDrawable g = shape(R.color.card, R.color.line, 24);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33808080), g, null));
        v.setContentDescription(says);
        v.setOnClickListener(does);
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
