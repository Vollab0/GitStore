package io.github.vollab0.store;

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.StateListAnimator;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.graphics.Outline;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewTreeObserver;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ScrollView;

import java.util.HashMap;
import java.util.Map;

/**
 * How things move. A page is always built again from scratch: here its blocks are recognised by their tag, so that
 * they glide from their old place to the new one. An animation never changes where things end up, and nothing moves
 * when animations are turned off in Android's settings.
 */
final class Motion {
    static final TimeInterpolator SOFT = new PathInterpolator(.2f, 0, 0, 1);
    private Motion() {}

    static boolean on() { return ValueAnimator.areAnimatorsEnabled(); }

    /** A lighter touch: what is under the finger shrinks a little. */
    static void press(View v) {
        StateListAnimator s = new StateListAnimator();
        s.addState(new int[]{android.R.attr.state_pressed, android.R.attr.state_enabled}, scale(.965f, 90));
        s.addState(new int[]{}, scale(1, 220));
        v.setStateListAnimator(s);
    }

    private static Animator scale(float to, long time) {
        AnimatorSet both = new AnimatorSet();
        both.playTogether(ObjectAnimator.ofFloat(null, View.SCALE_X, to), ObjectAnimator.ofFloat(null, View.SCALE_Y, to));
        both.setDuration(time); both.setInterpolator(SOFT);
        return both;
    }

    /** Turns as long as the view is shown. The angle follows the clock, so a page built again does not make it jump. */
    static void spin(View v) { forever(v, View.ROTATION, 900, ValueAnimator.RESTART, new LinearInterpolator(), 0, 360); }

    /** Breathes while something is on its way. */
    static void pulse(View v) { forever(v, View.ALPHA, 750, ValueAnimator.REVERSE, null, 1, .45f); }

