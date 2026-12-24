/*
 * Bastion — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Bastion contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.ui;

import android.animation.TimeInterpolator;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.grove.guard.Prefs;

import java.util.Locale;

/**
 * Bastion's look: black and white, edge to edge. No cards, tiles or colours — full-width rows split by hairlines, thin line
 * icons, large plain type and a lot of empty space. White (black in the light theme) marks what is on or selected; grey is
 * secondary; red is used for one thing only: real danger.
 */
public final class Ui {
    private Ui() { }

    /** Space between the screen's edge and text. */
    public static final int GUTTER = 22;

    /**
     * Real spring physics (a damped harmonic oscillator), the way iOS animates: things move with momentum and settle
     * naturally instead of following a fixed curve. response = how long one swing takes (s), damping 1 = no overshoot.
     */
    public static final class Spring implements TimeInterpolator {
        private final double zeta, w0, wd, total; public final long ms;
        public Spring(double response, double damping) {
            zeta = damping; w0 = 2 * Math.PI / response; wd = w0 * Math.sqrt(Math.max(1e-6, 1 - zeta * zeta));
            total = Math.log(1000) / (zeta * w0); // until it's within 0.1% of where it's going
            ms = Math.round(total * 1000);
        }
        @Override public float getInterpolation(float f) {
            if (f >= 1f) return 1f;
            double t = f * total, e = Math.exp(-zeta * w0 * t);
            return (float) (1 - e * (Math.cos(wd * t) + zeta * w0 / wd * Math.sin(wd * t)));
        }
    }
    /** Smooth, no visible bounce: pages, lists, most movement. */
    public static final Spring SPRING = new Spring(0.42, 0.88);
    /** Quick and firm: pressing, small state changes. */
    public static final Spring SNAPPY = new Spring(0.26, 0.92);
    /** A little life: things that pop in (dialogs, tiles, released presses). */
    public static final Spring BOUNCY = new Spring(0.38, 0.68);

