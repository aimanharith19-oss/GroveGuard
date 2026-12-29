/*
 * Bastion — malware scanner, link guard and network filter for Android.
 * Copyright (C) 2026 Bastion contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

import java.util.List;

/** Charts in the accent colour: columns, ranked lines, and the route traffic takes. */
public final class Charts {
    private Charts() { }

    /** Grows a chart from nothing to full once, unless the same numbers were just shown (a page refresh shouldn't replay it). */
    private abstract static class Growing extends View {
        private static final java.util.HashSet<Integer> SHOWN = new java.util.HashSet<>();
        float grow = 1;
        private int key;
        Growing(Context c) { super(c); }
        void grows(int key) { this.key = key; if (!SHOWN.contains(key)) grow = 0; }
        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (grow > 0) return;
            if (SHOWN.size() > 60) SHOWN.clear();
            SHOWN.add(key);
            android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(0.02f, 1);
            a.setDuration(650); a.setStartDelay(80); a.setInterpolator(Ui.EMPHASIZED);
            a.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(android.animation.ValueAnimator x) { grow = (float) x.getAnimatedValue(); invalidate(); }
            });
            a.start();
        }
    }

    /** Round columns; the highest one in the accent colour, the rest softer. Labels under them. */
    public static final class Bars extends Growing {
        private final long[] v; private final String[] axis; private final float d;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); private final TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        public Bars(Context c, long[] values, String[] axisLabels) {
            super(c); v = values; axis = axisLabels; d = c.getResources().getDisplayMetrics().density;
            t.setTextSize(11 * d); t.setColor(Ui.DIM);
            long sum = 0; for (long x : v) sum += x;
            grows(java.util.Arrays.hashCode(v));
            setContentDescription("Chart of blocked lookups, " + sum + " in total");
        }
        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), (int) (124 * d)); }
        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), top = 4 * d, base = getHeight() - 24 * d, gap = (v.length > 20 ? 3 : 6) * d;
            long max = 0; int maxI = -1;
            for (int i = 0; i < v.length; i++) if (v[i] > 0 && v[i] >= max) { max = v[i]; maxI = i; }
            float bw = (w - gap * (v.length - 1)) / v.length;
            for (int i = 0; i < v.length; i++) {
                float h = v[i] == 0 ? 3 * d : Math.max(6 * d, (base - top) * v[i] / max * grow), x = i * (bw + gap);
                p.setColor(i == maxI ? Ui.ACC : v[i] == 0 ? Ui.HIGH : Ui.TONE);
                float r = Math.min(Math.min(bw / 2, h / 2), 10 * d);
                cv.drawRoundRect(x, base - h, x + bw, base, r, r, p);
            }
            for (int i = 0; i < axis.length; i++) {
                float x = axis.length == 1 ? 0 : (w - t.measureText(axis[i])) * i / (axis.length - 1);
                cv.drawText(axis[i], x, getHeight() - 5 * d, t);
            }
        }
    }

    /** Ranked rows: icon, name, value, and a round bar under them as long as the value. */
    public static final class Ranked extends Growing {
        public static final class Row { final Drawable icon; final String name, value; final float amount;
            public Row(Drawable icon, String name, float amount, String value) { this.icon = icon; this.name = name; this.amount = amount; this.value = value; } }
        private final List<Row> rows; private final float d;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); private final TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG), tv = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        public Ranked(Context c, List<Row> rows) {
            super(c); this.rows = rows; d = c.getResources().getDisplayMetrics().density;
            int key = 7; for (Row r : rows) key = key * 31 + (r.name + r.amount).hashCode();
            grows(key);
            t.setTextSize(15 * d); t.setColor(Ui.FG); tv.setTextSize(14 * d); tv.setColor(Ui.DIM); tv.setTextAlign(Paint.Align.RIGHT);
        }
        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), (int) (rows.size() * 54 * d)); }
        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), max = 0.0001f, ic = 22 * d, tx = ic + 14 * d;
            for (Row r : rows) max = Math.max(max, r.amount);
            for (int i = 0; i < rows.size(); i++) {
                Row r = rows.get(i);
                float y = i * 54 * d, cy = y + 22 * d;
                if (r.icon != null) { r.icon.setBounds(0, (int) (cy - ic / 2), (int) ic, (int) (cy + ic / 2)); r.icon.draw(cv); }
                float room = w - tx - tv.measureText(r.value) - 12 * d;
                cv.drawText(TextUtils.ellipsize(r.name, t, room, TextUtils.TruncateAt.END).toString(), tx, cy + 5 * d, t);
                cv.drawText(r.value, w, cy + 5 * d, tv);
                float b0 = y + 41 * d, b1 = y + 47 * d;
                p.setColor(Ui.HIGH);
                cv.drawRoundRect(0, b0, w, b1, 3 * d, 3 * d, p);
                p.setColor(i == 0 ? Ui.ACC : Ui.mix(Ui.ACC, Ui.TONE, 0.5f));
                cv.drawRoundRect(0, b0, Math.max(6 * d, w * r.amount / max * grow), b1, 3 * d, 3 * d, p);
            }
        }
    }

    /** Stops on one line (Phone, Filter, WARP, Web): filled where traffic is handled, hollow where it isn't. */
    public static final class Route extends View {
        private final String[] names, notes; private final boolean[] on; private final float d;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); private final TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG), n = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        public Route(Context c, String[] names, String[] notes, boolean[] on) {
            super(c); this.names = names; this.notes = notes; this.on = on; d = c.getResources().getDisplayMetrics().density;
            t.setTextSize(13 * d); t.setColor(Ui.FG); n.setTextSize(11.5f * d); n.setColor(Ui.DIM);
        }
        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), (int) (66 * d)); }
        @Override protected void onDraw(Canvas cv) {
            int k = names.length; float w = getWidth(), r = 7 * d, y = 12 * d;
            p.setStyle(Paint.Style.FILL); p.setColor(Ui.TONE);
            cv.drawRoundRect(r, y - 1.5f * d, w - r, y + 1.5f * d, 1.5f * d, 1.5f * d, p);
            for (int i = 0; i < k; i++) {
                float f = i / (float) (k - 1), x = r + (w - 2 * r) * f;
                p.setStyle(Paint.Style.FILL); p.setColor(on[i] ? Ui.ACC : Ui.CARD);
                cv.drawCircle(x, y, r, p);
                if (!on[i]) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2 * d); p.setColor(Ui.FAINT); cv.drawCircle(x, y, r - 0.75f * d, p); }
                Paint.Align al = i == 0 ? Paint.Align.LEFT : i == k - 1 ? Paint.Align.RIGHT : Paint.Align.CENTER;
                t.setTextAlign(al); n.setTextAlign(al);
                float tx = i == 0 ? 0 : i == k - 1 ? w : x;
                cv.drawText(names[i], tx, y + 26 * d, t);
                if (notes[i] != null) cv.drawText(TextUtils.ellipsize(notes[i], n, w / (k - 1) - 4 * d, TextUtils.TruncateAt.END).toString(), tx, y + 43 * d, n);
            }
        }
    }
}
