/*
 * Bastion — malware scanner, link guard and network filter for Android.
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
 * Bastion's look: Material You. Colours come from the phone's wallpaper (Android 12+; a calm blue on older phones), rows sit
 * in rounded tiles, the main action is a filled pill, and things move on Material's springs. Red is used only for real danger.
 */
public final class Ui {
    private Ui() { }

    /** Space between the screen's edge and text. */
    public static final int GUTTER = 24;
    /** Space between the screen's edge and a card, and inside a card. */
    static final int SIDE = 16, PAD = 16;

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
    public static final Spring SPRING = new Spring(0.36, 0.9);
    /** Quick and firm: pressing, small state changes. */
    public static final Spring SNAPPY = new Spring(0.2, 0.95);
    /** A little life: things that pop in (dialogs, tiles, released presses). */
    public static final Spring BOUNCY = new Spring(0.3, 0.62);

    /** Material's "emphasized" curves: fast in, long soft landing; and leaving the screen. */
    public static final TimeInterpolator EMPHASIZED = new PathInterpolator(0.05f, 0.7f, 0.1f, 1f), LEAVE = new PathInterpolator(0.3f, 0f, 0.8f, 0.15f);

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

    /**
     * Theme colours, set by {@link #apply}: page, text, secondary text, faint lines, pressed, outlines, danger; then
     * cards, fields, the accent and what's written on it, and the soft accent used for selected things and icons.
     */
    public static int BG, FG, DIM, LINE, PRESS, FAINT, RED, CARD, HIGH, ACC, ON_ACC, TONE, ON_TONE, ACC3, ON_RED;
    public static boolean LIGHT = false;

    /** 0 = follow the phone (default), 1 = dark, 2 = light, 3 = dark with a pure black page. */
    public static int themeMode(Context c) { return Prefs.sp(c).getInt("theme", 0); }

    /** Reads the wallpaper colours for this screen (call in every activity's onCreate, before building views). */
    public static void apply(android.app.Activity a) {
        int m = themeMode(a);
        LIGHT = m == 2 || (m == 0 && (a.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                != android.content.res.Configuration.UI_MODE_NIGHT_YES);
        colors(a);
        if (m == 3) { BG = 0xFF000000; CARD = mix(0xFF000000, CARD, 0.75f); }
        android.view.Window w = a.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(BG));
        w.setStatusBarColor(BG);
        w.setNavigationBarColor(a instanceof org.grove.guard.MainActivity ? CARD : BG);
        int f = w.getDecorView().getSystemUiVisibility() & ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        if (LIGHT) f |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        w.getDecorView().setSystemUiVisibility(f);
    }

