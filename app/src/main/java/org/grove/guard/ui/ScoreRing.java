/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** The security score: a ring that fills to the score (animated), the number in the middle. */
public class ScoreRing extends View {
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), arc = new Paint(Paint.ANTI_ALIAS_FLAG), num = new Paint(Paint.ANTI_ALIAS_FLAG), cap = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private float shown;
    private int score = -1;

    public ScoreRing(Context c) {
        super(c);
        float w = Ui.dp(c, 10);
        track.setStyle(Paint.Style.STROKE); track.setStrokeWidth(w); track.setColor(Ui.LIGHT ? 0xFFE3E3E3 : 0xFF3A3A3A);
        arc.setStyle(Paint.Style.STROKE); arc.setStrokeWidth(w); arc.setStrokeCap(Paint.Cap.ROUND);
        num.setTextAlign(Paint.Align.CENTER); num.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD)); num.setColor(Ui.FG);
        num.setTextSize(Ui.dp(c, 30));
        cap.setTextAlign(Paint.Align.CENTER); cap.setColor(Ui.DIM); cap.setTextSize(Ui.dp(c, 11));
        setContentDescription("Security score");
    }

    /** -1 = still checking. */
    public void setScore(int s, int color) {
        arc.setColor(color);
        score = s;
        setContentDescription(s < 0 ? "Checking security" : "Security score " + s + " of 100");
        if (s < 0) { shown = 0; invalidate(); return; }
        ValueAnimator va = ValueAnimator.ofFloat(0, s);
        va.setDuration(700);
        va.setInterpolator(Ui.FLUENT);
        va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) { shown = (float) a.getAnimatedValue(); invalidate(); }
        });
        va.start();
    }

    @Override protected void onDraw(Canvas c) {
        float pad = track.getStrokeWidth() / 2 + 1;
        r.set(pad, pad, getWidth() - pad, getHeight() - pad);
        c.drawArc(r, 0, 360, false, track);
        if (shown > 0) c.drawArc(r, -90, 360f * shown / 100f, false, arc);
        float cy = getHeight() / 2f;
        c.drawText(score < 0 ? "…" : String.valueOf(Math.round(shown)), getWidth() / 2f, cy + num.getTextSize() * 0.3f, num);
        if (score >= 0) c.drawText("of 100", getWidth() / 2f, cy + num.getTextSize() * 0.3f + cap.getTextSize() * 1.5f, cap);
    }
}
