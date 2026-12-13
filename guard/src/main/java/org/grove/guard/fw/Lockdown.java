/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.fw;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.provider.Settings;

import org.grove.guard.App;
import org.grove.guard.Events;
import org.grove.guard.Prefs;
import org.grove.guard.R;
import org.grove.guard.scan.Checkup;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Lockdown: closes the doors phone scams use, through Shizuku (Android's own permission switches, the same ones in
 * Settings, flipped for many apps at once). Each switch is remembered and re-applied to apps installed later.
 *
 *  - installs: only app stores and Groveguard may install apps (APKs sent over chat apps and browsers are the usual way in);
 *    "allow for 10 minutes" lifts it for a Grove update and it locks again by itself;
 *  - screen: apps not from a store lose accessibility (screen reading/control);
 *  - sms: apps not from a store can't read or receive SMS;
 *  - overlay: apps not from a store can't draw over other apps (fake login screens).
 */
public final class Lockdown {
    private Lockdown() { }

    public static final String INSTALLS = "ld_installs", SCREEN = "ld_screen", SMS = "ld_sms", OVERLAY = "ld_overlay";
    public static final String[] ALL = {INSTALLS, SCREEN, SMS, OVERLAY};
    private static final String UNTIL = "ld_installs_allow_until";

    public interface Done { void done(String error); }

    public static boolean on(Context c, String key) { return Prefs.on(c, key, false); }

    public static int count(Context c) { int n = 0; for (String k : ALL) if (on(c, k)) n++; return n; }

    public static boolean installsPaused(Context c) { return Prefs.sp(c).getLong(UNTIL, 0) > System.currentTimeMillis(); }

    /** Turns one switch on or off and applies it now. */
    public static void set(final Context ctx, final String key, final boolean v, final Done done) {
        final Context c = ctx.getApplicationContext();
        App.IO.execute(new Runnable() {
            @Override public void run() {
                String err = apply(c, key, v);
                if (err == null) {
                    Prefs.set(c, key, v);
                    Events.add(Events.FW, (v ? "Lockdown on: " : "Lockdown off: ") + name(key), v ? "Groveguard re-applies it to new apps" : "Back to how Android had it");
                } else Events.add(Events.ERROR, "Couldn't change Lockdown: " + name(key), err);
                if (done != null) {
                    final String e = err;
                    App.MAIN.post(new Runnable() { @Override public void run() { done.done(e); } });
                }
            }
        });
    }

    public static String name(String key) {
        switch (key) {
            case INSTALLS: return "block APKs from chats and browsers";
            case SCREEN: return "screen control for unknown apps";
            case SMS: return "SMS codes";
            default: return "pop-ups over other apps";
        }
    }

    /** Re-applies every switch that's on (after a restart, an update, or a new app). Blocking. */
    public static void reapplyAll(Context c) {
        for (String k : ALL) if (on(c, k)) {
            if (INSTALLS.equals(k) && installsPaused(c)) continue;
            apply(c, k, true);
        }
    }

    /** A new app was installed: lock it down too. */
    public static void onNewApp(final Context ctx, String pkg) {
        if (count(ctx) == 0) return;
        final Context c = ctx.getApplicationContext();
        App.IO.execute(new Runnable() { @Override public void run() { reapplyAll(c); } });
    }

    private static boolean storeOrOwn(Context c, String pkg) {
        if (pkg.equals(c.getPackageName()) || pkg.startsWith("moe.shizuku.") || pkg.toLowerCase(java.util.Locale.ROOT).contains("grove")) return true;
        String inst = Checkup.installerOf(c, pkg);
        Checkup.Risk r = Checkup.risk(c, pkg);
        return r == null || r.fromStore || (inst != null && inst.equals("com.android.vending"));
    }

    /** The non-system apps a switch applies to (for installs: every app that asks to install apps, apart from stores and us). */
    private static List<String> targets(Context c, String key) {
        List<String> out = new ArrayList<>();
        PackageManager pm = c.getPackageManager();
        String need = INSTALLS.equals(key) ? Manifest.permission.REQUEST_INSTALL_PACKAGES : SMS.equals(key) ? Manifest.permission.READ_SMS
                : OVERLAY.equals(key) ? Manifest.permission.SYSTEM_ALERT_WINDOW : null;
        for (PackageInfo pi : pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)) {
            ApplicationInfo ai = pi.applicationInfo;
            if (ai == null || pi.packageName.equals(c.getPackageName())) continue;
            boolean system = (ai.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
            if (need != null && (pi.requestedPermissions == null || !Arrays.asList(pi.requestedPermissions).contains(need))) continue;
            if (INSTALLS.equals(key)) {
                // stores keep installing; system apps too, except the usual chat/browser/file apps that ship preinstalled
                if (isStore(pi.packageName) || pi.packageName.equals(c.getPackageName())) continue;
                if (system && !CHATTY.contains(pi.packageName)) continue;
            } else {
                if (system || storeOrOwn(c, pi.packageName)) continue;
            }
            out.add(pi.packageName);
        }
        return out;
    }