    private static void colors(Context c) {
        RED = LIGHT ? 0xFFB3261E : 0xFFF2B8B5; ON_RED = LIGHT ? 0xFFFFFFFF : 0xFF601410;
        if (android.os.Build.VERSION.SDK_INT >= 34) { // Material's own roles
            BG = c.getColor(LIGHT ? android.R.color.system_surface_container_light : android.R.color.system_surface_dark);
            CARD = c.getColor(LIGHT ? android.R.color.system_surface_bright_light : android.R.color.system_surface_container_dark);
            HIGH = c.getColor(LIGHT ? android.R.color.system_surface_container_high_light : android.R.color.system_surface_container_highest_dark);
            FG = c.getColor(LIGHT ? android.R.color.system_on_surface_light : android.R.color.system_on_surface_dark);
            DIM = c.getColor(LIGHT ? android.R.color.system_on_surface_variant_light : android.R.color.system_on_surface_variant_dark);
            FAINT = c.getColor(LIGHT ? android.R.color.system_outline_light : android.R.color.system_outline_dark);
            LINE = c.getColor(LIGHT ? android.R.color.system_outline_variant_light : android.R.color.system_outline_variant_dark);
            ACC = c.getColor(LIGHT ? android.R.color.system_primary_light : android.R.color.system_primary_dark);
            ON_ACC = c.getColor(LIGHT ? android.R.color.system_on_primary_light : android.R.color.system_on_primary_dark);
            TONE = c.getColor(LIGHT ? android.R.color.system_secondary_container_light : android.R.color.system_secondary_container_dark);
            ON_TONE = c.getColor(LIGHT ? android.R.color.system_on_secondary_container_light : android.R.color.system_on_secondary_container_dark);
            ACC3 = c.getColor(LIGHT ? android.R.color.system_tertiary_light : android.R.color.system_tertiary_dark);
        } else if (android.os.Build.VERSION.SDK_INT >= 31) { // the same from the raw palette
            int n900 = c.getColor(android.R.color.system_neutral1_900), n800 = c.getColor(android.R.color.system_neutral1_800);
            BG = LIGHT ? c.getColor(android.R.color.system_neutral1_50) : mix(0xFF000000, n900, 0.7f);
            CARD = LIGHT ? c.getColor(android.R.color.system_neutral1_10) : mix(n900, n800, 0.2f);
            HIGH = LIGHT ? c.getColor(android.R.color.system_neutral1_100) : n800;
            FG = LIGHT ? n900 : c.getColor(android.R.color.system_neutral1_100);
            DIM = c.getColor(LIGHT ? android.R.color.system_neutral2_700 : android.R.color.system_neutral2_200);
            FAINT = c.getColor(LIGHT ? android.R.color.system_neutral2_500 : android.R.color.system_neutral2_400);
            LINE = c.getColor(LIGHT ? android.R.color.system_neutral2_200 : android.R.color.system_neutral2_700);
            ACC = c.getColor(LIGHT ? android.R.color.system_accent1_600 : android.R.color.system_accent1_200);
            ON_ACC = LIGHT ? 0xFFFFFFFF : c.getColor(android.R.color.system_accent1_800);
            TONE = c.getColor(LIGHT ? android.R.color.system_accent2_100 : android.R.color.system_accent2_700);
            ON_TONE = c.getColor(LIGHT ? android.R.color.system_accent2_900 : android.R.color.system_accent2_100);
            ACC3 = c.getColor(LIGHT ? android.R.color.system_accent3_600 : android.R.color.system_accent3_200);
        } else { // no wallpaper colours before Android 12
            BG = LIGHT ? 0xFFEDEDF4 : 0xFF111318; CARD = LIGHT ? 0xFFF9F9FF : 0xFF1D2024; HIGH = LIGHT ? 0xFFE7E8EE : 0xFF33353A;
            FG = LIGHT ? 0xFF191C20 : 0xFFE2E2E9; DIM = LIGHT ? 0xFF44474E : 0xFFC4C6D0; FAINT = LIGHT ? 0xFF74777F : 0xFF8E9099; LINE = LIGHT ? 0xFFC4C6D0 : 0xFF44474E;
            ACC = LIGHT ? 0xFF415F91 : 0xFFAAC7FF; ON_ACC = LIGHT ? 0xFFFFFFFF : 0xFF0A305F; TONE = LIGHT ? 0xFFDAE2F9 : 0xFF3E4759; ON_TONE = LIGHT ? 0xFF131C2B : 0xFFDAE2F9;
            ACC3 = LIGHT ? 0xFF705575 : 0xFFDDBCE0;
        }
        PRESS = alpha(FG, 0.12f);
    }

    /** Colours by meaning. "warn" is the wallpaper's third colour. */
    public static final class Pal { public int text, sub, line, primary, danger, warn; }

