/*
 * Bastion — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Bastion contributors.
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
    private static final String[] TABS = {"Home", "Network", "Apps", "Activity"};
    private static final int[] TAB_ICONS = {R.drawable.ic_shield, R.drawable.ic_globe, R.drawable.ic_apps, R.drawable.ic_history};
    public static final int TAB_SETTINGS = 7, TAB_WEB = 8, TAB_CHECKUP = 9, TAB_LOCKDOWN = 10, TAB_RISK = 11, TAB_DNS = 12;
    public static final int TAB_PDNS = 13, TAB_NEXTDNS = 14, TAB_INSTALLER = 15, TAB_DNSLISTS = 16, TAB_TUNNEL = 17, TAB_FIREWALL = 18, TAB_SCANNING = 19, TAB_BATTERY = 20, TAB_WG = 21, TAB_RULES = 22, TAB_STATS = 23, TAB_PROBLEMS = 24;
    private int subParent = 0, appsSub = 0; // where a sub-page goes back to; Apps tab: 0 installed, 1 background
    private String riskPkg;
    private org.grove.guard.ui.WebPage webPage;

    private Ui.Pal p;
    private FrameLayout content;
    private LinearLayout top;     // page title (main tabs) or back arrow (sub-pages), and the page's actions
    private LinearLayout nav;     // the four tabs, at the bottom
    private int mainTab;          // the tab a sub-page belongs to
    private int shownTab = -1;
    private int tab; // UI thread only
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
        Ui.apply(this);
        p = Ui.pal(this);
        final LinearLayout root = Ui.col(this);
        root.setBackgroundColor(Ui.BG);
        top = Ui.row(this);
        root.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 68)));
        content = new SwipeFrame(this);
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        nav = Ui.row(this);
        root.addView(nav, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 76)));
        nav.setBackgroundColor(Ui.CARD);
        root.addOnLayoutChangeListener(new View.OnLayoutChangeListener() { // the tabs step aside while the keyboard is open
            private int full;
            @Override public void onLayoutChange(View v, int l, int t, int r, int bt, int ol, int ot, int or, int ob) {
                full = r - l != or - ol ? bt - t : Math.max(full, bt - t);
                final int want = bt - t < full * 0.8f ? View.GONE : View.VISIBLE;
                if (nav.getVisibility() != want) nav.post(new Runnable() { @Override public void run() { nav.setVisibility(want); } });
            }
        });
        root.setFilterTouchesWhenObscured(true); // ignore taps while another app draws over us (tapjacking)
        setContentView(root);
        tab = b != null ? b.getInt("tab", 0) : getIntent().getIntExtra("tab", 0);
        if (tab >= 4 && tab <= 6) tab = 0; // tabs from older versions (Background, Web, History) moved
        if (tab == 1 && b == null && getIntent().hasExtra("tab")) { subParent = 1; tab = TAB_FIREWALL; } // "tab 1" used to be the firewall
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !Prefs.on(this, "asked_notif", false)) {
            Prefs.set(this, "asked_notif", true);
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        if (!Prefs.sp(this).contains(Prefs.AUTO_UPDATE)) Prefs.set(this, Prefs.AUTO_UPDATE, true);
        Jobs.schedule(this);
        if (b == null) getWindow().getDecorView().post(new Runnable() { @Override public void run() { handleRiskIntent(getIntent()); } });
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.hasExtra("tab")) { tab = i.getIntExtra("tab", 0); show(); }
        handleRiskIntent(i);
    }

    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); out.putInt("tab", tab); }

    @Override protected void onResume() {
        super.onResume();
        markStale(); // things may have changed while away: pages refresh as you reach them
        org.grove.guard.fw.Firewall.ensureLocked(this); // Reddit apps: always blocked
        Sigs.addListener(this); Scanner.addListener(this); Events.addListener(this); Firewall.addListener(this); Shizuku.addListener(this); org.grove.guard.web.WebFilter.addListener(this);
        App.IO.execute(new Runnable() { @Override public void run() { Detect.prune(getApplicationContext()); } });
        Sigs.ensureLoaded(this);
        RealtimeService.sync(this);
        secureWindow();
        if (org.grove.guard.ui.Lock.needsAuth(this)) {
            content.setVisibility(View.INVISIBLE);
            top.setVisibility(View.INVISIBLE);
            nav.setAlpha(0f);
            if (authing) return;
            authing = true;
            org.grove.guard.ui.Lock.authenticate(this, "Fingerprint or screen lock", new org.grove.guard.ui.Lock.Result() {
                @Override public void done(boolean ok) {
                    authing = false;
                    if (!ok) { finish(); return; }
                    content.setVisibility(View.VISIBLE);
                    top.setVisibility(View.VISIBLE);
                    nav.setAlpha(1f);
                    show();
                }
            });
            return;
        }
        content.setVisibility(View.VISIBLE);
        top.setVisibility(View.VISIBLE);
        nav.setAlpha(1f);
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
        if (req == 42) { // VPN consent for the DNS filter
            if (res == RESULT_OK && pendingDnsMode >= 0) setDnsMode(pendingDnsMode); else Ui.toast(this, "The DNS filter needs Android's VPN permission");
            pendingDnsMode = -1;
            return;
        }
        if (req == PICK_CONF) {
            if (res != RESULT_OK || data == null || data.getData() == null) return;
            try (java.io.InputStream in = getContentResolver().openInputStream(data.getData())) {
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(); byte[] b = new byte[4096]; int n;
                while ((n = in.read(b)) > 0 && bo.size() < 65536) bo.write(b, 0, n);
                String nm = null;
                try (android.database.Cursor cu = getContentResolver().query(data.getData(), new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                    if (cu != null && cu.moveToFirst()) { nm = cu.getString(0); if (nm != null && nm.endsWith(".conf")) nm = nm.substring(0, nm.length() - 5); }
                } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
                wgAdd(nm, bo.toString("UTF-8"));
            } catch (Exception e) { Ui.toast(this, "Couldn't read the file"); }
            return;
        }
        if (req == REQ_ADMIN) { if (Admin.on(this)) Ui.toast(this, "Uninstall protection on"); show(); return; }
        if (req == PICK_APK) { // "Install an app": the file goes through the malware check, then the installer
            if (res == RESULT_OK && data != null) {
                Intent i = new Intent(this, InstallActivity.class).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                if (data.getClipData() != null && data.getClipData().getItemCount() > 1) {
                    java.util.ArrayList<android.net.Uri> l = new java.util.ArrayList<>();
                    for (int k = 0; k < data.getClipData().getItemCount(); k++) l.add(data.getClipData().getItemAt(k).getUri());
                    i.setAction(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, l).setType("*/*");
                    i.setClipData(data.getClipData());
                } else i.setAction(Intent.ACTION_VIEW).setDataAndType(data.getData() != null ? data.getData() : data.getClipData().getItemAt(0).getUri(), "application/vnd.android.package-archive");
                startActivity(i);
            }
            return;
        }
        if (!org.grove.guard.ui.Lock.onResult(req, res)) super.onActivityResult(req, res, data);
    }

    @Override protected void onPause() {
        Sigs.removeListener(this); Scanner.removeListener(this); Events.removeListener(this); Firewall.removeListener(this); Shizuku.removeListener(this); org.grove.guard.web.WebFilter.removeListener(this);
        super.onPause();
    }

    // ---------------------------------------------------------------- listeners

    @Override public void onSigsChanged() { if (tab == 0 || tab == TAB_SETTINGS) refreshSoon(); }

    @Override public void onProgress(int done, int total, String current) {
        if (tab != 0) return;
        if (scanBar == null) { refreshSoon(); return; }
        scanBar.setIndeterminate(total == 0);
        if (total > 0) { scanBar.setMax(total); scanBar.setProgress(done); }
        scanFile.setText(current);
        scanCount.setText(total > 0 ? NumberFormat.getInstance().format(done) + " of " + NumberFormat.getInstance().format(total) + " files" : "");
    }

    @Override public void onFinished(Scanner.Result r) { if (tab == 0) refreshSoon(); }

    @Override public void onEvent(Events.Event e) { if (tab == 0 && e != null && Events.THREAT.equals(e.kind)) refreshSoon(); else if (tab != 3) stale.add(3); }

    @Override public void onWebChanged() { if (tab == TAB_WEB) refreshSoon(); }

    @Override public void onFirewallChanged() { if (tab == TAB_FIREWALL && firewallPage != null) firewallPage.refreshHeader(); else if (tab == 1) refreshSoon(); }

    @Override public void onShizukuChanged() {
        if (tab == TAB_FIREWALL && firewallPage != null) firewallPage.refreshHeader();
        else if (tab == 2 && backgroundPage != null) backgroundPage.reload();
        else if (tab == 3 && appsPage != null) appsPage.refreshHeader();
        else if (tab == 0 || tab == TAB_SETTINGS) refreshSoon();
    }

    public void openTab(int t) {
        if (content.getVisibility() != View.VISIBLE) return; // the tabs are hidden behind the app lock
        if (t == tab) { ScrollView sv = curScroll(); if (sv != null) sv.smoothScrollTo(0, 0); return; } // tapping the open tab: back to its top
        if (t == TAB_SETTINGS) { lastTab = tab; push(); } else backStack.clear();
        tab = t; navigating = true; show();
    }

    // ---- back stack: every sub-page remembers the page it was opened from and where that page was scrolled to
    private final java.util.ArrayDeque<int[]> backStack = new java.util.ArrayDeque<>();
    private int restoreY = -1;

    private ScrollView curScroll() {
        View v = content.getChildCount() > 0 ? content.getChildAt(0) : null;
        return v instanceof ScrollView ? (ScrollView) v : null;
    }

    private void push() { ScrollView sv = curScroll(); backStack.push(new int[]{tab, sv != null ? sv.getScrollY() : 0}); }

    private boolean pop() {
        int[] e = backStack.poll();
        if (e == null) return false;
        tab = e[0]; restoreY = e[1]; wentBack = true;
        if (tab < TABS.length) navigating = true; // a main tab comes back exactly as it was
        show();
        return true;
    }

    /** Scrolls to y right after layout and before the first frame is drawn, so the page never flashes at the top. */
    private static void keepY(final ScrollView sv, final int y) {
        if (y <= 0) return;
        sv.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                if (sv.getChildCount() > 0 && sv.getChildAt(0).getHeight() == 0) return true; // not laid out yet
                sv.getViewTreeObserver().removeOnPreDrawListener(this);
                sv.scrollTo(0, y);
                return true;
            }
        });
    }

    /** Data changed in the background: refresh the open page once things settle (many changes = one refresh). */
    private final Runnable refresh = new Runnable() { @Override public void run() { if (!isFinishing()) show(); } };
    private void refreshSoon() { App.MAIN.removeCallbacks(refresh); App.MAIN.postDelayed(refresh, 400); }
    private long lastTouch;
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent e) { lastTouch = android.os.SystemClock.uptimeMillis(); return super.dispatchTouchEvent(e); }

    // ---- ready pages: the four main tabs are built once and kept, so switching is instant and smooth
    private final android.util.SparseArray<ScrollView> pages = new android.util.SparseArray<>();
    private final java.util.HashSet<Integer> stale = new java.util.HashSet<>();
    private boolean navigating;

    /** Pages whose data may have changed get rebuilt the next time they're needed (or quietly in the background). */
    private void markStale() { for (int i = 0; i < pages.size(); i++) stale.add(pages.keyAt(i)); }

    /** Builds the other main tabs a moment after the screen settles, one at a time, so they're ready before you tap. */
    private final Runnable prebuild = new Runnable() {
        @Override public void run() {
            if (isFinishing()) return;
            for (int t = 0; t < TABS.length; t++) {
                if (t == tab || t == 2 || pages.get(t) != null) continue; // Apps keeps its own lists; changed pages rebuild when you open them
                if (android.os.SystemClock.uptimeMillis() - lastTouch < 1500) { App.MAIN.postDelayed(this, 800); return; } // never while you scroll
                int real = tab;
                tab = t;
                try { pages.put(t, buildPage(t)); stale.remove(t); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); } finally { tab = real; }
                App.MAIN.postDelayed(this, 120); // one page per pass: never a long freeze
                return;
            }
        }
    };

    @Override public void onBackPressed() {
        if (tab == TAB_NEXTDNS && nextDnsPage != null && nextDnsPage.back()) return;
        if (tab >= TAB_SETTINGS && pop()) return;
        if (tab == TAB_NEXTDNS) { tab = TAB_PDNS; show(); return; }
        if (tab > TAB_SETTINGS) { tab = subParent; show(); return; }
        if (tab == TAB_SETTINGS) { tab = lastTab; navigating = true; show(); return; }
        super.onBackPressed();
    }

    /** Page heading. Main tabs have their title in the bar at the top, so only the line under it is shown there. */
    public static View pageHeader(final Activity a, String title, String subtitle) {
        if (a instanceof MainActivity && ((MainActivity) a).tab >= TAB_SETTINGS) return Ui.heading(a, title, subtitle);
        TextView t = Ui.text(a, subtitle, 14, Ui.DIM);
        t.setPadding(Ui.dp(a, Ui.GUTTER), 0, Ui.dp(a, Ui.GUTTER), Ui.dp(a, 10));
        if (subtitle == null || subtitle.isEmpty()) t.setVisibility(View.GONE);
        return t;
    }

    // ---------------------------------------------------------------- the bars

    private int navShown = -1;

    private void buildNav() {
        final boolean sub = tab >= TAB_SETTINGS;
        if (!sub) mainTab = tab;
        top.removeAllViews();
        top.setPadding(Ui.dp(this, sub ? 10 : Ui.GUTTER), 0, Ui.dp(this, 10), 0);
        if (sub) top.addView(barButton(R.drawable.ic_back, "Back", new Runnable() { @Override public void run() { onBackPressed(); } }));
        TextView t = Ui.title(this, sub ? "" : tab == 0 ? "Bastion" : TABS[tab], 28);
        t.setTypeface(Ui.regular());
        t.setSingleLine();
        top.addView(t, Ui.lpW(1));
        if (tab != TAB_SETTINGS) top.addView(barButton(R.drawable.ic_settings, "Settings", new Runnable() { @Override public void run() { openTab(TAB_SETTINGS); } }));
        nav.removeAllViews();
        for (int i = 0; i < TABS.length; i++) {
            final int idx = i;
            final boolean on = i == mainTab;
            LinearLayout b = Ui.col(this);
            b.setGravity(Gravity.CENTER);
            FrameLayout ic = new FrameLayout(this);
            View pill = new View(this); // Material's marker behind the open tab's icon
            pill.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Ui.PRESS), Ui.round(on ? Ui.TONE : 0, Ui.dp(this, 16)), Ui.round(0xFFFFFFFF, Ui.dp(this, 16))));
            ic.addView(pill, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            ic.addView(Ui.icon(this, TAB_ICONS[i], on ? Ui.ON_TONE : Ui.DIM, 24), new FrameLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24), Gravity.CENTER));
            b.addView(ic, new LinearLayout.LayoutParams(Ui.dp(this, 60), Ui.dp(this, 32)));
            if (on && navShown != mainTab) { // it opens out from the icon
                if (navShown >= 0) { pill.setScaleX(0.4f); pill.setAlpha(0f); pill.animate().scaleX(1f).alpha(1f).setDuration(Ui.BOUNCY.ms).setInterpolator(Ui.BOUNCY).start(); }
            }
            TextView l = Ui.text(this, TABS[i], 12, on ? Ui.FG : Ui.DIM);
            l.setTypeface(Ui.semibold());
            l.setPadding(0, Ui.dp(this, 4), 0, 0);
            l.setGravity(Gravity.CENTER_HORIZONTAL);
            b.addView(l);
            b.setContentDescription(TABS[i] + (on ? ", selected" : ""));
            b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { openTab(idx); } });
            nav.addView(b, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        }
        navShown = mainTab;
    }

    /** An icon in the top bar. */
    private View barButton(int icon, String label, final Runnable r) {
        FrameLayout f = new FrameLayout(this);
        f.addView(Ui.icon(this, icon, Ui.FG, 24), new FrameLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24), Gravity.CENTER));
        f.setBackground(Ui.ripple(this, Ui.dp(this, 24)));
        f.setContentDescription(label);
        f.setTooltipText(label);
        f.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { r.run(); } });
        f.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));
        return f;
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
            if (tab >= TABS.length) return false; // swiping is for the main tabs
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
                else if (getChildCount() > 0) getChildAt(0).animate().translationX(0).setDuration(Ui.BOUNCY.ms).setInterpolator(Ui.BOUNCY).start();
            }
            return true;
        }
    }

    public void recreateTab() { show(); }

    /** Puts a page on screen. When it's another page, the old one slips away while the new one arrives. */
    private void swap(View page) {
        final View old = content.getChildCount() > 0 ? content.getChildAt(0) : null;
        if (old == page) return;
        content.removeAllViews();
        if (page.getParent() != null) ((ViewGroup) page.getParent()).removeView(page); // still slipping away
        if (old != null && shownTab != tab && shownTab >= 0 && old.isLaidOut()) {
            final android.view.ViewGroupOverlay over = content.getOverlay();
            over.add(old);
            boolean tabs = tab < TABS.length && shownTab < TABS.length;
            old.animate().alpha(0f).translationX(tabs ? 0 : -dir() * Ui.dp(this, 30)).setStartDelay(0).setDuration(90).setInterpolator(Ui.LEAVE).withLayer().withEndAction(new Runnable() {
                @Override public void run() { // kept pages must be whole again the next time they're shown
                    if (old.getParent() == content) return;
                    over.remove(old);
                    old.setAlpha(1f); old.setTranslationX(0);
                }
            }).start();
        }
        content.addView(page);
    }

    /** 1 = going deeper, -1 = going back. */
    private int dir() { return tab < TABS.length ? -1 : shownTab < TABS.length || tab == shownTab || !wentBack ? 1 : -1; }
    private boolean wentBack;

    /** Material motion: main tabs fade through (the new one grows in slightly); deeper pages slide in from the right, and back out. */
    private void enter(View page, android.view.ViewGroup items) {
        if (shownTab == tab) { page.setTranslationX(0); page.setAlpha(1f); page.setScaleX(1f); page.setScaleY(1f); return; }
        boolean tabs = tab < TABS.length && shownTab < TABS.length;
        int dir = dir();
        shownTab = tab; wentBack = false;
        page.setAlpha(0f);
        page.setTranslationX(tabs ? 0 : dir * Ui.dp(this, 36));
        page.setScaleX(tabs ? 0.95f : 1f); page.setScaleY(tabs ? 0.95f : 1f);
        page.animate().alpha(1f).translationX(0).scaleX(1f).scaleY(1f).setStartDelay(50).setDuration(340).setInterpolator(Ui.EMPHASIZED).withLayer().withEndAction(null).start(); // one layer: no stutter
    }

    void show() {
        buildNav();
        if (tab == TAB_FIREWALL) {
            if (firewallPage == null) firewallPage = new FirewallPage(this);
            if (firewallPage.view().getParent() != content) { swap(firewallPage.view()); }
            enter(firewallPage.view(), null);
            firewallPage.refreshHeader();
            return;
        }
        if (tab == 2) {
            final boolean navA = navigating; navigating = false;
            // Apps: installed apps and what runs in the background, one tab with a switch at the top
            LinearLayout box = Ui.col(this);
            LinearLayout chips = Ui.row(this);
            chips.setPadding(Ui.dp(this, Ui.GUTTER), 0, Ui.dp(this, Ui.GUTTER), Ui.dp(this, 6));
            String[] names = {"Installed apps", "Background"};
            for (int i = 0; i < 2; i++) {
                final int idx = i;
                chips.addView(Ui.chip(this, names[i], appsSub == i, new View.OnClickListener() { @Override public void onClick(View v) { appsSub = idx; show(); } }));
            }
            box.addView(chips);
            View page;
            if (appsSub == 1) {
                if (backgroundPage == null) backgroundPage = new org.grove.guard.ui.BackgroundPage(this);
                else if (backgroundPage.view().getParent() == null && !navA) backgroundPage.reload();
                page = backgroundPage.view();
            } else {
                if (appsPage == null) appsPage = new org.grove.guard.ui.AppsPage(this);
                else if (appsPage.view().getParent() == null && !navA) appsPage.reload();
                page = appsPage.view();
            }
            if (page.getParent() != null) ((ViewGroup) page.getParent()).removeView(page);
            box.addView(page, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            swap(box);
            enter(box, null);
            return;
        }
        boolean nav = navigating; navigating = false;
        if (tab < TABS.length && tab != 2) {
            if (nav && restoreY >= 0 && pages.get(tab) != null && !stale.contains(tab)) keepY(pages.get(tab), restoreY);
            ScrollView ready = pages.get(tab);
            if (!(nav && ready != null && !stale.contains(tab))) { // rebuild this tab (its data changed, or first time)
                if (!nav) markStale(); // something changed: the other tabs refresh when you get to them
                int y0 = restoreY >= 0 ? restoreY : ready != null ? ready.getScrollY() : 0;
                ready = buildPage(tab);
                keepY(ready, y0);
                pages.put(tab, ready); stale.remove(tab);
            }
            if (ready.getParent() != content) {
                if (ready.getParent() != null) ((android.view.ViewGroup) ready.getParent()).removeView(ready);
                swap(ready);
                enter(ready, nav ? null : (android.view.ViewGroup) ready.getChildAt(0));
            } else if (content.getChildCount() > 1) { swap(ready); }
            restoreY = -1;
            App.MAIN.removeCallbacks(prebuild);
            App.MAIN.postDelayed(prebuild, 1200);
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
        if (restoreY >= 0) { keepScroll = restoreY; restoreY = -1; }
        sv.setTag(tab);
        if (tab == 0) buildProtect(col);
        else if (tab == 1) buildNetwork(col);
        else if (tab == TAB_SCANNING) buildScanning(col);
        else if (tab == TAB_BATTERY) buildBattery(col);
        else if (tab == TAB_WG) buildWg(col);
        else if (tab == TAB_STATS) buildStats(col);
        else if (tab == TAB_PROBLEMS) buildProblems(col);
        else if (tab == TAB_RULES) new org.grove.guard.ui.WebPage(this).buildRules(col);
        else if (tab == 3) { if (activityPage == null) activityPage = new org.grove.guard.ui.ActivityPage(this); activityPage.build(col); }
        else if (tab == TAB_WEB) { if (webPage == null) webPage = new org.grove.guard.ui.WebPage(this); webPage.build(col); }
        else if (tab == TAB_CHECKUP) buildCheckup(col);
        else if (tab == TAB_LOCKDOWN) buildLockdown(col);
        else if (tab == TAB_RISK) buildRisk(col);
        else if (tab == TAB_DNS) buildDns(col);
        else if (tab == TAB_PDNS) { if (pdnsPage == null) pdnsPage = new org.grove.guard.ui.PdnsPage(this); pdnsPage.build(col); }
        else if (tab == TAB_NEXTDNS) { if (nextDnsPage == null) nextDnsPage = new org.grove.guard.ui.NextDnsPage(this); nextDnsPage.build(col); }
        else if (tab == TAB_TUNNEL) { if (tunnelPage == null) tunnelPage = new org.grove.guard.ui.TunnelPage(this); tunnelPage.build(col); }
        else if (tab == TAB_DNSLISTS) { if (dnsListsPage == null) dnsListsPage = new org.grove.guard.ui.DnsListsPage(this); dnsListsPage.build(col); }
        else {
            if (settingsPage == null) settingsPage = new SettingsPage(this);
            if (settingsQuery.isEmpty()) {
                settingsPage.build(col);
                LinearLayout tmp = Ui.col(this);
                buildSettingsSearch(tmp); // the search box goes right under the page title
                int at = Math.min(1, col.getChildCount());
                while (tmp.getChildCount() > 0) { View v = tmp.getChildAt(0); tmp.removeViewAt(0); col.addView(v, at++); }
            } else { col.addView(pageHeader(this, "Settings", "")); buildSettingsSearch(col); }
        }
        swap(sv);
        enter(sv, col);
        keepY(sv, keepScroll);
    }

    /** One main tab's page, ready to show (not attached). */
    private ScrollView buildPage(int t) {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        LinearLayout col = Ui.col(this);
        col.setPadding(0, 0, 0, Ui.dp(this, 24));
        sv.addView(col);
        sv.setTag(t);
        if (t == 0) { scanBar = null; buildProtect(col); }
        else if (t == 1) buildNetwork(col);
        else { if (activityPage == null) activityPage = new org.grove.guard.ui.ActivityPage(this); activityPage.build(col); }
        return sv;
    }

    // ---------------------------------------------------------------- Protect

    private org.grove.guard.ui.ActivityPage activityPage;
    private org.grove.guard.ui.PdnsPage pdnsPage;
    private org.grove.guard.ui.DnsListsPage dnsListsPage;
    private org.grove.guard.ui.TunnelPage tunnelPage;
    private org.grove.guard.ui.NextDnsPage nextDnsPage;

    /** The built-in installer's own settings (install modes, options, uninstaller). */
    public void openInstaller() {
        try { startActivity(new Intent().setClassName(this, "org.grove.guard.installer.ui.activity.SettingsActivity")); }
        catch (Exception e) { Ui.toast(this, "Couldn't open the installer"); }
    }

    /** Opens Activity with a filter chosen (e.g. "privdns"). */
    public void openActivityFilter(String f) {
        if (activityPage == null) activityPage = new org.grove.guard.ui.ActivityPage(this);
        activityPage.setFilter(f);
        tab = 3; show();
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == 51 || req == 52) show();
    }

    /** Opens a sub-page (checkup, Lockdown, web protection, a risky app); Back returns to where it was opened from. */
    public void openSub(int t) { if (tab != t) { push(); subParent = tab > TAB_SETTINGS ? subParent : tab; tab = t; show(); } }

    void openRisk(String pkg) { riskPkg = pkg; openSub(TAB_RISK); }

    private boolean checkupRunning;

    void refreshCheckup() {
        if (checkupRunning) return;
        checkupRunning = true;
        App.IO.execute(new Runnable() {
            @Override public void run() {
                try { org.grove.guard.scan.Checkup.run(getApplicationContext()); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
                checkupRunning = false;
                runOnUiThread(new Runnable() { @Override public void run() { if (!isFinishing() && (tab == 0 || tab == TAB_CHECKUP)) show(); } });
            }
        });
    }

    private void handleRiskIntent(Intent i) {
        if (i == null) return;
        String ig = i.getStringExtra("risk_ignore");
        if (ig != null) { org.grove.guard.scan.Checkup.ignore(this, ig); Ui.toast(this, "OK, Bastion won't warn about it again"); refreshCheckup(); i.removeExtra("risk_ignore"); }
        if (i.hasExtra("warp") && tab == TAB_DNS) { Prefs.set(this, org.grove.guard.fw.warp.Warp.ON, i.getIntExtra("warp", 0) == 1); i.removeExtra("warp"); }
        if (i.hasExtra("dns_mode") && tab == TAB_DNS) { int m = i.getIntExtra("dns_mode", 0); i.removeExtra("dns_mode"); setDnsMode(m); }
        String r = i.getStringExtra("risk");
        if (r != null) { i.removeExtra("risk"); subParent = 0; riskPkg = r; tab = TAB_RISK; show(); }
    }

    /** Home: today's blocks as one number and a chart; tap for every statistic. */
    /** A card that is one big button. */
    private View tile(View inside, View.OnClickListener l) {
        LinearLayout r = new Ui.Row(this), card = Ui.card(this);
        r.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 14));
        r.addView(inside, Ui.lpW(1));
        r.setForeground(Ui.ripple(this, 0));
        r.setOnClickListener(l);
        card.addView(r);
        return card;
    }

    private void homeToday(LinearLayout col) {
        final boolean dnsOn = org.grove.guard.fw.Dns.mode(this) == org.grove.guard.fw.Dns.FILTER;
        long[] d = Stats.dnsCounts(this), hr = Stats.hourly(this), two = new long[12];
        for (int i = 0; i < 24; i++) two[i / 2] += hr[i];
        col.addView(Ui.section(this, "Blocked today"));
        LinearLayout c = Ui.col(this);
        TextView n = Ui.text(this, NumberFormat.getInstance().format(d[1]), 44, p.primary);
        n.setTypeface(Ui.semibold()); n.setIncludeFontPadding(false);
        c.addView(n);
        TextView of = Ui.text(this, !dnsOn && d[0] == 0 ? "Turn on the DNS filter to start blocking" : "of " + NumberFormat.getInstance().format(d[0]) + " lookups", 14, p.sub);
        of.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 14));
        c.addView(of);
        c.addView(new org.grove.guard.ui.Charts.Bars(this, two, new String[]{"12 am", "6 am", "12 pm", "6 pm", ""}));
        TextView more = Ui.title(this, "All statistics  \u203A", 14); more.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 6));
        c.addView(more);
        col.addView(tile(c, new View.OnClickListener() { @Override public void onClick(View v) { openSub(TAB_STATS); } }));
    }

    /** Home: the switches you use most. */
    private void homeSwitches(LinearLayout col) {
        final boolean dnsOn = org.grove.guard.fw.Dns.mode(this) == org.grove.guard.fw.Dns.FILTER, rt = Prefs.on(this, Prefs.REALTIME, false);
        final boolean warp = org.grove.guard.fw.warp.Warp.on(this);
        int fwn = org.grove.guard.fw.Firewall.blockedCount(this), ld = org.grove.guard.fw.Lockdown.count(this);
        col.addView(Ui.section(this, "Protection"));
        LinearLayout c = Ui.card(this);
        c.addView(Ui.item(this, R.drawable.ic_shield_check, "DNS filter", null, dnsOn, new View.OnClickListener() {
            @Override public void onClick(View v) { setDnsMode(dnsOn ? org.grove.guard.fw.Dns.OFF : org.grove.guard.fw.Dns.FILTER); } }));
        c.addView(Ui.item(this, R.drawable.ic_search, "Realtime scanning", null, rt, new View.OnClickListener() { @Override public void onClick(View v) { toggleRealtime(); } }));
        c.addView(Ui.item(this, R.drawable.ic_globe, "WARP", null, warp, new View.OnClickListener() { @Override public void onClick(View v) { toggleWarp(warp, dnsOn); } }));
        c.addView(navItem(R.drawable.ic_wall, "Firewall", fwn == 0 ? "No apps cut off" : fwn + (fwn == 1 ? " app" : " apps") + " cut off from the internet", TAB_FIREWALL));
        c.addView(navItem(R.drawable.ic_lock, "Lockdown", ld == 0 ? "Off" : ld + (ld == 1 ? " door" : " doors") + " closed", TAB_LOCKDOWN));
        col.addView(c);
    }

    private void toggleRealtime() {
        boolean on = !Prefs.on(this, Prefs.REALTIME, false);
        Prefs.set(this, Prefs.REALTIME, on);
        if (on && !App.hasFileAccess(this)) askFileAccess();
        RealtimeService.sync(this);
        if (on && !Sigs.downloaded(this) && !Sigs.updating()) update();
        show();
    }

    private void toggleWarp(boolean on, boolean filter) {
        if (Build.VERSION.SDK_INT < 28) { Ui.toast(this, "WARP needs Android 9 or newer"); return; }
        Prefs.set(this, org.grove.guard.fw.warp.Warp.ON, !on);
        if (!on) org.grove.guard.fw.warp.Profiles.setActive(this, null); // one tunnel at a time
        org.grove.guard.fw.Dns.warpRetry();
        if (!on && !filter) setDnsMode(org.grove.guard.fw.Dns.FILTER); else org.grove.guard.fw.Dns.restart(this);
        show();
        App.MAIN.postDelayed(new Runnable() { @Override public void run() { if (tab == 1) show(); } }, 4000);
    }

    /** One number with a line under it; put three in a row. */
    private View figure(String big, String small) {
        LinearLayout c = Ui.col(this);
        c.setBackground(Ui.round(Ui.CARD, Ui.dp(this, 20)));
        c.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12));
        TextView b = Ui.text(this, big, 24, p.primary);
        b.setTypeface(Ui.semibold()); b.setMaxLines(1);
        c.addView(b);
        c.addView(Ui.text(this, small, 12.5f, p.sub));
        c.setLayoutParams(Ui.lpW(1));
        return c;
    }

    private LinearLayout figures(View... v) {
        LinearLayout r = Ui.row(this);
        r.setGravity(Gravity.FILL_VERTICAL);
        r.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 4));
        for (View x : v) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            lp.leftMargin = r.getChildCount() == 0 ? 0 : Ui.dp(this, 8);
            r.addView(x, lp);
        }
        return r;
    }

    /** Blocking stats: totals, by hour, by day, top blocked sites, apps, reasons and most visited sites. */
    private void buildStats(LinearLayout col) {
        final NumberFormat nf = NumberFormat.getInstance();
        col.addView(pageHeader(this, "Blocking stats", "What Bastion stopped, where it came from, and when"));
        long[] d = Stats.dnsCounts(this);
        col.addView(figures(figure(nf.format(d[1]), "blocked today"), figure((d[0] == 0 ? 0 : Math.round(d[1] * 100.0 / d[0])) + "%", "of today's lookups"), figure(nf.format(d[3]), "overall")));

        // from the lookup log (newest few thousand lookups)
        java.util.List<org.grove.guard.fw.Dns.Entry> log = org.grove.guard.fw.Dns.log(this);
        java.util.Map<String, long[]> sites = new java.util.HashMap<>(), apps = new java.util.HashMap<>(), visited = new java.util.HashMap<>();
        long[] days = new long[7];
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0); cal.set(java.util.Calendar.MINUTE, 0); cal.set(java.util.Calendar.SECOND, 0); cal.set(java.util.Calendar.MILLISECOND, 0);
        long today0 = cal.getTimeInMillis(), oldest = Long.MAX_VALUE;
        for (org.grove.guard.fw.Dns.Entry e : log) {
            oldest = Math.min(oldest, e.time);
            String site = siteOf(e.host);
            int ago = e.time >= today0 ? 0 : (int) ((today0 - e.time) / 86_400_000L) + 1;
            if (ago < 7 && e.blocked) days[6 - ago]++;
            if (e.blocked) {
                bump(sites, site);
                bump(apps, e.app == null || e.app.isEmpty() ? "Unknown app" : e.app);
            } else bump(visited, site);
        }
        visited.keySet().removeAll(sites.keySet()); // a blocked site was never really visited

        col.addView(Ui.section(this, "Blocked today, by hour"));
        long[] hr = Stats.hourly(this), two = new long[12];
        for (int i = 0; i < 24; i++) two[i / 2] += hr[i];
        col.addView(chartCard(new org.grove.guard.ui.Charts.Bars(this, two, new String[]{"12 am", "6 am", "12 pm", "6 pm", ""}), null));

        // days, months and overall, from the per-day history (kept from now on; older days come from the lookup log)
        java.util.Map<String, Long> hist = Stats.daily(this);
        java.text.SimpleDateFormat key = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ROOT);
        for (int i = 0; i < 6; i++) { String k = key.format(new java.util.Date(today0 - (6 - i) * 86_400_000L)); Long hv = hist.get(k); if (hv != null && hv > days[i]) days[i] = hv; }
        Long tv = hist.get(key.format(new java.util.Date(today0))); days[6] = Math.max(days[6], tv == null ? d[1] : tv);
        long[] month = new long[30];
        long monthSum = 0;
        for (int i = 0; i < 30; i++) { Long hv = hist.get(key.format(new java.util.Date(today0 - (29 - i) * 86_400_000L))); month[i] = hv == null ? 0 : hv; }
        for (int i = 0; i < 7; i++) month[23 + i] = Math.max(month[23 + i], days[i]);
        for (long v : month) monthSum += v;
        long[] months = new long[12];
        String[] ml = new String[12];
        java.util.Calendar mc = java.util.Calendar.getInstance();
        java.text.SimpleDateFormat mf = new java.text.SimpleDateFormat("MMM", java.util.Locale.getDefault()), ym = new java.text.SimpleDateFormat("yyyyMM", java.util.Locale.ROOT);
        String[] mk = new String[12];
        for (int i = 11; i >= 0; i--) { mk[i] = ym.format(mc.getTime()); ml[i] = mf.format(mc.getTime()); mc.add(java.util.Calendar.MONTH, -1); }
        for (java.util.Map.Entry<String, Long> e : hist.entrySet()) for (int i = 0; i < 12; i++) if (e.getKey().startsWith(mk[i])) months[i] += e.getValue();
        months[11] = Math.max(months[11], 0);
        long week = 0;
        for (long v : days) week += v;
        col.addView(figures(figure(nf.format(week), "last 7 days"), figure(nf.format(monthSum), "last 30 days"), figure(nf.format(months[11]), "this month")));

        col.addView(Ui.section(this, "Blocked, last 7 days"));
        String[] dl = new String[7];
        java.text.SimpleDateFormat df = new java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault());
        for (int i = 0; i < 7; i++) dl[i] = i == 6 ? "Today" : df.format(new java.util.Date(today0 - (6 - i) * 86_400_000L));
        col.addView(chartCard(new org.grove.guard.ui.Charts.Bars(this, days, new String[]{dl[0], dl[2], dl[4], dl[6]}),
                oldest == Long.MAX_VALUE ? "No lookups logged yet" : "From the lookup log, which keeps the newest " + nf.format(log.size()) + " lookups (since " + Events.ago(this, oldest) + ")"));

        col.addView(Ui.section(this, "Blocked, last 30 days"));
        col.addView(chartCard(new org.grove.guard.ui.Charts.Bars(this, month, new String[]{"30 days ago", "", "", "Today"}), nf.format(monthSum) + " blocked in 30 days"));
        col.addView(Ui.section(this, "Blocked by month"));
        col.addView(chartCard(new org.grove.guard.ui.Charts.Bars(this, months, new String[]{ml[0], ml[4], ml[8], ml[11]}),
                nf.format(d[3]) + " blocked overall · months fill in as you use Bastion"));

        col.addView(Ui.section(this, "Most blocked sites"));
        col.addView(rankCard(sites, false, "Nothing blocked yet"));
        col.addView(Ui.section(this, "Apps with the most blocks"));
        col.addView(rankCard(apps, true, "Nothing blocked yet"));

        col.addView(Ui.section(this, "Blocked by"));
        java.util.Map<String, long[]> why = new java.util.LinkedHashMap<>();
        for (Object[] t : Stats.top(this, 8)) why.put(String.valueOf(t[0]), new long[]{(Long) t[2]});
        col.addView(rankCard(why, false, "Nothing blocked yet"));

        col.addView(Ui.section(this, "Most visited sites"));
        col.addView(rankCard(visited, false, "No lookups logged yet"));
        TextView t = Ui.text(this, "Tap a site in Activity to always block or allow it. Totals count every lookup since you installed or reset; the lists count the lookup log.", 12, p.sub);
        t.setPadding(Ui.dp(this, Ui.GUTTER), Ui.dp(this, 10), Ui.dp(this, Ui.GUTTER), 0);
        col.addView(t);
    }

    /** Every failure the app met, grouped by where it happened — nothing is silently ignored. */
    private void buildProblems(LinearLayout col) {
        final java.util.List<Object[]> l = Io.problems();
        java.util.List<Object[]> app = new java.util.ArrayList<>(), net = new java.util.ArrayList<>();
        for (Object[] e : l) (Boolean.TRUE.equals(e[4]) ? net : app).add(e);
        col.addView(pageHeader(this, "Problems", app.isEmpty() ? "No app problems" : app.size() + (app.size() == 1 ? " app problem" : " app problems") + " recorded"));
        LinearLayout c = Ui.card(this);
        if (app.isEmpty()) c.addView(Ui.text(this, "When something in Bastion fails — a file, a setting, a check — it shows up here with how often and when, so it can be fixed instead of hidden.", 13, p.sub));
        for (Object[] e : app)
            c.addView(Ui.item(this, R.drawable.ic_bug, String.valueOf(e[1]), e[0] + " · " + e[2] + (((Integer) e[2]) == 1 ? " time" : " times") + " · last " + Events.ago(this, (Long) e[3]), null, null));
        col.addView(c);
        if (!net.isEmpty()) {
            col.addView(Ui.section(this, "Network events · not app errors"));
            LinearLayout nc = Ui.card(this);
            nc.addView(Ui.text(this, "No signal, a site or app closing its connection, a timeout, a blocked address. Counted so you can see them; nothing to fix in Bastion.", 12.5f, p.sub));
            for (Object[] e : net)
                nc.addView(Ui.item(this, R.drawable.ic_globe, String.valueOf(e[1]), e[0] + " · " + e[2] + (((Integer) e[2]) == 1 ? " time" : " times") + " · last " + Events.ago(this, (Long) e[3]), null, null));
            col.addView(nc);
        }
        if (l.isEmpty()) return;
        LinearLayout btns = Ui.row(this);
        btns.setPadding(Ui.dp(this, Ui.GUTTER), Ui.dp(this, 12), Ui.dp(this, Ui.GUTTER), 0);
        btns.addView(Ui.button(this, "Copy report", 1, new View.OnClickListener() {
            @Override public void onClick(View v) {
                StringBuilder sb = new StringBuilder("Bastion problems\n");
                for (Object[] e : l) sb.append(Boolean.TRUE.equals(e[4]) ? "[network] " : "").append(e[2]).append("× ").append(e[0]).append(" — ").append(e[1]).append('\n');
                getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("Bastion problems", sb));
                Ui.toast(MainActivity.this, "Copied");
            }
        }), new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1));
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, Ui.dp(this, 48), 1); cl.leftMargin = Ui.dp(this, 10);
        btns.addView(Ui.button(this, "Clear", 0, new View.OnClickListener() { @Override public void onClick(View v) { Io.clearProblems(); show(); } }), cl);
        col.addView(btns);
    }

    private static void bump(java.util.Map<String, long[]> m, String k) { long[] v = m.get(k); if (v == null) m.put(k, new long[]{1}); else v[0]++; }

    /** example.co.uk / ads.tiktok.com → the site a person would name (tiktok.com). */
    private static String siteOf(String h) {
        if (h == null) return "";
        String[] p = h.split("\\.");
        if (p.length <= 2) return h;
        String last2 = p[p.length - 2] + "." + p[p.length - 1];
        boolean cc = p[p.length - 1].length() == 2 && p[p.length - 2].length() <= 3; // co.uk, com.my
        return cc ? p[p.length - 3] + "." + last2 : last2;
    }

    private LinearLayout chartCard(View chart, String note) {
        LinearLayout c = Ui.card(this);
        c.addView(chart);
        if (note != null) c.addView(Ui.text(this, note, 12.5f, p.sub));
        return c;
    }

    private LinearLayout rankCard(java.util.Map<String, long[]> m, boolean appIcons, String empty) {
        java.util.List<java.util.Map.Entry<String, long[]>> l = new java.util.ArrayList<>(m.entrySet());
        java.util.Collections.sort(l, new java.util.Comparator<java.util.Map.Entry<String, long[]>>() {
            @Override public int compare(java.util.Map.Entry<String, long[]> x, java.util.Map.Entry<String, long[]> y) { return Long.compare(y.getValue()[0], x.getValue()[0]); }
        });
        if (l.isEmpty()) { LinearLayout c = Ui.card(this); c.addView(Ui.text(this, empty, 13, Ui.pal(this).sub)); return c; }
        java.util.List<org.grove.guard.ui.Charts.Ranked.Row> rows = new java.util.ArrayList<>();
        NumberFormat nf = NumberFormat.getInstance();
        for (int i = 0; i < l.size() && i < 8; i++) {
            String name = l.get(i).getKey(); long v = l.get(i).getValue()[0];
            android.graphics.drawable.Drawable ic = null;
            if (appIcons) { String pk = org.grove.guard.fw.Dns.pkgFor(name); if (pk != null) try { ic = getPackageManager().getApplicationIcon(pk); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); } }
            if (ic == null) ic = Ui.glyph(this, appIcons ? R.drawable.ic_apps : R.drawable.ic_globe);
            rows.add(new org.grove.guard.ui.Charts.Ranked.Row(ic, name, (float) v, nf.format(v)));
        }
        return chartCard(new org.grove.guard.ui.Charts.Ranked(this, rows), null);
    }

    static final int PICK_APK = 61;

    private void pickApk() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try { startActivityForResult(i, PICK_APK); } catch (Exception e) { Ui.toast(this, "No file picker on this phone"); }
    }

    // ---------------------------------------------------------------- Network: everything about the internet on one page

    private void buildNetwork(LinearLayout col) {
        final int dm = org.grove.guard.fw.Dns.mode(this);
        final boolean filter = dm == org.grove.guard.fw.Dns.FILTER;
        final boolean pd = org.grove.guard.fw.PrivateDns.on(this);
        col.addView(pageHeader(this, "Network", "Ads, trackers, dangerous sites, and which apps may use the internet"));
        { // the route your traffic takes, as a picture
            org.grove.guard.fw.warp.WireGuard wr = org.grove.guard.fw.Dns.warp();
            boolean wOk = wr != null && wr.connected(), runF = filter && org.grove.guard.fw.Dns.running();
            java.util.List<String> nm = new java.util.ArrayList<>(), nt = new java.util.ArrayList<>();
            nm.add("Phone"); nt.add(null);
            if (runF) { nm.add("Filter"); nt.add(NumberFormat.getInstance().format(Stats.dnsCounts(this)[1]) + " blocked"); }
            if (org.grove.guard.web.HttpsProxy.enabled(this) && runF) { nm.add("HTTPS"); nt.add("pages cleaned"); }
            if (wOk) { nm.add(org.grove.guard.fw.warp.Warp.plus(this) ? "WARP+" : "WARP"); nt.add("\u2193 " + android.text.format.Formatter.formatShortFileSize(this, wr.rx())); }
            nm.add("Web"); nt.add(runF ? null : "not filtered");
            boolean[] on = new boolean[nm.size()];
            java.util.Arrays.fill(on, true);
            on[on.length - 1] = runF;
            LinearLayout rc = Ui.card(this);
            rc.addView(new org.grove.guard.ui.Charts.Route(this, nm.toArray(new String[0]), nt.toArray(new String[0]), on));
            col.addView(rc);
        }
        LinearLayout c = Ui.card(this);
        c.addView(Ui.item(this, R.drawable.ic_shield_check, "DNS filter", filter ? (org.grove.guard.fw.Dns.running() ? "Checking every lookup in every app" : "Starting…") : "Off — blocks ads, trackers and dangerous sites in all apps",
                filter, new View.OnClickListener() { @Override public void onClick(View v) { setDnsMode(filter ? org.grove.guard.fw.Dns.OFF : org.grove.guard.fw.Dns.FILTER); } }));
        c.addView(Ui.item(this, R.drawable.ic_link, "Private DNS", pd ? org.grove.guard.fw.PrivateDns.label(this) : "Off — encrypted lookups with " + org.grove.guard.fw.Dns.providerName(this),
                pd, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        App.IO.execute(new Runnable() {
                            @Override public void run() {
                                final String err = org.grove.guard.fw.PrivateDns.choose(MainActivity.this, pd ? org.grove.guard.fw.PrivateDns.OFF : org.grove.guard.fw.PrivateDns.HOST);
                                runOnUiThread(new Runnable() { @Override public void run() { if (err != null) Ui.toast(MainActivity.this, err); show(); } });
                            }
                        });
                    }
                }));
        col.addView(c);
        // Cloudflare WARP: all traffic through WARP, lookups still filtered here
        final boolean wOn = org.grove.guard.fw.warp.Warp.on(this);
        col.addView(Ui.section(this, "Cloudflare WARP"));
        LinearLayout wc = Ui.card(this);
        org.grove.guard.fw.warp.WireGuard wgt = org.grove.guard.fw.Dns.warp();
        String plusTxt = org.grove.guard.fw.warp.Warp.plus(this) ? "WARP+" : "WARP";
        String wsub = !wOn ? "Off — send all your traffic through Cloudflare WARP, still filtered by Bastion"
                : org.grove.guard.fw.Dns.warpOff() ? "Not connected · " + org.grove.guard.fw.Dns.warpProblem + " Tap twice to try again."
                : wgt != null && wgt.connected() ? "Connected (" + wgt.engine() + ") · " + plusTxt + " · ↓ " + android.text.format.Formatter.formatShortFileSize(this, wgt.rx()) + " ↑ " + android.text.format.Formatter.formatShortFileSize(this, wgt.tx())
                : !filter ? "Waiting for the DNS filter" : wgt != null ? wgt.status() + "…" : "Connecting…";
        wc.addView(Ui.item(this, R.drawable.ic_globe, "Use WARP", wsub, wOn, new View.OnClickListener() {
            @Override public void onClick(View v) { toggleWarp(wOn, filter); }
        }));
        String k = org.grove.guard.fw.warp.Warp.key(this);
        String act = org.grove.guard.fw.warp.Profiles.activeName(this);
        int np = org.grove.guard.fw.warp.Profiles.all(this).size();
        wc.addView(Ui.item(this, R.drawable.ic_lock, "WireGuard profiles", act != null ? "On: " + act + (wgt != null && wgt.connected() ? " · connected" : org.grove.guard.fw.Dns.warpOff() ? " · not connected" : " · connecting…")
                : np == 0 ? "Add your own WireGuard tunnel (Mullvad, Proton, home server) from a .conf file" : np + (np == 1 ? " profile" : " profiles") + " · none on", null,
                new View.OnClickListener() { @Override public void onClick(View v) { openSub(TAB_WG); } }));
        final boolean rust = Prefs.on(this, "warp_rust", false);
        wc.addView(Ui.item(this, R.drawable.ic_bolt, "Use Rust engine (experimental)", !org.grove.guard.fw.warp.Native.ok() ? "Not available on this phone"
                : !rust ? "Off · WARP runs on the Java engine (reliable)"
                : org.grove.guard.fw.Dns.rustFailed() ? "On, but Cloudflare didn't answer it · fell back to Java · switch off and on to try again"
                : "On · Cloudflare's BoringTun · falls back to Java if it can't connect", rust, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Prefs.set(MainActivity.this, "warp_rust", !rust);
                org.grove.guard.fw.Dns.warpRetry();
                org.grove.guard.fw.Dns.restart(MainActivity.this);
                show();
                App.MAIN.postDelayed(new Runnable() { @Override public void run() { if (tab == 1) show(); } }, 4000);
            }
        }));
        wc.addView(Ui.item(this, R.drawable.ic_lock, "WARP+ key", k.isEmpty() ? "Add your key — Bastion switches to WARP+ by itself"
                : (org.grove.guard.fw.warp.Warp.plus(this) ? "WARP+ active · " : "Saved · ") + k.substring(0, Math.min(8, k.length())) + "…", null, new View.OnClickListener() {
            @Override public void onClick(View v) { warpKey(); }
        }));
        if (wOn && org.grove.guard.web.HttpsProxy.enabled(this))
            wc.addView(Ui.text(this, "Browsers with HTTPS filtering on connect directly, not through WARP.", 11, p.sub));
        col.addView(wc);
        // HTTPS filtering (like AdGuard): browsers' HTTPS is opened with Bastion's own certificate so each address can be checked
        final boolean hf = org.grove.guard.web.HttpsProxy.enabled(this);
        col.addView(Ui.section(this, "Filter inside web pages"));
        LinearLayout hc = Ui.card(this);
        int[] hn = org.grove.guard.web.HttpsProxy.counts();
        hc.addView(Ui.item(this, R.drawable.ic_lock, "Filter HTTPS in browsers", !hf ? "Off — block ads inside pages, not just whole sites (needs the DNS filter and Bastion's certificate)"
                        : !filter ? "Waiting for the DNS filter" : org.grove.guard.web.HttpsProxy.running() ? "On · " + hn[0] + " browser connections filtered, " + hn[1] + " requests blocked" : org.grove.guard.fw.Dns.running() ? "Not running — tap twice to restart it" : "Starting…",
                hf, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Prefs.set(MainActivity.this, org.grove.guard.web.HttpsProxy.PREF, !hf);
                        if (!hf && !filter) setDnsMode(org.grove.guard.fw.Dns.FILTER); else org.grove.guard.fw.Dns.restart(MainActivity.this);
                        if (!hf) installCert(); else show();
                        App.MAIN.postDelayed(new Runnable() { @Override public void run() { if (tab == 1) show(); } }, 2500); // show "On" once the proxy is up
                    }
                }));
        hc.addView(Ui.item(this, R.drawable.ic_shield_check, "Install Bastion's certificate", "Needed once so browsers accept filtered HTTPS. Made on this phone; its key never leaves it.", null,
                new View.OnClickListener() { @Override public void onClick(View v) { installCert(); } }));
        col.addView(hc);
        col.addView(Ui.section(this, "Rules and lists"));
        LinearLayout l = Ui.card(this);
        int nl = org.grove.guard.fw.DnsLists.added(this).size(), nb = org.grove.guard.fw.Dns.bypass(this).size(), ns = org.grove.guard.fw.Tunnel.sites(this).size(), fwn = org.grove.guard.fw.Firewall.blockedCount(this);
        l.addView(navItem(R.drawable.ic_settings, "DNS settings", "Mode, always on, stop apps skipping the filter", TAB_DNS));
        l.addView(navItem(R.drawable.ic_globe, "Provider & Private DNS", org.grove.guard.fw.Dns.providerName(this) + " · Wi-Fi rules, NextDNS, quick tile", TAB_PDNS));
        int nr = org.grove.guard.web.WebFilter.myBlock(this).size() + org.grove.guard.web.WebFilter.myAllow(this).size();
        l.addView(navItem(R.drawable.ic_check, "Allow & block sites", nr == 0 ? "Type any site to always allow or block it" : nr + (nr == 1 ? " rule" : " rules") + " of your own", TAB_RULES));
        l.addView(navItem(R.drawable.ic_shield, "Block lists", nl == 0 ? "None added yet — pick what the filter blocks" : nl + " added", TAB_DNSLISTS));
        l.addView(navItem(R.drawable.ic_wall, "Firewall", fwn + (fwn == 1 ? " app" : " apps") + " cut off from the internet", TAB_FIREWALL));
        l.addView(navItem(R.drawable.ic_apps, "Tunneling", nb + (nb == 1 ? " app" : " apps") + ", " + ns + (ns == 1 ? " website" : " websites") + (org.grove.guard.fw.Tunnel.local(this) ? " and your home network" : "") + " skip the VPN", TAB_TUNNEL));
        l.addView(navItem(R.drawable.ic_link, "Browser protection", "Extension for Grove Browser, Firefox, Vivaldi", TAB_WEB));
        col.addView(l);
    }

    static final int PICK_CONF = 64;

    /** Your WireGuard tunnels: tap one to turn it on or off, long-press to delete; add by pasting or importing a .conf file. */
    private void buildWg(LinearLayout col) {
        col.addView(pageHeader(this, "WireGuard", "Your own tunnels · one at a time, instead of WARP · lookups are still filtered by Bastion"));
        String act = org.grove.guard.fw.warp.Profiles.activeName(this);
        java.util.List<org.grove.guard.fw.warp.Profiles.Profile> all = org.grove.guard.fw.warp.Profiles.all(this);
        LinearLayout c = Ui.card(this);
        for (final org.grove.guard.fw.warp.Profiles.Profile pf : all) {
            final boolean on = pf.name.equals(act);
            org.grove.guard.fw.warp.WireGuard w = org.grove.guard.fw.Dns.warp();
            String sub = pf.endpoint + " · " + (pf.full() ? "all traffic" : pf.allowed.size() + " routes") + (on ? (w != null && w.connected() ? " · connected" : org.grove.guard.fw.Dns.warpOff() ? " · not connected" : " · connecting…") : "");
            LinearLayout it = Ui.item(this, R.drawable.ic_globe, pf.name, sub, on, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    org.grove.guard.fw.warp.Profiles.setActive(MainActivity.this, on ? null : pf.name);
                    org.grove.guard.fw.Dns.warpRetry();
                    if (!on && org.grove.guard.fw.Dns.mode(MainActivity.this) != org.grove.guard.fw.Dns.FILTER) setDnsMode(org.grove.guard.fw.Dns.FILTER);
                    else org.grove.guard.fw.Dns.restart(MainActivity.this);
                    show();
                    App.MAIN.postDelayed(new Runnable() { @Override public void run() { if (tab == TAB_WG) show(); } }, 4000);
                }
            });
            it.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) {
                    Ui.confirm(MainActivity.this, "Delete " + pf.name + "?", "The profile is removed from Bastion.", "Delete", new Runnable() {
                        @Override public void run() { org.grove.guard.fw.warp.Profiles.delete(MainActivity.this, pf.name); org.grove.guard.fw.Dns.restart(MainActivity.this); show(); }
                    });
                    return true;
                }
            });
            c.addView(it);
        }
        if (all.isEmpty()) c.addView(Ui.item(this, R.drawable.ic_globe, "No profiles yet", "Get a WireGuard config (.conf) from your VPN provider or server, then add it below", null, null));
        col.addView(c);
        LinearLayout a = Ui.card(this);
        a.addView(Ui.item(this, R.drawable.ic_folder, "Import a .conf file", "Pick the file your provider gave you", null, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                try { startActivityForResult(i, PICK_CONF); } catch (Exception e) { Ui.toast(MainActivity.this, "No file picker on this phone"); }
            }
        }));
        a.addView(Ui.item(this, R.drawable.ic_link, "Paste a config", "Copy the text of the .conf and paste it", null, new View.OnClickListener() {
            @Override public void onClick(View v) { wgAdd(null, ""); }
        }));
        col.addView(a);
        TextView n = Ui.text(this, "Tailscale can't be added here: it isn't a plain WireGuard config but needs Tailscale's own sign-in and servers. Android also allows only one VPN at a time.", 12, p.sub);
        n.setPadding(Ui.dp(this, Ui.GUTTER), Ui.dp(this, 8), Ui.dp(this, Ui.GUTTER), Ui.dp(this, 8));
        col.addView(n);
    }

    /** Name + config dialog (config prefilled when imported from a file). */
    private void wgAdd(String name, String conf) {
        LinearLayout box = Ui.col(this);
        int pd = Ui.dp(this, Ui.GUTTER); box.setPadding(pd, Ui.dp(this, 8), pd, 0);
        final android.widget.EditText nm = Ui.field(this, "Name (e.g. Mullvad SG)", name);
        final android.widget.EditText cf = Ui.field(this, "[Interface]\nPrivateKey = …\nAddress = …\n\n[Peer]\nPublicKey = …\nEndpoint = …\nAllowedIPs = 0.0.0.0/0", "");
        cf.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        cf.setSingleLine(false);
        cf.setMinLines(6); cf.setTextSize(13); cf.setText(conf);
        cf.setTypeface(android.graphics.Typeface.MONOSPACE);
        box.addView(nm); box.addView(cf);
        Ui.dialog(this).setTitle("Add WireGuard profile").setView(box)
                .setPositiveButton("Save", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        String n0 = nm.getText().toString().trim();
                        if (n0.isEmpty()) n0 = "WireGuard " + (org.grove.guard.fw.warp.Profiles.all(MainActivity.this).size() + 1);
                        String err = org.grove.guard.fw.warp.Profiles.save(MainActivity.this, n0, cf.getText().toString());
                        Ui.toast(MainActivity.this, err == null ? "Saved · tap it to turn it on" : "Can't use this config: " + err);
                        show();
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    private void warpKey() {
        final android.widget.EditText et = Ui.field(this, "xxxxxxxx-xxxxxxxx-xxxxxxxx", org.grove.guard.fw.warp.Warp.key(this));
        android.widget.FrameLayout fl = new android.widget.FrameLayout(this);
        int pd = Ui.dp(this, Ui.GUTTER); fl.setPadding(pd, Ui.dp(this, 8), pd, 0); fl.addView(et);
        Ui.dialog(this).setTitle("WARP+ key").setMessage("From the 1.1.1.1 app: Settings → Account → Key. Leave empty for free WARP.").setView(fl)
                .setPositiveButton("Save", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        final String key = et.getText().toString();
                        Ui.toast(MainActivity.this, "Applying…");
                        App.IO.execute(new Runnable() { @Override public void run() {
                            final String err = org.grove.guard.fw.warp.Warp.setKey(getApplicationContext(), key);
                            runOnUiThread(new Runnable() { @Override public void run() {
                                Ui.toast(MainActivity.this, err != null ? err : org.grove.guard.fw.warp.Warp.plus(MainActivity.this) ? "WARP+ on" : "Saved — free WARP");
                                show();
                            } });
                        } });
                    }
                }).setNegativeButton("Cancel", null).show();
    }

    /** Saves the certificate to Downloads and walks through installing it (Android 11+ only allows it from Settings). */
    private void installCert() {
        App.IO.execute(new Runnable() {
            @Override public void run() {
                String where; try { where = org.grove.guard.web.Certs.export(MainActivity.this); } catch (Exception e) { where = null; }
                final String w = where;
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        show();
                        if (w == null) { Ui.toast(MainActivity.this, "Couldn't save the certificate"); return; }
                        Ui.confirm(MainActivity.this, "Install the certificate",
                                "Saved to " + w + ".\n\n1. Open Settings → Security → More security settings → Encryption & credentials → Install a certificate → CA certificate.\n2. Tap Install anyway and pick Bastion-HTTPS.crt from Downloads.\n\nWorks in Chrome, Edge, Brave, Samsung Internet and Vivaldi. Firefox: Settings → About Firefox → tap the logo 5× → Secret settings → Use third party CA certificates. Apps (not browsers) aren't filtered this way — Android doesn't let apps trust it without root.",
                                "Open Settings", new Runnable() {
                                    @Override public void run() {
                                        try { startActivity(new Intent("android.settings.SECURITY_SETTINGS")); }
                                        catch (Exception e) { startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS)); }
                                    }
                                });
                    }
                });
            }
        });
    }

    private View navItem(int icon, String title, String sub, final int target) {
        return Ui.item(this, icon, title, sub, null, new View.OnClickListener() { @Override public void onClick(View v) { if (target < TAB_SETTINGS) openTab(target); else openSub(target); } });
    }

    // ---------------------------------------------------------------- Settings search: every setting from one box

    private String settingsQuery = "";

    private void buildSettingsSearch(LinearLayout col) {
        LinearLayout top = Ui.card(this);
        final android.widget.EditText q = Ui.field(this, "Search every setting", settingsQuery);
        q.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence x, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence x, int a, int b, int c) { }
            @Override public void afterTextChanged(android.text.Editable e) {
                String n = e.toString().trim();
                if (n.equals(settingsQuery)) return;
                settingsQuery = n;
                show();
                android.widget.EditText ne = findSearch(content);
                if (ne != null) { ne.requestFocus(); ne.setSelection(ne.getText().length()); }
            }
        });
        top.addView(q);
        col.addView(top);
        if (settingsQuery.isEmpty()) return;
        String ql = settingsQuery.toLowerCase(java.util.Locale.ROOT);
        LinearLayout res = Ui.card(this);
        for (final Object[] e : settingsIndex()) {
            if (!(e[0] + " " + e[1] + " " + e[2]).toLowerCase(java.util.Locale.ROOT).contains(ql)) continue;
            res.addView(Ui.item(this, 0, (String) e[0], (String) e[1], null, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    settingsQuery = "";
                    Object t = e[3];
                    if (t instanceof Integer) { int x = (Integer) t; if (x < TAB_SETTINGS) openTab(x); else openSub(x); }
                    else if ("installer".equals(t)) openInstaller();
                    else if ("pick".equals(t)) pickApk();
                    else if ("link".equals(t)) checkLinkPrompt();
                    else show(); // these are on the Settings page itself
                }
            }));
        }
        if (res.getChildCount() == 0) res.addView(Ui.text(this, "Nothing matches “" + settingsQuery + "”.", 14, p.sub));
        col.addView(Ui.section(this, "Results"));
        col.addView(res);
    }

    static final int REQ_ADMIN = 63;

    /** Uninstall protection (device admin): on asks Android (or uses Shizuku); off is immediate. */
    public void toggleAdmin() {
        if (Admin.on(this)) {
            Ui.confirm(this, "Turn off uninstall protection?", "Bastion can then be uninstalled like any app.", "Turn off", new Runnable() {
                @Override public void run() { Admin.turnOff(MainActivity.this); getWindow().getDecorView().postDelayed(new Runnable() { @Override public void run() { show(); } }, 400); }
            });
        } else Admin.turnOn(this, REQ_ADMIN, new Runnable() { @Override public void run() { Ui.toast(MainActivity.this, "Uninstall protection on"); show(); } });
    }

    private android.widget.EditText findSearch(View v) {
        if (v instanceof android.widget.EditText) return (android.widget.EditText) v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) { android.widget.EditText e = findSearch(((ViewGroup) v).getChildAt(i)); if (e != null) return e; }
        return null;
    }

    /** {title, where, keywords, target}: target is a tab id, or "installer" / "pick" / "link" / "look". */
    private Object[][] settingsIndex() {
        return new Object[][]{
                {"DNS filter", "Network", "vpn ads trackers block filter on off", 1},
                {"DNS settings", "Network", "mode always on stop apps skipping encrypted dns", TAB_DNS},
                {"Private DNS", "Network", "encrypted dot doh provider adguard cloudflare nextdns", TAB_PDNS},
                {"DNS provider", "Network › Provider & Private DNS", "adguard cloudflare quad9 google mullvad nextdns custom", TAB_PDNS},
                {"Problems", "Settings", "problems errors failures log bug report", TAB_PROBLEMS},
                {"Blocking stats", "Home", "stats statistics graph chart most blocked site app total today week", TAB_STATS},
                {"Allow & block sites", "Network", "allow block site website domain manual whitelist blacklist my rules", TAB_RULES},
                {"Block lists", "Network", "hagezi oisd adguard stevenblack lists ads malware gambling social", TAB_DNSLISTS},
                {"Firewall", "Network", "internet block app cut off reddit manga", TAB_FIREWALL},
                {"Tunneling", "Network", "bypass skip vpn apps websites router home network android auto exclude split tunnel", TAB_TUNNEL},
                {"Wi-Fi rules", "Network › Provider & Private DNS", "wifi ssid home network rule", TAB_PDNS},
                {"NextDNS account", "Network › Provider & Private DNS", "nextdns api key profile stats", TAB_NEXTDNS},
                {"Quick settings tile", "Network › Provider & Private DNS", "tile notification shade", TAB_PDNS},
                {"Always on", "Network › DNS settings", "always-on vpn restart boot", TAB_DNS},
                {"Browser protection", "Network", "extension firefox vivaldi chrome grove browser ad blocker web", TAB_WEB},
                {"Realtime scanning", "Scanning", "realtime background new files apps", TAB_SCANNING},
                {"What Scan now checks", "Scanning", "sd card usb storage system apps app data", TAB_SCANNING},
                {"Check a link", "Scanning", "url site safe", "link"},
                {"Install an app", "Installer", "apk apks xapk install file", "pick"},
                {"Installer settings", "Installer", "shizuku root dhizuku downgrade grant permissions all users uninstall default installer", "installer"},
                {"Lockdown", "Safety", "sms accessibility overlay installs chats", TAB_LOCKDOWN},
                {"Pairing code (browser extension)", "Network › Browser protection", "pairing code pair link extension firefox chromium vivaldi browser code", TAB_WEB},
                {"WireGuard profiles", "Network › Cloudflare WARP", "wireguard wg conf profile vpn mullvad proton tunnel import", TAB_WG},
                {"Cloudflare WARP", "Network", "warp warp+ vpn cloudflare 1.1.1.1 key license wireguard", 1},
                {"HTTPS filtering", "Network", "https ssl certificate mitm adguard browser ads inside pages ca", 1},
                {"Uninstall protection", "Settings", "device admin uninstall protect remove administrator", "look"},
                {"Security checkup", "Safety", "score risky apps patch screen lock", TAB_CHECKUP},
                {"VirusTotal key", "Settings", "virustotal api key engines kaspersky malwarebytes", "look"},
                {"Malware database", "Settings", "signatures update malwarebazaar database", "look"},
                {"Theme", "Settings › Look", "dark black light white system theme look", "look"},
                {"Activity", "Activity", "logs history clear", 3},
        };
    }

    // ---------------------------------------------------------------- Security checkup

    private void buildCheckup(LinearLayout col) {
        final org.grove.guard.scan.Checkup.Report rep = org.grove.guard.scan.Checkup.last();
        col.addView(pageHeader(this, "Security checkup", rep == null ? "Checking…" : "Score " + rep.score + " of 100 · checked " + Events.ago(this, rep.time)));
        if (rep == null) { refreshCheckup(); return; }
        String group = null;
        LinearLayout card = null;
        for (final org.grove.guard.scan.Checkup.Item ci : rep.items) {
            String g = ("patch".equals(ci.key) || "lock".equals(ci.key)) ? "This phone" : "risky".equals(ci.key) ? "Apps" : "Apps with powerful access";
            if (!g.equals(group)) { group = g; col.addView(Ui.section(this, g)); card = Ui.card(this); col.addView(card); }
            LinearLayout it = Ui.item(this, ci.icon, ci.title, ci.detail, null, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if ("risky".equals(ci.key) && !ci.pkgs.isEmpty()) { openRisk(ci.pkgs.get(0)); return; }
                    checkupOptions(ci);
                }
            });
            int col2 = ci.level == org.grove.guard.scan.Checkup.BAD ? p.danger : ci.level == org.grove.guard.scan.Checkup.WARN ? p.warn : p.sub;
            Ui.subOf(it).setTextColor(col2);
            card.addView(it);
            if ("risky".equals(ci.key)) for (final org.grove.guard.scan.Checkup.Risk r : rep.risky) {
                LinearLayout ri = Ui.item(this, 0, r.label, (r.level() == 2 ? "High risk · " : "Check it · ") + android.text.TextUtils.join(" · ", r.reasons), null,
                        new View.OnClickListener() { @Override public void onClick(View v) { openRisk(r.pkg); } });
                Ui.subOf(ri).setTextColor(r.level() == 2 ? p.danger : p.warn);
                card.addView(ri);
            }
        }
        // what you told Bastion to ignore: tap one to be warned about it again
        final java.util.Set<String> ii = Prefs.set(this, org.grove.guard.scan.Checkup.IGNORED_ITEMS), tr = Prefs.set(this, org.grove.guard.scan.Checkup.TRUSTED), ri = Prefs.set(this, "risk_ignored");
        if (!ii.isEmpty() || !tr.isEmpty() || !ri.isEmpty()) {
            col.addView(Ui.section(this, "Ignored by you"));
            LinearLayout ic = Ui.card(this);
            for (final org.grove.guard.scan.Checkup.Item ci : rep.items) if (ci.ignored)
                ic.addView(Ui.item(this, ci.icon, ci.title, "Check ignored · tap to check it again", null, new View.OnClickListener() { @Override public void onClick(View v) { org.grove.guard.scan.Checkup.toggle(MainActivity.this, org.grove.guard.scan.Checkup.IGNORED_ITEMS, ci.key, false); refreshCheckup(); } }));
            for (final String pk : tr)
                ic.addView(Ui.item(this, 0, org.grove.guard.scan.Checkup.appName(this, pk), "Trusted with powerful access · tap to stop trusting", null, new View.OnClickListener() { @Override public void onClick(View v) { org.grove.guard.scan.Checkup.toggle(MainActivity.this, org.grove.guard.scan.Checkup.TRUSTED, pk, false); refreshCheckup(); } }));
            for (final String pk : ri)
                ic.addView(Ui.item(this, 0, org.grove.guard.scan.Checkup.appName(this, pk), "Risky-app warning ignored · tap to warn again", null, new View.OnClickListener() { @Override public void onClick(View v) { org.grove.guard.scan.Checkup.unignore(MainActivity.this, pk); refreshCheckup(); } }));
            col.addView(ic);
        }
        LinearLayout bc = Ui.card(this);
        bc.addView(stacked(Ui.bigButton(this, "Open Lockdown", 0, new View.OnClickListener() { @Override public void onClick(View v) { openSub(TAB_LOCKDOWN); } }), 12));
        bc.addView(stacked(Ui.bigButton(this, "Check again", 1, new View.OnClickListener() { @Override public void onClick(View v) { refreshCheckup(); Ui.toast(MainActivity.this, "Checking…"); } }), 8));
        col.addView(bc);
    }

    /** Home: battery in one line, everything about it one tap away. */
    private View batteryRow() {
        int uid = android.os.Process.myUid();
        org.grove.guard.fw.Battery.Report br = org.grove.guard.fw.Battery.last();
        org.grove.guard.fw.Battery.App me = br == null ? null : br.find(uid);
        float cpu = android.os.Process.getElapsedCpuTime() * 100f / Math.max(1, android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime());
        return navItem(R.drawable.ic_battery, "Battery", me != null ? "Bastion used " + Math.round(me.pct) + "% since charging"
                : String.format(java.util.Locale.getDefault(), "Bastion uses %.1f%% of one CPU core", cpu), TAB_BATTERY);
    }

    /** Battery: which apps used the most since the last charge (bars), and how much of Bastion's share is traffic it carries. */
    private void buildBattery(LinearLayout col) {
        col.addView(pageHeader(this, "Battery", "Since the last full charge"));
        org.grove.guard.fw.Battery.Report r = org.grove.guard.fw.Battery.last();
        if (r == null || System.currentTimeMillis() - r.time > 120_000) {
            App.IO.execute(new Runnable() { @Override public void run() {
                org.grove.guard.fw.Battery.read(getApplicationContext());
                runOnUiThread(new Runnable() { @Override public void run() { if (tab == TAB_BATTERY) show(); } });
            } });
            if (r == null) { col.addView(Ui.note(this, "Reading battery use…")); return; }
        }
        int uid = android.os.Process.myUid();
        long cpu = android.os.Process.getElapsedCpuTime();
        long up = Math.max(1, android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime());
        org.grove.guard.fw.Battery.App me = r.find(uid);
        // Bastion's share, split into its own work and the traffic it carries
        LinearLayout hc = Ui.card(this);
        int pct = me == null ? -1 : (int) Math.round(me.pct);
        if (pct >= 0) {
            org.grove.guard.ui.Score big = new org.grove.guard.ui.Score(this, "% used by Bastion");
            big.set(pct, false);
            hc.addView(big);
        }
        double radioShare = me == null || me.mah <= 0 ? 0 : me.radio / me.mah;
        hc.addView(Ui.text(this, me == null ? "Bastion: CPU " + String.format(java.util.Locale.getDefault(), "%.1f%%", cpu * 100f / up) + " of one core since it started"
                : Math.round((1 - radioShare) * 100) + "% its own work · " + Math.round(radioShare * 100) + "% network traffic it carries", 14, p.sub));
        col.addView(hc);
        if (r.error != null) {
            LinearLayout ec = Ui.card(this);
            if ("shizuku".equals(r.error)) ec.addView(Ui.item(this, R.drawable.ic_battery, "See every app's battery use", "Start Shizuku (or allow root) so Bastion can read Android's battery stats", null, new View.OnClickListener() {
                @Override public void onClick(View v) { openSub(TAB_FIREWALL); }
            }));
            else ec.addView(Ui.item(this, R.drawable.ic_battery, "No battery stats yet", r.error, null, null));
            col.addView(ec);
            return;
        }
        col.addView(Ui.section(this, "Most battery"));
        java.util.List<org.grove.guard.ui.Charts.Ranked.Row> rows = new java.util.ArrayList<>();
        if (r.screen > 0) rows.add(new org.grove.guard.ui.Charts.Ranked.Row(Ui.glyph(this, R.drawable.ic_battery), "Screen", (float) r.screen, Math.round(r.screen * 100 / Math.max(1, r.total)) + "%"));
        int n = 0;
        for (org.grove.guard.fw.Battery.App a : r.apps) {
            if (n >= 10) break;
            android.graphics.drawable.Drawable ic = null;
            if (a.pkg != null) try { ic = getPackageManager().getApplicationIcon(a.pkg); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
            rows.add(new org.grove.guard.ui.Charts.Ranked.Row(ic, a.name, (float) a.mah, (a.pct < 1 ? "<1" : String.valueOf(Math.round(a.pct))) + "%"));
            n++;
        }
        LinearLayout lc = Ui.card(this);
        lc.addView(new org.grove.guard.ui.Charts.Ranked(this, rows));
        col.addView(lc);
        if (org.grove.guard.web.HttpsProxy.enabled(this) || org.grove.guard.fw.warp.Warp.on(this)) {
            LinearLayout tc = Ui.card(this);
            tc.addView(Ui.item(this, R.drawable.ic_bolt, "Why Bastion looks high", "HTTPS filtering and WARP carry your browser's and apps' data, so Android counts that data as Bastion's. Turn them off to move it back.", null, null));
            col.addView(tc);
        }
    }

    /** Tapping a checkup item: fix it in Settings, trust some of its apps, or ignore the check. */
    private void checkupOptions(final org.grove.guard.scan.Checkup.Item ci) {
        final java.util.List<String> labels = new java.util.ArrayList<>();
        final java.util.List<Runnable> acts = new java.util.ArrayList<>();
        if (ci.fix != null) { labels.add("Fix in Settings"); acts.add(new Runnable() { @Override public void run() {
            try { startActivity(ci.fix); } catch (Exception e) { try { startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); } } } }); }
        if (!ci.pkgs.isEmpty()) { labels.add("I know these apps — trust some…"); acts.add(new Runnable() { @Override public void run() { trustApps(ci); } }); }
        labels.add(ci.ignored ? "Check this again" : "Ignore this check"); acts.add(new Runnable() { @Override public void run() {
            org.grove.guard.scan.Checkup.toggle(MainActivity.this, org.grove.guard.scan.Checkup.IGNORED_ITEMS, ci.key, !ci.ignored);
            Ui.toast(MainActivity.this, ci.ignored ? "Checking it again" : "Ignored — it won't lower your score"); refreshCheckup(); } });
        Ui.dialog(this).setTitle(ci.title).setItems(labels.toArray(new String[0]), new android.content.DialogInterface.OnClickListener() {
            @Override public void onClick(android.content.DialogInterface d, int w) { acts.get(w).run(); }
        }).setNegativeButton("Cancel", null).show();
    }

    private void trustApps(final org.grove.guard.scan.Checkup.Item ci) {
        final String[] names = new String[ci.pkgs.size()];
        final boolean[] on = new boolean[names.length];
        for (int i = 0; i < names.length; i++) names[i] = org.grove.guard.scan.Checkup.appName(this, ci.pkgs.get(i));
        Ui.dialog(this).setTitle("Trust these apps").setMultiChoiceItems(names, on, new android.content.DialogInterface.OnMultiChoiceClickListener() {
            @Override public void onClick(android.content.DialogInterface d, int w, boolean c) { on[w] = c; }
        }).setPositiveButton("Trust", new android.content.DialogInterface.OnClickListener() {
            @Override public void onClick(android.content.DialogInterface d, int w) {
                int n = 0;
                for (int i = 0; i < on.length; i++) if (on[i]) { org.grove.guard.scan.Checkup.toggle(MainActivity.this, org.grove.guard.scan.Checkup.TRUSTED, ci.pkgs.get(i), true); n++; }
                if (n > 0) { Ui.toast(MainActivity.this, n + (n == 1 ? " app trusted" : " apps trusted")); refreshCheckup(); }
            }
        }).setNegativeButton("Cancel", null).show();
    }

    // ---------------------------------------------------------------- Lockdown

    private void buildLockdown(LinearLayout col) {
        col.addView(pageHeader(this, "Lockdown", "Closes the doors phone scams use most. Needs Shizuku. Each switch can be turned back off."));
        LinearLayout c = Ui.card(this);
        String[] keys = org.grove.guard.fw.Lockdown.ALL;
        int[] icons = {R.drawable.ic_folder, R.drawable.ic_apps, R.drawable.ic_bug, R.drawable.ic_link};
        String[] titles = {"Block APKs from chats and browsers", "Remove screen control from unknown apps", "Protect SMS codes", "Stop pop-ups over other apps"};
        String[] subs = {"Only app stores and Bastion's installer can install apps", "Apps not from a store lose accessibility access",
                "Apps not from a store can't read your messages", "Apps not from a store can't draw fake login screens"};
        for (int i = 0; i < keys.length; i++) {
            final String k = keys[i];
            final boolean on = org.grove.guard.fw.Lockdown.on(this, k);
            final LinearLayout it = Ui.item(this, icons[i], titles[i], subs[i], on, null);
            it.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Ui.subOf(it).setText(on ? "Turning off…" : "Turning on…");
                    org.grove.guard.fw.Lockdown.set(MainActivity.this, k, !on, new org.grove.guard.fw.Lockdown.Done() {
                        @Override public void done(String error) { if (error != null) Ui.toast(MainActivity.this, error); show(); }
                    });
                }
            });
            it.setForeground(Ui.ripple(this, 0));
            c.addView(it);
        }
        col.addView(c);
        if (org.grove.guard.fw.Lockdown.on(this, org.grove.guard.fw.Lockdown.INSTALLS)) {
            LinearLayout c2 = Ui.card(this);
            boolean paused = org.grove.guard.fw.Lockdown.installsPaused(this);
            c2.addView(Ui.item(this, R.drawable.ic_check, paused ? "Installs allowed for now" : "Allow installs for 10 minutes",
                    "Tip: open APK files with Bastion instead — it scans them first and installs them even with Lockdown on", null,
                    paused ? null : new View.OnClickListener() { @Override public void onClick(View v) { org.grove.guard.fw.Lockdown.allowInstallsFor10Min(MainActivity.this); show(); } }));
            col.addView(c2);
        }
    }

    // ---------------------------------------------------------------- DNS protection

    private int pendingDnsMode = -1;

    private void setDnsMode(final int m) {
        if (m == org.grove.guard.fw.Dns.FILTER) {
            Intent consent = android.net.VpnService.prepare(this);
            if (consent != null) { pendingDnsMode = m; startActivityForResult(consent, 42); return; }
        }
        App.IO.execute(new Runnable() {
            @Override public void run() {
                final String err = org.grove.guard.fw.Dns.apply(MainActivity.this, m);
                // Android's Always-on VPN keeps the filter running and starts it after a restart
                if (err == null && m == org.grove.guard.fw.Dns.FILTER && !Prefs.sp(MainActivity.this).contains("dns_always_on")) {
                    if (org.grove.guard.fw.Dns.setAlwaysOn(MainActivity.this, true) != null) Prefs.set(MainActivity.this, "dns_always_on", false);
                } else if (err == null && m != org.grove.guard.fw.Dns.FILTER && org.grove.guard.fw.Dns.alwaysOn(MainActivity.this)) org.grove.guard.fw.Dns.setAlwaysOn(MainActivity.this, false);
                runOnUiThread(new Runnable() { @Override public void run() { if (err != null) Ui.toast(MainActivity.this, err); show(); } });
            }
        });
    }

    private void buildDns(LinearLayout col) {
        final int mode = org.grove.guard.fw.Dns.mode(this);
        col.addView(pageHeader(this, "DNS protection", "Every app looks up website names before connecting. Bastion can check those lookups for the whole phone."));
        LinearLayout c = Ui.card(this);
        String[] titles = {"Off", "Bastion filter (recommended)", "Private DNS only"};
        String[] subs = {"Apps use your network's DNS",
                "Blocks ads, trackers, dangerous and 18+ sites in every app, and logs every lookup in Activity. Uses a tiny local VPN that carries only DNS, so battery use stays low.",
                "Android's own Private DNS points to your provider (Network → Provider & Private DNS). The provider does the blocking; nothing is logged on your phone."};
        for (int i = 0; i < 3; i++) {
            final int m = i;
            LinearLayout it = Ui.item(this, i == 0 ? R.drawable.ic_close : i == 1 ? R.drawable.ic_shield_check : R.drawable.ic_globe, titles[i], subs[i], mode == i, null);
            it.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { if (mode != m) setDnsMode(m); } });
            it.setForeground(Ui.ripple(this, 0));
            c.addView(it);
        }
        col.addView(c);
        col.addView(Ui.section(this, "Filter"));
        LinearLayout fc = Ui.card(this);
        final boolean bd = Prefs.on(this, "block_doh", true);
        fc.addView(Ui.item(this, R.drawable.ic_lock, "Stop apps skipping the filter", bd ? "On · apps and browsers can't use their own encrypted DNS (Google, Cloudflare, Quad9…)" : "Off · apps may use their own encrypted DNS and get ads", bd,
                new View.OnClickListener() { @Override public void onClick(View v) { Prefs.set(MainActivity.this, "block_doh", !bd); show(); } }));
        final boolean ao = org.grove.guard.fw.Dns.alwaysOn(this);
        LinearLayout aoi = Ui.item(this, R.drawable.ic_refresh, "Always on", "Android starts the filter after a restart and keeps it running. Bastion also checks every 15 minutes.", ao, null);
        aoi.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                App.IO.execute(new Runnable() {
                    @Override public void run() {
                        final String err = org.grove.guard.fw.Dns.setAlwaysOn(MainActivity.this, !ao);
                        runOnUiThread(new Runnable() {
                            @Override public void run() {
                                if (err != null) {
                                    Ui.toast(MainActivity.this, err);
                                    try { startActivity(new Intent(android.provider.Settings.ACTION_VPN_SETTINGS)); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
                                }
                                show();
                            }
                        });
                    }
                });
            }
        });
        fc.addView(aoi);
        col.addView(fc);
        if (mode == org.grove.guard.fw.Dns.FILTER) {
            TextView st = Ui.text(this, org.grove.guard.fw.Dns.running()
                    ? String.format(java.util.Locale.getDefault(), "Running · %,d lookups checked, %,d blocked since it started", org.grove.guard.fw.Dns.queries(), org.grove.guard.fw.Dns.blocked())
                    : "Not running — tap the filter again to start it", 13, org.grove.guard.fw.Dns.running() ? p.primary : p.warn);
            st.setPadding(Ui.dp(this, Ui.GUTTER), Ui.dp(this, 4), Ui.dp(this, Ui.GUTTER), 0);
            col.addView(st);
        }
        TextView note = Ui.text(this, "Only one VPN can run at a time on Android. If you use another VPN, choose \u201CPrivate DNS only\u201D instead.", 12, p.sub);
        note.setPadding(Ui.dp(this, Ui.GUTTER), Ui.dp(this, 10), Ui.dp(this, Ui.GUTTER), 0);
        col.addView(note);
    }

    // ---------------------------------------------------------------- one risky app

    private void buildRisk(LinearLayout col) {
        final String pkg = riskPkg;
        final org.grove.guard.scan.Checkup.Risk r = pkg == null ? null : org.grove.guard.scan.Checkup.risk(this, pkg);
        if (r == null) { col.addView(pageHeader(this, "App", "It's gone, or it's a system app")); return; }
        col.addView(pageHeader(this, r.label, pkg));
        LinearLayout hero = Ui.card(this);
        hero.addView(Ui.title(this, r.level() == 2 ? "High risk" : r.level() == 1 ? "Suspicious" : "Looks fine", 22));
        if (r.level() == 2) ((TextView) hero.getChildAt(0)).setTextColor(p.danger);
        hero.addView(Ui.text(this, r.installer == null ? "Installed from outside an app store" : "Installed by " + org.grove.guard.scan.Checkup.appName(this, r.installer), 14, p.sub));
        for (String why : r.reasons) {
            TextView t = Ui.text(this, "\u2022  " + why, 14, p.text);
            t.setPadding(0, Ui.dp(this, 8), 0, 0);
            hero.addView(t);
        }
        final TextView vt = Ui.text(this, org.grove.guard.scan.VirusTotal.configured(this) ? "VirusTotal: checking…" : "Add a VirusTotal key in Settings to see what Kaspersky, Malwarebytes and 70 other antivirus engines say.", 13, p.sub);
        vt.setPadding(0, Ui.dp(this, 12), 0, 0);
        hero.addView(vt);
        if (org.grove.guard.scan.VirusTotal.configured(this)) App.IO.execute(new Runnable() {
            @Override public void run() {
                String s;
                try {
                    Scanner.Hashes h = Scanner.hash(new java.io.File(getPackageManager().getApplicationInfo(pkg, 0).sourceDir));
                    org.grove.guard.scan.VirusTotal.Result res = h == null ? null : org.grove.guard.scan.VirusTotal.lookup(getApplicationContext(), h.sha256);
                    s = res == null ? "VirusTotal: couldn't check right now" : "VirusTotal: " + res.summary();
                } catch (Exception e) { s = "VirusTotal: couldn't read the app"; }
                final String fs = s;
                runOnUiThread(new Runnable() { @Override public void run() { vt.setText(fs); } });
            }
        });
        hero.addView(stacked(Ui.bigButton(this, "Uninstall now", 3, new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(Intent.ACTION_DELETE, android.net.Uri.parse("package:" + pkg))); }
        }), 16));
        hero.addView(stacked(Ui.bigButton(this, "Block its internet instead", 1, new View.OnClickListener() {
            @Override public void onClick(View v) {
                org.grove.guard.fw.Firewall.setSelected(MainActivity.this, pkg, true, null);
                if (!org.grove.guard.fw.Firewall.wanted(MainActivity.this)) org.grove.guard.fw.Firewall.setEnabled(MainActivity.this, true, "from a risky app", null);
                Ui.toast(MainActivity.this, "Blocked from the internet");
            }
        }), 8));
        hero.addView(stacked(Ui.button(this, "It's fine, stop warning me", 2, new View.OnClickListener() {
            @Override public void onClick(View v) { org.grove.guard.scan.Checkup.ignore(MainActivity.this, pkg); refreshCheckup(); onBackPressed(); }
        }), 4));
        col.addView(hero);
    }

    private void buildProtect(LinearLayout col) {
        final List<Detect.Threat> threats = Detect.all();
        final boolean scanning = Scanner.running(), db = Sigs.downloaded(this), loaded = Sigs.loaded(), rt = Prefs.on(this, Prefs.REALTIME, false);
        final org.grove.guard.scan.Checkup.Report rep = org.grove.guard.scan.Checkup.last();
        if (rep == null || System.currentTimeMillis() - rep.time > 60000) refreshCheckup();

        // the answer first: one number, one sentence, one button
        LinearLayout hero = Ui.card(this);
        int score = rep == null ? -1 : Math.max(0, rep.score - threats.size() * 30), fixes = 0;
        if (rep != null) for (org.grove.guard.scan.Checkup.Item it : rep.items) if (it.level >= org.grove.guard.scan.Checkup.WARN) fixes++;
        org.grove.guard.ui.Score big = new org.grove.guard.ui.Score(this, "of 100");
        big.set(score, !threats.isEmpty() || (score >= 0 && score < 55));
        hero.addView(big);
        String title, sub;
        if (!threats.isEmpty()) { title = threats.size() == 1 ? "1 threat found" : threats.size() + " threats found"; sub = "Review below"; }
        else if (scanning) { title = "Scanning"; sub = "You can leave this screen"; }
        else if (!db) { title = "Set up protection"; sub = Sigs.updating() ? "Downloading the signature database…" : "Download the signature database to start"; }
        else if (score < 0) { title = "Checking"; sub = "Looking over this phone"; }
        else {
            title = score >= 80 ? "Mostly safe" : score >= 55 ? "Needs a few fixes" : "At risk";
            sub = (fixes == 0 ? "Nothing to fix" : fixes + (fixes == 1 ? " thing to fix" : " things to fix")) + (rt ? "" : " · realtime scanning is off");
        }
        TextView tt = Ui.title(this, title, 24);
        tt.setPadding(0, Ui.dp(this, 14), 0, 0);
        if (!threats.isEmpty()) tt.setTextColor(p.danger);
        hero.addView(tt);
        hero.addView(Ui.text(this, sub, 15, p.sub));

        // database line
        String dbLine;
        if (Sigs.updating()) dbLine = "Updating the database…";
        else if (Sigs.loading()) dbLine = "Loading signatures…";
        else if (loaded) dbLine = shortCount(Sigs.count()) + " signatures · updated " + Events.ago(this, Sigs.lastUpdate(this));
        else if (db) dbLine = "Database downloaded · not loaded yet";
        else dbLine = "No signature database yet (~" + Sigs.downloadSizeMb(this) + " MB)";
        if (scanning) {
            scanBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            scanBar.setProgressTintList(android.content.res.ColorStateList.valueOf(p.primary));
            scanBar.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(p.primary));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 10));
            bl.topMargin = Ui.dp(this, 18);
            hero.addView(scanBar, bl);
            scanCount = Ui.text(this, "", 13, p.text);
            scanCount.setPadding(0, Ui.dp(this, 6), 0, 0);
            hero.addView(scanCount);
            scanFile = Ui.text(this, "", 12, p.sub);
            scanFile.setSingleLine();
            scanFile.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            hero.addView(scanFile);
            onProgress(Scanner.progressDone(), Scanner.progressTotal(), Scanner.progressFile());
            hero.addView(stacked(Ui.bigButton(this, "Stop scan", 1, new View.OnClickListener() {
                @Override public void onClick(View v) { Scanner.cancel(); Ui.toast(MainActivity.this, "Stopping…"); }
            }), 20));
        } else hero.addView(stacked(Ui.bigButton(this, db ? "Scan now" : Sigs.updating() ? "Downloading…" : "Download database", 0, new View.OnClickListener() {
            @Override public void onClick(View v) { if (db) startScan(); else update(); }
        }), 20));
        col.addView(hero);
        if (updateLog.length() > 0 && Sigs.updating()) col.addView(Ui.note(this, updateLog.toString().trim()));

        // threats
        if (!threats.isEmpty()) {
            col.addView(Ui.section(this, "Threats"));
            LinearLayout tc = Ui.card(this);
            for (int i = 0; i < threats.size(); i++) {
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
            if (!notif) pc.addView(Ui.item(this, R.drawable.ic_warning, "Allow alerts", "So Bastion can tell you when it finds something", null, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
                }
            }));
            col.addView(pc);
        }

        // needs attention (from the checkup)
        org.grove.guard.scan.Checkup.Report cr = org.grove.guard.scan.Checkup.last();
        if (cr != null) {
            LinearLayout na = Ui.card(this);
            for (final org.grove.guard.scan.Checkup.Risk r : cr.risky) {
                if (r.level() < 2) continue;
                LinearLayout it = Ui.item(this, R.drawable.ic_warning, "Risky app: " + r.label, r.reasons.isEmpty() ? "" : r.reasons.get(0), null,
                        new View.OnClickListener() { @Override public void onClick(View v) { openRisk(r.pkg); } });
                Ui.subOf(it).setTextColor(p.danger);
                na.addView(it);
            }
            for (final org.grove.guard.scan.Checkup.Item ci : cr.items) {
                if (ci.level < org.grove.guard.scan.Checkup.WARN || "risky".equals(ci.key)) continue;
                LinearLayout it = Ui.item(this, ci.icon, ci.title, ci.detail, null, new View.OnClickListener() { @Override public void onClick(View v) { openSub(TAB_CHECKUP); } });
                Ui.subOf(it).setTextColor(ci.level == org.grove.guard.scan.Checkup.BAD ? p.danger : p.warn);
                na.addView(it);
            }
            if (na.getChildCount() > 0) { col.addView(Ui.section(this, "Needs attention")); col.addView(na); }
        }

        homeToday(col);
        homeSwitches(col);
        // connection: which DNS the phone uses, and where lookups and apps go
        {
            String[] ds = org.grove.guard.fw.NetStatus.dns(this);
            final boolean byp = org.grove.guard.fw.NetStatus.bypassed(this);
            boolean run = org.grove.guard.fw.Dns.mode(this) == org.grove.guard.fw.Dns.FILTER && org.grove.guard.fw.Dns.running() && !byp;
            String health = org.grove.guard.fw.NetStatus.health(this);
            String other = org.grove.guard.fw.PrivateDns.HOST.equals(org.grove.guard.fw.PrivateDns.mode(this)) ? org.grove.guard.fw.PrivateDns.host(this) : org.grove.guard.fw.NetStatus.networkDns(this);
            if (other == null || other.isEmpty()) other = "your network's DNS";
            java.util.Set<String> bp = org.grove.guard.fw.Dns.bypass(this);
            java.util.List<android.graphics.drawable.Drawable> bicons = new java.util.ArrayList<>();
            for (String pk : bp) {
                if (!Io.installed(getPackageManager(), pk)) continue; // uninstalled since it was chosen
                try { bicons.add(getPackageManager().getApplicationIcon(pk)); } catch (android.content.pm.PackageManager.NameNotFoundException e) { Io.fail(e); }
            }
            int nb = bicons.size();
            long[] dc = Stats.dnsCounts(this);
            String nf = NumberFormat.getInstance().format(dc[0]), nbk = NumberFormat.getInstance().format(dc[1]) + " blocked";
            col.addView(Ui.section(this, "Connection"));
            LinearLayout cc = Ui.col(this);
            cc.addView(Ui.title(this, ds[0], 22));
            TextView l2 = Ui.text(this, ds[1], 14, byp ? p.danger : p.sub); l2.setPadding(0, 0, 0, Ui.dp(this, health == null ? 18 : 2)); cc.addView(l2);
            if (health != null) { TextView hv = Ui.text(this, (byp ? "✕ " : "● ") + health, 14, byp ? p.danger : p.primary); hv.setPadding(0, 0, 0, Ui.dp(this, 18)); cc.addView(hv); }
            if (byp) cc.addView(stacked(Ui.bigButton(this, "Fix: set Private DNS to Automatic", 0, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    org.grove.guard.fw.Dns.adoptPrivateDns(MainActivity.this); // keeps your provider: the filter asks it, encrypted
                    if (org.grove.guard.fw.NetStatus.bypassed(MainActivity.this)) {
                        Ui.toast(MainActivity.this, "Set Private DNS to Automatic in Settings → Network → Private DNS. Bastion still uses your provider.");
                        try { startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS)); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
                    }
                    show();
                }
            }), 4));
            cc.addView(Ui.text(this, "Name lookups (DNS)", 13, p.sub));
            cc.addView(new org.grove.guard.ui.FlowView(this, "Phone", "Internet",
                    new org.grove.guard.ui.FlowView.Lane("Filtered · " + nf, "Checked by Bastion today", run).badge(run || dc[1] > 0 ? "✕ " + nbk : null).live(),
                    new org.grove.guard.ui.FlowView.Lane("Not filtered", other, !run)));
            cc.addView(Ui.text(this, "Apps (VPN)", 13, p.sub));
            cc.addView(new org.grove.guard.ui.FlowView(this, "Apps", "Internet",
                    new org.grove.guard.ui.FlowView.Lane("Through VPN", run ? (nb > 0 ? "All but " + nb + (nb == 1 ? " app" : " apps") : "All apps") : "VPN off", run).live(),
                    new org.grove.guard.ui.FlowView.Lane(run ? "Tunneling" : "No VPN", run ? (nb == 0 ? "No apps" : nb + (nb == 1 ? " app" : " apps") + " · not counted") : "All apps", !run || nb > 0).icons(run ? bicons : null)));
            org.grove.guard.fw.warp.WireGuard wq = org.grove.guard.fw.Dns.warp();
            TextView l3 = Ui.text(this, wq != null && wq.connected() ? "Everything else goes through Cloudflare " + (org.grove.guard.fw.warp.Warp.plus(this) ? "WARP+" : "WARP") + "."
                    : "Only lookups pass through the VPN; the rest of your traffic goes straight to the internet.", 12.5f, p.sub);
            cc.addView(l3);
            col.addView(tile(cc, new View.OnClickListener() { @Override public void onClick(View v) { openTab(1); } }));
        }

        // everything else you can do from here
        col.addView(Ui.section(this, "Tools"));
        LinearLayout tl = Ui.card(this);
        Scanner.Result r = Scanner.lastResult();
        tl.addView(Ui.item(this, R.drawable.ic_refresh, Sigs.updating() ? "Updating…" : "Update database", dbLine, null, new View.OnClickListener() { @Override public void onClick(View v) { update(); } }));
        if (r != null && db) tl.addView(Ui.item(this, R.drawable.ic_search, "Last scan: " + (r.cancelled ? "stopped" : r.matches > 0 ? r.matches + " found" : "nothing found"),
                NumberFormat.getInstance().format(r.files) + " files in " + (r.millis / 1000) + " s", null, null));
        tl.addView(Ui.item(this, R.drawable.ic_apps, "Install an app", "Checked for malware first", null, new View.OnClickListener() { @Override public void onClick(View v) { pickApk(); } }));
        tl.addView(Ui.item(this, R.drawable.ic_link, "Check a link", "See if a website is known to be dangerous", null, new View.OnClickListener() { @Override public void onClick(View v) { checkLinkPrompt(); } }));
        tl.addView(batteryRow());
        col.addView(tl);
    }

    /** Scanning settings: realtime, browser extension, link check, what "Scan now" checks. */
    private void buildScanning(LinearLayout col) {
        col.addView(pageHeader(this, "Scanning", ""));
        boolean rt = Prefs.on(this, Prefs.REALTIME, false);
        LinearLayout pc = Ui.card(this);
        String host = Watcher.host();
        String rtSub = !rt ? "Off — also in Quick Settings" : "accessibility".equals(host) ? "On · runs inside Web protection, no notification"
                : "service".equals(host) ? "On · background service" : "On · starting…";
        pc.addView(Ui.item(this, R.drawable.ic_bolt, "Realtime scanning", rtSub, rt, new View.OnClickListener() { @Override public void onClick(View v) { toggleRealtime(); } }));
        if (rt && "service".equals(host)) {
            pc.addView(Ui.item(this, 0, "Hide the background notification", "Turn off its notification category; scanning keeps running. Or turn on Web protection.", null,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            try {
                                startActivity(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()).putExtra(Settings.EXTRA_CHANNEL_ID, App.CH_BACKGROUND));
                            } catch (Exception e) { Ui.toast(MainActivity.this, "Open Android's notification settings for Bastion"); }
                        }
                    }));
        }
        pc.addView(Ui.item(this, R.drawable.ic_globe, "Web protection & ad blocker (browser extension)",
                "Blocks ads, trackers and dangerous sites in Firefox or Chromium browsers with uBlock Origin / EasyList lists. No accessibility needed.", null,
                new View.OnClickListener() { @Override public void onClick(View v) { toggleWeb(); } }));
        pc.addView(Ui.item(this, R.drawable.ic_link, "Check a link", "Or share a page from Firefox to Bastion", null, new View.OnClickListener() { @Override public void onClick(View v) { checkLinkPrompt(); } }));
        col.addView(pc);

        // what to scan
        col.addView(Ui.section(this, "What “Scan now” checks"));
        LinearLayout wc = Ui.card(this);
        LinearLayout chips = new FlowLayout(this);
        chips.addView(scanChip("Apps", Prefs.SCAN_APPS, true));
        chips.addView(scanChip("Storage", Prefs.SCAN_STORAGE, true));
        chips.addView(scanChip("SD cards & USB", Prefs.SCAN_SD, true));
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
        top.addView(Ui.icon(this, R.drawable.ic_bug, p.danger, 24));
        LinearLayout tx = Ui.col(this);
        tx.setPadding(Ui.dp(this, 16), 0, 0, 0);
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
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 54));
        lp.topMargin = Ui.dp(this, topDp);
        v.setLayoutParams(lp);
        return v;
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
            Ui.confirm(this, "Scan without file access?", "Bastion can't see your storage yet, so only apps will be scanned.", "Allow access", new Runnable() {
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
                        if (w == 0) howTo("Grove Browser", "Bastion is already built into Grove Browser and links to this app by itself. Nothing to install.", null, null);
                        else if (w == 1) howTo("Vivaldi", "1. In Vivaldi open the extensions page and turn on developer mode.\n"
                                + "2. Remove any older Bastion there.\n"
                                + "3. Open your Files app \u2192 Downloads and drag groveguard-chromium.crx onto the extensions page.\n"
                                + "4. Open Bastion's options and pair it with this app.\n\n"
                                + "Don't use \u201Cload unpacked\u201D on Android, it crashes Vivaldi.", "groveguard-chromium.crx", "application/x-chrome-extension");
                        else if (w == 2) howTo("Firefox", "Signed by Mozilla, so Firefox installs it.\n\n"
                                + "1. In Firefox open Settings \u2192 About Firefox and tap the Firefox logo 5 times.\n"
                                + "2. Go back to Settings and tap \u201CInstall extension from file\u201D.\n"
                                + "3. Pick groveguard-firefox.xpi from Downloads.\n"
                                + "4. Open Bastion's options and pair it with this app.", "groveguard-firefox.xpi", "application/x-xpinstall");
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
