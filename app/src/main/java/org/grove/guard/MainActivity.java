/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.grove.guard.fw.Firewall;
import org.grove.guard.fw.Shizuku;
import org.grove.guard.scan.Detect;
import org.grove.guard.scan.Scanner;
import org.grove.guard.scan.Sigs;
import org.grove.guard.scan.Watcher;
import org.grove.guard.ui.FirewallPage;
import org.grove.guard.ui.SettingsPage;
import org.grove.guard.ui.Ui;

import java.text.NumberFormat;
import java.util.List;

/** The app: Protect, Firewall, Activity and Settings tabs. */
public class MainActivity extends Activity implements Sigs.Listener, Scanner.Listener, Events.Listener, Firewall.Listener, Shizuku.Listener,
        org.grove.guard.web.WebFilter.Listener {
    private static final String[] TABS = {"Protect", "Firewall", "Background", "Apps", "Activity", "Web", "History"};
    private static final int[] TAB_ICONS = {R.drawable.ic_shield, R.drawable.ic_wall, R.drawable.ic_sleep, R.drawable.ic_apps, R.drawable.ic_list, R.drawable.ic_globe, R.drawable.ic_history};
    static final int TAB_SETTINGS = 7;
    private org.grove.guard.ui.HistoryPage historyPage;
    private org.grove.guard.ui.WebPage webPage;

    private Ui.Pal p;
    private FrameLayout content;
    private LinearLayout nav;          // bottom app bar
    private LinearLayout pivot;        // selector bar tabs
    private View indicator;            // the accent pill under the selected tab
    private android.widget.HorizontalScrollView pivotScroll;
    private TextView appLabel;
    private LinearLayout menu;         // expanded app-bar menu
    private int shownTab = -1;
    private int tab;
    private FirewallPage firewallPage;
    private org.grove.guard.ui.BackgroundPage backgroundPage;
    private org.grove.guard.ui.AppsPage appsPage;
    private int lastTab;
    private SettingsPage settingsPage;
    // live views on the Protect tab
    private ProgressBar scanBar;
    private TextView scanFile, scanCount;
    private final StringBuilder updateLog = new StringBuilder();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        org.grove.guard.ui.Ui.apply(this); // dark or light Fluent theme
        p = Ui.pal(this);
        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(Ui.tintBackground(this, 0.38f));
        LinearLayout root = Ui.col(this);
        // Fluent title bar: app icon + name on the left, command buttons on the right
        LinearLayout titleBar = Ui.row(this);
        titleBar.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 6), 0);
        android.widget.ImageView logo = Ui.icon(this, R.drawable.ic_shield_check, Ui.accentOnDark(this), 20);
        titleBar.addView(logo);
        appLabel = Ui.text(this, "Groveguard", 18, Ui.FG);
        appLabel.setTypeface(Ui.semibold());
        appLabel.setSingleLine();
        appLabel.setPadding(Ui.dp(this, 12), 0, 0, 0);
        titleBar.addView(appLabel, Ui.lpW(1));
        nav = Ui.row(this);
        nav.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        titleBar.addView(nav, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(titleBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56)));
        // Fluent selector bar: icon + label tabs with the accent pill under the selected one
        pivotScroll = new android.widget.HorizontalScrollView(this);
        pivotScroll.setHorizontalScrollBarEnabled(false);
        FrameLayout bar = new FrameLayout(this);
        pivot = Ui.row(this);
        pivot.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        bar.addView(pivot, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 44)));
        indicator = new View(this);
        indicator.setBackground(Ui.round(Ui.accentOnDark(this), Ui.dp(this, 1.5f)));
        bar.addView(indicator, new FrameLayout.LayoutParams(Ui.dp(this, 16), Ui.dp(this, 3), Gravity.BOTTOM | Gravity.START));
        pivotScroll.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(pivotScroll);
        View rule = new View(this);
        rule.setBackgroundColor(Ui.STROKE);
        root.addView(rule, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 1) / 2)));
        content = new SwipeFrame(this);
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        frame.addView(root);
        // "•••" opens a Fluent menu flyout under the title bar
        menu = Ui.col(this);
        menu.setBackground(Ui.layer(this, Ui.LAYER_ALT));
        menu.setElevation(Ui.dp(this, 16));
        menu.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
        menu.setMinimumWidth(Ui.dp(this, 220));
        menu.setVisibility(View.GONE);
        menu.setClickable(true);
        FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        mlp.setMargins(0, Ui.dp(this, 50), Ui.dp(this, 8), 0);
        frame.addView(menu, mlp);
        frame.setFilterTouchesWhenObscured(true); // ignore taps while another app draws over us (tapjacking)
        setContentView(frame);
        getWindow().setStatusBarColor(Ui.mix(Ui.accent(this), Ui.MICA, 1f - 0.38f * 0.35f));
        getWindow().setNavigationBarColor(Ui.MICA);
        tab = b != null ? b.getInt("tab", 0) : getIntent().getIntExtra("tab", 0);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !Prefs.on(this, "asked_notif", false)) {
            Prefs.set(this, "asked_notif", true);
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        if (!Prefs.sp(this).contains(Prefs.AUTO_UPDATE)) Prefs.set(this, Prefs.AUTO_UPDATE, true);
        Jobs.schedule(this);
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.hasExtra("tab")) { tab = i.getIntExtra("tab", 0); show(); }
    }

    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); out.putInt("tab", tab); }

    @Override protected void onResume() {
        super.onResume();
        org.grove.guard.fw.Firewall.ensureLocked(this); // Reddit apps: always blocked
        Sigs.addListener(this); Scanner.addListener(this); Events.addListener(this); Firewall.addListener(this); Shizuku.addListener(this); org.grove.guard.web.WebFilter.addListener(this);
        App.IO.execute(new Runnable() { @Override public void run() { Detect.prune(getApplicationContext()); } });
        Sigs.ensureLoaded(this);
        RealtimeService.sync(this);
        secureWindow();
        if (org.grove.guard.ui.Lock.needsAuth(this)) {
            content.setVisibility(View.INVISIBLE);
            nav.setVisibility(View.INVISIBLE);
            if (authing) return;
            authing = true;
            org.grove.guard.ui.Lock.authenticate(this, "Fingerprint or screen lock", new org.grove.guard.ui.Lock.Result() {
                @Override public void done(boolean ok) {
                    authing = false;
                    if (!ok) { finish(); return; }
                    content.setVisibility(View.VISIBLE);
                    nav.setVisibility(View.VISIBLE);
                    show();
                }
            });
            return;
        }
        content.setVisibility(View.VISIBLE);
        nav.setVisibility(View.VISIBLE);
        show();
    }

    private boolean authing;

    /** Hide the screen from screenshots and the recent-apps preview while the app lock is on. */
    public void secureWindow() {
        if (org.grove.guard.ui.Lock.enabled(this)) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
    }

    @Override protected void onStop() {
        org.grove.guard.ui.Lock.onLeave();
        super.onStop();
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (!org.grove.guard.ui.Lock.onResult(req, res)) super.onActivityResult(req, res, data);
    }

    @Override protected void onPause() {
        Sigs.removeListener(this); Scanner.removeListener(this); Events.removeListener(this); Firewall.removeListener(this); Shizuku.removeListener(this); org.grove.guard.web.WebFilter.removeListener(this);
        super.onPause();
    }

    // ---------------------------------------------------------------- listeners

    @Override public void onSigsChanged() { if (tab == 0 || tab == TAB_SETTINGS) show(); }

    @Override public void onProgress(int done, int total, String current) {
        if (tab != 0) return;
        if (scanBar == null) { show(); return; }
        scanBar.setIndeterminate(total == 0);
        if (total > 0) { scanBar.setMax(total); scanBar.setProgress(done); }
        scanFile.setText(current);
        scanCount.setText(total > 0 ? NumberFormat.getInstance().format(done) + " of " + NumberFormat.getInstance().format(total) + " files" : "");
    }

    @Override public void onFinished(Scanner.Result r) { if (tab == 0) show(); }

    @Override public void onEvent(Events.Event e) { if (tab == 4 || (tab == 0 && e != null && (Events.THREAT.equals(e.kind)))) show(); }

    @Override public void onWebChanged() { if (tab == 5 || tab == 6) show(); }

    @Override public void onFirewallChanged() { if (tab == 1 && firewallPage != null) firewallPage.refreshHeader(); }

    @Override public void onShizukuChanged() {
        if (tab == 1 && firewallPage != null) firewallPage.refreshHeader();
        else if (tab == 2 && backgroundPage != null) backgroundPage.reload();
        else if (tab == 3 && appsPage != null) appsPage.refreshHeader();
        else if (tab == 0 || tab == TAB_SETTINGS) show();
    }

    public void openTab(int t) { if (t != tab) { if (t == TAB_SETTINGS) lastTab = tab; tab = t; show(); } }

    @Override public void onBackPressed() {
        if (menu.getVisibility() == View.VISIBLE) { menu.setVisibility(View.GONE); return; }
        if (tab == TAB_SETTINGS) { tab = lastTab; show(); return; }
        super.onBackPressed();
    }

    /** Page title with the settings button on the right (all tabs). */
    public static View pageHeader(final Activity a, String title, String subtitle) {
        if (a instanceof MainActivity && ((MainActivity) a).tab == TAB_SETTINGS) return Ui.bigTitle(a, title);
        TextView t = Ui.text(a, subtitle, 15, Ui.DIM);
        t.setPadding(Ui.dp(a, 20), Ui.dp(a, 2), Ui.dp(a, 20), Ui.dp(a, 8));
        return t;
    }

    // ---------------------------------------------------------------- tabs


    private void buildNav() {
        boolean settings = tab == TAB_SETTINGS;
        pivotScroll.setVisibility(settings ? View.GONE : View.VISIBLE);
        pivot.removeAllViews();
        View sel = null;
        for (int i = 0; i < TABS.length; i++) {
            final int idx = i;
            boolean on = i == tab;
            LinearLayout t = Ui.row(this);
            t.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
            int fg = on ? Ui.FG : Ui.DIM;
            t.addView(Ui.icon(this, TAB_ICONS[i], fg, 16));
            TextView l = Ui.text(this, TABS[i], 14, fg);
            if (on) l.setTypeface(Ui.semibold());
            l.setSingleLine();
            l.setPadding(Ui.dp(this, 8), 0, 0, 0);
            t.addView(l);
            t.setBackground(Ui.ripple(this, 0, Ui.dp(this, 4)));
            t.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { openTab(idx); } });
            t.setContentDescription(TABS[i]);
            pivot.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
            if (on) sel = t;
        }
        if (sel != null) {
            final View fs = sel;
            pivot.post(new Runnable() { @Override public void run() {
                // the pill slides to the selected tab (Fluent selection indicator)
                float x = fs.getLeft() + pivot.getPaddingLeft() * 0 + (fs.getWidth() - indicator.getWidth()) / 2f;
                if (indicator.getTag() == null) { indicator.setTranslationX(x); indicator.setTag(1); }
                else indicator.animate().translationX(x).setDuration(250).setInterpolator(Ui.FLUENT).start();
                pivotScroll.smoothScrollTo(Math.max(0, fs.getLeft() - Ui.dp(MainActivity.this, 40)), 0);
            } });
        }
        // command buttons in the title bar
        nav.removeAllViews();
        if (tab == 0) {
            nav.addView(barButton(R.drawable.ic_search, "Scan", new Runnable() { @Override public void run() { startScan(); } }));
            nav.addView(barButton(R.drawable.ic_refresh, "Update", new Runnable() { @Override public void run() { update(); } }));
        }
        if (!settings) nav.addView(barButton(R.drawable.ic_settings, "Settings", new Runnable() { @Override public void run() { openTab(TAB_SETTINGS); } }));
        else nav.addView(barButton(R.drawable.ic_back, "Back", new Runnable() { @Override public void run() { onBackPressed(); } }));
        TextView more = Ui.text(this, "\u2022\u2022\u2022", 14, Ui.FG);
        more.setGravity(Gravity.CENTER);
        more.setContentDescription("More");
        more.setBackground(Ui.ripple(this, 0, Ui.dp(this, 4)));
        more.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { toggleMenu(); } });
        nav.addView(more, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
    }

    /** Fluent subtle command button: a glyph in a 40dp square that lights up under the finger. */
    private View barButton(int icon, String label, final Runnable r) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(Ui.ripple(this, 0, Ui.dp(this, 4)));
        f.addView(Ui.icon(this, icon, Ui.FG, 20), new FrameLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20), Gravity.CENTER));
        f.setContentDescription(label);
        f.setTooltipText(label);
        f.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { menu.setVisibility(View.GONE); r.run(); } });
        Ui.tilt(f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40));
        lp.setMargins(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
        f.setLayoutParams(lp);
        return f;
    }

    private void toggleMenu() {
        if (menu.getVisibility() == View.VISIBLE) { menu.setVisibility(View.GONE); return; }
        menu.removeAllViews();
        String[] items = {"settings", "check a link", "update database", "scan now", "clear activity"};
        for (final String it : items) {
            TextView t = Ui.text(this, it.substring(0, 1).toUpperCase() + it.substring(1), 14, Ui.FG);
            t.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 24), Ui.dp(this, 10));
            t.setBackground(Ui.ripple(this, 0, Ui.dp(this, 4)));
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    menu.setVisibility(View.GONE);
                    switch (it) {
                        case "settings": openTab(TAB_SETTINGS); break;
                        case "check a link": checkLinkPrompt(); break;
                        case "update database": update(); break;
                        case "scan now": startScan(); break;
                        default: Events.clear(); if (tab == 4) show();
                    }
                }
            });
            Ui.tilt(t);
            menu.addView(t);
        }
        menu.setVisibility(View.VISIBLE);
        menu.setTranslationY(-Ui.dp(this, 12));
        menu.setAlpha(0f);
        menu.animate().translationY(0).alpha(1f).setDuration(167).setInterpolator(Ui.FLUENT).start();
    }

    void checkLinkPrompt() {
        Ui.input(this, "Check a link", null, "example.com or https://…", "", new Ui.Cb<String>() {
            @Override public void on(String s) {
                if (s.isEmpty()) return;
                startActivity(new Intent(MainActivity.this, CheckActivity.class).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s));
            }
        });
    }

    /** Swipe left/right between pivot pages (vertical scrolling is untouched). */
    private final class SwipeFrame extends FrameLayout {
        private float x0, y0;
        private boolean swiping;
        private final int slop = android.view.ViewConfiguration.get(MainActivity.this).getScaledTouchSlop();

        SwipeFrame(android.content.Context c) { super(c); }

        @Override public boolean onInterceptTouchEvent(android.view.MotionEvent e) {
            if (tab == TAB_SETTINGS) return false;
            switch (e.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN: x0 = e.getX(); y0 = e.getY(); swiping = false; break;
                case android.view.MotionEvent.ACTION_MOVE:
                    float dx = e.getX() - x0, dy = e.getY() - y0;
                    if (Math.abs(dx) > slop * 3 && Math.abs(dx) > Math.abs(dy) * 1.8f) { swiping = true; return true; }
                    break;
                default: break;
            }
            return false;
        }

        @Override public boolean onTouchEvent(android.view.MotionEvent e) {
            if (!swiping) return true;
            float dx = e.getX() - x0;
            if (e.getActionMasked() == android.view.MotionEvent.ACTION_MOVE) {
                if (getChildCount() > 0) getChildAt(0).setTranslationX(dx * 0.5f);
            } else if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP || e.getActionMasked() == android.view.MotionEvent.ACTION_CANCEL) {
                swiping = false;
                int thr = Ui.dp(MainActivity.this, 70);
                if (dx < -thr) openTab((tab + 1) % TABS.length);
                else if (dx > thr) openTab((tab + TABS.length - 1) % TABS.length);
                else if (getChildCount() > 0) getChildAt(0).animate().translationX(0).setDuration(200).setInterpolator(Ui.WP_EASE).start();
            }
            return true;
        }
    }

    public void recreateTab() { show(); }

    /** Pivot transition: the new page slides in from the swipe direction, its items feathering in. Only when the tab changed. */
    private void enter(View page, android.view.ViewGroup items) {
        if (shownTab == tab) { page.setTranslationX(0); return; }
        int dir = shownTab < 0 ? 1 : (tab == TAB_SETTINGS || tab > shownTab || (shownTab == TABS.length - 1 && tab == 0)) ? 1 : -1;
        if (shownTab == 0 && tab == TABS.length - 1) dir = -1;
        shownTab = tab;
        page.setTranslationX(dir * Ui.dp(this, 40)); // Fluent page slide: short, quick, decelerating
        page.setAlpha(0f);
        page.animate().translationX(0).alpha(1f).setDuration(250).setInterpolator(Ui.FLUENT).start();
        if (items != null) Ui.feather(items);
    }

    void show() {
        buildNav();
        scanBar = null;
        if (tab == 1) {
            if (firewallPage == null) firewallPage = new FirewallPage(this);
            if (firewallPage.view().getParent() != content) { content.removeAllViews(); content.addView(firewallPage.view()); }
            enter(firewallPage.view(), null);
            firewallPage.refreshHeader();
            return;
        }
        if (tab == 2) {
            if (backgroundPage == null) backgroundPage = new org.grove.guard.ui.BackgroundPage(this);
            else if (backgroundPage.view().getParent() != content) backgroundPage.reload();
            if (backgroundPage.view().getParent() != content) { content.removeAllViews(); content.addView(backgroundPage.view()); }
            enter(backgroundPage.view(), null);
            return;
        }
        if (tab == 3) {
            if (appsPage == null) appsPage = new org.grove.guard.ui.AppsPage(this);
            else if (appsPage.view().getParent() != content) appsPage.reload();
            if (appsPage.view().getParent() != content) { content.removeAllViews(); content.addView(appsPage.view()); }
            enter(appsPage.view(), null);
            return;
        }
        final ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout col = Ui.col(this);
        col.setPadding(0, 0, 0, Ui.dp(this, 24));
        sv.addView(col);
        int keepScroll = 0;
        if (content.getChildCount() > 0 && content.getChildAt(0) instanceof ScrollView && content.getChildAt(0).getTag() != null
                && content.getChildAt(0).getTag().equals(tab)) keepScroll = content.getChildAt(0).getScrollY();
        sv.setTag(tab);
        if (tab == 0) buildProtect(col);
        else if (tab == 4) buildActivity(col);
        else if (tab == 5) { if (webPage == null) webPage = new org.grove.guard.ui.WebPage(this); webPage.build(col); }
        else if (tab == 6) { if (historyPage == null) historyPage = new org.grove.guard.ui.HistoryPage(this); historyPage.build(col); }
        else { if (settingsPage == null) settingsPage = new SettingsPage(this); settingsPage.build(col); }
        content.removeAllViews();
        content.addView(sv);
        enter(sv, col);
        final int y = keepScroll;
        if (y > 0) sv.post(new Runnable() { @Override public void run() { sv.scrollTo(0, y); } });
    }

    private View header(String subtitle) { return pageHeader(this, "Groveguard", subtitle); }

    // ---------------------------------------------------------------- Protect

    private void buildProtect(LinearLayout col) {
        col.addView(header("Malware scanner · web protection · firewall"));
        List<Detect.Threat> threats = Detect.all();
        boolean scanning = Scanner.running(), db = Sigs.downloaded(this), loaded = Sigs.loaded();
        boolean rt = Prefs.on(this, Prefs.REALTIME, false);

        // hero
        LinearLayout hero = Ui.card(this);
        hero.setPadding(Ui.dp(this, 20), Ui.dp(this, 20), Ui.dp(this, 20), Ui.dp(this, 20));
        hero.setBackground(Ui.layer(this, Ui.LAYER)); // Fluent: the status sits on its own layered card
        hero.setLayoutParams(Ui.margins(this, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 16, 4, 16, 8));
        LinearLayout top = Ui.row(this);
        int icon, fg, bg;
        String title, sub;
        if (!threats.isEmpty()) {
            icon = R.drawable.ic_warning; fg = p.danger; bg = p.dangerBg;
            title = threats.size() == 1 ? "1 threat found" : threats.size() + " threats found";
            sub = "Review them below";
        } else if (scanning) {
            icon = R.drawable.ic_search; fg = p.primary; bg = p.container;
            title = "Scanning…"; sub = "You can leave this screen";
        } else if (!db) {
            icon = R.drawable.ic_shield; fg = p.warn; bg = p.warnBg;
            title = "Set up protection"; sub = Sigs.updating() ? "Downloading the signature database…" : "Download the signature database to start";
        } else if (!rt) {
            icon = R.drawable.ic_shield; fg = p.warn; bg = p.warnBg;
            title = "Realtime scanning is off"; sub = "Files are only checked when you scan";
        } else {
            icon = R.drawable.ic_shield_check; fg = p.primary; bg = p.container;
            title = "You're protected"; sub = "New files and apps are checked as they arrive";
        }
        top.addView(Ui.badge(this, icon, fg, bg, 56));
        LinearLayout tt = Ui.col(this);
        tt.setPadding(Ui.dp(this, 16), 0, 0, 0);
        tt.addView(Ui.title(this, title, 22));
        TextView st = Ui.text(this, sub, 14, p.sub);
        st.setPadding(0, Ui.dp(this, 2), 0, 0);
        tt.addView(st);
        top.addView(tt, Ui.lpW(1));
        hero.addView(top);

        // database line
        String dbLine;
        if (Sigs.updating()) dbLine = "Updating the database…";
        else if (Sigs.loading()) dbLine = "Loading signatures…";
        else if (loaded) dbLine = shortCount(Sigs.count()) + " signatures · updated " + Events.ago(this, Sigs.lastUpdate(this));
        else if (db) dbLine = "Database downloaded · not loaded yet";
        else dbLine = "No signature database yet (~" + Sigs.downloadSizeMb(this) + " MB)";
        TextView dbt = Ui.text(this, dbLine, 13, p.sub);
        dbt.setPadding(0, Ui.dp(this, 14), 0, 0);
        hero.addView(dbt);
        if (updateLog.length() > 0 && Sigs.updating()) {
            TextView ul = Ui.text(this, updateLog.toString().trim(), 12, p.sub);
            ul.setPadding(0, Ui.dp(this, 6), 0, 0);
            hero.addView(ul);
        }

        if (scanning) {
            scanBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            scanBar.setProgressTintList(android.content.res.ColorStateList.valueOf(p.primary));
            scanBar.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(p.primary));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 10));
            bl.topMargin = Ui.dp(this, 14);
            hero.addView(scanBar, bl);
            scanCount = Ui.text(this, "", 13, p.text);
            scanCount.setPadding(0, Ui.dp(this, 6), 0, 0);
            hero.addView(scanCount);
            scanFile = Ui.text(this, "", 12, p.sub);
            scanFile.setSingleLine();
            scanFile.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            hero.addView(scanFile);
            onProgress(Scanner.progressDone(), Scanner.progressTotal(), Scanner.progressFile());
            hero.addView(stacked(Ui.bigButton(this, R.drawable.ic_stop, "Stop scan", 1, new View.OnClickListener() {
                @Override public void onClick(View v) { Scanner.cancel(); Ui.toast(MainActivity.this, "Stopping…"); }
            }), 16));
        } else {
            View scanBtn = Ui.bigButton(this, R.drawable.ic_search, "Scan now", 0, new View.OnClickListener() {
                @Override public void onClick(View v) { startScan(); }
            });
            View upd = Ui.bigButton(this, R.drawable.ic_refresh, Sigs.updating() ? "Updating…" : db ? "Update database" : "Download database", db ? 1 : 0,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { update(); }
                    });
            if (db) { hero.addView(stacked(scanBtn, 16)); hero.addView(stacked(upd, 10)); }
            else hero.addView(stacked(upd, 16));
            Scanner.Result r = Scanner.lastResult();
            if (r != null && db) {
                TextView lr = Ui.text(this, "Last scan: " + (r.cancelled ? "stopped" : r.matches > 0 ? r.matches + " found" : "nothing found")
                        + " · " + NumberFormat.getInstance().format(r.files) + " files in " + (r.millis / 1000) + " s", 12, p.sub);
                lr.setPadding(0, Ui.dp(this, 10), 0, 0);
                hero.addView(lr);
            }
        }
        col.addView(hero);

        // threats
        if (!threats.isEmpty()) {
            col.addView(Ui.section(this, "Threats"));
            LinearLayout tc = Ui.card(this);
            for (int i = 0; i < threats.size(); i++) {
                if (i > 0) tc.addView(Ui.divider(this));
                tc.addView(threatRow(threats.get(i)));
            }
            col.addView(tc);
        }

        // setup needs
        boolean files = App.hasFileAccess(this);
        boolean notif = Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED;
        if (!files || !notif) {
            col.addView(Ui.section(this, "Needs your permission"));
            LinearLayout pc = Ui.card(this);
            if (org.grove.guard.fw.Shell.backend(this) != null) pc.addView(Ui.item(this, R.drawable.ic_bolt, "Set up with Shizuku", "One tap: file access, alerts and no battery limits", null,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            App.IO.execute(new Runnable() {
                                @Override public void run() {
                                    final String err = org.grove.guard.fw.Setup.grantBasics(MainActivity.this);
                                    runOnUiThread(new Runnable() { @Override public void run() { Ui.toast(MainActivity.this, err == null ? "Done" : err); show(); } });
                                }
                            });
                        }
                    }));
            if (!files) pc.addView(Ui.item(this, R.drawable.ic_folder, "Allow file access", "Needed to scan your storage and Downloads", null, new View.OnClickListener() {
                @Override public void onClick(View v) { askFileAccess(); }
            }));
            if (!notif) pc.addView(Ui.item(this, R.drawable.ic_warning, "Allow alerts", "So Groveguard can tell you when it finds something", null, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
                }
            }));
            col.addView(pc);
        }

        // protection switches
        col.addView(Ui.section(this, "Protection"));
        LinearLayout pc = Ui.card(this);
        String host = Watcher.host();
        String rtSub = !rt ? "Off — also in Quick Settings" : "accessibility".equals(host) ? "On · runs inside Web protection, no notification"
                : "service".equals(host) ? "On · background service" : "On · starting…";
        pc.addView(Ui.item(this, R.drawable.ic_bolt, "Realtime scanning", rtSub, rt, new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean on = !Prefs.on(MainActivity.this, Prefs.REALTIME, false);
                Prefs.set(MainActivity.this, Prefs.REALTIME, on);
                if (on && !App.hasFileAccess(MainActivity.this)) askFileAccess();
                RealtimeService.sync(MainActivity.this);
                if (on && !Sigs.downloaded(MainActivity.this) && !Sigs.updating()) update();
                show();
            }
        }));
        if (rt && "service".equals(host)) {
            pc.addView(Ui.item(this, 0, "Hide the background notification", "Turn off its notification category; scanning keeps running. Or turn on Web protection.", null,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            try {
                                startActivity(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()).putExtra(Settings.EXTRA_CHANNEL_ID, App.CH_BACKGROUND));
                            } catch (Exception e) { Ui.toast(MainActivity.this, "Open Android's notification settings for Groveguard"); }
                        }
                    }));
        }
        pc.addView(Ui.item(this, R.drawable.ic_globe, "Web protection & ad blocker (browser extension)",
                "Blocks ads, trackers and dangerous sites in Firefox or Chromium browsers with uBlock Origin / EasyList lists. No accessibility needed.", null,
                new View.OnClickListener() { @Override public void onClick(View v) { toggleWeb(); } }));
        pc.addView(Ui.item(this, R.drawable.ic_link, "Check a link", "Or share a page from Firefox to Groveguard", null, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.input(MainActivity.this, "Check a link", null, "example.com or https://…", "", new Ui.Cb<String>() {
                    @Override public void on(String s) {
                        if (s.isEmpty()) return;
                        startActivity(new Intent(MainActivity.this, CheckActivity.class).setAction(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s));
                    }
                });
            }
        }));
        col.addView(pc);

        // what to scan
        col.addView(Ui.section(this, "What “Scan now” checks"));
        LinearLayout wc = Ui.card(this);
        LinearLayout chips = new FlowLayout(this);
        chips.addView(scanChip("Apps", Prefs.SCAN_APPS, true));
        chips.addView(scanChip("Storage", Prefs.SCAN_STORAGE, true));
        chips.addView(scanChip("SD cards & USB", Prefs.SCAN_SD, false));
        chips.addView(scanChip("System", Prefs.SCAN_SYSTEM, false));
        chips.addView(scanChip("App data folders (Shizuku)", Prefs.SCAN_APPDATA, false));
        wc.addView(chips);
        TextView note = Ui.text(this, "Signature matching finds known malware. Each file's fingerprint is compared with "
                + shortCount(Math.max(Sigs.count(), 0)) + " known-bad ones, on your phone.", 12, p.sub);
        note.setPadding(0, Ui.dp(this, 6), 0, 0);
        wc.addView(note);
        col.addView(wc);
    }

    private View threatRow(final Detect.Threat t) {
        LinearLayout r = Ui.col(this);
        r.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        LinearLayout top = Ui.row(this);
        top.addView(Ui.badge(this, R.drawable.ic_bug, p.danger, p.dangerBg, 38));
        LinearLayout tx = Ui.col(this);
        tx.setPadding(Ui.dp(this, 12), 0, 0, 0);
        TextView n = Ui.title(this, t.pkg != null ? Detect.appName(this, t.pkg) : t.name(), 16);
        tx.addView(n);
        TextView pth = Ui.text(this, Scanner.display(new java.io.File(t.path)), 12, p.sub);
        pth.setSingleLine();
        pth.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        tx.addView(pth);
        tx.addView(Ui.text(this, t.type + " match · " + t.origin + " · " + Events.ago(this, t.time), 12, p.sub));
        top.addView(tx, Ui.lpW(1));
        r.addView(top);
        LinearLayout acts = Ui.row(this);
        acts.setGravity(Gravity.END);
        acts.addView(Ui.button(this, "Look up", 2, new View.OnClickListener() {
            @Override public void onClick(View v) { PromptActivity.lookup(MainActivity.this, t, null); }
        }));
        acts.addView(Ui.button(this, "Ignore", 2, new View.OnClickListener() {
            @Override public void onClick(View v) { PromptActivity.ignore(MainActivity.this, t); show(); }
        }));
        if (t.pkg != null) acts.addView(Ui.button(this, "Uninstall", 3, new View.OnClickListener() {
            @Override public void onClick(View v) { PromptActivity.uninstall(MainActivity.this, t); }
        }));
        else acts.addView(Ui.button(this, "Delete", 3, new View.OnClickListener() {
            @Override public void onClick(View v) { PromptActivity.delete(MainActivity.this, t, new Runnable() { @Override public void run() { show(); } }); }
        }));
        r.addView(acts);
        return r;
    }

    private TextView scanChip(String label, final String key, final boolean def) {
        return Ui.chip(this, label, Prefs.on(this, key, def), new View.OnClickListener() {
            @Override public void onClick(View v) { Prefs.set(MainActivity.this, key, !Prefs.on(MainActivity.this, key, def)); show(); }
        });
    }

    private View stacked(View v, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56));
        lp.topMargin = Ui.dp(this, topDp);
        v.setLayoutParams(lp);
        return v;
    }

    private LinearLayout spacedRow(View a, View b) {
        LinearLayout r = Ui.row(this);
        r.setPadding(0, Ui.dp(this, 16), 0, 0);
        r.addView(a, Ui.lpW(1));
        if (b != null) {
            LinearLayout.LayoutParams lp = Ui.lpW(1);
            lp.leftMargin = Ui.dp(this, 10);
            r.addView(b, lp);
        }
        return r;
    }

    static String shortCount(long n) {
        if (n >= 1_000_000) return String.format(java.util.Locale.getDefault(), "%.1fM", n / 1e6);
        if (n >= 10_000) return (n / 1000) + "k";
        return NumberFormat.getInstance().format(n);
    }

    private void startScan() {
        if (!Sigs.downloaded(this)) { update(); return; }
        if (Sigs.updating()) { Ui.toast(this, "Wait for the update to finish"); return; }
        if (Prefs.on(this, Prefs.SCAN_STORAGE, true) && !App.hasFileAccess(this)) {
            Ui.confirm(this, "Scan without file access?", "Groveguard can't see your storage yet, so only apps will be scanned.", "Allow access", new Runnable() {
                @Override public void run() { askFileAccess(); }
            });
        }
        Scanner.start(this);
        show();
    }

    void update() {
        if (Sigs.updating()) return;
        if (!Sigs.networkOk(this, true)) { Ui.toast(this, "No internet connection"); return; }
        Runnable go = new Runnable() {
            @Override public void run() {
                updateLog.setLength(0);
                Sigs.update(MainActivity.this, true, new Sigs.Progress() {
                    @Override public void on(final String line) {
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                updateLog.append(line).append('\n');
                                String[] lines = updateLog.toString().split("\n");
                                if (lines.length > 6) { updateLog.setLength(0); for (int i = lines.length - 6; i < lines.length; i++) updateLog.append(lines[i]).append('\n'); }
                                if (tab == 0) show();
                            }
                        });
                    }
                });
                show();
            }
        };
        if (Sigs.metered(this) && !Sigs.downloaded(this)) {
            Ui.confirm(this, "Download on mobile data?", "The first download is about " + Sigs.downloadSizeMb(this) + " MB. Later updates only fetch what changed.", "Download", go);
        } else go.run();
    }

    void askFileAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            }
        } else requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE}, 2);
    }

    /** Web protection is a browser extension now (accessibility services make banking apps refuse to run). */
    public void toggleWeb() {
        // pick the browser, the file goes to Downloads; each line says how to install it there
        final String[] names = { "Grove Browser", "Vivaldi (and other Chromium browsers on Android)", "Firefox", "Computer (Chrome, Edge, Vivaldi, Brave)" };
        Ui.dialog(this).setTitle("Web protection extension")
                .setItems(names, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        if (w == 0) howTo("Grove Browser", "Groveguard is already built into Grove Browser and links to this app by itself. Nothing to install.", null, null);
                        else if (w == 1) howTo("Vivaldi", "1. In Vivaldi open the extensions page and turn on developer mode.\n"
                                + "2. Remove any older Groveguard there.\n"
                                + "3. Open your Files app \u2192 Downloads and drag groveguard-chromium.crx onto the extensions page.\n"
                                + "4. Open Groveguard's options and pair it with this app.\n\n"
                                + "Don't use \u201Cload unpacked\u201D on Android, it crashes Vivaldi.", "groveguard-chromium.crx", "application/x-chrome-extension");
                        else if (w == 2) howTo("Firefox", "Signed by Mozilla, so Firefox installs it.\n\n"
                                + "1. In Firefox open Settings \u2192 About Firefox and tap the Firefox logo 5 times.\n"
                                + "2. Go back to Settings and tap \u201CInstall extension from file\u201D.\n"
                                + "3. Pick groveguard-firefox.xpi from Downloads.\n"
                                + "4. Open Groveguard's options and pair it with this app.", "groveguard-firefox.xpi", "application/x-xpinstall");
                        else howTo("Computer", "Unzip groveguard-chromium.zip into a folder you keep. On the browser's extensions page turn on developer mode, "
                                + "choose \u201CLoad unpacked\u201D and pick that folder.", "groveguard-chromium.zip", "application/zip");
                    }
                })
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void howTo(String title, String text, final String file, final String mime) {
        android.app.AlertDialog.Builder b = Ui.dialog(this).setTitle(title).setMessage(text + (file != null ? "\n\nThe file is saved to your Downloads folder." : ""));
        if (file != null) b.setPositiveButton("Save file", new android.content.DialogInterface.OnClickListener() {
            @Override public void onClick(android.content.DialogInterface d, int w) { saveAsset(file, mime); }
        });
        b.setNegativeButton(android.R.string.cancel, null).show();
    }

    private void saveAsset(final String name, final String mime) {
        App.IO.execute(new Runnable() {
            @Override public void run() {
                String err = null;
                try (java.io.InputStream in = getAssets().open(name)) {
                    java.io.OutputStream out;
                    if (Build.VERSION.SDK_INT >= 29) {
                        android.content.ContentValues v = new android.content.ContentValues();
                        v.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name);
                        v.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mime);
                        v.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS);
                        Uri u = getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                        if (u == null) throw new java.io.IOException("Couldn't create the file");
                        out = getContentResolver().openOutputStream(u);
                    } else {
                        out = new java.io.FileOutputStream(new java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), name));
                    }
                    try (java.io.OutputStream o = out) {
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                    }
                } catch (Exception e) { err = e.getMessage(); }
                final String fe = err;
                runOnUiThread(new Runnable() { @Override public void run() { Ui.toast(MainActivity.this, fe == null ? "Saved " + name + " to Downloads" : "Couldn't save: " + fe); } });
            }
        });
    }

    // ---------------------------------------------------------------- Activity

    private void buildActivity(LinearLayout col) {
        col.addView(pageHeader(this, "Activity", "What Groveguard has been doing"));
        List<Events.Event> ev = Events.all();
        LinearLayout c = Ui.card(this);
        if (ev.isEmpty()) {
            c.addView(Ui.text(this, "Nothing yet. Scans, updates, alerts and firewall changes will show up here.", 14, p.sub));
        }
        int n = 0;
        for (Events.Event e : ev) {
            if (n++ >= 150) break;
            if (n > 1) c.addView(Ui.divider(this));
            LinearLayout r = Ui.row(this);
            r.setGravity(Gravity.TOP);
            r.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
            int ic = R.drawable.ic_check, fg = p.primary, bg = p.container;
            switch (e.kind) {
                case Events.THREAT: ic = R.drawable.ic_bug; fg = p.danger; bg = p.dangerBg; break;
                case Events.WEB: ic = R.drawable.ic_globe; fg = p.danger; bg = p.dangerBg; break;
                case Events.ERROR: ic = R.drawable.ic_warning; fg = p.warn; bg = p.warnBg; break;
                case Events.FW: ic = R.drawable.ic_wall; break;
                case Events.DB: ic = R.drawable.ic_refresh; break;
                case Events.SCAN: ic = R.drawable.ic_search; break;
                default: ic = R.drawable.ic_check;
            }
            r.addView(Ui.badge(this, ic, fg, bg, 34));
            LinearLayout tx = Ui.col(this);
            tx.setPadding(Ui.dp(this, 12), 0, 0, 0);
            tx.addView(Ui.title(this, e.title, 15));
            if (!e.detail.isEmpty()) tx.addView(Ui.text(this, e.detail, 13, p.sub));
            TextView when = Ui.text(this, Events.ago(this, e.time), 12, p.sub);
            when.setAlpha(0.8f);
            tx.addView(when);
            r.addView(tx, Ui.lpW(1));
            c.addView(r);
        }
        col.addView(c);
        if (!ev.isEmpty()) {
            LinearLayout r = Ui.row(this);
            r.setGravity(Gravity.END);
            r.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), 0);
            r.addView(Ui.button(this, "Clear", 2, new View.OnClickListener() {
                @Override public void onClick(View v) { Events.clear(); show(); }
            }));
            col.addView(r);
        }
    }

    /** Lays out chips in rows that wrap. */
    public static class FlowLayout extends LinearLayout {
        public FlowLayout(android.content.Context c) {
            super(c);
            setClipChildren(false);
            setClipToPadding(false);
            setPadding(0, Ui.dp(c, 4), 0, Ui.dp(c, 4));
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            int maxW = MeasureSpec.getSize(wSpec) - getPaddingLeft() - getPaddingRight();
            int x = 0, y = 0, rowH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View ch = getChildAt(i);
                measureChild(ch, MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                LayoutParams lp = (LayoutParams) ch.getLayoutParams();
                int w = ch.getMeasuredWidth() + lp.leftMargin + lp.rightMargin, h = ch.getMeasuredHeight() + lp.topMargin + lp.bottomMargin;
                if (x + w > maxW && x > 0) { x = 0; y += rowH; rowH = 0; }
                x += w;
                rowH = Math.max(rowH, h);
            }
            setMeasuredDimension(MeasureSpec.getSize(wSpec), y + rowH + getPaddingTop() + getPaddingBottom());
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int maxW = r - l - getPaddingLeft() - getPaddingRight(), x = 0, y = 0, rowH = 0, px = getPaddingLeft(), py = getPaddingTop();
            for (int i = 0; i < getChildCount(); i++) {
                View ch = getChildAt(i);
                LayoutParams lp = (LayoutParams) ch.getLayoutParams();
                int w = ch.getMeasuredWidth() + lp.leftMargin + lp.rightMargin, h = ch.getMeasuredHeight() + lp.topMargin + lp.bottomMargin;
                if (x + w > maxW && x > 0) { x = 0; y += rowH; rowH = 0; }
                ch.layout(px + x + lp.leftMargin, py + y + lp.topMargin, px + x + lp.leftMargin + ch.getMeasuredWidth(), py + y + lp.topMargin + ch.getMeasuredHeight());
                x += w;
                rowH = Math.max(rowH, h);
            }
        }
    }
}
