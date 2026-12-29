/*
 * Bastion — malware scanner, link guard and network filter for Android.
 * Copyright (C) 2026 Bastion contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** One very large number over a thick rounded bar filled to its value (security score, battery share). */
public class Score extends View {
    private final Paint num = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint();
    private final float d;
    private final String unit;
    private float shown;
    private final android.graphics.Rect box = new android.graphics.Rect();
    private int value = -1;
    private static int last = -1; // the number only counts up when it changed

    public Score(Context c, String unit) {
        super(c);
        this.unit = unit;
        d = c.getResources().getDisplayMetrics().density;
        num.setTypeface(Ui.semibold()); num.setTextSize(88 * d); num.setColor(Ui.ACC); num.setLetterSpacing(-0.04f);
        small.setTextSize(15 * d); small.setColor(Ui.DIM);
    }

    /** -1 = not known yet. */
    public void set(int v, boolean danger) {
        num.setColor(danger ? Ui.RED : Ui.ACC);
        value = v;
        setContentDescription(v < 0 ? "Checking" : v + " " + unit);
        if (v < 0 || v == last) { shown = Math.max(0, v); invalidate(); return; }
        last = v;
        ValueAnimator va = ValueAnimator.ofFloat(0, v);
        va.setDuration(700);
        va.setInterpolator(Ui.SPRING);
        va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) { shown = (float) a.getAnimatedValue(); invalidate(); }
        });
        va.start();
    }

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), (int) (108 * d)); }

    @Override protected void onDraw(Canvas c) {
        float base = 70 * d;
        String s = value < 0 ? "\u2013" : String.valueOf(Math.round(shown));
        num.getTextBounds(s, 0, 1, box);
        c.drawText(s, -box.left, base, num); // the digit itself starts at the edge
        if (value >= 0) c.drawText(unit, num.measureText(s) + 6 * d, base, small);
        float r = 6 * d, y = getHeight() - r, w = getWidth(), x = w * Math.min(100, Math.max(0, shown)) / 100f; // Material's progress bar: two parts with a gap, a dot at the end
        line.setAntiAlias(true);
        if (x < w - 14 * d) {
            line.setColor(Ui.TONE);
            c.drawRoundRect(x > 0 ? x + 4 * d : 0, y - r, w, y + r, r, r, line);
            line.setColor(num.getColor());
            c.drawCircle(w - r, y, 2 * d, line);
        }
        line.setColor(num.getColor());
        if (x > 0) c.drawRoundRect(0, y - r, Math.max(2 * r, x), y + r, r, r, line);
    }
}
