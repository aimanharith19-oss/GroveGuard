/*
 * Bastion — malware scanner, link guard and network filter for Android.
 * Copyright (C) 2026 Bastion contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.ui;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.grove.guard.App;
import org.grove.guard.Events;
import org.grove.guard.MainActivity;
import org.grove.guard.Prefs;
import org.grove.guard.R;
import org.grove.guard.fw.Dns;
import org.grove.guard.fw.NextDns;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.Locale;

/**
 * Your NextDNS account, like ADNS: profiles, statistics, security / privacy / parental control settings, block
 * lists, allow and deny lists, rewrites and log settings. The query log goes to Activity.
 */
public class NextDnsPage {
    private final Activity a;
    private final Ui.Pal p;
    private final ArrayDeque<String> stack = new ArrayDeque<>();
    private String view = "home";
    private String loadedFor;
    private JSONObject data, extra;
    private String error;
    private boolean loading;

    public NextDnsPage(Activity a) { this.a = a; this.p = Ui.pal(a); }

    /** Back inside the page. False when already at the start. */
    public boolean back() {
        if (stack.isEmpty()) return false;
        view = stack.pop();
        loadedFor = null;
        refresh();
        return true;
    }

    private void go(String v) { stack.push(view); view = v; loadedFor = null; refresh(); }

    private void refresh() { ((MainActivity) a).recreateTab(); }

    private void reload() { loadedFor = null; refresh(); }

    private interface Loader { void load() throws Exception; }

    /** Loads in the background once per view; shows "Loading…" meanwhile. True when data is ready. */
    private boolean ensure(LinearLayout col, final Loader l) {
        if (view.equals(loadedFor)) {
            if (error != null) { col.addView(note(error, p.danger)); col.addView(row(Ui.button(a, "Try again", 1, new View.OnClickListener() { @Override public void onClick(View v) { reload(); } }))); return false; }
            return true;
        }
        col.addView(note("Loading…", p.sub));
        if (loading) return false;
        loading = true;
        final String forView = view;
        App.IO.execute(new Runnable() {
            @Override public void run() {
                String err = null;
                try { data = null; extra = null; l.load(); } catch (Exception e) { err = e.getMessage() == null ? e.toString() : e.getMessage(); }
                final String fe = err;
                App.MAIN.post(new Runnable() {
                    @Override public void run() {
                        loading = false;
                        if (!forView.equals(view)) { refresh(); return; }
                        error = fe; loadedFor = forView; refresh();
                    }
                });
            }
        });
        return false;
    }

    private interface Job { void run() throws Exception; }

    /** Runs a change in the background, then reloads this view. */
    private void act(final Job j, final String done) {
        App.IO.execute(new Runnable() {
            @Override public void run() {
                String err = null;
                try { j.run(); } catch (Exception e) { err = e.getMessage(); }
                final String fe = err;
                App.MAIN.post(new Runnable() {
                    @Override public void run() {
                        if (fe != null) Ui.toast(a, fe); else if (done != null) Ui.toast(a, done);
                        reload();
                    }
                });
            }
        });
    }

    private TextView note(String s, int color) {
        TextView t = Ui.text(a, s, 14, color);
        t.setPadding(Ui.dp(a, Ui.GUTTER), Ui.dp(a, 8), Ui.dp(a, Ui.GUTTER), Ui.dp(a, 8));
        return t;
    }

    private LinearLayout row(View v) {
        LinearLayout r = Ui.row(a);
        r.setPadding(Ui.dp(a, Ui.GUTTER), Ui.dp(a, 4), Ui.dp(a, Ui.GUTTER), Ui.dp(a, 4));
        r.addView(v);
        return r;
    }