    public static Pal pal(Context c) {
        Pal p = new Pal();
        p.text = FG; p.sub = DIM; p.line = LINE; p.primary = ACC; p.danger = RED; p.warn = ACC3;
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

    /** Press on something round or small: it settles in slightly while held and springs back. Keeps normal clicks working. */
    public static void press(final View v) {
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View view, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) view.animate().scaleX(0.95f).scaleY(0.95f).setDuration(SNAPPY.ms).setInterpolator(SNAPPY).start();
                else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) view.animate().scaleX(1).scaleY(1).setDuration(BOUNCY.ms).setInterpolator(BOUNCY).start();
                return false; // let the click / long-click through
            }
        });
    }

    /** Material's button press: the pill squares off while held and springs back to round. */
    private static void morph(final View v, final GradientDrawable[] shapes, final float round, final float held) {
        v.setOnTouchListener(new View.OnTouchListener() {
            private float now = round;
            private android.animation.ValueAnimator run;
            private void to(float r, Spring s) {
                if (run != null) run.cancel();
                run = android.animation.ValueAnimator.ofFloat(now, r);
                run.setDuration(s.ms); run.setInterpolator(s);
                run.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                    @Override public void onAnimationUpdate(android.animation.ValueAnimator a) {
                        now = Math.max(0, (float) a.getAnimatedValue());
                        for (GradientDrawable g : shapes) g.setCornerRadius(now);
                    }
                });
                run.start();
            }
            @Override public boolean onTouch(View view, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) { now = Math.min(round, view.getHeight() / 2f); to(held, SNAPPY); }
                else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) to(view.getHeight() / 2f, BOUNCY);
                return false;
            }
        });
    }

    /** Entrance: cards rise a little and fade in, one shortly after another. */
    public static void feather(ViewGroup g) {
        int n = Math.min(g.getChildCount(), 8); // only what's on screen: fewer animations, no stutter
        for (int i = 0; i < n; i++) {
            View v = g.getChildAt(i);
            v.setAlpha(0f);
            v.setTranslationY(dp(g.getContext(), 14 + i * 5)); // later cards start a little further down: a wave, not a block
            v.animate().alpha(1f).translationY(0).setStartDelay(i * 18L).setDuration(SPRING.ms).setInterpolator(SPRING).withLayer().start();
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

    /** One tile of a card. */
    public static final class Row extends LinearLayout {
        public Row(Context c) { super(c); setOrientation(HORIZONTAL); setGravity(Gravity.CENTER_VERTICAL); }
    }

    /**
     * A card: every row is its own tile with a small gap to the next, round at the card's outer corners. Anything that isn't a
     * row (text, chips, fields, charts) shares one tile with its neighbours and is set in from its edges.
     */
    public static final class Group extends LinearLayout {
        private final android.graphics.Paint fill = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path shape = new android.graphics.Path();
        private final int side, pad, gap;
        private final float big, small;
        public Group(Context c) {
            super(c);
            setOrientation(VERTICAL);
            side = dp(c, SIDE); pad = dp(c, PAD); gap = dp(c, 2);
            big = dp(c, 24); small = dp(c, 5);
            fill.setColor(CARD);
        }
        @Override public void addView(View child, int index, ViewGroup.LayoutParams lp) {
            LinearLayout.LayoutParams m = lp instanceof LinearLayout.LayoutParams ? (LinearLayout.LayoutParams) lp : new LinearLayout.LayoutParams(lp);
            if (child instanceof Row) child.setPadding(Math.min(child.getPaddingLeft(), pad), child.getPaddingTop(), Math.min(child.getPaddingRight(), pad), child.getPaddingBottom());
            else {
                m.leftMargin = Math.max(m.leftMargin, pad);
                m.rightMargin = Math.max(m.rightMargin, pad);
                child.setTag(org.grove.guard.R.id.tag_margins, new int[]{m.topMargin, m.bottomMargin});
            }
            super.addView(child, index, m);
        }
        private View next(int i) { for (i++; i < getChildCount(); i++) if (getChildAt(i).getVisibility() != GONE) return getChildAt(i); return null; }
        @Override protected void onMeasure(int w, int h) {
            View prev = null;
            for (int i = 0; i < getChildCount(); i++) { // room around text and controls inside their tile
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                LinearLayout.LayoutParams m = (LinearLayout.LayoutParams) v.getLayoutParams();
                View next = next(i);
                if (v instanceof Row) { m.topMargin = 0; m.bottomMargin = next == null ? 0 : gap; }
                else {
                    int[] own = (int[]) v.getTag(org.grove.guard.R.id.tag_margins);
                    int t = own == null ? 0 : own[0], b = own == null ? 0 : own[1];
                    m.topMargin = prev == null || prev instanceof Row ? Math.max(t, pad) : Math.max(t, dp(getContext(), 6));
                    m.bottomMargin = next == null ? Math.max(b, pad) : next instanceof Row ? Math.max(b, pad) + gap : b;
                }
                prev = v;
            }
            super.onMeasure(w, h);
        }
        @Override protected void onLayout(boolean ch, int l, int t, int r, int b) {
            super.onLayout(ch, l, t, r, b);
            View prev = null;
            for (int i = 0; i < getChildCount(); i++) { // the touch ripple follows the tile's corners
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                if (v instanceof Row && v.getForeground() instanceof RippleDrawable) {
                    Drawable k = ((RippleDrawable) v.getForeground()).findDrawableByLayerId(android.R.id.mask);
                    float a = prev == null ? big : small, z = next(i) == null ? big : small;
                    if (k instanceof GradientDrawable) ((GradientDrawable) k).setCornerRadii(new float[]{a, a, a, a, z, z, z, z});
                }
                prev = v;
            }
        }
        @Override protected void dispatchDraw(android.graphics.Canvas cv) {
            float top = -1;
            boolean first = true;
            for (int i = 0; i < getChildCount(); i++) {
                View v = getChildAt(i);
                if (v.getVisibility() == GONE) continue;
                View n = next(i);
                LinearLayout.LayoutParams m = (LinearLayout.LayoutParams) v.getLayoutParams();
                if (top < 0) top = v.getTop() - m.topMargin;
                if (n != null && !(v instanceof Row) && !(n instanceof Row)) continue; // the tile goes on
                float end = v.getBottom() + m.bottomMargin - (n == null ? 0 : gap), a = first ? big : small, z = n == null ? big : small;
                shape.rewind();
                shape.addRoundRect(side, top, getWidth() - side, end, new float[]{a, a, a, a, z, z, z, z}, android.graphics.Path.Direction.CW);
                cv.drawPath(shape, fill);
                first = false; top = -1;
            }
            super.dispatchDraw(cv);
        }
    }

    /** A card of rows. */
    public static LinearLayout card(Context c) {
        Group l = new Group(c);
        l.setPadding(dp(c, SIDE), dp(c, 4), dp(c, SIDE), dp(c, 4)); // two cards in a row don't touch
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

    /** Small accent heading above a group. */
    public static TextView section(Context c, String s) {
        TextView t = text(c, sentence(s), 14, ACC);
        t.setTypeface(semibold());
        t.setPadding(dp(c, GUTTER + 4), dp(c, 24), dp(c, GUTTER), dp(c, 10));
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
        t.setTypeface(regular());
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

    /** {@code style}: 0 = filled, 1 = tonal, 2 = text only, 3 = danger. */
    public static TextView button(Context c, String label, int style, View.OnClickListener l) {
        TextView b = text(c, sentence(label), 15, FG);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 18), 0, dp(c, 18), 0);
        b.setSingleLine(); // resets the minimum height, so it goes first
        b.setMinHeight(dp(c, 48));
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setTypeface(semibold());
        float r = dp(c, 28);
        int fill = style == 0 ? ACC : style == 3 ? RED : style == 1 ? TONE : 0;
        int on = style == 0 ? ON_ACC : style == 3 ? ON_RED : style == 1 ? ON_TONE : ACC;
        GradientDrawable shape = round(fill, r), mask = round(0xFFFFFFFF, r);
        b.setTextColor(on);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(alpha(on, 0.16f)), shape, mask));
        b.setOnClickListener(l);
        morph(b, new GradientDrawable[]{shape, mask}, r, dp(c, 12));
        return b;
    }

    /** Main action of a page: full width. */
    public static TextView bigButton(Context c, String label, int style, View.OnClickListener l) {
        TextView b = button(c, label, style, l);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        b.setMinHeight(dp(c, 56));
        return b;
    }

    /** One row: icon in a soft circle, title, a line under it, and a switch or arrow. The switch is the row's tag. */
    public static LinearLayout item(Context c, int iconRes, String title, String sub, Boolean checked, View.OnClickListener l) {
        Row r = new Row(c);
        r.setPadding(dp(c, GUTTER), dp(c, 15), dp(c, GUTTER), dp(c, 15));
        r.setMinimumHeight(dp(c, 66));
        r.setLayoutParams(lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (iconRes != 0) {
            ImageView ic = icon(c, iconRes, ON_TONE, 40);
            int in = dp(c, 9);
            ic.setPadding(in, in, in, in);
            ic.setBackground(round(TONE, dp(c, 20)));
            r.addView(ic);
            ((LinearLayout.LayoutParams) ic.getLayoutParams()).rightMargin = dp(c, 16);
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
            final Switch s = new Switch(c);
            final boolean want = checked;
            // a tap usually redraws the page: start from the old position, so you still see the switch move
            boolean moved = title.equals(tapped) && tappedWas != want && android.os.SystemClock.uptimeMillis() - tappedAt < 2500;
            s.setChecked(moved ? !want : want);
            if (moved) { tapped = null; s.post(new Runnable() { @Override public void run() { s.setChecked(want); } }); }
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
            if (checked == null) r.setOnClickListener(l);
            else {
                final String name = title; final boolean was = checked; final View.OnClickListener act = l;
                r.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { tapped = name; tappedWas = was; tappedAt = android.os.SystemClock.uptimeMillis(); act.onClick(v); }
                });
            }
            r.setForeground(ripple(c, 0));
        }
        return r;
    }

    /** The switch row tapped last, for {@link #item}. UI thread only. */
    private static String tapped; private static boolean tappedWas; private static long tappedAt;

    public static Switch switchOf(View item) { return (Switch) item.getTag(); }

    public static TextView subOf(View item) { return (TextView) item.getTag(org.grove.guard.R.id.tag_sub); }

    /** Half of Material's switch (the track or the thumb). The thumb grows and gets a tick when on; colours blend as it moves. */
    private static final class SwitchPart extends Drawable {
        private final boolean knob; private final float d; private boolean on, off, drawn;
        private float k; // 0 = off, 1 = on
        private android.animation.ValueAnimator run;
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path tick = new android.graphics.Path();
        private int alpha = 255;
        SwitchPart(Context c, boolean knob) { this.knob = knob; d = c.getResources().getDisplayMetrics().density; p.setStrokeCap(android.graphics.Paint.Cap.ROUND); p.setStrokeJoin(android.graphics.Paint.Join.ROUND); }
        @Override public int getIntrinsicWidth() { return Math.round((knob ? 32 : 52) * d); }
        @Override public int getIntrinsicHeight() { return Math.round(32 * d); }
        @Override public boolean isStateful() { return true; }
        @Override protected boolean onStateChange(int[] st) {
            boolean c = false, e = false;
            for (int x : st) { if (x == android.R.attr.state_checked) c = true; if (x == android.R.attr.state_enabled) e = true; }
            if (c == on && e != off) return false;
            if (c != on) {
                if (run != null) run.cancel();
                if (!drawn) k = c ? 1 : 0;
                else {
                    run = android.animation.ValueAnimator.ofFloat(k, c ? 1 : 0);
                    run.setDuration(260); run.setInterpolator(EMPHASIZED);
                    run.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                        @Override public void onAnimationUpdate(android.animation.ValueAnimator a) { k = (float) a.getAnimatedValue(); invalidateSelf(); }
                    });
                    run.start();
                }
            }
            on = c; off = !e;
            invalidateSelf();
            return true;
        }
        private void paint(int color, float a) { p.setColor(color); p.setAlpha(Math.round((off ? 0.38f : 1f) * alpha * a)); }
        @Override public void draw(android.graphics.Canvas cv) {
            drawn = true;
            android.graphics.Rect b = getBounds();
            float cx = b.exactCenterX(), cy = b.exactCenterY(), h = 16 * d;
            p.setStyle(android.graphics.Paint.Style.FILL);
            if (knob) {
                paint(mix(FAINT, ON_ACC, k), 1);
                cv.drawCircle(cx, cy, (8 + 4 * k) * d, p);
                if (k > 0.4f) {
                    tick.rewind(); tick.moveTo(cx - 4.5f * d, cy + 0.3f * d); tick.lineTo(cx - 1.4f * d, cy + 3.4f * d); tick.lineTo(cx + 4.7f * d, cy - 3.2f * d);
                    p.setStyle(android.graphics.Paint.Style.STROKE); p.setStrokeWidth(1.9f * d);
                    paint(ACC, (k - 0.4f) / 0.6f);
                    cv.drawPath(tick, p);
                }
                return;
            }
            paint(mix(HIGH, ACC, k), 1);
            cv.drawRoundRect(b.left, cy - h, b.right, cy + h, h, h, p);
            if (k < 1) {
                p.setStyle(android.graphics.Paint.Style.STROKE); p.setStrokeWidth(2 * d);
                paint(mix(FAINT, ACC, k), 1);
                cv.drawRoundRect(b.left + d, cy - h + d, b.right - d, cy + h - d, h, h, p);
            }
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
        s.setSwitchMinWidth(dp(c, 52));
        s.setThumbTextPadding(0);
        s.setTrackDrawable(new SwitchPart(c, false));
        s.setThumbDrawable(new SwitchPart(c, true));
    }

    /** Pick-one chip: filled when selected, outlined otherwise. */
    public static TextView chip(Context c, String label, boolean on, View.OnClickListener l) {
        TextView t = text(c, sentence(label), 14, on ? ON_TONE : DIM);
        t.setTypeface(semibold());
        float cr = dp(c, on ? 18 : 10); // the chosen one is rounder
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(PRESS), on ? round(TONE, cr) : outline(c, 0, LINE, cr), round(0xFFFFFFFF, cr)));
        t.setPadding(dp(c, 16), dp(c, 8), dp(c, 16), dp(c, 9));
        t.setOnClickListener(l);
        if (l != null) press(t);
        LinearLayout.LayoutParams lp = lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(c, 4), dp(c, 8), dp(c, 4));
        t.setLayoutParams(lp);
        return t;
    }

    /** Text box: a filled field, outlined in the accent colour while typing. */
    public static EditText field(Context c, String hint, String value) {
        final EditText e = new EditText(c);
        e.setHint(hint == null ? null : sentence(hint));
        e.setText(value);
        e.setTextColor(FG);
        e.setHintTextColor(DIM);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        e.setSingleLine();
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        final GradientDrawable box = round(HIGH, dp(c, 14));
        final int edge = dp(c, 2);
        e.setBackground(box);
        e.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14));
        e.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean has) { box.setStroke(has ? edge : 0, ACC); }
        });
        return e;
    }

    // ---------------------------------------------------------------- dialogs

    public interface Cb<T> { void on(T v); }

    /** A Material dialog: raised surface, large title and pill buttons. */
    public static AlertDialog.Builder dialog(final Context c) {
        return new AlertDialog.Builder(c, LIGHT ? org.grove.guard.R.style.DialogLight : org.grove.guard.R.style.DialogDark) {
            @Override public AlertDialog create() {
                final AlertDialog d = super.create();
                android.view.Window w = d.getWindow();
                if (w != null) {
                    w.setBackgroundDrawable(new android.graphics.drawable.InsetDrawable(round(sheet(), dp(c, 28)), dp(c, 14), 0, dp(c, 14), 0));
                    w.setGravity(Gravity.CENTER);
                    w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    w.setWindowAnimations(org.grove.guard.R.style.DialogClose); // closing only: opening is the spring in style()
                    w.setDimAmount(0.5f);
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

    /** Behind dialogs and pop-ups: a step above cards. */
    private static int sheet() { return LIGHT ? CARD : mix(CARD, HIGH, 0.35f); }

    static void style(Context c, AlertDialog d) {
        try {
            android.view.Window w = d.getWindow();
            if (w == null) return;
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            View content = w.getDecorView();
            content.setScaleX(0.9f); content.setScaleY(0.9f);
            content.setAlpha(0f);
            content.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(SPRING.ms).setInterpolator(SPRING).start();
            int tid = c.getResources().getIdentifier("alertTitle", "id", "android");
            TextView title = tid != 0 ? (TextView) d.findViewById(tid) : null;
            if (title != null) {
                title.setText(sentence(String.valueOf(title.getText())));
                title.setTypeface(regular());
                title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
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
        root.setBackgroundColor(0x80000000);
        root.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { if (onOutside != null) onOutside.run(); } });
        final LinearLayout box = col(a);
        box.setBackground(round(sheet(), dp(a, 28)));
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
        box.setScaleX(0.9f); box.setScaleY(0.9f);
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
