/*
 * Bastion — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Bastion contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** One very large number over a full-width line filled to its value (security score, battery share). */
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
        num.setTypeface(Ui.thin()); num.setTextSize(104 * d); num.setColor(Ui.FG); num.setLetterSpacing(-0.05f);
        small.setTextSize(15 * d); small.setColor(Ui.DIM);
    }

    /** -1 = not known yet. */
    public void set(int v, boolean danger) {
        num.setColor(danger ? Ui.RED : Ui.FG);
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

    @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), (int) (118 * d)); }

    @Override protected void onDraw(Canvas c) {
        float base = 90 * d, h = Math.max(1, d);
        String s = value < 0 ? "\u2013" : String.valueOf(Math.round(shown));
        num.getTextBounds(s, 0, 1, box);
        c.drawText(s, -box.left, base, num); // the digit itself starts at the edge
        if (value >= 0) c.drawText(unit, num.measureText(s) + 6 * d, base, small);
        float y = getHeight() - 4 * d;
        line.setColor(Ui.LINE);
        c.drawRect(0, y, getWidth(), y + h, line);
        line.setColor(num.getColor());
        c.drawRect(0, y - h / 2, getWidth() * Math.min(100, shown) / 100f, y + h * 1.5f, line);
    }
}