    private static void forever(View v, android.util.Property<View, Float> what, long time, int mode, TimeInterpolator how, float from, float to) {
        if (!on()) return;
        ObjectAnimator a = ObjectAnimator.ofFloat(v, what, from, to);
        a.setDuration(time); a.setRepeatCount(ValueAnimator.INFINITE); a.setRepeatMode(mode);
        if (how != null) a.setInterpolator(how);
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View x) { a.start(); a.setCurrentPlayTime(SystemClock.uptimeMillis() % (2 * time)); }
            @Override public void onViewDetachedFromWindow(View x) { a.cancel(); }
        });
        v.setTag(R.id.forever, a);
    }

    static void calm(View v) { Object a = v.getTag(R.id.forever); if (a != null) { ((Animator) a).cancel(); v.setTag(R.id.forever, null); } }

    private static final class Was { View view; float y, x, alpha; int height; }

    /**
     * Replaces what a page shows. Blocks with the same tag glide, new ones fade in, the others fade out.
     * @param side where new blocks come from: -1 left, 1 right, 0 from below
     * @param enter also animate when the page was empty
     */
    static void swap(ScrollView s, ViewGroup next, int side, boolean enter) {
        ViewGroup old = s.getChildCount() > 0 ? (ViewGroup) s.getChildAt(0) : null;
        int scroll = s.getScrollY(), seen = s.getHeight();
        boolean bare = old == null || old.getHeight() == 0; // nothing was on screen yet
        Map<Object, Was> before = new HashMap<>();
        if (old != null && on()) for (int i = 0; i < old.getChildCount(); i++) {
            View v = old.getChildAt(i);
            Was w = new Was();
            w.view = v; w.y = v.getTop() + v.getTranslationY() - scroll; w.x = v.getTranslationX(); w.alpha = v.getAlpha(); w.height = v.getHeight();
            if (v.getTag() != null && w.y < seen && w.y + w.height > 0) before.put(v.getTag(), w);
        }
        s.removeAllViews();
        s.addView(next, new FrameLayout.LayoutParams(-1, -2));
        s.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                if (s.getViewTreeObserver().isAlive()) s.getViewTreeObserver().removeOnPreDrawListener(this);
                if (next.getParent() != s) return true; // already replaced
                if (scroll > 0) s.scrollTo(0, scroll);
                if (on() && (!bare || enter)) play(s, old, next, before, side);
                return true;
            }
        });
    }

    private static void play(ScrollView s, ViewGroup old, ViewGroup next, Map<Object, Was> before, int side) {
        float dp = s.getResources().getDisplayMetrics().density;
        int scroll = s.getScrollY(), seen = s.getHeight(), fresh = 0;
        for (int i = 0; i < next.getChildCount(); i++) {
            View v = next.getChildAt(i);
            if (v.getTag() == null) continue;
            Was w = before.remove(v.getTag());
            float y = v.getTop() - scroll;
            if (w != null) {
                meet(w.view, v);
                if (Math.abs(w.y - y) < 1 && Math.abs(w.x) < 1 && w.alpha > .99f) continue;
                v.setTranslationY(w.y - y); v.setTranslationX(w.x); v.setAlpha(w.alpha);
                v.animate().translationY(0).translationX(0).alpha(1).setDuration(320).setInterpolator(SOFT);
            } else if (y < seen && y + v.getHeight() > 0) {
                v.setAlpha(0);
                if (side == 0) v.setTranslationY(18 * dp); else v.setTranslationX(side * 36 * dp);
                v.animate().alpha(1).translationY(0).translationX(0).setStartDelay(Math.min(fresh++, 8) * 35L).setDuration(300).setInterpolator(SOFT);
            }
        }
        if (old == null) return;
        for (Was w : before.values()) { // what is gone leaves a shadow for a moment
            View v = w.view;
            if (v.getParent() == old) old.removeView(v);
            v.animate().cancel();
            v.setTranslationY(w.y + scroll - v.getTop());
            next.getOverlay().add(v);
            v.animate().alpha(0).translationXBy(-side * 36 * dp).setStartDelay(0).setDuration(130).withEndAction(() -> next.getOverlay().remove(v));
        }
    }

    /** The parts inside a block that have something to remember: the selector, the buttons, the arrow. */
    private static void meet(View was, View now) {
        if (was instanceof Selector && now instanceof Selector) { ((Selector) now).from((Selector) was); return; }
        if (was instanceof Pill && now instanceof Pill) { ((Pill) now).from((Pill) was); return; }
        if ("again".equals(now.getTag()) && now.getTag(R.id.forever) == null && was.getRotation() % 360 != 0) {
            now.setRotation(was.getRotation() % 360); now.animate().rotation(360).setDuration(350).setInterpolator(SOFT); // ends its turn
        }
        if (!(was instanceof ViewGroup) || !(now instanceof ViewGroup)) return;
        ViewGroup a = (ViewGroup) was, b = (ViewGroup) now;
        for (int i = 0; i < b.getChildCount(); i++) {
            View v = b.getChildAt(i);
            View o = v.getTag() == null ? i < a.getChildCount() ? a.getChildAt(i) : null : a.findViewWithTag(v.getTag());
            if (o != null) meet(o, v);
        }
    }

    /** A page that opens out of a card, or folds back into it. Coordinates are those of the page. */
    static void unfold(ScrollView page, float[] card, float radius, boolean open, Runnable then) {
        float w = ((View) page.getParent()).getWidth(), h = ((View) page.getParent()).getHeight();
        float[] now = new float[1];
        page.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) {
                float k = 1 - now[0];
                o.setRoundRect(Math.round(card[0] * k), Math.round(card[1] * k), Math.round(w + (card[2] - w) * k), Math.round(h + (card[3] - h) * k), radius * k);
            }
        });
        page.setClipToOutline(true);
        ValueAnimator a = ValueAnimator.ofFloat(open ? 0 : 1, open ? 1 : 0);
        a.addUpdateListener(x -> {
            now[0] = (float) x.getAnimatedValue();
            page.invalidateOutline();
            page.setAlpha(Math.min(1, now[0] * 3));
            if (page.getChildCount() > 0) page.getChildAt(0).setTranslationY((1 - now[0]) * card[1]); // may have been built again meanwhile
        });
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator x) {
                page.setClipToOutline(false); page.setOutlineProvider(null); page.setAlpha(1); if (page.getChildCount() > 0) page.getChildAt(0).setTranslationY(0);
                if (then != null) then.run();
            }
        });
        a.setDuration(open ? 340 : 260); a.setInterpolator(SOFT);
        a.start();
    }
}
