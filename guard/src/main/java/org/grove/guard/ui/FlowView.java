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
        java.util.List<android.graphics.drawable.Drawable> icons, riders, blockedRiders; String badge;
        /** App icons that travel along the line (the apps actually using it), instead of plain dots. */
        public Lane riders(java.util.List<android.graphics.drawable.Drawable> r) { riders = r; return this; }
        /** App icons that drop into the red "blocked" pill. */
        public Lane blockedRiders(java.util.List<android.graphics.drawable.Drawable> r) { blockedRiders = r; return this; }
        public Lane(String title, String detail, boolean on) { this.title = title; this.detail = detail; this.on = on; }
        /** App icons shown after the title (e.g. the apps that bypass). */
        public Lane icons(java.util.List<android.graphics.drawable.Drawable> i) { icons = i; return this; }
        /** A red count on the line, e.g. "56 blocked". */
        public Lane badge(String b) { badge = b; return this; }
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

    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) invalidate(); }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), (int) (128 * d));
    }

    @Override protected void onDraw(Canvas cv) {
        float w = getWidth(), h = getHeight(), node = 50 * d, nh = 30 * d;
        float cy = h / 2, ly0 = 30 * d, ly1 = h - 30 * d;
        float lx = node + 14 * d, rx = w - node - 14 * d;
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
                if (l.riders != null && !l.riders.isEmpty()) { // the apps themselves ride the line, one after another
                    float g2 = 46 * d, sz = 9 * d; int k = 0;
                    int first = (int) Math.floor(phase * gap / g2);
                    for (float s = (phase * gap) % g2; s < len; s += g2, k++) {
                        pm.getPosTan(s, pos, null);
                        android.graphics.drawable.Drawable ic = l.riders.get(Math.floorMod(k - first, l.riders.size()));
                        fill.setColor(p.card); cv.drawCircle(pos[0], pos[1], sz + 1.5f * d, fill);
                        ic.setBounds((int) (pos[0] - sz), (int) (pos[1] - sz), (int) (pos[0] + sz), (int) (pos[1] + sz)); ic.draw(cv);
                    }
                } else for (float s = (phase * gap) % gap; s < len; s += gap) { pm.getPosTan(s, pos, null); cv.drawCircle(pos[0], pos[1], 2.6f * d, dot); }
            }
            // lane label, centred above/below its line
            float tx = lx + 6 * d, avail = rx - lx - 12 * d;
            tTitle.setColor(l.on ? p.text : p.sub);
            String t = TextUtils.ellipsize(l.title, tTitle, avail, TextUtils.TruncateAt.END).toString();
            String s = TextUtils.ellipsize(l.detail, tSub, avail, TextUtils.TruncateAt.END).toString();
            float ty = i == 0 ? y - 18 * d : y + 16 * d;
            cv.drawText(t, tx, ty, tTitle);
            cv.drawText(s, tx, i == 0 ? y - 5 * d : y + 29 * d, tSub);
            if (l.icons != null && !l.icons.isEmpty()) { // app icons after the title
                float ix = tx + tTitle.measureText(t) + 6 * d, sz = 15 * d, top = ty - 12 * d;
                int shown = 0;
                for (android.graphics.drawable.Drawable ic : l.icons) {
                    if (ix + sz > rx + 10 * d || shown == 6) break;
                    ic.setBounds((int) ix, (int) top, (int) (ix + sz), (int) (top + sz));
                    ic.draw(cv);
                    ix += sz + 3 * d; shown++;
                }
                if (shown < l.icons.size()) cv.drawText("+" + (l.icons.size() - shown), ix, ty, tSub);
            }
            if (l.badge != null) { // blocked: a red branch from the lane into the empty middle, ending in a red pill
                tNode.setColor(0xFFFFFFFF);
                float mx = (lx + rx) / 2, bw = tNode.measureText(l.badge) + 16 * d, bh = 20 * d;
                line.setColor(p.danger); line.setPathEffect(new DashPathEffect(new float[]{3 * d, 3 * d}, 0));
                cv.drawLine(mx, y, mx, cy + (i == 0 ? -bh / 2 : bh / 2), line);
                if (l.blockedRiders != null && !l.blockedRiders.isEmpty() && l.on) { // a blocked app's icon drops into the pill
                    float end = cy + (i == 0 ? -bh / 2 : bh / 2), fr = (phase * 0.6f) % 1f, sz = 8 * d;
                    android.graphics.drawable.Drawable ic = l.blockedRiders.get((int) (phase * 0.6f) % l.blockedRiders.size());
                    float yy = y + (end - y) * fr;
                    ic.setAlpha((int) (255 * (1 - fr * 0.6f)));
                    ic.setBounds((int) (mx - sz), (int) (yy - sz), (int) (mx + sz), (int) (yy + sz)); ic.draw(cv);
                    ic.setAlpha(255);
                }
                fill.setColor(p.danger);
                cv.drawRoundRect(new RectF(mx - bw / 2, cy - bh / 2, mx + bw / 2, cy + bh / 2), bh / 2, bh / 2, fill);
                cv.drawText(l.badge, mx, cy + 4 * d, tNode);
            }
        }
        drawNode(cv, 0, cy - nh / 2, node, nh, src);
        drawNode(cv, w - node, cy - nh / 2, node, nh, dst);
        if (any && isShown() && hasWindowFocus()) { phase += 0.05f; postInvalidateDelayed(40); } // ~25 fps, only while you can see it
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