    /** Animates a number up from 0 (or from what's shown) to its value. */
    public static void countUp(final TextView t, final long to, final String suffix) {
        if (to <= 0) { t.setText(java.text.NumberFormat.getInstance().format(to) + suffix); return; }
        android.animation.ValueAnimator va = android.animation.ValueAnimator.ofFloat(0f, 1f);
        va.setDuration(Math.min(900, SPRING.ms + 200)); va.setInterpolator(SPRING);
        va.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(android.animation.ValueAnimator a) {
                t.setText(java.text.NumberFormat.getInstance().format(Math.round(to * (float) a.getAnimatedValue())) + suffix);
            }
        });
        va.start();
    }

    /** Theme colours, set by {@link #apply}: background, text, secondary text, hairlines, pressed, unselected chart bars, danger. */
    public static int BG = 0xFF000000, FG = 0xFFFFFFFF, DIM = 0xFF8E8E8E, LINE = 0xFF242424, PRESS = 0x1FFFFFFF, FAINT = 0xFF4A4A4A, RED = 0xFFFF453A;
    public static boolean LIGHT = false;

    /** 0 = follow the phone, 1 = black (default), 2 = white. */
    public static int themeMode(Context c) { return Prefs.sp(c).getInt("theme", 1); }

    /** Picks black or white for this screen (call in every activity's onCreate, before building views). */
    public static void apply(android.app.Activity a) {
        int m = themeMode(a);
        LIGHT = m == 2 || (m == 0 && (a.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                != android.content.res.Configuration.UI_MODE_NIGHT_YES);
        BG = LIGHT ? 0xFFFFFFFF : 0xFF000000;
        FG = LIGHT ? 0xFF000000 : 0xFFFFFFFF;
        DIM = LIGHT ? 0xFF6B6B6B : 0xFF8E8E8E;
        LINE = LIGHT ? 0xFFE2E2E2 : 0xFF242424;
        PRESS = LIGHT ? 0x14000000 : 0x1FFFFFFF;
        FAINT = LIGHT ? 0xFFBDBDBD : 0xFF4A4A4A;
        RED = LIGHT ? 0xFFD70015 : 0xFFFF453A;
        android.view.Window w = a.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(BG));
        w.setStatusBarColor(BG);
        w.setNavigationBarColor(BG);
        int f = w.getDecorView().getSystemUiVisibility() & ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        if (LIGHT) f |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        w.getDecorView().setSystemUiVisibility(f);
    }

    /** Colours by meaning. "warn" is plain text colour: it stands out from the grey around it without another hue. */
    public static final class Pal { public int text, sub, line, primary, danger, warn; }

    public static Pal pal(Context c) {
        Pal p = new Pal();
        p.text = FG; p.sub = DIM; p.line = LINE; p.primary = FG; p.danger = RED; p.warn = FG;
        return p;
    }

    public static int mix(int a, int b, float t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF, br = (b >> 16) & 0xFF, bgc = (b >> 8) & 0xFF, bb = b & 0xFF;
        return 0xFF000000 | (Math.round(ar + (br - ar) * t) << 16) | (Math.round(ag + (bgc - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
    }

    public static int alpha(int color, float a) { return (Math.round(a * 255) << 24) | (color & 0xFFFFFF); }

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    public static Typeface regular() { return Typeface.create("sans-serif", Typeface.NORMAL); }

    public static Typeface semibold() { return Typeface.create("sans-serif-medium", Typeface.NORMAL); }

    /** Large numbers. */
    public static Typeface thin() { return Typeface.create("sans-serif-light", Typeface.NORMAL); }

    public static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        return g;
    }

    /** A hairline outline (pills, dialogs). */
    public static GradientDrawable outline(Context c, int fill, int stroke, float radiusPx) {
        GradientDrawable g = round(fill, radiusPx);
        g.setStroke(Math.max(1, dp(c, 1)), stroke);
        return g;
    }

    public static Drawable ripple(Context c, float radius) {
        return new RippleDrawable(ColorStateList.valueOf(PRESS), null, round(0xFFFFFFFF, radius));
    }

    /** Sentence case ("Scan now"); web addresses stay as they are. */
    static String sentence(String s) {
        if (s == null || s.isEmpty()) return s;
        String first = s.split("[ /]", 2)[0];
        int dot = first.indexOf('.');
        if (s.startsWith("http") || dot > 0 && dot < first.length() - 1) return s;
        return s.substring(0, 1).toUpperCase(Locale.getDefault()) + s.substring(1);
    }

    // ---------------------------------------------------------------- motion

    /** Press: the control settles in slightly while held and springs back. Keeps normal clicks working. */
    public static void press(final View v) {
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View view, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: {
                        float s = view.getWidth() > dp(view.getContext(), 240) ? 0.98f : 0.95f;
                        view.animate().scaleX(s).scaleY(s).setDuration(SNAPPY.ms).setInterpolator(SNAPPY).start();
                        break;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        view.animate().scaleX(1).scaleY(1).setDuration(BOUNCY.ms).setInterpolator(BOUNCY).start();
                        break;
                    default: break;
                }
                return false; // let the click / long-click through
            }
        });
    }

    /** Entrance: items rise 24dp and fade in, one shortly after another. */
    public static void feather(ViewGroup g) {
        int n = Math.min(g.getChildCount(), 8); // only what's on screen: fewer animations, no stutter
        float dy = dp(g.getContext(), 28);
        for (int i = 0; i < n; i++) {
            View v = g.getChildAt(i);
            v.setAlpha(0f);
            v.setTranslationY(dy + i * dp(g.getContext(), 6)); // later items start a little further down: a wave, not a block
            v.setScaleX(0.98f); v.setScaleY(0.98f);
            v.animate().alpha(1f).translationY(0).scaleX(1f).scaleY(1f).setStartDelay(i * 24L).setDuration(SPRING.ms).setInterpolator(SPRING).withLayer().start();
        }
    }

    // ---------------------------------------------------------------- layout

    public static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }

    public static LinearLayout.LayoutParams lpW(float weight) { return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight); }

    public static LinearLayout.LayoutParams margins(Context c, LinearLayout.LayoutParams lp, int l, int t, int r, int b) {
        lp.setMargins(dp(c, l), dp(c, t), dp(c, r), dp(c, b));
        return lp;
    }

    /** A full-width row: touches both edges of the screen. */
    public static final class Row extends LinearLayout {
        public Row(Context c) { super(c); setOrientation(HORIZONTAL); setGravity(Gravity.CENTER_VERTICAL); }
    }

    /** Rows one under another, split by hairlines. Anything that isn't a row (text, chips, fields) is set in from the edges. */
    public static final class Group extends LinearLayout {
        private final android.graphics.Paint line = new android.graphics.Paint();
        private final int g;
        public Group(Context c) {
            super(c);
            setOrientation(VERTICAL);
            g = dp(c, GUTTER);
            line.setColor(LINE);
        }
        @Override public void addView(View child, int index, ViewGroup.LayoutParams lp) {
            if (!(child instanceof Row)) {
                LinearLayout.LayoutParams m = lp instanceof LinearLayout.LayoutParams ? (LinearLayout.LayoutParams) lp : new LinearLayout.LayoutParams(lp);
                m.leftMargin = Math.max(m.leftMargin, g);
                m.rightMargin = Math.max(m.rightMargin, g);
                if (getChildCount() > 0) m.topMargin = Math.max(m.topMargin, dp(getContext(), 6));
                lp = m;
            }
            super.addView(child, index, lp);
        }
        @Override protected void dispatchDraw(android.graphics.Canvas cv) {
            super.dispatchDraw(cv);
            float h = Math.max(1, dp(getContext(), 0.75f));
            View prev = null;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                if (v instanceof Row && prev instanceof Row) cv.drawRect(g, v.getTop(), getWidth() - g, v.getTop() + h, line);
                prev = v;
            }
        }
    }

    /** A group of rows. */
    public static LinearLayout card(Context c) {
        Group l = new Group(c);
        l.setPadding(0, dp(c, 2), 0, dp(c, 6));
        l.setLayoutParams(lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return l;
    }

    public static TextView text(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    public static TextView title(Context c, String s, float sp) {
        TextView t = text(c, sentence(s), sp, FG);
        t.setTypeface(semibold());
        return t;
    }

    /** Small grey heading above a group. */
    public static TextView section(Context c, String s) {
        TextView t = text(c, sentence(s), 13, DIM);
        t.setPadding(dp(c, GUTTER), dp(c, 34), dp(c, GUTTER), dp(c, 8));
        return t;
    }

    /** Small grey paragraph under a group. */
    public static TextView note(Context c, String s) {
        TextView t = text(c, s, 12.5f, DIM);
        t.setLineSpacing(0, 1.15f);
        t.setPadding(dp(c, GUTTER), dp(c, 8), dp(c, GUTTER), dp(c, 8));
        return t;
    }

    /** Page heading: the title large, one grey line under it. */
    public static LinearLayout heading(Context c, String title, String sub) {
        LinearLayout l = col(c);
        l.setPadding(dp(c, GUTTER), dp(c, 4), dp(c, GUTTER), dp(c, 14));
        TextView t = title(c, title, 32);
        t.setLetterSpacing(-0.02f);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        l.addView(t);
        if (sub != null && !sub.isEmpty()) {
            TextView s = text(c, sub, 14, DIM);
            s.setPadding(0, dp(c, 6), 0, 0);
            l.addView(s);
        }
        return l;
    }

    public static ImageView icon(Context c, int res, int tint, int sizeDp) {
        ImageView iv = new ImageView(c);
        Drawable d = c.getDrawable(res).mutate();
        d.setTint(tint);
        iv.setImageDrawable(d);
        iv.setLayoutParams(lp(dp(c, sizeDp), dp(c, sizeDp)));
        return iv;
    }

    /** An icon as a Drawable, in secondary grey (chart rows). */
    public static Drawable glyph(Context c, int res) {
        Drawable d = c.getDrawable(res).mutate();
        d.setTint(DIM);
        return d;
    }

    /** {@code style}: 0 = filled, 1 = outlined, 2 = text only, 3 = danger. */
    public static TextView button(Context c, String label, int style, View.OnClickListener l) {
        TextView b = text(c, sentence(label), 15, FG);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 18), 0, dp(c, 18), 0);
        b.setSingleLine(); // resets the minimum height, so it goes first
        b.setMinHeight(dp(c, 44));
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setTypeface(semibold());
        float r = dp(c, 28);
        if (style == 0) { b.setBackground(round(FG, r)); b.setTextColor(BG); }
        else if (style == 3) { b.setBackground(round(RED, r)); b.setTextColor(0xFFFFFFFF); }
        else if (style == 1) b.setBackground(outline(c, 0, FAINT, r));
        else b.setBackground(ripple(c, r));
        b.setOnClickListener(l);
        press(b);
        return b;
    }

    /** Main action of a page: full width. */
    public static TextView bigButton(Context c, String label, int style, View.OnClickListener l) {
        TextView b = button(c, label, style, l);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        b.setMinHeight(dp(c, 54));
        return b;
    }

    /** One row: thin icon, title, grey line under it, and a switch or arrow. The switch is the row's tag. */
    public static LinearLayout item(Context c, int iconRes, String title, String sub, Boolean checked, View.OnClickListener l) {
        Row r = new Row(c);
        r.setPadding(dp(c, GUTTER), dp(c, 15), dp(c, GUTTER), dp(c, 15));
        r.setMinimumHeight(dp(c, 66));
        r.setLayoutParams(lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (iconRes != 0) {
            View ic = icon(c, iconRes, FG, 22);
            r.addView(ic);
            ((LinearLayout.LayoutParams) ic.getLayoutParams()).rightMargin = dp(c, 18);
        }
        LinearLayout t = col(c);
        t.addView(text(c, sentence(title), 16, FG));
        TextView st = null;
        if (sub != null) {
            st = text(c, sub, 13, DIM);
            st.setPadding(0, dp(c, 2), 0, 0);
            t.addView(st);
        }
        r.addView(t, lpW(1));
        if (checked != null) {
            Switch s = new Switch(c);
            s.setChecked(checked);
            s.setClickable(false);
            s.setFocusable(false);
            styleSwitch(c, s);
            LinearLayout.LayoutParams sl = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sl.leftMargin = dp(c, 16);
            r.addView(s, sl);
            r.setTag(s);
        } else if (l != null) {
            TextView chev = text(c, "\u203A", 20, FAINT);
            chev.setPadding(dp(c, 14), 0, 0, dp(c, 2));
            r.addView(chev);
        }
        r.setTag(org.grove.guard.R.id.tag_sub, st);
        if (l != null) {
            r.setOnClickListener(l);
            r.setForeground(ripple(c, 0));
        }
        return r;
    }

    public static Switch switchOf(View item) { return (Switch) item.getTag(); }

    public static TextView subOf(View item) { return (TextView) item.getTag(org.grove.guard.R.id.tag_sub); }

    /** Half a switch (the track or the knob), drawn flat: filled when on, outlined when off. */
    private static final class SwitchPart extends Drawable {
        private final boolean knob; private final float d; private boolean on, off;
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private int alpha = 255;
        SwitchPart(Context c, boolean knob) { this.knob = knob; d = c.getResources().getDisplayMetrics().density; }
        @Override public int getIntrinsicWidth() { return Math.round((knob ? 26 : 46) * d); }
        @Override public int getIntrinsicHeight() { return Math.round(26 * d); }
        @Override public boolean isStateful() { return true; }
        @Override protected boolean onStateChange(int[] st) {
            boolean c = false, e = false;
            for (int x : st) { if (x == android.R.attr.state_checked) c = true; if (x == android.R.attr.state_enabled) e = true; }
            if (c == on && e != off) return false;
            on = c; off = !e;
            invalidateSelf();
            return true;
        }
        @Override public void draw(android.graphics.Canvas cv) {
            android.graphics.Rect b = getBounds();
            float cy = b.exactCenterY(), h = 13 * d;
            p.setStyle(android.graphics.Paint.Style.FILL);
            if (knob) {
                p.setColor(on ? BG : DIM); p.setAlpha(off ? alpha / 2 : alpha);
                cv.drawCircle(b.exactCenterX(), cy, (on ? 9 : 7) * d, p);
                return;
            }
            float in = on ? 0 : 0.75f * d;
            if (!on) { p.setStyle(android.graphics.Paint.Style.STROKE); p.setStrokeWidth(1.5f * d); }
            p.setColor(on ? FG : FAINT); p.setAlpha(off ? alpha / 2 : alpha);
            cv.drawRoundRect(b.left + in, cy - h + in, b.right - in, cy + h - in, h, h, p);
        }
        @Override public void setAlpha(int a) { alpha = a; invalidateSelf(); }
        @Override public void setColorFilter(android.graphics.ColorFilter f) { p.setColorFilter(f); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    public static void styleSwitch(Context c, Switch s) {
        s.setBackground(null);
        s.setShowText(false);
        s.setThumbTintList(null);
        s.setTrackTintList(null);
        s.setSwitchMinWidth(dp(c, 46));
        s.setThumbTextPadding(0);
        s.setTrackDrawable(new SwitchPart(c, false));
        s.setThumbDrawable(new SwitchPart(c, true));
    }

    /** Pick-one pill: filled when selected, outlined otherwise. */
    public static TextView chip(Context c, String label, boolean on, View.OnClickListener l) {
        TextView t = text(c, sentence(label), 14, on ? BG : FG);
        t.setBackground(on ? round(FG, dp(c, 20)) : outline(c, 0, LINE, dp(c, 20)));
        t.setPadding(dp(c, 16), dp(c, 8), dp(c, 16), dp(c, 9));
        t.setOnClickListener(l);
        if (l != null) press(t);
        LinearLayout.LayoutParams lp = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(c, 4), dp(c, 8), dp(c, 4));
        t.setLayoutParams(lp);
        return t;
    }

    /** Text box: a line to write on, white while typing. */
    public static EditText field(Context c, String hint, String value) {
        final EditText e = new EditText(c);
        e.setHint(hint == null ? null : sentence(hint));
        e.setText(value);
        e.setTextColor(FG);
        e.setHintTextColor(DIM);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        e.setSingleLine();
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        final GradientDrawable line = round(FAINT, 0);
        final android.graphics.drawable.LayerDrawable bg = new android.graphics.drawable.LayerDrawable(new Drawable[]{line});
        bg.setLayerGravity(0, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL);
        bg.setLayerHeight(0, Math.max(1, dp(c, 1)));
        e.setBackground(bg);
        e.setPadding(0, dp(c, 12), 0, dp(c, 12));
        e.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean has) { line.setColor(has ? FG : FAINT); }
        });
        return e;
    }

    // ---------------------------------------------------------------- dialogs

    public interface Cb<T> { void on(T v); }

    /** A plain black (or white) dialog with a hairline edge, large title and pill buttons. */
    public static AlertDialog.Builder dialog(final Context c) {
        return new AlertDialog.Builder(c, LIGHT ? org.grove.guard.R.style.DialogWhite : org.grove.guard.R.style.DialogBlack) {
            @Override public AlertDialog create() {
                final AlertDialog d = super.create();
                android.view.Window w = d.getWindow();
                if (w != null) {
                    w.setBackgroundDrawable(new android.graphics.drawable.InsetDrawable(outline(c, BG, LINE, dp(c, 28)), dp(c, 14), 0, dp(c, 14), 0));
                    w.setGravity(Gravity.CENTER);
                    w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    w.setWindowAnimations(org.grove.guard.R.style.DialogClose); // closing only: opening is the spring in style()
                    w.setDimAmount(0.7f);
                    w.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                            | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
                }
                d.setOnShowListener(new DialogInterface.OnShowListener() {
                    @Override public void onShow(DialogInterface di) { style(c, d); }
                });
                return d;
            }
        };
    }

    static void style(Context c, AlertDialog d) {
        try {
            android.view.Window w = d.getWindow();
            if (w == null) return;
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            View content = w.getDecorView();
            content.setScaleX(0.94f); content.setScaleY(0.94f);
            content.setAlpha(0f);
            content.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(SPRING.ms).setInterpolator(SPRING).start();
            int tid = c.getResources().getIdentifier("alertTitle", "id", "android");
            TextView title = tid != 0 ? (TextView) d.findViewById(tid) : null;
            if (title != null) {
                title.setText(sentence(String.valueOf(title.getText())));
                title.setTypeface(semibold());
                title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
                title.setTextColor(FG);
                title.setSingleLine(false);
            }
            TextView msg = (TextView) d.findViewById(android.R.id.message);
            if (msg != null) { msg.setTextColor(DIM); msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15); msg.setLineSpacing(0, 1.2f); }
            ListView lv = d.getListView();
            if (lv != null) { lv.setDivider(null); lv.setSelector(new ColorDrawable(PRESS)); }
            // Android's button bar is replaced by pill buttons, side by side
            LinearLayout bar = row(c);
            bar.setPadding(dp(c, GUTTER), dp(c, 8), dp(c, GUTTER), dp(c, GUTTER));
            View nativeBar = null;
            for (final int which : new int[]{DialogInterface.BUTTON_NEGATIVE, DialogInterface.BUTTON_NEUTRAL, DialogInterface.BUTTON_POSITIVE}) {
                final Button nb = d.getButton(which);
                if (nb == null) continue;
                if (nativeBar == null && nb.getParent() instanceof View) nativeBar = (View) nb.getParent();
                if (nb.getVisibility() != View.VISIBLE || TextUtils.isEmpty(nb.getText())) continue;
                TextView ours = button(c, String.valueOf(nb.getText()), which == DialogInterface.BUTTON_POSITIVE ? 0 : 1, new View.OnClickListener() {
                    @Override public void onClick(View v) { nb.performClick(); }
                });
                ours.setPadding(dp(c, 8), 0, dp(c, 8), 0);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, dp(c, 48), 1);
                blp.setMargins(bar.getChildCount() == 0 ? 0 : dp(c, 8), 0, 0, 0);
                bar.addView(ours, blp);
            }
            if (bar.getChildCount() > 0 && nativeBar != null) {
                View panel = (View) nativeBar.getParent(); // the scrolling "buttonPanel" around Android's bar
                int pid = c.getResources().getIdentifier("parentPanel", "id", "android");
                ViewGroup parent = pid != 0 ? (ViewGroup) d.findViewById(pid) : null;
                if (parent != null) {
                    (panel != null && panel.getParent() == parent ? panel : nativeBar).setVisibility(View.GONE);
                    LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    bl.topMargin = dp(c, 12);
                    parent.addView(bar, bl);
                }
            }
        } catch (Exception e) { org.grove.guard.Io.fail(e); }
    }

    public static void confirm(Context c, String title, String msg, String yes, final Runnable r) {
        dialog(c).setTitle(title).setMessage(msg).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(yes, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { r.run(); }
                }).show();
    }

    public static void input(Context c, String title, String msg, String hint, String value, final Cb<String> cb) {
        final EditText e = field(c, hint, value);
        LinearLayout wrap = col(c);
        wrap.setPadding(dp(c, 22), dp(c, 8), dp(c, 22), 0);
        wrap.addView(e);
        AlertDialog.Builder b = dialog(c).setTitle(title).setView(wrap).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { cb.on(e.getText().toString().trim()); }
                });
        if (msg != null) b.setMessage(msg);
        b.show();
    }

    public static void choose(Context c, String title, String[] items, int checked, final Cb<Integer> cb) {
        String[] low = new String[items.length];
        for (int i = 0; i < items.length; i++) low[i] = sentence(items[i]);
        dialog(c).setTitle(title).setSingleChoiceItems(low, checked, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { d.dismiss(); cb.on(w); }
                })
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    public static void toast(Context c, String s) { Toast.makeText(c, s, Toast.LENGTH_SHORT).show(); }

    /**
     * A pop-up over the dimmed screen (installer, link check): same look as a dialog. Returns the column to fill.
     * Tapping outside runs onOutside. Call after apply(), use the Popup theme.
     */
    public static LinearLayout popup(final android.app.Activity a, final Runnable onOutside) {
        android.view.Window w = a.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(0));
        w.setWindowAnimations(0);
        w.setStatusBarColor(0);
        w.setNavigationBarColor(0);
        final FrameLayout root = new FrameLayout(a);
        root.setBackgroundColor(0xB3000000);
        root.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { if (onOutside != null) onOutside.run(); } });
        final LinearLayout box = col(a);
        box.setBackground(outline(a, BG, LINE, dp(a, 28)));
        box.setClipToOutline(true);
        box.setClickable(true);
        final int maxH = (int) (a.getResources().getDisplayMetrics().heightPixels * 0.86f);
        android.widget.ScrollView sv = new android.widget.ScrollView(a) {
            @Override protected void onMeasure(int wm, int hm) { super.onMeasure(wm, View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST)); }
        };
        sv.setFilterTouchesWhenObscured(true); // no tapjacking the buttons
        LinearLayout col = col(a);
        col.setPadding(0, dp(a, 14), 0, dp(a, 14));
        android.animation.LayoutTransition lt = new android.animation.LayoutTransition();
        lt.enableTransitionType(android.animation.LayoutTransition.CHANGING);
        lt.setInterpolator(android.animation.LayoutTransition.CHANGING, SPRING);
        box.setLayoutTransition(lt);
        sv.addView(col);
        box.addView(sv);
        int wpx = Math.min(a.getResources().getDisplayMetrics().widthPixels - dp(a, 28), dp(a, 480));
        root.addView(box, new FrameLayout.LayoutParams(wpx, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        a.setContentView(root);
        root.setAlpha(0f);
        root.animate().alpha(1f).setDuration(167).start();
        box.setScaleX(0.94f); box.setScaleY(0.94f);
        box.animate().scaleX(1f).scaleY(1f).setDuration(SPRING.ms).setInterpolator(SPRING).withLayer().start();
        return col;
    }

    /** Closes a {@link #popup} smoothly (shrink and fade), then runs done (usually finish()). */
    public static void dismiss(final android.app.Activity a, final Runnable done) {
        ViewGroup content = a.findViewById(android.R.id.content);
        View root = content == null || content.getChildCount() == 0 ? null : content.getChildAt(0);
        if (!(root instanceof FrameLayout) || ((FrameLayout) root).getChildCount() == 0) { done.run(); return; }
        View box = ((FrameLayout) root).getChildAt(0);
        root.animate().alpha(0f).setDuration(140).start();
        box.animate().scaleX(0.96f).scaleY(0.96f).alpha(0f).setDuration(140).setInterpolator(new android.view.animation.AccelerateInterpolator())
                .withLayer().withEndAction(new Runnable() { @Override public void run() { done.run(); a.overridePendingTransition(0, 0); } }).start();
    }
}
