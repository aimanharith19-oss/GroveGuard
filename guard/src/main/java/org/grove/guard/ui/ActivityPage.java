/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.ui;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.DialogInterface;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.grove.guard.Events;
import org.grove.guard.MainActivity;
import org.grove.guard.R;
import org.grove.guard.web.WebFilter;
import org.grove.guard.web.WebHistory;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Activity: every log in one timeline — websites (Grove Launcher, the browser extensions, checked links), new and
 * risky apps, scans, database updates, firewall and Lockdown changes, ads and trackers stopped. Search and filters
 * instead of separate tabs. Everything stays on the phone.
 */
public class ActivityPage {
    private final Activity a;
    private final Ui.Pal p;
    private String filter = "all", query = "";
    private int limit = 80;
    private LinearLayout list;
    private List<Row> rows;

    static final class Row {
        long time;
        String kind; // "site", "event", "ad"
        String title, detail, evKind;
        boolean blocked;
        WebHistory.Visit visit;
    }

    public void setFilter(String f) { filter = f; limit = 80; }

    public ActivityPage(Activity a) { this.a = a; this.p = Ui.pal(a); }

    private void load() {
        rows = new ArrayList<>();
        for (Events.Event e : Events.all()) {
            Row r = new Row();
            r.time = e.time; r.kind = "event"; r.title = e.title; r.detail = e.detail; r.evKind = e.kind;
            r.blocked = Events.THREAT.equals(e.kind) || Events.WEB.equals(e.kind);
            rows.add(r);
        }
        for (WebHistory.Visit v : WebHistory.all(a)) {
            Row r = new Row();
            r.time = v.time; r.kind = "site"; r.title = v.host; r.blocked = v.blocked; r.visit = v;
            r.detail = (v.blocked ? "Website blocked" + (v.why == null || v.why.isEmpty() ? "" : " · " + v.why) : "Website opened")
                    + (v.app == null || v.app.isEmpty() ? "" : " · " + v.app);
            rows.add(r);
        }
        for (WebFilter.Entry e : WebFilter.log()) {
            if (!e.blocked) continue;
            Row r = new Row();
            r.time = e.time; r.kind = "ad"; r.title = e.host; r.blocked = true;
            r.detail = "Stopped " + (e.why.isEmpty() ? e.type : e.why) + (e.page.isEmpty() ? "" : " · on " + e.page) + (e.app.isEmpty() ? "" : " · " + e.app);
            rows.add(r);
        }
        for (org.grove.guard.fw.Dns.Entry e : org.grove.guard.fw.Dns.log(a)) {
            Row r = new Row();
            r.time = e.time; r.kind = "dns"; r.title = e.host; r.blocked = e.blocked;
            r.detail = (e.blocked ? "DNS blocked · " + e.why : "DNS lookup") + (e.app.isEmpty() ? "" : " · " + e.app);
            rows.add(r);
        }
        loadNext();
        Collections.sort(rows, new Comparator<Row>() { @Override public int compare(Row x, Row y) { return Long.compare(y.time, x.time); } });
    }

