package io.github.vollab0.store;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

/** Pull the page down and let go to refresh. The page follows the finger, and a round arrow shows in the gap. */
final class Pull extends FrameLayout {
    private static final long SHORTEST = 600; // a turn that is too quick looks like nothing happened
    private final View page;
    private final ImageView arrow;
    private final Runnable refresh;
    private final float dp, ready, far;
    private final int slop;
    private int finger = -1;
    private float downX, downY, from, offset;
    private boolean pulling, armed, turning;
    private long since;
    private ValueAnimator move, turn;
    private final Runnable close = () -> { stop(); slide(0); };

    Pull(Context c, View page, Runnable refresh) {
        super(c);
        this.page = page; this.refresh = refresh;
        dp = c.getResources().getDisplayMetrics().density;
        ready = 64 * dp; far = 130 * dp;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        arrow = new ImageView(c);
        arrow.setImageResource(R.drawable.refresh);
        arrow.setImageTintList(ColorStateList.valueOf(c.getColor(R.color.accent)));
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL); g.setColor(c.getColor(R.color.card)); g.setStroke(Math.max(1, Math.round(.8f * dp)), c.getColor(R.color.line));
        arrow.setBackground(g);
        int pad = Math.round(8 * dp), size = Math.round(40 * dp);
        arrow.setPadding(pad, pad, pad, pad);
        arrow.setVisibility(INVISIBLE);
        arrow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); // the button at the top says and does the same
        addView(page, new LayoutParams(-1, -1));
        addView(arrow, new LayoutParams(size, size, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
    }

    /** Called when the state changes: the arrow leaves once the refresh is over. */
    void busy(boolean still) {
        if (!turning || still) return;
        turning = false;
        postDelayed(close, Math.max(0, SHORTEST - (System.currentTimeMillis() - since)));
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                finger = e.getPointerId(0); downX = e.getX(); downY = e.getY(); pulling = false;
                return false;
            case MotionEvent.ACTION_MOVE:
                int i = e.findPointerIndex(finger);
                if (i < 0 || turn != null || page.canScrollVertically(-1)) return false;
                float dx = e.getX(i) - downX, dy = e.getY(i) - downY;
                if (dy <= slop || dy <= Math.abs(dx)) return false;
                if (move != null) move.cancel();
                pulling = true; armed = false; from = e.getY(i);
                return true;
            case MotionEvent.ACTION_POINTER_UP: change(e); return false;
            default: return false;
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!pulling) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                int i = e.findPointerIndex(finger);
                if (i < 0) return true;
                float way = Math.max(0, e.getY(i) - from);
                place(far * (1 - (float) Math.exp(-way / (1.5f * far)))); // harder and harder
                arrow.setRotation(way / dp * 1.6f);
                boolean now = offset >= ready;
                if (now && !armed) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                armed = now;
                return true;
            case MotionEvent.ACTION_POINTER_UP: change(e); return true;
            case MotionEvent.ACTION_UP:
                pulling = false;
                if (armed) start(); else slide(0);
                return true;
            case MotionEvent.ACTION_CANCEL: pulling = false; slide(0); return true;
            default: return true;
        }
    }

    /** The finger that was pulling is lifted while another stays. */
    private void change(MotionEvent e) {
        int up = e.getActionIndex();
        if (e.getPointerId(up) != finger) return;
        int other = up == 0 ? 1 : 0;
        from += e.getY(other) - e.getY(up); downX = e.getX(other); downY = e.getY(other);
        finger = e.getPointerId(other);
    }

    private void start() {
        turning = true; since = System.currentTimeMillis();
        slide(ready);
        float at = arrow.getRotation();
        turn = ObjectAnimator.ofFloat(arrow, ROTATION, at, at + 360);
        turn.setDuration(900); turn.setRepeatCount(ValueAnimator.INFINITE); turn.setInterpolator(new LinearInterpolator());
        turn.start();
        refresh.run();
    }

    private void stop() { if (turn != null) { turn.cancel(); turn = null; } }

    private void slide(float to) {
        if (move != null) move.cancel();
        move = ValueAnimator.ofFloat(offset, to);
        move.setDuration(240); move.setInterpolator(new DecelerateInterpolator(1.6f));
        move.addUpdateListener(a -> place((float) a.getAnimatedValue()));
        move.start();
    }

    private void place(float y) {
        offset = y;
        page.setTranslationY(y);
        float shown = Math.min(1, y / ready);
        arrow.setVisibility(y > 0 ? VISIBLE : INVISIBLE);
        arrow.setAlpha(shown); arrow.setScaleX(.5f + .5f * shown); arrow.setScaleY(.5f + .5f * shown);
        arrow.setTranslationY(page.getPaddingTop() + y / 2 + 8 * dp - arrow.getHeight() / 2f); // middle of the gap, below the status bar
    }

    @Override protected void onDetachedFromWindow() { removeCallbacks(close); stop(); if (move != null) move.cancel(); super.onDetachedFromWindow(); }
}
