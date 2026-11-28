/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.grove.guard.fw.Shell;
import org.grove.guard.ui.Ui;

/**
 * Groveguard's uninstaller (what InstallerX does): handles "uninstall" from the launcher, Settings and other apps.
 * Keep the app's data, remove it for all users, or archive it (Android 15: keeps data, frees the app's space,
 * reinstalls from the store on tap). With Shizuku/root it's direct; otherwise Android asks to confirm.
 */
public class UninstallActivity extends Activity {
    private Ui.Pal p;
    private LinearLayout col;
    private String pkg;
    private boolean keepData, allUsers = true;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.apply(this);
        p = Ui.pal(this);
        ScrollView sv = new ScrollView(this);
        sv.setBackground(Ui.tintBackground(this, 0.38f));
        sv.setFillViewport(true);
        col = Ui.col(this);
        col.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 24));
        sv.addView(col);
        sv.setFilterTouchesWhenObscured(true);
        setContentView(sv);
        Uri u = getIntent().getData();
        pkg = u == null ? getIntent().getStringExtra("pkg") : u.getSchemeSpecificPart();
        if (pkg == null || pkg.isEmpty()) { finish(); return; }
        show();
    }

    private LinearLayout card() {
        LinearLayout c = Ui.col(this);
        c.setBackground(Ui.layer(this, Ui.LAYER));
        c.setPadding(Ui.dp(this, 20), Ui.dp(this, 20), Ui.dp(this, 20), Ui.dp(this, 20));
        c.setLayoutParams(Ui.margins(this, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 16, 8, 16, 8));
        return c;
    }

    private View full(View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 8);
        v.setLayoutParams(lp);
        return v;
    }

    private String label() {
        try { return getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0)).toString(); } catch (Exception e) { return pkg; }
    }

    private void show() {
        col.removeAllViews();
        PackageInfo pi;
        try { pi = getPackageManager().getPackageInfo(pkg, 0); } catch (PackageManager.NameNotFoundException e) { message("Not installed", pkg + " isn't on this phone."); return; }
        TextView cap = Ui.text(this, "Groveguard uninstaller", 12, p.sub);
        cap.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), 0, 0);
        col.addView(cap);
        LinearLayout head = card();
        LinearLayout row = Ui.row(this);
        ImageView icon = new ImageView(this);
        try { icon.setImageDrawable(pi.applicationInfo.loadIcon(getPackageManager())); } catch (Exception ignored) { }
        row.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 56), Ui.dp(this, 56)));
        LinearLayout tt = Ui.col(this);
        tt.setPadding(Ui.dp(this, 14), 0, 0, 0);
        TextView name = Ui.text(this, label(), 20, p.text);
        name.setTypeface(Ui.semibold());
        tt.addView(name);
        tt.addView(Ui.text(this, (pi.versionName == null ? "" : pi.versionName + " · ") + pkg, 12, p.sub));
        boolean system = (pi.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        if (system) tt.addView(Ui.text(this, "Came with the phone: removing it only removes updates or hides it for you", 12, p.warn));
        row.addView(tt, Ui.lpW(1));
        head.addView(row);
        col.addView(head);

        final boolean sh = Shell.backend(this) != null;
        LinearLayout o = card();
        o.addView(Ui.title(this, "Uninstall " + label() + "?", 18));
        LinearLayout k = Ui.item(this, 0, "Keep its data", "Settings and files stay; reinstalling brings them back", keepData, null);
        k.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { keepData = !keepData; Ui.switchOf(v).setChecked(keepData); } });
        if (sh) o.addView(k);
        if (sh) {
            LinearLayout au = Ui.item(this, 0, "All users", "Also remove it from work profile and other users", allUsers, null);
            au.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { allUsers = !allUsers; Ui.switchOf(v).setChecked(allUsers); } });
            o.addView(au);
        }
        col.addView(o);

        LinearLayout bc = card();
        TextView un = Ui.bigButton(this, R.drawable.ic_close, "Uninstall", 0, new View.OnClickListener() { @Override public void onClick(View x) { go(false); } });
        bc.addView(full(un));
        if (Build.VERSION.SDK_INT >= 35 && !system) {
            bc.addView(full(Ui.button(this, "Archive instead", 1, new View.OnClickListener() { @Override public void onClick(View x) { go(true); } })));
            TextView an = Ui.text(this, "Archiving removes the app but keeps its data and icon. Tap the icon to get it back from the store.", 12, p.sub);
            an.setPadding(0, Ui.dp(this, 6), 0, 0);
            bc.addView(an);
        }
        bc.addView(full(Ui.button(this, "Cancel", 2, new View.OnClickListener() { @Override public void onClick(View x) { finish(); } })));
        col.addView(bc);
        Ui.feather(col);
    }

    private void message(String title, String text) {
        col.removeAllViews();
        LinearLayout c = card();
        c.addView(Ui.title(this, title, 20));
        TextView t = Ui.text(this, text, 14, p.sub);
        t.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 14));
        c.addView(t);
        c.addView(Ui.button(this, "Close", 1, new View.OnClickListener() { @Override public void onClick(View v) { finish(); } }));
        col.addView(c);
    }

    private void go(final boolean archive) {
        col.removeAllViews();
        LinearLayout c = card();
        c.addView(Ui.title(this, archive ? "Archiving…" : "Uninstalling…", 18));
        col.addView(c);
        final String name = label();
        App.IO.execute(new Runnable() {
            @Override public void run() {
                String err;
                if (Shell.backend(UninstallActivity.this) != null) {
                    String cmd = archive ? "pm archive " + Shell.q(pkg) : "pm uninstall " + (keepData ? "-k " : "") + (allUsers ? "" : "--user current ") + Shell.q(pkg);
                    Shell.Result r = Shell.run(UninstallActivity.this, cmd + "\n");
                    err = r == null ? "Shizuku stopped" : r.out.contains("Success") ? null : r.out.trim().isEmpty() ? "Android didn't say why" : r.out.trim();
                } else {
                    err = viaSystem(archive, name);
                    if (err == null) return; // Android asks to confirm; Result reports back
                }
                finishWith(err, archive, name);
            }
        });
    }

    private String viaSystem(boolean archive, String name) {
        try {
            PackageInstaller pi = getPackageManager().getPackageInstaller();
            Intent cb = new Intent(this, Result.class).putExtra("label", name).putExtra("archive", archive);
            int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            PendingIntent pend = PendingIntent.getBroadcast(this, pkg.hashCode(), cb, fl);
            if (archive && Build.VERSION.SDK_INT >= 35) PackageInstaller.class.getMethod("requestArchive", String.class, android.content.IntentSender.class).invoke(pi, pkg, pend.getIntentSender());
            else pi.uninstall(pkg, pend.getIntentSender());
            live = this;
            return null;
        } catch (Exception e) {
            if (systemDelete()) return null;
            return e.getMessage();
        }
    }

    /** Hands it to Android's own uninstall screen (not back to us). */
    private boolean systemDelete() {
        Intent i = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg));
        for (android.content.pm.ResolveInfo ri : getPackageManager().queryIntentActivities(i, 0)) {
            if (ri.activityInfo.packageName.equals(getPackageName())) continue;
            try { startActivity(i.setClassName(ri.activityInfo.packageName, ri.activityInfo.name)); finish(); return true; } catch (Exception ignored) { }
        }
        return false;
    }

    private static UninstallActivity live;

    void finishWith(final String err, final boolean archive, final String name) {
        Events.add(err == null ? Events.FW : Events.ERROR, err == null ? (archive ? "Archived: " : "Uninstalled: ") + name : "Couldn't remove " + name, err == null ? (keepData ? "Data kept" : "Groveguard uninstaller") : err);
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (err == null) { Ui.toast(UninstallActivity.this, (archive ? "Archived " : "Uninstalled ") + name); finish(); }
                else message("Couldn't remove it", err);
            }
        });
    }

    public static class Result extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) { confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); try { c.startActivity(confirm); } catch (Exception ignored) { } }
                return;
            }
            String msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            String err = st == PackageInstaller.STATUS_SUCCESS ? null : (msg == null || msg.isEmpty() ? "Cancelled" : msg);
            boolean archive = i.getBooleanExtra("archive", false);
            UninstallActivity a = live;
            if (a != null && !a.isFinishing()) a.finishWith(err, archive, i.getStringExtra("label"));
            else Events.add(err == null ? Events.FW : Events.ERROR, err == null ? (archive ? "Archived: " : "Uninstalled: ") + i.getStringExtra("label") : "Couldn't remove " + i.getStringExtra("label"), err == null ? "Groveguard uninstaller" : err);
        }
    }
}
