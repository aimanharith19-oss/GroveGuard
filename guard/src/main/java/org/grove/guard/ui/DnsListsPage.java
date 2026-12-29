/*
 * Bastion — malware scanner, link guard and network filter for Android.
 * Copyright (C) 2026 Bastion contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.ui;

import android.app.Activity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.grove.guard.App;
import org.grove.guard.Events;
import org.grove.guard.MainActivity;
import org.grove.guard.Prefs;
import org.grove.guard.R;
import org.grove.guard.fw.DnsLists;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** DNS block lists: the ones you added (pause, update, remove), then every list Bastion knows, to add. */
public class DnsListsPage {
    private final Activity a;
    private final Ui.Pal p;
    private final Set<String> busy = new HashSet<>();
    private String open = "Recommended"; // which catalog group is expanded
    private boolean updating;

    public DnsListsPage(Activity a) { this.a = a; this.p = Ui.pal(a); }

    private void refresh() { ((MainActivity) a).recreateTab(); }

    private TextView note(String s) {
        TextView t = Ui.text(a, s, 13, p.sub);
        t.setPadding(Ui.dp(a, Ui.GUTTER), Ui.dp(a, 2), Ui.dp(a, Ui.GUTTER), Ui.dp(a, 6));
        return t;
    }

    public void build(LinearLayout col) {
        col.addView(MainActivity.pageHeader(a, "DNS block lists", ""));
        col.addView(note("Lists the DNS filter uses for every app. Nothing here is used until you add it. Bigger lists block more but may break a site now and then — allow it from Activity."));

        // added
        Set<String> added = DnsLists.added(a);
        col.addView(Ui.section(a, "Added to Bastion" + (added.isEmpty() ? "" : " · " + String.format(Locale.getDefault(), "%,d sites", sum(added)))));
        LinearLayout ac = Ui.card(a);
        for (final String id : added) {
            final DnsLists.L l = DnsLists.find(a, id);
            if (l == null) continue;
            final boolean paused = DnsLists.paused(a, id);
            int n = DnsLists.size(a, id);
            String sub = busy.contains(id) ? "Downloading…" : n < 0 ? "Not downloaded — tap Update" : String.format(Locale.getDefault(), "%,d sites · updated %s", n, Events.ago(a, DnsLists.updated(a, id)));
            if (paused) sub = "Paused · " + sub;
            LinearLayout it = Ui.item(a, 0, l.name, sub, !paused, null);
            it.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { DnsLists.setPaused(a, id, !paused); refresh(); } });
            it.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) {
                    Ui.confirm(a, "Remove " + l.name + "?", "It's deleted from the phone. You can add it again any time.", "Remove", new Runnable() {
                        @Override public void run() { DnsLists.remove(a, id); refresh(); }
                    });
                    return true;
                }
            });
            ac.addView(it);
        }
        if (ac.getChildCount() == 0) ac.addView(Ui.text(a, "None yet. Add lists below — “Recommended” is a good start.", 14, p.sub));
        LinearLayout br = Ui.row(a);
        br.setPadding(0, Ui.dp(a, 8), 0, 0);
        if (!added.isEmpty()) br.addView(Ui.button(a, updating ? "Updating…" : "Update now", 1, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (updating) return;
                updating = true; refresh();
                App.IO.execute(new Runnable() {
                    @Override public void run() {
                        final List<String> errs = DnsLists.updateAll(a, true);
                        App.MAIN.post(new Runnable() { @Override public void run() { updating = false; Ui.toast(a, errs.isEmpty() ? "Lists updated" : errs.get(0)); refresh(); } });
                    }
                });
            }
        }));
        br.addView(Ui.button(a, "Add by address", 2, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.input(a, "Add a list", "Any hosts file, domain list or AdBlock-style list on the internet.", "https://…", "", new Ui.Cb<String>() {
                    @Override public void on(String s) {
                        if (!s.startsWith("http")) { Ui.toast(a, "Enter a web address"); return; }
                        Ui.toast(a, "Downloading…");
                        DnsLists.addCustom(a, s.trim(), new DnsLists.Done() { @Override public void done(String err) { Ui.toast(a, err == null ? "Added" : err); refresh(); } });
                    }
                });
            }
        }));
        ac.addView(br);
        col.addView(ac);
        col.addView(note("Tap to pause, long-press to remove. Lists update by themselves every day."));

        LinearLayout wc = Ui.card(a);
        final boolean web = Prefs.on(a, DnsLists.WEB, true);
        LinearLayout wi = Ui.item(a, 0, "Also use the web filter's lists", "uBlock filters, EasyList, EasyPrivacy… (Web protection → filter lists)", web, null);
        wi.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Prefs.set(a, DnsLists.WEB, !web); refresh(); } });
        wc.addView(wi);
        col.addView(wc);

        // catalog
        col.addView(Ui.section(a, "All lists"));
        for (final String g : DnsLists.GROUPS) {
            boolean expanded = g.equals(open);
            LinearLayout gc = Ui.card(a);
            int inGroup = 0, addedInGroup = 0;
            for (DnsLists.L l : DnsLists.CATALOG) if (l.group.equals(g)) { inGroup++; if (added.contains(l.id)) addedInGroup++; }
            LinearLayout head = Ui.item(a, 0, g, inGroup + " lists" + (addedInGroup > 0 ? " · " + addedInGroup + " added" : ""), null, new View.OnClickListener() {
                @Override public void onClick(View v) { open = g.equals(open) ? null : g; refresh(); }
            });
            gc.addView(head);
            if (expanded) for (final DnsLists.L l : DnsLists.CATALOG) {
                if (!l.group.equals(g)) continue;
                final boolean has = added.contains(l.id);
                LinearLayout it = Ui.item(a, has ? R.drawable.ic_check : 0, l.name, l.desc + "  ·  " + l.size + " sites", null, null);
                TextView btn = Ui.button(a, busy.contains(l.id) ? "Adding…" : has ? "Added" : "Add", has ? 2 : 1, null);
                btn.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (has || busy.contains(l.id)) return;
                        busy.add(l.id); refresh();
                        DnsLists.add(a, l, new DnsLists.Done() {
                            @Override public void done(String err) { busy.remove(l.id); if (err != null) Ui.toast(a, err); refresh(); }
                        });
                    }
                });
                it.addView(btn);
                gc.addView(it);
            }
            col.addView(gc);
        }
        col.addView(note("Lists by HaGeZi, OISD, 1Hosts, AdGuard, StevenBlack, AdAway, Peter Lowe, Dan Pollock, Developer Dan, The Block List Project, abuse.ch URLhaus, Phishing Army, DandelionSprout, Perflyst, Frogeye and WindowsSpyBlocker — downloaded straight from their authors."));
    }

    private int sum(Set<String> ids) { int t = 0; for (String id : ids) { int n = DnsLists.size(a, id); if (n > 0 && !DnsLists.paused(a, id)) t += n; } return t; }
}
