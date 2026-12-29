/*
 * Bastion — malware scanner, link guard and network filter for Android.
 * Copyright (C) 2026 Bastion contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.ui;

import android.app.Activity;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;
import android.view.View;
import android.widget.LinearLayout;

import org.grove.guard.MainActivity;
import org.grove.guard.Prefs;
import org.grove.guard.fw.Locked;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Apps tab: open, uninstall, or go to Android's page for an app. */
public class AppsPage extends AppListPage {
    private static final String[] FILTERS = {"installed", "system", "disabled"};
    private static final String[] FILTER_LABELS = {"My apps", "System apps", "Disabled"};

    public AppsPage(Activity a) { super(a); reload(); }

    private String filterId() { return Prefs.str(a, "apps_filter", "installed"); }

    @Override protected String title() { return "Apps"; }

    @Override protected String subtitle() { return "Open, uninstall or look into any app"; }

    @Override protected List<Row> load() {
        PackageManager pm = a.getPackageManager();
        List<Row> rows = new ArrayList<>();
        for (PackageInfo pi : pm.getInstalledPackages(PackageManager.MATCH_DISABLED_COMPONENTS)) {
            ApplicationInfo ai = pi.applicationInfo;
            if (ai == null) continue;
            Row r = new Row();
            r.pkg = pi.packageName;
            r.label = String.valueOf(pm.getApplicationLabel(ai));
            r.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
            r.disabled = !ai.enabled;
            rows.add(r);
        }
        Collections.sort(rows, new Comparator<Row>() { @Override public int compare(Row x, Row y) { return x.label.compareToIgnoreCase(y.label); } });
        return rows;
    }

    @Override protected void buildTop(LinearLayout head) {
        LinearLayout c = Ui.card(a);
        LinearLayout chips = new MainActivity.FlowLayout(a);
        String cur = filterId();
        for (int i = 0; i < FILTERS.length; i++) {
            final String id = FILTERS[i];
            int n = 0;
            for (Row r : all) if (matches(r, id)) n++;
            chips.addView(Ui.chip(a, FILTER_LABELS[i] + (loading ? "" : " · " + n), id.equals(cur), new View.OnClickListener() {
                @Override public void onClick(View v) { Prefs.set(a, "apps_filter", id); refreshHeader(); }
            }));
        }
        c.addView(chips);
        head.addView(c);
    }

    private static boolean matches(Row r, String f) {
        switch (f) {
            case "system": return r.system;
            case "disabled": return r.disabled;
            default: return !r.system;
        }
    }

    @Override protected boolean include(Row r) { return matches(r, filterId()); }

    @Override protected String rowSub(Row r) {
        String k = Locked.kind(a, r.pkg);
        String x = k != null ? k + ", no internet" : r.disabled ? "Disabled" : r.system ? "System" : "";
        return x.isEmpty() ? r.pkg : x + " \u00b7 " + r.pkg;
    }

    @Override protected int rowSubColor(Row r) { return r.disabled ? p.warn : p.sub; }

    @Override protected Boolean rowSwitch(Row r) { return null; }

    @Override protected String listHint() { return shownCount() + (shownCount() == 1 ? " app" : " apps") + " · tap one for options"; }

    @Override protected void onRowClick(final Row r) {
        final Intent open = a.getPackageManager().getLaunchIntentForPackage(r.pkg);
        final boolean me = r.pkg.equals(a.getPackageName());
        final List<String> labels = new ArrayList<>();
        final List<Intent> to = new ArrayList<>();
        if (open != null && !me) { labels.add("Open"); to.add(open); }
        if (!r.system && !me) { labels.add("Uninstall"); to.add(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + r.pkg))); }
        labels.add("App info: disable, force stop, permissions"); to.add(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + r.pkg)));
        Ui.dialog(a).setTitle(r.label).setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface d, int w) {
                try { a.startActivity(to.get(w)); }
                catch (android.content.ActivityNotFoundException e) { org.grove.guard.Io.fail(e); Ui.toast(a, "Android has no screen for this"); }
            }
        }).setNegativeButton(android.R.string.cancel, null).show();
    }
}