    private static final List<String> CHATTY = Arrays.asList("com.android.chrome", "com.google.android.apps.messaging", "com.google.android.gm",
            "com.google.android.apps.nbu.files", "com.android.documentsui", "com.mi.android.globalFileexplorer", "cn.nubia.myfile",
            "com.android.fileexplorer", "com.sec.android.app.myfiles", "com.zte.filemanager");

    private static boolean isStore(String p) {
        return Arrays.asList("com.android.vending", "com.sec.android.app.samsungapps", "com.huawei.appmarket", "com.xiaomi.market", "cn.nubia.neostore",
                "com.zte.appstore", "org.fdroid.fdroid", "com.aurora.store", "com.looker.droidify", "com.machiav3lli.fdroid", "dev.imranr.obtainium",
                "com.google.android.packageinstaller", "com.android.packageinstaller", "moe.shizuku.privileged.api").contains(p);
    }

    /** Applies one switch. Null when done, else what went wrong. Blocking. */
    static String apply(Context c, String key, boolean v) {
        if (Shell.run(c, "true") == null) return "Lockdown needs Shizuku (or root). Start Shizuku and try again.";
        StringBuilder sh = new StringBuilder();
        if (SCREEN.equals(key)) {
            if (!v) return null; // turning off only stops removing it; Android keeps your own choices
            String cur = Settings.Secure.getString(c.getContentResolver(), "enabled_accessibility_services");
            if (cur == null || cur.isEmpty()) return null;
            List<String> keep = new ArrayList<>();
            List<String> removed = new ArrayList<>();
            for (String part : cur.split(":")) {
                int s = part.indexOf('/');
                String p = s > 0 ? part.substring(0, s) : part;
                boolean system = false;
                try { system = (c.getPackageManager().getApplicationInfo(p, 0).flags & ApplicationInfo.FLAG_SYSTEM) != 0; } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
                if (system || storeOrOwn(c, p)) keep.add(part); else removed.add(p);
            }
            if (removed.isEmpty()) return null;
            sh.append("settings put secure enabled_accessibility_services ").append(Shell.q(android.text.TextUtils.join(":", keep))).append('\n');
            Shell.Result r = Shell.run(c, sh.toString());
            if (r == null) return "Shizuku stopped";
            for (String p : removed) Events.add(Events.FW, "Screen control removed: " + Checkup.appName(c, p), "Not from an app store");
            return null;
        }
        String op = INSTALLS.equals(key) ? "REQUEST_INSTALL_PACKAGES" : SMS.equals(key) ? "READ_SMS" : "SYSTEM_ALERT_WINDOW";
        String mode = v ? (INSTALLS.equals(key) ? "deny" : "ignore") : "default";
        for (String p : targets(c, key)) {
            if (!Firewall.validPkg(p)) continue;
            sh.append("appops set ").append(p).append(' ').append(op).append(' ').append(mode).append('\n');
            if (SMS.equals(key)) sh.append("appops set ").append(p).append(" RECEIVE_SMS ").append(mode).append('\n');
        }
        if (sh.length() == 0) return null;
        Shell.Result r = Shell.run(c, sh.toString());
        return r == null ? "Shizuku stopped" : null;
    }

    // ---------------------------------------------------------------- "allow installs for 10 minutes"

    public static void allowInstallsFor10Min(final Context ctx) {
        final Context c = ctx.getApplicationContext();
        Prefs.sp(c).edit().putLong(UNTIL, System.currentTimeMillis() + 10 * 60 * 1000L).apply();
        App.IO.execute(new Runnable() { @Override public void run() { apply(c, INSTALLS, false); } });
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent pi = PendingIntent.getBroadcast(c, 77, new Intent(c, Relock.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        am.set(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 10 * 60 * 1000L, pi);
        Notification n = new Notification.Builder(c, App.CH_ALERTS)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("App installs allowed for 10 minutes")
                .setContentText("Lockdown blocks them again by itself")
                .setOngoing(true)
                .setTimeoutAfter(10 * 60 * 1000L)
                .build();
        c.getSystemService(NotificationManager.class).notify(0x7701, n);
        Events.add(Events.FW, "App installs allowed for 10 minutes", "Locks again by itself");
    }

    /** Ends the 10-minute window. */
    public static class Relock extends BroadcastReceiver {
        @Override public void onReceive(final Context ctx, Intent i) {
            final Context c = ctx.getApplicationContext();
            Prefs.sp(c).edit().remove(UNTIL).apply();
            c.getSystemService(NotificationManager.class).cancel(0x7701);
            if (!on(c, INSTALLS)) return;
            final PendingResult pr = goAsync();
            App.IO.execute(new Runnable() {
                @Override public void run() {
                    String err = apply(c, INSTALLS, true);
                    Events.add(err == null ? Events.FW : Events.ERROR, err == null ? "App installs blocked again" : "Couldn't block app installs again", err == null ? "Lockdown" : err);
                    pr.finish();
                }
            });
        }
    }
}
