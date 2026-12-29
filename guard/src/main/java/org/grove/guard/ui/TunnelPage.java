/*
 * Bastion — malware scanner, link guard and network filter for Android.
 * Copyright (C) 2026 Bastion contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.ui;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.grove.guard.App;
import org.grove.guard.MainActivity;
import org.grove.guard.fw.Dns;
import org.grove.guard.fw.Tunnel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Tunneling: apps and websites (and the home network) that go around Bastion's VPN. */
public class TunnelPage {
    private final Activity a;
    private final Ui.Pal p;
    private List<Object[]> apps; // {pkg, label, system, icon}
    private boolean loading, showSystem;
    private static boolean web; // which half is open
    private String query = "";
    private LinearLayout list;

    public TunnelPage(Activity a) { this.a = a; this.p = Ui.pal(a); }

    public void build(LinearLayout col) {
        col.addView(MainActivity.pageHeader(a, "Tunneling", ""));
        LinearLayout tabs = new MainActivity.FlowLayout(a);
        tabs.setPadding(Ui.dp(a, Ui.GUTTER), 0, Ui.dp(a, Ui.GUTTER), Ui.dp(a, 12));
        tabs.addView(Ui.chip(a, "Apps", !web, new View.OnClickListener() { @Override public void onClick(View v) { web = false; ((MainActivity) a).recreateTab(); } }));
        tabs.addView(Ui.chip(a, "Websites", web, new View.OnClickListener() { @Override public void onClick(View v) { web = true; ((MainActivity) a).recreateTab(); } }));
        col.addView(tabs);
        TextView t = Ui.text(a, web ? "These don't go through Bastion's VPN and are never checked or blocked, in every app and browser."
                : "These apps don't go through Bastion's VPN, so nothing they look up is checked or blocked. Use it for apps that stop working while a VPN is on — Android Auto, some banking, car, smartwatch or casting apps.", 13, p.sub);
        t.setPadding(Ui.dp(a, Ui.GUTTER), 0, Ui.dp(a, Ui.GUTTER), Ui.dp(a, 8));
        col.addView(t);
        if (web) { list = null; websites(col); return; }
        LinearLayout top = Ui.card(a);
        EditText search = Ui.field(a, "Search apps", query);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int af) { }
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { query = s.toString().trim().toLowerCase(Locale.ROOT); fill(); }
        });
        top.addView(search);
        LinearLayout chips = new MainActivity.FlowLayout(a);
        chips.setPadding(0, Ui.dp(a, 8), 0, 0);
        chips.addView(Ui.chip(a, "Your apps", !showSystem, new View.OnClickListener() { @Override public void onClick(View v) { showSystem = false; ((MainActivity) a).recreateTab(); } }));
        chips.addView(Ui.chip(a, "Include hidden system parts", showSystem, new View.OnClickListener() { @Override public void onClick(View v) { showSystem = true; ((MainActivity) a).recreateTab(); } }));
        top.addView(chips);
        col.addView(top);
        list = Ui.col(a);
        col.addView(list);
        if (apps == null) { load(); TextView l = Ui.text(a, "Loading apps…", 14, p.sub); l.setPadding(Ui.dp(a, 20), Ui.dp(a, 8), 0, 0); list.addView(l); }
        else fill();
    }

    private void websites(LinearLayout col) {
        col.addView(Ui.section(a, "Home network"));
        LinearLayout h = Ui.card(a);
        final boolean local = Tunnel.local(a);
        h.addView(Ui.item(a, 0, "Let my home network skip the VPN", "Router, printers, TVs and anything else on your Wi-Fi", local, new View.OnClickListener() {
            @Override public void onClick(View v) { Tunnel.setLocal(a, !local); ((MainActivity) a).recreateTab(); }
        }));
        final String router = Tunnel.router(a);
        h.addView(Ui.item(a, 0, "Open my router's page", router == null ? "Connect to your Wi-Fi first" : router, null, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (router == null) { Ui.toast(a, "Connect to your Wi-Fi first"); return; }
                try { a.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("http://" + router + "/"))); }
                catch (android.content.ActivityNotFoundException e) { org.grove.guard.Io.fail(e); Ui.toast(a, "No browser found. Type " + router + " in one."); }
            }
        }));
        col.addView(h);

        List<String> sites = Tunnel.sites(a);
        col.addView(Ui.section(a, sites.isEmpty() ? "Websites" : "Websites · " + sites.size()));
        LinearLayout w = Ui.card(a);
        final EditText f = Ui.field(a, "example.com or 192.168.1.1", "");
        f.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        w.addView(f);
        TextView add = Ui.bigButton(a, "Add", 0, new View.OnClickListener() {
            @Override public void onClick(View v) {
                int n = 0;
                StringBuilder bad = new StringBuilder();
                for (String s : f.getText().toString().split("[\\s,;]+")) {
                    if (s.isEmpty()) continue;
                    if (Tunnel.add(a, s) != null) n++; else bad.append(bad.length() == 0 ? "" : ", ").append(s);
                }
                if (bad.length() > 0) Ui.toast(a, "Not a website or address: " + bad);
                else if (n == 0) { Ui.toast(a, "Type a website first"); return; }
                if (n > 0) ((MainActivity) a).recreateTab();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(a, 12); lp.bottomMargin = Ui.dp(a, 8);
        w.addView(add, lp);
        for (final String s : sites) w.addView(Ui.item(a, 0, s, (Tunnel.isIp(s) || s.indexOf('/') > 0 ? "Skips the VPN" : "Skips the VPN, with its sub-domains") + " · tap to remove", null, new View.OnClickListener() {
            @Override public void onClick(View v) { Tunnel.remove(a, s); Ui.toast(a, s + " goes through the VPN again"); ((MainActivity) a).recreateTab(); }
        }));
        col.addView(w);
    }

    private void load() {
        if (loading) return;
        loading = true;
        App.IO.execute(new Runnable() {
            @Override public void run() {
                PackageManager pm = a.getPackageManager();
                List<Object[]> out = new ArrayList<>();
                for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                    if (ai.packageName.equals(a.getPackageName())) continue;
                    boolean sys = pm.getLaunchIntentForPackage(ai.packageName) == null; // "your apps" = everything with an icon
                    Drawable ic = null;
                    try { ic = ai.loadIcon(pm); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
                    out.add(new Object[]{ai.packageName, ai.loadLabel(pm).toString(), sys, ic});
                }
                Collections.sort(out, new Comparator<Object[]>() { @Override public int compare(Object[] x, Object[] y) { return ((String) x[1]).compareToIgnoreCase((String) y[1]); } });
                final List<Object[]> fo = out;
                App.MAIN.post(new Runnable() { @Override public void run() { apps = fo; loading = false; if (list != null && list.isAttachedToWindow()) fill(); } });
            }
        });
    }

    private void fill() {
        if (list == null || apps == null) return;
        list.removeAllViews();
        final Set<String> by = Dns.bypass(a);
        LinearLayout chosen = Ui.card(a), rest = Ui.card(a);
        for (final Object[] o : apps) {
            final String pkg = (String) o[0];
            boolean on = by.contains(pkg);
            if (!on && !showSystem && (Boolean) o[2] && !java.util.Arrays.asList(Dns.BYPASS_DEFAULT).contains(pkg)) continue;
            if (!query.isEmpty() && !((String) o[1]).toLowerCase(Locale.ROOT).contains(query) && !pkg.contains(query)) continue;
            LinearLayout it = Ui.item(a, 0, (String) o[1], pkg, on, null);
            if (o[3] != null) {
                ImageView iv = new ImageView(a);
                iv.setImageDrawable((Drawable) o[3]);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(a, 36), Ui.dp(a, 36));
                lp.rightMargin = Ui.dp(a, 14);
                it.addView(iv, 0, lp);
            }
            it.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Set<String> s = new java.util.HashSet<>(Dns.bypass(a));
                    boolean now = !s.contains(pkg);
                    if (now) s.add(pkg); else s.remove(pkg);
                    Dns.setBypass(a, s);
                    android.widget.Switch sw = Ui.switchOf(v);
                    if (sw != null) sw.setChecked(now);
                    Ui.toast(a, now ? o[1] + " skips the VPN" : o[1] + " goes through the VPN");
                }
            });
            (on ? chosen : rest).addView(it);
        }
        if (chosen.getChildCount() > 0) { list.addView(Ui.section(a, "Skipping the VPN")); list.addView(chosen); }
        list.addView(Ui.section(a, "Apps"));
        if (rest.getChildCount() == 0) rest.addView(Ui.text(a, "No apps match.", 14, p.sub));
        list.addView(rest);
    }
}