    /** The NextDNS query log (Private DNS → NextDNS account), kept on the phone. */
    private void loadNext() {
        java.io.File f = org.grove.guard.fw.NextDns.logFile(a);
        if (!f.exists()) return;
        try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.FileReader(f))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.isEmpty()) continue;
                try {
                    org.json.JSONObject o = new org.json.JSONObject(line);
                    Row r = new Row();
                    r.time = o.optLong("t"); r.kind = "next"; r.title = o.optString("host"); r.blocked = o.optBoolean("blocked");
                    String why = o.optString("why"), dev = o.optString("device");
                    r.detail = (r.blocked ? "NextDNS blocked" + (why.isEmpty() ? "" : " · " + why) : "NextDNS lookup") + (dev.isEmpty() ? "" : " · " + dev);
                    rows.add(r);
                } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
            }
        } catch (RuntimeException ignored) { org.grove.guard.Io.quiet(ignored); }
    }

    /** Brings in the newest NextDNS log in the background and refreshes if anything came in. */
    private void syncNext() {
        if (!org.grove.guard.fw.NextDns.linked(a)) return;
        final android.content.Context c = a.getApplicationContext();
        org.grove.guard.App.IO.execute(new Runnable() {
            @Override public void run() {
                if (org.grove.guard.fw.NextDns.syncLog(c) > 0) org.grove.guard.App.MAIN.post(new Runnable() {
                    @Override public void run() { if (list != null && list.isAttachedToWindow()) { load(); fill(); } }
                });
            }
        });
    }

    private static boolean pdnsEvent(Row r) {
        return "event".equals(r.kind) && ((r.title != null && r.title.contains("Private DNS")) || (r.title != null && r.title.contains("NextDNS")));
    }

    public void build(LinearLayout col) {
        load();
        LinearLayout top = Ui.card(a);
        final EditText search = Ui.field(a, "Search websites, apps, events", query);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int af) { }
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { query = s.toString().trim().toLowerCase(Locale.ROOT); limit = 80; fill(); }
        });
        top.addView(search);
        LinearLayout chips = new MainActivity.FlowLayout(a);
        chips.setPadding(0, Ui.dp(a, 8), 0, 0);
        String[] ids = {"all", "blocked", "sites", "dns", "privdns", "apps", "scans", "ads"}, names = {"All", "Blocked", "Websites", "DNS", "Private DNS", "Apps", "Scans", "Ads & trackers"};
        for (int i = 0; i < ids.length; i++) {
            final String id = ids[i];
            chips.addView(Ui.chip(a, names[i], id.equals(filter), new View.OnClickListener() {
                @Override public void onClick(View v) { filter = id; limit = 80; ((MainActivity) a).recreateTab(); }
            }));
        }
        top.addView(chips);
        col.addView(top);
        list = Ui.col(a);
        col.addView(list);
        fill();
        syncNext();
    }

    private boolean matches(Row r) {
        switch (filter) {
            case "blocked": if (!r.blocked || "ad".equals(r.kind)) return false; break;
            case "sites": if (!"site".equals(r.kind) && !Events.WEB.equals(r.evKind)) return false; break;
            case "apps": if (!"event".equals(r.kind) || !(Events.THREAT.equals(r.evKind) || Events.FW.equals(r.evKind))) return false; break;
            case "scans": if (!"event".equals(r.kind) || !(Events.SCAN.equals(r.evKind) || Events.DB.equals(r.evKind) || Events.ERROR.equals(r.evKind))) return false; break;
            case "ads": if (!"ad".equals(r.kind)) return false; break;
            case "dns": if (!"dns".equals(r.kind) && !"next".equals(r.kind)) return false; break;
            case "privdns": if (!"next".equals(r.kind) && !pdnsEvent(r)) return false; break;
            default: if ("ad".equals(r.kind) || (("dns".equals(r.kind) || "next".equals(r.kind)) && !r.blocked)) return false; // allowed lookups and ads have their own filters
        }
        if (query.isEmpty()) return true;
        return (r.title + " " + r.detail).toLowerCase(Locale.ROOT).contains(query);
    }

    private void fill() {
        list.removeAllViews();
        LinearLayout group = null;
        String day = null;
        int n = 0, more = 0;
        Calendar today = Calendar.getInstance();
        for (final Row r : rows) {
            if (!matches(r)) continue;
            if (n >= limit) { more++; continue; }
            n++;
            String d = dayLabel(r.time, today);
            if (!d.equals(day)) {
                day = d;
                TextView h = Ui.section(a, d);
                h.setTextColor(p.sub);
                list.addView(h);
                group = Ui.card(a);
                list.addView(group);
            }
            group.addView(row(r));
        }
        if (n == 0) {
            LinearLayout c = Ui.card(a);
            c.addView(Ui.text(a, query.isEmpty() ? "Nothing here yet. Websites, apps, scans and blocks show up here as they happen."
                    : "Nothing matches “" + query + "”.", 14, p.sub));
            list.addView(c);
        }
        if (more > 0) {
            LinearLayout c = Ui.card(a);
            c.addView(Ui.button(a, "Show more (" + more + ")", 1, new View.OnClickListener() {
                @Override public void onClick(View v) { limit += 150; fill(); }
            }));
            list.addView(c);
        }
        LinearLayout foot = Ui.row(a);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        foot.setPadding(Ui.dp(a, 20), Ui.dp(a, 8), Ui.dp(a, 12), 0);
        foot.addView(Ui.text(a, "Kept only on this phone", 12, p.sub), Ui.lpW(1));
        foot.addView(Ui.button(a, "Clear…", 2, new View.OnClickListener() { @Override public void onClick(View v) { clearMenu(); } }));
        list.addView(foot);
    }

    private static String dayLabel(long t, Calendar today) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(t);
        if (c.get(Calendar.YEAR) == today.get(Calendar.YEAR)) {
            int dd = today.get(Calendar.DAY_OF_YEAR) - c.get(Calendar.DAY_OF_YEAR);
            if (dd == 0) return "Today";
            if (dd == 1) return "Yesterday";
        }
        return DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(t));
    }

    private View row(final Row r) {
        int ic, fg = p.text;
        if ("site".equals(r.kind)) { ic = r.blocked ? R.drawable.ic_close : R.drawable.ic_globe; fg = r.blocked ? p.danger : p.text; }
        else if ("dns".equals(r.kind) || "next".equals(r.kind)) { ic = r.blocked ? R.drawable.ic_close : R.drawable.ic_link; fg = r.blocked ? p.danger : p.sub; }
        else if ("ad".equals(r.kind)) { ic = R.drawable.ic_close; fg = p.sub; }
        else switch (r.evKind) {
            case Events.THREAT: ic = R.drawable.ic_warning; fg = p.danger; break;
            case Events.WEB: ic = R.drawable.ic_globe; fg = p.danger; break;
            case Events.ERROR: ic = R.drawable.ic_warning; fg = p.warn; break;
            case Events.FW: ic = R.drawable.ic_wall; break;
            case Events.DB: ic = R.drawable.ic_refresh; break;
            case Events.SCAN: ic = R.drawable.ic_search; fg = p.primary; break;
            default: ic = R.drawable.ic_check; fg = p.primary;
        }
        String when = DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(r.time));
        LinearLayout it = Ui.item(a, 0, r.title, r.detail, null, "site".equals(r.kind) || "ad".equals(r.kind) || "dns".equals(r.kind) || "next".equals(r.kind) ? new View.OnClickListener() {
            @Override public void onClick(View v) { siteMenu(r); }
        } : null);
        int fam = fg == p.danger || r.blocked ? Ui.RED : fg == p.warn ? Ui.ORANGE : fg == p.primary ? Ui.GREEN
                : ic == R.drawable.ic_wall ? Ui.VIOLET : ic == R.drawable.ic_refresh ? Ui.ORANGE : Ui.BLUE;
        int[] tn = Ui.tone(fam);
        it.addView(Ui.badge(a, ic, tn[0], tn[1], 34), 0);
        ((LinearLayout.LayoutParams) it.getChildAt(0).getLayoutParams()).rightMargin = Ui.dp(a, 14);
        TextView sub = Ui.subOf(it);
        if (sub != null && r.blocked && !"ad".equals(r.kind)) sub.setTextColor(p.danger);
        LinearLayout side = Ui.col(a);
        side.setGravity(android.view.Gravity.END);
        TextView t = Ui.text(a, when, 11.5f, p.sub);
        side.addView(t);
        if (r.kind != null && !"ad".equals(r.kind)) { // a small status chip: blocked (red) or allowed (green)
            TextView chip = Ui.text(a, r.blocked ? "blocked" : "allowed", 10.5f, Ui.tone(r.blocked ? Ui.RED : Ui.GREEN)[0]);
            chip.setBackground(Ui.round(Ui.tone(r.blocked ? Ui.RED : Ui.GREEN)[1], Ui.dp(a, 9)));
            chip.setPadding(Ui.dp(a, 7), Ui.dp(a, 1), Ui.dp(a, 7), Ui.dp(a, 2));
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2); cl.topMargin = Ui.dp(a, 3);
            side.addView(chip, cl);
        }
        side.setPadding(Ui.dp(a, 8), 0, 0, 0);
        it.addView(side);
        return it;
    }

    private void siteMenu(final Row r) {
        final String host = r.title;
        final boolean b = WebFilter.myBlock(a).contains(host), al = WebFilter.myAllow(a).contains(host);
        String[] items = {b ? "Stop blocking " + host : "Always block " + host, al ? "Stop allowing " + host : "Always allow " + host, "Copy address"};
        Ui.dialog(a).setTitle(host).setItems(items, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) {
                if (w == 0) WebFilter.setRule(a, host, b ? "none" : "block");
                else if (w == 1) WebFilter.setRule(a, host, al ? "none" : "allow");
                else {
                    ClipboardManager cm = a.getSystemService(ClipboardManager.class);
                    cm.setPrimaryClip(ClipData.newPlainText("address", r.visit != null && r.visit.url != null ? r.visit.url : host));
                    Ui.toast(a, "Copied");
                }
                ((MainActivity) a).recreateTab();
            }
        }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void clearMenu() {
        final String[] items = {"Clear websites older than a week", "Clear all websites", "Clear app and scan events", "Clear ads & trackers log", "Clear DNS log", "Clear NextDNS log (on this phone)"};
        Ui.dialog(a).setTitle("Clear activity").setItems(items, new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) {
                if (w == 0) WebHistory.clear(a, 7L * 24 * 3600 * 1000);
                else if (w == 1) WebHistory.clear(a, 0);
                else if (w == 2) Events.clear();
                else if (w == 3) WebFilter.clearLog();
                else if (w == 4) org.grove.guard.fw.Dns.clearLog(a);
                else org.grove.guard.Io.delete(org.grove.guard.fw.NextDns.logFile(a));
                ((MainActivity) a).recreateTab();
            }
        }).setNegativeButton(android.R.string.cancel, null).show();
    }
}
