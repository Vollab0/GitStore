package io.github.vollab0.store;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.widget.Button;
import android.widget.TextView;

/** The button of an app. While it works, it fills up. */
final class Pill extends TextView {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path round = new Path();
    private final float dp;
    private float progress = -1;

    Pill(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        setTypeface(c.getResources().getFont(R.font.bold));
        setTextSize(14);
        setGravity(Gravity.CENTER);
        setMaxLines(1);
        setIncludeFontPadding(false);
        setMinHeight((int) (48 * dp)); // the finger's area; the shape is smaller
        setPadding((int) (18 * dp), 0, (int) (18 * dp), 0);
        setAccessibilityDelegate(new AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(android.view.View v, android.view.accessibility.AccessibilityNodeInfo i) {
                super.onInitializeAccessibilityNodeInfo(v, i); i.setClassName(Button.class.getName());
            }
        });
    }

    Pill look(String text, boolean strong) {
        Context c = getContext();
        progress = -1;
        setText(text);
        setTextColor(c.getColor(strong ? R.color.on_accent : R.color.text));
        int inset = (int) (5 * dp);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(c.getColor(strong ? R.color.accent : R.color.soft));
        shape.setCornerRadius(100 * dp);
        setBackground(new android.graphics.drawable.InsetDrawable(new RippleDrawable(ColorStateList.valueOf(0x33808080), shape, null), 0, inset, 0, inset));
        setPadding((int) (18 * dp), 0, (int) (18 * dp), 0); // the background brings its own
        return this;
    }

    void progress(String text, float value) {
        if (progress < 0) look(text, false); else if (!text.contentEquals(getText())) setText(text);
        progress = value;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (progress > 0) {
            float top = 5 * dp, bottom = getHeight() - top, r = (bottom - top) / 2;
            round.rewind();
            round.addRoundRect(0, top, getWidth(), bottom, r, r, Path.Direction.CW);
            canvas.save();
            canvas.translate(getScrollX(), getScrollY());
            canvas.clipPath(round);
            paint.setColor((getContext().getColor(R.color.accent) & 0xffffff) | 0x66000000);
            canvas.drawRect(0, top, getWidth() * progress, bottom, paint);
            canvas.restore();
        }
        super.onDraw(canvas);
    }
}
