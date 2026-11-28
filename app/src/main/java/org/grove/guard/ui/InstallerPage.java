/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.ui;

import android.content.Intent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.grove.guard.MainActivity;
import org.grove.guard.Prefs;
import org.grove.guard.R;
import org.grove.guard.fw.Shell;

/** App installer (what InstallerX does): install from a file, default install options, uninstalling. */
public final class InstallerPage {
    private InstallerPage() { }

    public static final int PICK = 61;

    private static void sw(final MainActivity a, LinearLayout c, final String key, boolean def, String title, String sub) {
        final boolean on = Prefs.on(a, key, def);
        LinearLayout it = Ui.item(a, 0, title, sub, on, null);
        it.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Prefs.set(a, key, !on); a.recreateTab(); } });
        c.addView(it);
    }

    public static void build(final MainActivity a, LinearLayout col) {
        Ui.Pal p = Ui.pal(a);
        col.addView(MainActivity.pageHeader(a, "App installer", ""));
        TextView intro = Ui.text(a, "Every app you open with Groveguard is checked for malware first. APK, APKS, XAPK (with game data) and APKM files work, one or several at once.", 13, p.sub);
        intro.setPadding(Ui.dp(a, 20), 0, Ui.dp(a, 20), Ui.dp(a, 8));
        col.addView(intro);
        LinearLayout c = Ui.card(a);
        c.addView(Ui.item(a, R.drawable.ic_apps, "Install from a file", "Pick an APK or app bundle", null, new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                try { a.startActivityForResult(i, PICK); } catch (Exception e) { Ui.toast(a, "No file picker on this phone"); }
            }
        }));
        c.addView(Ui.item(a, R.drawable.ic_close, "Uninstall apps", "Keep data, all users, or archive (Android 15)", null, new View.OnClickListener() {
            @Override public void onClick(View v) { a.openTab(2); }
        }));
        col.addView(c);

        col.addView(Ui.section(a, "How to install"));
        LinearLayout m = Ui.card(a);
        String be = Shell.backend(a);
        final boolean sys = Prefs.on(a, "inst_system", false);
        LinearLayout i1 = Ui.item(a, 0, "Directly with Shizuku or root", be == null ? "Not available now — start Shizuku" : "No pop-ups, works with Lockdown on, all options", !sys, null);
        i1.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Prefs.set(a, "inst_system", false); a.recreateTab(); } });
        m.addView(i1);
        LinearLayout i2 = Ui.item(a, 0, "Android's installer", "Android asks you to confirm each app", sys, null);
        i2.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Prefs.set(a, "inst_system", true); a.recreateTab(); } });
        m.addView(i2);
        col.addView(m);

        col.addView(Ui.section(a, "Default options"));
        TextView n = Ui.text(a, "You can still change these for each app before installing. Most need Shizuku.", 13, p.sub);
        n.setPadding(Ui.dp(a, 20), 0, Ui.dp(a, 20), Ui.dp(a, 6));
        col.addView(n);
        LinearLayout o = Ui.card(a);
        sw(a, o, "inst_downgrade", false, "Allow older version", "Install even if it's older than the one you have");
        sw(a, o, "inst_grant", false, "Grant all permissions", "Give apps every permission they ask for");
        sw(a, o, "inst_allusers", false, "All users", "Install for every user and work profile");
        sw(a, o, "inst_lowsdk", true, "Allow old apps", "Apps made for very old Android versions (Android 14 blocks them)");
        sw(a, o, "inst_test", true, "Allow test builds", "Apps marked as test-only");
        sw(a, o, "inst_dontkill", false, "Don't close the app", "Update apps without stopping them, when possible");
        sw(a, o, "inst_play", false, "Show as from Play Store", "Some apps only work when installed by Google Play");
        sw(a, o, "inst_dexopt", false, "Optimise after installing", "Compile apps fully so they start faster");
        sw(a, o, "inst_delete", false, "Delete the file after installing", "Frees space in Downloads");
        sw(a, o, "inst_close", false, "Close when done", "Don't show the finished screen");
        col.addView(o);
    }
}
