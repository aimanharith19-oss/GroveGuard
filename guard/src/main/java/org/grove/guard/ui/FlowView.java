/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

/**
 * A small picture of where traffic goes: one source splits into two lanes that meet again at the end.
 * The lane in use is drawn in the accent colour with moving dots; the unused one is a faint dashed line.
 */
public final class FlowView extends View {
    public static final class Lane {
        final String title, detail; final boolean on;
        public Lane(String title, String detail, boolean on) { this.title = title; this.detail = detail; this.on = on; }
    }

    private final String src, dst;
    private final Lane[] lanes;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint tTitle = new TextPaint(Paint.ANTI_ALIAS_FLAG), tSub = new TextPaint(Paint.ANTI_ALIAS_FLAG), tNode = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Ui.Pal p;
    private final float d;
    private float phase;

    public FlowView(Context c, String src, String dst, Lane top, Lane bottom) {
        super(c);
        this.src = src; this.dst = dst; this.lanes = new Lane[]{top, bottom};
        p = Ui.pal(c);
        d = c.getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE); line.setStrokeWidth(2 * d); line.setStrokeCap(Paint.Cap.ROUND);
        tTitle.setTextSize(13 * d); tTitle.setFakeBoldText(true); tTitle.setColor(p.text);
        tSub.setTextSize(11 * d); tSub.setColor(p.sub);
        tNode.setTextSize(11 * d); tNode.setFakeBoldText(true); tNode.setTextAlign(Paint.Align.CENTER);
        dot.setColor(p.primary);
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), (int) (128 * d));
    }

    @Override protected void onDraw(Canvas cv) {
        float w = getWidth(), h = getHeight(), node = 58 * d, nh = 30 * d;
        float cy = h / 2, ly0 = 30 * d, ly1 = h - 30 * d;
        float lx = node + 18 * d, rx = w - node - 18 * d;
        boolean any = false;
        for (int i = 0; i < 2; i++) {
            Lane l = lanes[i];
            float y = i == 0 ? ly0 : ly1;
            Path path = new Path();
            path.moveTo(node, cy);
            path.cubicTo(node + 14 * d, cy, lx - 14 * d, y, lx, y);
            path.lineTo(rx, y);
            path.cubicTo(rx + 14 * d, y, w - node - 14 * d, cy, w - node, cy);
            line.setColor(l.on ? p.primary : (p.line));
            line.setPathEffect(l.on ? null : new DashPathEffect(new float[]{4 * d, 5 * d}, 0));
            cv.drawPath(path, line);
            if (l.on) {
                any = true;
                PathMeasure pm = new PathMeasure(path, false);
                float len = pm.getLength(), gap = 34 * d; float[] pos = new float[2];
                for (float s = (phase * gap) % gap; s < len; s += gap) { pm.getPosTan(s, pos, null); cv.drawCircle(pos[0], pos[1], 2.6f * d, dot); }
            }
            // lane label, centred above/below its line
            float tx = lx + 6 * d, avail = rx - lx - 12 * d;
            tTitle.setColor(l.on ? p.text : p.sub);
            String t = TextUtils.ellipsize(l.title, tTitle, avail, TextUtils.TruncateAt.END).toString();
            String s = TextUtils.ellipsize(l.detail, tSub, avail, TextUtils.TruncateAt.END).toString();
            if (i == 0) { cv.drawText(t, tx, y - 18 * d, tTitle); cv.drawText(s, tx, y - 5 * d, tSub); }
            else { cv.drawText(t, tx, y + 16 * d, tTitle); cv.drawText(s, tx, y + 29 * d, tSub); }
        }
        drawNode(cv, 0, cy - nh / 2, node, nh, src);
        drawNode(cv, w - node, cy - nh / 2, node, nh, dst);
        if (any) { phase += 0.025f; postInvalidateOnAnimation(); }
    }

    private void drawNode(Canvas cv, float x, float y, float w, float h, String label) {
        RectF r = new RectF(x, y, x + w, y + h);
        fill.setColor(p.container);
        cv.drawRoundRect(r, 8 * d, 8 * d, fill);
        tNode.setColor(p.onContainer);
        String s = TextUtils.ellipsize(label, tNode, w - 8 * d, TextUtils.TruncateAt.END).toString();
        cv.drawText(s, x + w / 2, y + h / 2 + 4 * d, tNode);
    }
}
