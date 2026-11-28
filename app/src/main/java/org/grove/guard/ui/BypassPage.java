/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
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

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Apps that skip the DNS filter (Android's VPN): for apps that stop working behind a VPN, like Android Auto. */
public class BypassPage {
    private final Activity a;
    private final Ui.Pal p;
    private List<Object[]> apps; // {pkg, label, system, icon}
    private boolean loading, showSystem;
    private String query = "";
    private LinearLayout list;

    public BypassPage(Activity a) { this.a = a; this.p = Ui.pal(a); }

    public void build(LinearLayout col) {
        col.addView(MainActivity.pageHeader(a, "Skip the filter", ""));
        TextView t = Ui.text(a, "These apps don't go through Groveguard's VPN, so nothing they look up is checked or blocked. Use it for apps that stop working while a VPN is on — Android Auto, some banking, car, smartwatch or casting apps.", 13, p.sub);
        t.setPadding(Ui.dp(a, 20), 0, Ui.dp(a, 20), Ui.dp(a, 8));
        col.addView(t);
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
        chips.addView(Ui.chip(a, "Include system apps", showSystem, new View.OnClickListener() { @Override public void onClick(View v) { showSystem = true; ((MainActivity) a).recreateTab(); } }));
        top.addView(chips);
        col.addView(top);
        list = Ui.col(a);
        col.addView(list);
        if (apps == null) { load(); TextView l = Ui.text(a, "Loading apps…", 14, p.sub); l.setPadding(Ui.dp(a, 20), Ui.dp(a, 8), 0, 0); list.addView(l); }
        else fill();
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
                    if (pm.getLaunchIntentForPackage(ai.packageName) == null && !java.util.Arrays.asList(Dns.BYPASS_DEFAULT).contains(ai.packageName)
                            && (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue; // hidden system parts
                    boolean sys = (ai.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
                    Drawable ic = null;
                    try { ic = ai.loadIcon(pm); } catch (Exception ignored) { }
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
                    Ui.toast(a, now ? o[1] + " skips the filter" : o[1] + " goes through the filter");
                }
            });
            (on ? chosen : rest).addView(it);
        }
        if (chosen.getChildCount() > 0) { list.addView(Ui.section(a, "Skipping the filter")); list.addView(chosen); }
        list.addView(Ui.section(a, "Apps"));
        if (rest.getChildCount() == 0) rest.addView(Ui.text(a, "No apps match.", 14, p.sub));
        list.addView(rest);
    }
}
