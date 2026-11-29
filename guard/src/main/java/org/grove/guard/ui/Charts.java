/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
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

/** Small charts drawn to scale: a bar chart over the day, ranked horizontal bars, and a chain of route nodes. */
public final class Charts {
    private Charts() { }

    /** Columns (e.g. blocks per 2 hours); the busiest one is red. Labels under the axis. */
    public static final class Bars extends View {
        private final long[] v; private final String[] axis; private final int color, peak;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); private final TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final float d;
        public Bars(Context c, long[] values, String[] axisLabels, int color, int peakColor) {
            super(c); v = values; axis = axisLabels; this.color = color; peak = peakColor; d = c.getResources().getDisplayMetrics().density;
            t.setTextSize(10 * d); t.setColor(Ui.DIM);
            long sum = 0; for (long x : v) sum += x;
            setContentDescription("Chart of blocked lookups today, " + sum + " in total");
        }
        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), (int) (84 * d)); }
        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), top = 4 * d, base = getHeight() - 18 * d, gap = 3 * d;
            long max = 1; int maxI = -1;
            for (int i = 0; i < v.length; i++) if (v[i] > max || (maxI < 0 && v[i] > 0)) { max = Math.max(max, v[i]); maxI = i; }
            for (int i = 0; i < v.length; i++) if (v[i] == max && max > 0) maxI = i;
            float bw = (w - gap * (v.length - 1)) / v.length;
            p.setColor(Ui.STROKE | 0x20000000);
            cv.drawRect(0, base, w, base + Math.max(1, d), p);
            for (int i = 0; i < v.length; i++) {
                float h = v[i] == 0 ? 2 * d : Math.max(3 * d, (base - top) * v[i] / max);
                float x = i * (bw + gap);
                p.setColor(i == maxI && v[i] > 0 ? peak : color);
                p.setAlpha(v[i] == 0 ? 60 : 230);
                cv.drawRoundRect(new RectF(x, base - h, x + bw, base), 2 * d, 2 * d, p);
            }
            p.setAlpha(255);
            for (int i = 0; i < axis.length; i++) {
                float x = axis.length == 1 ? 0 : (w - t.measureText(axis[i])) * i / (axis.length - 1);
                cv.drawText(axis[i], x, getHeight() - 4 * d, t);
            }
        }
    }

    /** Ranked rows: icon, name, a bar scaled to the largest value, and the value. */
    public static final class Ranked extends View {
        public static final class Row { final Drawable icon; final String name, value; final float amount; final int color;
            public Row(Drawable icon, String name, float amount, String value, int color) { this.icon = icon; this.name = name; this.amount = amount; this.value = value; this.color = color; } }
        private final List<Row> rows; private final float d;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); private final TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG), tv = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        public Ranked(Context c, List<Row> rows) {
            super(c); this.rows = rows; d = c.getResources().getDisplayMetrics().density;
            t.setTextSize(13 * d); t.setColor(Ui.FG); tv.setTextSize(12 * d); tv.setColor(Ui.DIM); tv.setTextAlign(Paint.Align.RIGHT);
        }
        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), (int) (rows.size() * 34 * d + 4 * d)); }
        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), max = 0.0001f;
            for (Row r : rows) max = Math.max(max, r.amount);
            float ic = 24 * d, nameW = 96 * d, valW = 48 * d, bx = ic + 8 * d + nameW + 6 * d, bwMax = w - bx - valW - 6 * d;
            for (int i = 0; i < rows.size(); i++) {
                Row r = rows.get(i);
                float y = i * 34 * d + 5 * d, cy = y + ic / 2;
                if (r.icon != null) { r.icon.setBounds(0, (int) y, (int) ic, (int) (y + ic)); r.icon.draw(cv); }
                cv.drawText(TextUtils.ellipsize(r.name, t, nameW, TextUtils.TruncateAt.END).toString(), ic + 8 * d, cy + 4.5f * d, t);
                p.setColor(Ui.LIGHT ? 0xFFEDEDED : 0xFF3A3A3A);
                cv.drawRoundRect(new RectF(bx, cy - 5 * d, bx + bwMax, cy + 5 * d), 5 * d, 5 * d, p);
                p.setColor(r.color);
                cv.drawRoundRect(new RectF(bx, cy - 5 * d, bx + Math.max(10 * d, bwMax * r.amount / max), cy + 5 * d), 5 * d, 5 * d, p);
                cv.drawText(r.value, w, cy + 4.5f * d, tv);
            }
        }
    }

    /** A chain of rounded nodes joined by lines (e.g. Phone → Filter → WARP → Web), with a small note under some. */
    public static final class Route extends View {
        private final String[] names, notes; private final int[][] tones; private final float d;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); private final TextPaint t = new TextPaint(Paint.ANTI_ALIAS_FLAG), n = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        public Route(Context c, String[] names, String[] notes, int[][] tones) {
            super(c); this.names = names; this.notes = notes; this.tones = tones; d = c.getResources().getDisplayMetrics().density;
            t.setTextSize(11.5f * d); t.setFakeBoldText(true); t.setTextAlign(Paint.Align.CENTER);
            n.setTextSize(10.5f * d); n.setColor(Ui.DIM); n.setTextAlign(Paint.Align.CENTER);
            p.setStrokeWidth(2 * d);
        }
        @Override protected void onMeasure(int w, int h) { setMeasuredDimension(MeasureSpec.getSize(w), (int) (64 * d)); }
        @Override protected void onDraw(Canvas cv) {
            int k = names.length; float w = getWidth(), gap = 14 * d, nw = (w - gap * (k - 1)) / k, nh = 30 * d, y = 6 * d;
            for (int i = 0; i < k; i++) {
                float x = i * (nw + gap);
                if (i > 0) { p.setColor(tones[i - 1][0]); cv.drawLine(x - gap, y + nh / 2, x, y + nh / 2, p); }
                p.setColor(tones[i][1]);
                cv.drawRoundRect(new RectF(x, y, x + nw, y + nh), 8 * d, 8 * d, p);
                t.setColor(tones[i][0]);
                cv.drawText(TextUtils.ellipsize(names[i], t, nw - 6 * d, TextUtils.TruncateAt.END).toString(), x + nw / 2, y + nh / 2 + 4 * d, t);
                if (notes != null && i < notes.length && notes[i] != null)
                    cv.drawText(TextUtils.ellipsize(notes[i], n, nw + gap, TextUtils.TruncateAt.END).toString(), x + nw / 2, y + nh + 16 * d, n);
            }
        }
    }
}
