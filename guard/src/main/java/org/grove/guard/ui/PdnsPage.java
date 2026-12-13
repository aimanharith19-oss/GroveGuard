/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.ui;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.os.Build;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.grove.guard.App;
import org.grove.guard.MainActivity;
import org.grove.guard.Prefs;
import org.grove.guard.R;
import org.grove.guard.fw.Dns;
import org.grove.guard.fw.NextDns;
import org.grove.guard.fw.PrivateDns;

import java.util.List;

/** Private DNS (what ADNS does): switch, provider, permission, quick settings tile, Wi-Fi rules, NextDNS account. */
public class PdnsPage {
    private final Activity a;
    private final Ui.Pal p;

    public PdnsPage(Activity a) { this.a = a; this.p = Ui.pal(a); }

    private void refresh() { ((MainActivity) a).recreateTab(); }

    private void run(final String mode) {
        App.IO.execute(new Runnable() {
            @Override public void run() {
                final String err = PrivateDns.choose(a, mode);
                App.MAIN.post(new Runnable() { @Override public void run() { if (err != null) Ui.toast(a, err); refresh(); } });
            }
        });
    }

    private TextView note(String s) {
        TextView t = Ui.text(a, s, 13, p.sub);
        t.setPadding(Ui.dp(a, 20), Ui.dp(a, 4), Ui.dp(a, 20), Ui.dp(a, 6));
        return t;
    }