    static String nice(String camel) {
        if (camel == null || camel.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < camel.length(); i++) {
            char ch = camel.charAt(i);
            if (Character.isUpperCase(ch) && i > 0) sb.append(' ').append(Character.toLowerCase(ch)); else sb.append(ch);
        }
        String s = sb.toString().replace("nrd", "newly registered domains").replace("dga", "domain generation algorithms").replace("csam", "child abuse material")
                .replace("ddns", "dynamic DNS hostnames").replace("tlds", "top-level domains").replace("ecs", "EDNS client subnet");
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static final String[][] PAGES = {
            {"security", "Security", "Threats, malware, phishing, cryptojacking"},
            {"privacy", "Privacy", "Ad and tracker block lists, native tracking"},
            {"parentalControl", "Parental control", "Apps, categories, Safe Search"},
            {"denylist", "Denylist", "Sites always blocked"},
            {"allowlist", "Allowlist", "Sites never blocked"},
            {"rewrites", "Rewrites", "Point names to your own addresses"},
            {"settings", "Settings", "Logs, retention, block page, performance"},
    };

    public void build(LinearLayout col) {
        if (!NextDns.linked(a)) { buildLogin(col); return; }
        if (view.equals("home")) buildHome(col);
        else if (view.equals("profiles")) buildProfiles(col);
        else if (view.equals("denylist") || view.equals("allowlist")) buildList(col);
        else if (view.equals("rewrites")) buildRewrites(col);
        else if (view.startsWith("array:")) buildArray(col);
        else buildSettings(col);
    }

    private String title() {
        if (view.startsWith("array:")) return nice(view.substring(view.lastIndexOf('/') + 1));
        for (String[] pg : PAGES) if (pg[0].equals(view)) return pg[1];
        if (view.startsWith("settings")) return nice(view.substring(view.lastIndexOf('/') + 1));
        return view.equals("profiles") ? "Profiles" : "NextDNS";
    }

    // ---------------------------------------------------------------- sign in

    private void buildLogin(LinearLayout col) {
        col.addView(MainActivity.pageHeader(a, "NextDNS", ""));
        col.addView(note("Link your NextDNS account to see statistics, change block lists and settings, and bring the query log into Activity. "
                + "Your API key is on my.nextdns.io → Account → API. It stays on this phone.", p.sub));
        LinearLayout c = Ui.card(a);
        final android.widget.EditText key = Ui.field(a, "API key", "");
        c.addView(key);
        LinearLayout r = Ui.row(a);
        r.setPadding(0, Ui.dp(a, 10), 0, 0);
        r.addView(Ui.button(a, "Link account", 0, new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String k = key.getText().toString().trim();
                if (k.isEmpty()) { Ui.toast(a, "Paste your API key first"); return; }
                Prefs.set(a, NextDns.KEY, k);
                act(new Job() {
                    @Override public void run() throws Exception {
                        JSONArray ps = NextDns.get(a, "profiles").optJSONArray("data");
                        if (ps != null && ps.length() > 0 && NextDns.profile(a).isEmpty()) choose(ps.getJSONObject(0));
                        Events.add(Events.FW, "NextDNS account linked", "Private DNS");
                    }
                }, "Linked");
            }
        }));
        View g = Ui.button(a, "Get the API key", 2, new View.OnClickListener() {
            @Override public void onClick(View v) { try { a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://my.nextdns.io/account"))); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); } }
        });
        r.addView(g);
        c.addView(r);
        col.addView(c);
    }

    private void choose(JSONObject prof) {
        Prefs.sp(a).edit().putString(NextDns.PROFILE, prof.optString("id")).putString(NextDns.PROFILE_NAME, prof.optString("name")).remove("nextdns_log_last").apply();
    }

    // ---------------------------------------------------------------- home: stats and menu

    private void buildHome(LinearLayout col) {
        col.addView(MainActivity.pageHeader(a, "NextDNS", ""));
        if (!ensure(col, new Loader() {
            @Override public void load() throws Exception {
                if (NextDns.profile(a).isEmpty()) {
                    JSONArray ps = NextDns.get(a, "profiles").optJSONArray("data");
                    if (ps != null && ps.length() > 0) choose(ps.getJSONObject(0));
                }
                if (NextDns.profile(a).isEmpty()) return;
                data = NextDns.get(a, NextDns.p(a) + "analytics/status?from=-30d");
                extra = new JSONObject();
                extra.put("domains", NextDns.get(a, NextDns.p(a) + "analytics/domains?status=blocked&from=-30d&limit=8"));
                try { extra.put("devices", NextDns.get(a, NextDns.p(a) + "analytics/devices?from=-30d&limit=6")); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
                try { extra.put("reasons", NextDns.get(a, NextDns.p(a) + "analytics/reasons?from=-30d&limit=6")); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
                NextDns.syncLog(a);
            }
        })) return;
        final String pid = NextDns.profile(a);
        LinearLayout pc = Ui.card(a);
        pc.addView(Ui.item(a, R.drawable.ic_settings, Prefs.str(a, NextDns.PROFILE_NAME, pid), "Profile " + pid + " · tap to switch", null,
                new View.OnClickListener() { @Override public void onClick(View v) { go("profiles"); } }));
        boolean inUse = Dns.provider(a) == Dns.NEXT && pid.equals(Prefs.str(a, Dns.NEXTDNS, ""));
        pc.addView(Ui.item(a, R.drawable.ic_link, inUse ? "Used for Private DNS" : "Use this profile for Private DNS", inUse ? "This phone's lookups go to this profile" : "Sets the provider to NextDNS with this profile",
                null, inUse ? null : new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Prefs.sp(a).edit().putInt(Dns.PROVIDER, Dns.NEXT).putString(Dns.NEXTDNS, pid).apply();
                        if (Prefs.str(a, Dns.DEVICE, "").isEmpty()) Prefs.set(a, Dns.DEVICE, android.os.Build.MODEL);
                        act(new Job() { @Override public void run() { if (org.grove.guard.fw.PrivateDns.on(a)) org.grove.guard.fw.PrivateDns.choose(a, org.grove.guard.fw.PrivateDns.HOST); } }, "Done");
                    }
                }));
        col.addView(pc);
        if (data != null) {
            long total = 0, blocked = 0, allowed = 0;
            JSONArray st = data.optJSONArray("data");
            if (st != null) for (int i = 0; i < st.length(); i++) {
                JSONObject o = st.optJSONObject(i);
                long q = o.optLong("queries");
                total += q;
                if ("blocked".equals(o.optString("status"))) blocked += q;
                if ("allowed".equals(o.optString("status"))) allowed += q;
            }
            col.addView(Ui.section(a, "Last 30 days"));
            LinearLayout sc = Ui.card(a);
            LinearLayout r = Ui.row(a);
            r.addView(stat(String.format(Locale.getDefault(), "%,d", total), "Queries"), Ui.lpW(1));
            r.addView(stat(String.format(Locale.getDefault(), "%,d", blocked), "Blocked"), Ui.lpW(1));
            r.addView(stat(total == 0 ? "0%" : String.format(Locale.getDefault(), "%.1f%%", blocked * 100.0 / total), "Blocked share"), Ui.lpW(1));
            sc.addView(r);
            col.addView(sc);
            top(col, "Most blocked", extra == null ? null : extra.optJSONObject("domains"), "domain", "queries");
            top(col, "Why they were blocked", extra == null ? null : extra.optJSONObject("reasons"), "name", "queries");
            top(col, "Devices", extra == null ? null : extra.optJSONObject("devices"), "name", "queries");
        }
        col.addView(Ui.section(a, "Profile"));
        LinearLayout mc = Ui.card(a);
        for (final String[] pg : PAGES) {
            mc.addView(Ui.item(a, 0, pg[1], pg[2], null, new View.OnClickListener() { @Override public void onClick(View v) { go(pg[0]); } }));
        }
        mc.addView(Ui.item(a, R.drawable.ic_history, "Query log", "Shown in Activity → Private DNS", null, new View.OnClickListener() {
            @Override public void onClick(View v) { ((MainActivity) a).openActivityFilter("privdns"); }
        }));
        col.addView(mc);
        LinearLayout dc = Ui.card(a);
        dc.addView(Ui.item(a, R.drawable.ic_close, "Clear the NextDNS log", "Deletes this profile's query log on NextDNS", null, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.confirm(a, "Clear the log?", "Every logged query of this profile is deleted on NextDNS.", "Clear", new Runnable() {
                    @Override public void run() { act(new Job() { @Override public void run() throws Exception { NextDns.call(a, "DELETE", NextDns.p(a) + "logs", null); } }, "Cleared"); }
                });
            }
        }));
        dc.addView(Ui.item(a, R.drawable.ic_close, "Unlink account", "Removes the API key from this phone", null, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Prefs.sp(a).edit().remove(NextDns.KEY).remove(NextDns.PROFILE).remove(NextDns.PROFILE_NAME).apply();
                stack.clear(); view = "home"; loadedFor = null; refresh();
            }
        }));
        col.addView(dc);
    }

    private View stat(String big, String small) {
        LinearLayout c = Ui.col(a);
        c.addView(Ui.title(a, big, 22));
        c.addView(Ui.text(a, small, 12, p.sub));
        return c;
    }

    private void top(LinearLayout col, String title, JSONObject o, String nameKey, String countKey) {
        JSONArray arr = o == null ? null : o.optJSONArray("data");
        if (arr == null || arr.length() == 0) return;
        col.addView(Ui.section(a, title));
        LinearLayout c = Ui.card(a);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject e = arr.optJSONObject(i);
            String n = e.optString(nameKey, e.optString("id"));
            if (n.isEmpty()) n = e.optString("id", "Unknown");
            LinearLayout it = Ui.item(a, 0, n, null, null, null);
            it.addView(Ui.text(a, String.format(Locale.getDefault(), "%,d", e.optLong(countKey)), 13, p.sub));
            c.addView(it);
        }
        col.addView(c);
    }

    // ---------------------------------------------------------------- profiles

    private void buildProfiles(LinearLayout col) {
        col.addView(MainActivity.pageHeader(a, "Profiles", ""));
        if (!ensure(col, new Loader() { @Override public void load() throws Exception { data = NextDns.get(a, "profiles"); } })) return;
        LinearLayout c = Ui.card(a);
        JSONArray ps = data.optJSONArray("data");
        final String cur = NextDns.profile(a);
        if (ps != null) for (int i = 0; i < ps.length(); i++) {
            final JSONObject pr = ps.optJSONObject(i);
            c.addView(Ui.item(a, 0, pr.optString("name"), pr.optString("id") + (pr.optString("id").equals(cur) ? " · in use" : ""), pr.optString("id").equals(cur),
                    new View.OnClickListener() { @Override public void onClick(View v) { choose(pr); back(); } }));
        }
        col.addView(c);
        LinearLayout r = Ui.row(a);
        r.setPadding(Ui.dp(a, Ui.GUTTER), Ui.dp(a, 8), Ui.dp(a, Ui.GUTTER), 0);
        r.addView(Ui.button(a, "New profile", 1, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.input(a, "New profile", null, "Name", "", new Ui.Cb<String>() {
                    @Override public void on(final String name) {
                        act(new Job() { @Override public void run() throws Exception { NextDns.call(a, "POST", "profiles", new JSONObject().put("name", name)); } }, "Created");
                    }
                });
            }
        }));
        r.addView(Ui.button(a, "Rename", 2, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.input(a, "Rename profile", null, "Name", Prefs.str(a, NextDns.PROFILE_NAME, ""), new Ui.Cb<String>() {
                    @Override public void on(final String name) {
                        act(new Job() { @Override public void run() throws Exception { NextDns.call(a, "PATCH", NextDns.p(a).substring(0, NextDns.p(a).length() - 1), new JSONObject().put("name", name)); Prefs.set(a, NextDns.PROFILE_NAME, name); } }, "Renamed");
                    }
                });
            }
        }));
        r.addView(Ui.button(a, "Delete", 3, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.confirm(a, "Delete this profile?", "It's deleted on NextDNS with its settings and log. Devices using it stop being filtered.", "Delete", new Runnable() {
                    @Override public void run() {
                        act(new Job() { @Override public void run() throws Exception { NextDns.call(a, "DELETE", NextDns.p(a).substring(0, NextDns.p(a).length() - 1), null); Prefs.sp(a).edit().remove(NextDns.PROFILE).apply(); } }, "Deleted");
                    }
                });
            }
        }));
        col.addView(r);
    }

    // ---------------------------------------------------------------- settings pages (any JSON object)

    private String apiPath() { return NextDns.p(a) + view; }

    private void buildSettings(LinearLayout col) {
        col.addView(MainActivity.pageHeader(a, title(), ""));
        if (!ensure(col, new Loader() { @Override public void load() throws Exception { data = NextDns.get(a, apiPath()).optJSONObject("data"); } })) return;
        if (data == null) { col.addView(note("Nothing here.", p.sub)); return; }
        LinearLayout c = Ui.card(a);
        LinearLayout lists = Ui.card(a);
        Iterator<String> it = data.keys();
        while (it.hasNext()) {
            final String k = it.next();
            Object v = data.opt(k);
            if (v instanceof Boolean) {
                final boolean on = (Boolean) v;
                LinearLayout row = Ui.item(a, 0, nice(k), null, on, null);
                row.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View x) {
                        act(new Job() { @Override public void run() throws Exception { NextDns.call(a, "PATCH", apiPath(), new JSONObject().put(k, !on)); } }, null);
                    }
                });
                c.addView(row);
            } else if (v instanceof JSONArray) {
                lists.addView(Ui.item(a, 0, nice(k), ((JSONArray) v).length() + " active", null, new View.OnClickListener() {
                    @Override public void onClick(View x) { go("array:" + view + "/" + k); }
                }));
            } else if (v instanceof JSONObject) {
                lists.addView(Ui.item(a, 0, nice(k), null, null, new View.OnClickListener() { @Override public void onClick(View x) { go(view + "/" + k); } }));
            } else if (v instanceof Number || v instanceof String) {
                final String cur = String.valueOf(v);
                c.addView(Ui.item(a, 0, nice(k), "retention".equals(k) ? retention(cur) : cur, null, new View.OnClickListener() {
                    @Override public void onClick(View x) { editValue(k, cur, v2(k)); }
                }));
            }
        }
        if (c.getChildCount() > 0) col.addView(c);
        if (lists.getChildCount() > 0) col.addView(lists);
    }

    private Object v2(String k) { return data.opt(k); }

    private static final long[] RET = {3600, 21600, 86400, 604800, 2592000, 7776000, 15552000, 31536000, 63072000};
    private static final String[] RET_N = {"1 hour", "6 hours", "1 day", "1 week", "1 month", "3 months", "6 months", "1 year", "2 years"};

    private static String retention(String s) {
        try { long v = Long.parseLong(s); for (int i = 0; i < RET.length; i++) if (RET[i] == v) return RET_N[i]; } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
        return s;
    }

    private void editValue(final String k, String cur, Object orig) {
        if ("retention".equals(k)) {
            int sel = -1;
            for (int i = 0; i < RET.length; i++) if (String.valueOf(RET[i]).equals(cur)) sel = i;
            Ui.choose(a, "Keep logs for", RET_N, sel, new Ui.Cb<Integer>() {
                @Override public void on(final Integer w) { act(new Job() { @Override public void run() throws Exception { NextDns.call(a, "PATCH", apiPath(), new JSONObject().put(k, RET[w])); } }, null); }
            });
            return;
        }
        if ("location".equals(k)) {
            final String[] codes = {"us", "eu", "ch"};
            Ui.choose(a, "Store logs in", new String[]{"United States", "European Union", "Switzerland"}, java.util.Arrays.asList(codes).indexOf(cur), new Ui.Cb<Integer>() {
                @Override public void on(final Integer w) { act(new Job() { @Override public void run() throws Exception { NextDns.call(a, "PATCH", apiPath(), new JSONObject().put(k, codes[w])); } }, null); }
            });
            return;
        }
        final boolean num = orig instanceof Number;
        Ui.input(a, nice(k), null, nice(k), cur, new Ui.Cb<String>() {
            @Override public void on(final String s) {
                act(new Job() { @Override public void run() throws Exception { NextDns.call(a, "PATCH", apiPath(), new JSONObject().put(k, num ? (Object) Long.parseLong(s.trim()) : s)); } }, null);
            }
        });
    }

    // ---------------------------------------------------------------- arrays: block lists, native tracking, services, categories, TLDs

    private void buildArray(LinearLayout col) {
        final String path = view.substring(6); // e.g. privacy/blocklists
        col.addView(MainActivity.pageHeader(a, title(), ""));
        if (!ensure(col, new Loader() {
            @Override public void load() throws Exception {
                data = NextDns.get(a, NextDns.p(a) + path);
                try { extra = NextDns.get(a, path); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); } // the catalog of what can be added
            }
        })) return;
        final java.util.Set<String> active = new java.util.HashSet<>();
        JSONArray cur = data.optJSONArray("data");
        LinearLayout c = Ui.card(a);
        if (cur != null) for (int i = 0; i < cur.length(); i++) {
            final JSONObject o = cur.optJSONObject(i);
            final String id = o.optString("id");
            active.add(id);
            String sub = o.has("entries") ? String.format(Locale.getDefault(), "%,d entries", o.optLong("entries")) : null;
            boolean on = !o.has("active") || o.optBoolean("active");
            LinearLayout row = Ui.item(a, 0, label(id), sub, on, null);
            final boolean hasActive = o.has("active");
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (hasActive) act(new Job() { @Override public void run() throws Exception { NextDns.call(a, "PATCH", NextDns.p(a) + path + "/" + NextDns.hexId(id), new JSONObject().put("active", !o.optBoolean("active"))); } }, null);
                    else remove(path, id);
                }
            });
            row.setOnLongClickListener(new View.OnLongClickListener() { @Override public boolean onLongClick(View v) { remove(path, id); return true; } });
            c.addView(row);
        }
        if (c.getChildCount() == 0) c.addView(Ui.text(a, "Nothing added yet.", 14, p.sub));
        col.addView(c);
        col.addView(note("Long-press to remove.", p.sub));
        JSONArray cat = extra == null ? null : extra.optJSONArray("data");
        if (cat != null && cat.length() > 0) {
            col.addView(Ui.section(a, "Add"));
            LinearLayout ac = Ui.card(a);
            for (int i = 0; i < cat.length(); i++) {
                JSONObject o = cat.optJSONObject(i);
                final String id = o.optString("id");
                if (active.contains(id)) continue;
                String d = o.optString("description", o.has("entries") ? String.format(Locale.getDefault(), "%,d entries", o.optLong("entries")) : "");
                ac.addView(Ui.item(a, 0, o.optString("name", label(id)), d.isEmpty() ? null : d, null, new View.OnClickListener() {
                    @Override public void onClick(View v) { add(path, id); }
                }));
            }
            col.addView(ac);
        } else {
            col.addView(row(Ui.button(a, "Add…", 1, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Ui.input(a, "Add", null, path.endsWith("tlds") ? "e.g. zip" : "id", "", new Ui.Cb<String>() { @Override public void on(String s) { add(path, s.trim().toLowerCase(Locale.ROOT)); } });
                }
            })));
        }
    }

    private static String label(String id) { return id.replace('-', ' ').replace('_', ' '); }

    private void add(final String path, final String id) {
        act(new Job() {
            @Override public void run() throws Exception {
                JSONObject b = new JSONObject().put("id", id);
                if (path.startsWith("parentalControl")) b.put("active", true);
                NextDns.call(a, "POST", NextDns.p(a) + path, b);
            }
        }, "Added");
    }

    private void remove(final String path, final String id) {
        Ui.confirm(a, "Remove " + label(id) + "?", null, "Remove", new Runnable() {
            @Override public void run() { act(new Job() { @Override public void run() throws Exception { NextDns.call(a, "DELETE", NextDns.p(a) + path + "/" + NextDns.hexId(id), null); } }, "Removed"); }
        });
    }

    // ---------------------------------------------------------------- allow and deny lists

    private void buildList(LinearLayout col) {
        final String path = view;
        col.addView(MainActivity.pageHeader(a, title(), ""));
        if (!ensure(col, new Loader() { @Override public void load() throws Exception { data = NextDns.get(a, NextDns.p(a) + path); } })) return;
        col.addView(row(Ui.button(a, "Add a site", 0, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.input(a, path.equals("denylist") ? "Always block" : "Never block", "Covers its subdomains too.", "example.com", "", new Ui.Cb<String>() {
                    @Override public void on(final String s) {
                        act(new Job() { @Override public void run() throws Exception { NextDns.call(a, "POST", NextDns.p(a) + path, new JSONObject().put("id", s.trim().toLowerCase(Locale.ROOT)).put("active", true)); } }, "Added");
                    }
                });
            }
        })));
        LinearLayout c = Ui.card(a);
        JSONArray arr = data.optJSONArray("data");
        if (arr != null) for (int i = 0; i < arr.length(); i++) {
            final JSONObject o = arr.optJSONObject(i);
            final String id = o.optString("id");
            LinearLayout row = Ui.item(a, 0, id, null, o.optBoolean("active", true), null);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    act(new Job() { @Override public void run() throws Exception { NextDns.call(a, "PATCH", NextDns.p(a) + path + "/" + NextDns.hexId(id), new JSONObject().put("active", !o.optBoolean("active", true))); } }, null);
                }
            });
            row.setOnLongClickListener(new View.OnLongClickListener() { @Override public boolean onLongClick(View v) { remove(path, id); return true; } });
            c.addView(row);
        }
        if (c.getChildCount() == 0) c.addView(Ui.text(a, "Empty.", 14, p.sub));
        col.addView(c);
        col.addView(note("Tap to pause, long-press to remove.", p.sub));
    }

    // ---------------------------------------------------------------- rewrites

    private void buildRewrites(LinearLayout col) {
        col.addView(MainActivity.pageHeader(a, "Rewrites", ""));
        if (!ensure(col, new Loader() { @Override public void load() throws Exception { data = NextDns.get(a, NextDns.p(a) + "rewrites"); } })) return;
        col.addView(row(Ui.button(a, "Add rewrite", 0, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.input(a, "Rewrite", "Domain, then = and the address or host name. Example: nas.home = 192.168.1.10", "nas.home = 192.168.1.10", "", new Ui.Cb<String>() {
                    @Override public void on(String s) {
                        final String[] kv = s.split("=", 2);
                        if (kv.length < 2) { Ui.toast(a, "Write it as name = address"); return; }
                        act(new Job() { @Override public void run() throws Exception { NextDns.call(a, "POST", NextDns.p(a) + "rewrites", new JSONObject().put("name", kv[0].trim()).put("content", kv[1].trim())); } }, "Added");
                    }
                });
            }
        })));
        LinearLayout c = Ui.card(a);
        JSONArray arr = data.optJSONArray("data");
        if (arr != null) for (int i = 0; i < arr.length(); i++) {
            final JSONObject o = arr.optJSONObject(i);
            c.addView(Ui.item(a, 0, o.optString("name"), "→ " + o.optString("content"), null, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Ui.confirm(a, "Remove this rewrite?", o.optString("name") + " → " + o.optString("content"), "Remove", new Runnable() {
                        @Override public void run() { act(new Job() { @Override public void run() throws Exception { NextDns.call(a, "DELETE", NextDns.p(a) + "rewrites/" + o.optString("id"), null); } }, "Removed"); }
                    });
                }
            }));
        }
        if (c.getChildCount() == 0) c.addView(Ui.text(a, "No rewrites.", 14, p.sub));
        col.addView(c);
    }
}
