package io.github.vollab0.store;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A row of choices. The light part slides from one to the other, and the words it covers take its colour. */
final class Selector extends LinearLayout {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArgbEvaluator mix = new ArgbEvaluator();
    private final int on, off;
    private int chosen;
    private final float radius;
    private float left = -1, right = -1;
    private ValueAnimator move;

    Selector(Context c, int chosen) {
        super(c);
        this.chosen = chosen;
        radius = 20 * c.getResources().getDisplayMetrics().density;
        on = c.getColor(R.color.text); off = c.getColor(R.color.mute);
        paint.setColor(c.getColor(R.color.card));
        setWillNotDraw(false);
    }

    /** Moves to another choice without building the page again. */
    void choose(int i) { chosen = i; getChildAt(i).announceForAccessibility(((TextView) getChildAt(i)).getText()); from(this); }

    void from(Selector was) {
        if (move != null) move.cancel();
        View to = getChildAt(chosen);
        if (was.left < 0 || to == null || Math.abs(was.left - to.getLeft()) < 1 && Math.abs(was.right - to.getRight()) < 1) return;
        float a = was.left, b = was.right;
        place(a, b);
        move = ValueAnimator.ofFloat(0, 1);
        move.setDuration(320); move.setInterpolator(Motion.SOFT);
        move.addUpdateListener(x -> { float k = (float) x.getAnimatedValue(); place(a + (to.getLeft() - a) * k, b + (to.getRight() - b) * k); });
        move.start();
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (move == null || !move.isRunning()) place(getChildAt(chosen).getLeft(), getChildAt(chosen).getRight());
    }

    private void place(float l, float r) {
        left = l; right = r;
        for (int i = 0; i < getChildCount(); i++) {
            TextView v = (TextView) getChildAt(i);
            float covered = Math.max(0, Math.min(r, v.getRight()) - Math.max(l, v.getLeft())) / Math.max(1, v.getWidth());
            v.setTextColor((int) mix.evaluate(Math.min(1, covered), off, on));
        }
        invalidate();
    }

    @Override protected void onDraw(Canvas c) { c.drawRoundRect(left, getPaddingTop(), right, getHeight() - getPaddingBottom(), radius, radius, paint); }

    @Override protected void onDetachedFromWindow() { if (move != null) move.cancel(); super.onDetachedFromWindow(); }
}