    public void build(LinearLayout col) {
        col.addView(MainActivity.pageHeader(a, "Provider & Private DNS", ""));
        final boolean on = PrivateDns.on(a);
        String mode = Dns.mode(a) == Dns.FILTER ? (PrivateDns.viaFilter(a) ? PrivateDns.HOST : PrivateDns.OFF) : PrivateDns.mode(a);

        LinearLayout c = Ui.card(a);
        LinearLayout sw = Ui.item(a, R.drawable.ic_link, "Private DNS", PrivateDns.label(a), on, null);
        sw.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { run(on ? PrivateDns.OFF : PrivateDns.HOST); } });
        c.addView(sw);
        LinearLayout chips = new MainActivity.FlowLayout(a);
        chips.setPadding(0, Ui.dp(a, 8), 0, 0);
        String[] ids = {PrivateDns.OFF, PrivateDns.AUTO, PrivateDns.HOST}, names = {"Off", "Automatic", "Provider"};
        for (int i = 0; i < 3; i++) {
            final String id = ids[i];
            chips.addView(Ui.chip(a, names[i], id.equals(mode), new View.OnClickListener() { @Override public void onClick(View v) { run(id); } }));
        }
        c.addView(chips);
        String rule = Prefs.str(a, PrivateDns.RULE_ACTIVE, null);
        if (rule != null) {
            TextView t = Ui.text(a, "The Wi-Fi rule for “" + rule + "” is in charge now. Your choice comes back when you leave it.", 13, p.primary);
            t.setPadding(0, Ui.dp(a, 8), 0, 0);
            c.addView(t);
        }
        if (Dns.mode(a) == Dns.FILTER) {
            TextView t = Ui.text(a, "Works together with Groveguard's DNS filter: every lookup goes encrypted to " + Dns.providerName(a) + " first (its own blocking applies), then Groveguard's filter checks the answer (block lists, 18+, dangerous sites, trackers hidden behind other names). Android's own Private DNS switch stays off meanwhile, so no app can skip the filter.", 13, p.primary);
            t.setPadding(0, Ui.dp(a, 8), 0, 0);
            c.addView(t);
        }
        col.addView(c);

        // permission
        if (!PrivateDns.canWrite(a)) {
            col.addView(Ui.section(a, "Permission"));
            LinearLayout pc = Ui.card(a);
            pc.addView(Ui.text(a, "Allow Groveguard to change Private DNS once. After that it works even when Shizuku isn't running (after a restart too).", 14, p.text));
            LinearLayout r = Ui.row(a);
            r.setPadding(0, Ui.dp(a, 10), 0, 0);
            r.addView(Ui.button(a, "Allow with Shizuku", 0, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    App.IO.execute(new Runnable() {
                        @Override public void run() {
                            final boolean ok = PrivateDns.grant(a);
                            App.MAIN.post(new Runnable() { @Override public void run() { Ui.toast(a, ok ? "Allowed" : "Start Shizuku first, or use the computer command"); refresh(); } });
                        }
                    });
                }
            }));
            r.addView(Ui.button(a, "Copy computer command", 2, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    a.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("adb", PrivateDns.adbCommand(a)));
                    Ui.toast(a, "Copied — run it with the phone plugged into a computer (USB debugging on)");
                }
            }));
            pc.addView(r);
            col.addView(pc);
        }

        // provider
        col.addView(Ui.section(a, "Provider"));
        LinearLayout pc = Ui.card(a);
        final int cur = Dns.provider(a);
        for (int i = 0; i < Dns.PROVIDERS.length; i++) {
            final int idx = i;
            final boolean dohOnly = Dns.PROVIDERS[i][3] == null; // DNS-over-HTTPS only: the filter can use it, Android's Private DNS can't
            String sub = i == Dns.NEXT ? (Prefs.str(a, Dns.NEXTDNS, "").isEmpty() ? "Add your profile ID" : "Profile " + Prefs.str(a, Dns.NEXTDNS, ""))
                    : i == Dns.CUSTOM ? (Prefs.str(a, Dns.CUSTOM_DOT, "").isEmpty() ? "Your own host name" : Prefs.str(a, Dns.CUSTOM_DOT, ""))
                    : Dns.PROVIDERS[i][1] + (dohOnly ? " · DNS filter only" : "");
            LinearLayout it = Ui.item(a, 0, Dns.PROVIDERS[i][0], sub, cur == i, null);
            it.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (dohOnly && on) { Ui.toast(a, "This one works with the DNS filter only — turn Private DNS off first"); return; }
                    if (idx == Dns.NEXT && Prefs.str(a, Dns.NEXTDNS, "").isEmpty()) { askNext(); return; }
                    if (idx == Dns.CUSTOM && Prefs.str(a, Dns.CUSTOM_DOT, "").isEmpty()) { askCustom(); return; }
                    Prefs.sp(a).edit().putInt(Dns.PROVIDER, idx).apply();
                    if (on) run(PrivateDns.HOST); else refresh();
                }
            });
            it.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) { if (idx == Dns.NEXT) askNext(); else if (idx == Dns.CUSTOM) askCustom(); return idx == Dns.NEXT || idx == Dns.CUSTOM; }
            });
            pc.addView(it);
        }
        col.addView(pc);
        col.addView(note("Long-press NextDNS or Custom to change the address. Address used: " + (Dns.privateHost(a) == null ? "none" : Dns.privateHost(a))));

        // NextDNS account
        col.addView(Ui.section(a, "NextDNS account"));
        LinearLayout nc = Ui.card(a);
        nc.addView(Ui.item(a, R.drawable.ic_settings, NextDns.linked(a) ? Prefs.str(a, NextDns.PROFILE_NAME, "NextDNS") : "Link NextDNS",
                NextDns.linked(a) ? "Statistics, block lists, allow/deny lists, settings" : "See statistics and the query log, change settings", null,
                new View.OnClickListener() { @Override public void onClick(View v) { ((MainActivity) a).openSub(MainActivity.TAB_NEXTDNS); } }));
        col.addView(nc);

        // quick settings
        col.addView(Ui.section(a, "Quick settings"));
        LinearLayout qc = Ui.card(a);
        qc.addView(Ui.item(a, R.drawable.ic_link, "Add the Private DNS tile", "Turn it on and off from the notification shade", null, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (Build.VERSION.SDK_INT >= 33) {
                    try {
                        a.getSystemService(android.app.StatusBarManager.class).requestAddTileService(new ComponentName(a, PrivateDns.Tile.class), "Private DNS",
                                android.graphics.drawable.Icon.createWithResource(a, R.drawable.ic_link), a.getMainExecutor(), new java.util.function.Consumer<Integer>() { @Override public void accept(Integer r) { } });
                        return;
                    } catch (Throwable ignored) { org.grove.guard.Io.quiet(ignored); }
                }
                Ui.toast(a, "Pull down quick settings, tap the pencil, and drag “Private DNS” in");
            }
        }));
        col.addView(qc);

        // Wi-Fi rules
        col.addView(Ui.section(a, "Wi-Fi rules"));
        col.addView(note("A different setting on chosen Wi-Fi networks — for example off at home (so the router's own blocking works) or on public Wi-Fi. Back to your choice when you leave."));
        LinearLayout wc = Ui.card(a);
        final List<PrivateDns.Rule> rules = PrivateDns.rules(a);
        if (!rules.isEmpty()) {
            final boolean ron = Prefs.on(a, PrivateDns.RULES_ON, true);
            LinearLayout t = Ui.item(a, 0, "Use Wi-Fi rules", null, ron, null);
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Prefs.set(a, PrivateDns.RULES_ON, !ron);
                    App.IO.execute(new Runnable() { @Override public void run() { PrivateDns.watch(a); PrivateDns.recheck(a); App.MAIN.post(new Runnable() { @Override public void run() { refresh(); } }); } });
                }
            });
            wc.addView(t);
        }
        for (final PrivateDns.Rule r : rules) {
            wc.addView(Ui.item(a, R.drawable.ic_globe, r.ssid, r.describe(), null, new View.OnClickListener() {
                @Override public void onClick(View v) { editRule(rules, r); }
            }));
        }
        if (!PrivateDns.hasLocation(a) || !PrivateDns.hasBackgroundLocation(a)) {
            TextView t = Ui.text(a, "Android only tells apps the Wi-Fi name with location access (“Allow all the time” so rules work in the background). Groveguard doesn't use your location.", 13, p.warn);
            t.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 6));
            wc.addView(t);
        }
        LinearLayout br = Ui.row(a);
        br.setPadding(0, Ui.dp(a, 8), 0, 0);
        br.addView(Ui.button(a, "Add this Wi-Fi", 1, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!askLocation()) return;
                String s = PrivateDns.currentSsid(a);
                if (s == null) { Ui.toast(a, "Not on Wi-Fi (or location is switched off)"); return; }
                PrivateDns.Rule r = new PrivateDns.Rule();
                r.ssid = s; r.mode = PrivateDns.OFF; r.host = "";
                editRule(rules, r);
            }
        }));
        br.addView(Ui.button(a, "Add by name", 2, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!askLocation()) return;
                Ui.input(a, "Wi-Fi name", null, "Network name (SSID)", "", new Ui.Cb<String>() {
                    @Override public void on(String s) {
                        if (s.isEmpty()) return;
                        PrivateDns.Rule r = new PrivateDns.Rule();
                        r.ssid = s; r.mode = PrivateDns.OFF; r.host = "";
                        editRule(rules, r);
                    }
                });
            }
        }));
        wc.addView(br);
        col.addView(wc);
    }

    private boolean askLocation() {
        if (!PrivateDns.hasLocation(a)) { a.requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 51); return false; }
        if (!PrivateDns.hasBackgroundLocation(a)) {
            Ui.toast(a, "Choose “Allow all the time” so rules work when Groveguard is closed");
            a.requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, 52);
        }
        return true;
    }

    private void editRule(final List<PrivateDns.Rule> rules, final PrivateDns.Rule r) {
        final boolean exists = rules.contains(r);
        String[] items = {"Private DNS off", "Automatic", "On with your provider", "On with another address…", exists ? "Delete this rule" : null};
        if (!exists) items = java.util.Arrays.copyOf(items, 4);
        Ui.choose(a, "On “" + r.ssid + "”", items, -1, new Ui.Cb<Integer>() {
            @Override public void on(Integer w) {
                if (w == 4) { rules.remove(r); save(rules); return; }
                if (w == 3) {
                    Ui.input(a, "Private DNS address", null, "dns.example.com", r.host, new Ui.Cb<String>() {
                        @Override public void on(String s) {
                            if (s.isEmpty()) return;
                            r.mode = PrivateDns.HOST; r.host = s;
                            if (!rules.contains(r)) rules.add(r);
                            save(rules);
                        }
                    });
                    return;
                }
                r.mode = w == 0 ? PrivateDns.OFF : w == 1 ? PrivateDns.AUTO : PrivateDns.HOST;
                r.host = "";
                if (!rules.contains(r)) rules.add(r);
                save(rules);
            }
        });
    }

    private void save(final List<PrivateDns.Rule> rules) {
        if (Prefs.str(a, PrivateDns.WANT, null) == null) Prefs.set(a, PrivateDns.WANT, PrivateDns.mode(a)); // remember your current choice to come back to
        App.IO.execute(new Runnable() { @Override public void run() { PrivateDns.saveRules(a, rules); App.MAIN.post(new Runnable() { @Override public void run() { refresh(); } }); } });
    }

    private void askNext() {
        Ui.input(a, "NextDNS profile ID", "From my.nextdns.io (6 letters and numbers). Link your account below to pick it from a list.", "abc123", Prefs.str(a, Dns.NEXTDNS, ""), new Ui.Cb<String>() {
            @Override public void on(String s) {
                Prefs.sp(a).edit().putString(Dns.NEXTDNS, s.trim()).putInt(Dns.PROVIDER, Dns.NEXT).apply();
                if (Prefs.str(a, Dns.DEVICE, "").isEmpty()) Prefs.set(a, Dns.DEVICE, Build.MODEL);
                if (PrivateDns.on(a)) run(PrivateDns.HOST); else refresh();
            }
        });
    }

    private void askCustom() {
        Ui.input(a, "Private DNS host name", "A DNS-over-TLS server, like dns.example.com", "dns.example.com", Prefs.str(a, Dns.CUSTOM_DOT, ""), new Ui.Cb<String>() {
            @Override public void on(String s) {
                Prefs.sp(a).edit().putString(Dns.CUSTOM_DOT, s.trim()).putInt(Dns.PROVIDER, Dns.CUSTOM).apply();
                if (PrivateDns.on(a)) run(PrivateDns.HOST); else refresh();
            }
        });
    }
}
