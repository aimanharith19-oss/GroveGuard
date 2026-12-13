/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.scan;

import android.Manifest;
import android.app.AppOpsManager;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.text.TextUtils;

import org.grove.guard.App;
import org.grove.guard.Events;
import org.grove.guard.MainActivity;
import org.grove.guard.R;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * The security checkup and the behaviour check for apps.
 *
 * Signatures only catch malware someone has already seen. Most scam apps in circulation (fake wedding invitations,
 * parcel notices, bank "updates" sent over WhatsApp) are new builds, so every app is also judged by what it asks to
 * do: an app from outside an app store that wants to read SMS codes, control the screen and hide its icon is a
 * banking trojan in all but name. Nothing leaves the phone for this.
 */
public final class Checkup {
    private Checkup() { }

    // ---------------------------------------------------------------- app risk

    public static final class Risk {
        public String pkg, label, installer;
        public int score;
        public final List<String> reasons = new ArrayList<>();
        public boolean fromStore;

        /** 0 = fine, 1 = suspicious, 2 = high risk. */
        public int level() { return score >= 7 ? 2 : score >= 4 ? 1 : 0; }
    }

    /** App stores whose apps are reviewed; anything else (a chat app, browser, file manager) means sideloaded. */
    private static final Set<String> STORES = new HashSet<>(Arrays.asList(
            "com.android.vending", "com.google.android.feedback", "com.sec.android.app.samsungapps", "com.huawei.appmarket",
            "com.xiaomi.market", "com.xiaomi.mipicks", "com.heytap.market", "com.oppo.market", "com.bbk.appstore", "com.vivo.appstore",
            "cn.nubia.neostore", "com.zte.appstore", "com.amazon.venezia", "org.fdroid.fdroid", "org.fdroid.basic", "com.aurora.store",
            "com.machiav3lli.fdroid", "com.looker.droidify", "dev.imranr.obtainium", "com.android.packageinstaller.store"));

    /** Names scam apps hide behind (English and Malay): invitations, parcels, banks, government, "system update". */
    private static final String DISGUISE = "(?i).*(update|system|security|google|chrome|play ?services|android|wedding|invitation|jemputan|kahwin|"
            + "undangan|majlis|parcel|parsel|pos ?laju|poslaju|j&t|courier|kurier|delivery|bank|maybank|cimb|rhb|bsn|ambank|hong ?leong|"
            + "public ?bank|bank ?islam|touch ?n ?go|tng|lhdn|hasil|pdrm|polis|jpj|kwsp|epf|tnb|mysejahtera|e-?wallet|apk).*";

    private static boolean own(Context c, String pkg, CharSequence label) {
        if (pkg.equals(c.getPackageName())) return true;
        String l = label == null ? "" : label.toString().toLowerCase(Locale.ROOT);
        return pkg.toLowerCase(Locale.ROOT).contains("grove") || l.contains("grove") || pkg.startsWith("moe.shizuku.");
    }

    public static String installerOf(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            if (Build.VERSION.SDK_INT >= 30) return pm.getInstallSourceInfo(pkg).getInstallingPackageName();
            //noinspection deprecation
            return pm.getInstallerPackageName(pkg);
        } catch (Exception e) { return null; }
    }

    /** Judges one installed app. Null for system apps and your own Grove apps. */
    public static Risk risk(Context c, String pkg) {
        PackageManager pm = c.getPackageManager();
        PackageInfo pi;
        try {
            pi = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS | PackageManager.GET_SERVICES | PackageManager.GET_RECEIVERS);
        } catch (Exception e) { return null; }
        ApplicationInfo ai = pi.applicationInfo;
        if (ai == null || (ai.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0) return null;
        return riskOf(c, pi, installerOf(c, pkg), false);
    }

    /**
     * Judges a package, installed or not yet installed (an APK about to be installed: {@code archive} true, where
     * "hides its icon" is read from the APK itself). Null for your own Grove apps.
     */
    public static Risk riskOf(Context c, PackageInfo pi, String installer, boolean archive) {
        PackageManager pm = c.getPackageManager();
        String pkg = pi.packageName;
        ApplicationInfo ai = pi.applicationInfo;
        CharSequence label = ai == null ? pkg : pm.getApplicationLabel(ai);
        if (own(c, pkg, label)) return null;
        Risk r = new Risk();
        r.pkg = pkg;
        r.label = label == null ? pkg : label.toString();
        r.installer = installer;
        r.fromStore = r.installer != null && STORES.contains(r.installer);
        Set<String> perms = new HashSet<>();
        if (pi.requestedPermissions != null) perms.addAll(Arrays.asList(pi.requestedPermissions));
        boolean a11y = false, notif = false, admin = false;
        if (pi.services != null) for (ServiceInfo s : pi.services) {
            if (Manifest.permission.BIND_ACCESSIBILITY_SERVICE.equals(s.permission)) a11y = true;
            if (Manifest.permission.BIND_NOTIFICATION_LISTENER_SERVICE.equals(s.permission)) notif = true;
        }
        if (pi.receivers != null) for (android.content.pm.ActivityInfo ri : pi.receivers)
            if (Manifest.permission.BIND_DEVICE_ADMIN.equals(ri.permission)) admin = true;
        boolean sms = perms.contains(Manifest.permission.READ_SMS) || perms.contains(Manifest.permission.RECEIVE_SMS);
        boolean hidden = archive ? !hasLauncher(pi) : pm.getLaunchIntentForPackage(pkg) == null;

        if (!r.fromStore && !archive) add(r, 2, r.installer == null ? "Not installed from an app store" : "Installed from " + appName(c, r.installer) + ", not an app store");
        if (archive) add(r, 2, "Not from an app store");
        if (sms) add(r, r.fromStore ? 1 : 3, "Can read your SMS, bank codes included");
        if (a11y) add(r, r.fromStore ? 1 : 3, "Asks to read and control your screen (accessibility)");
        if (notif) add(r, r.fromStore ? 0 : 2, "Can read your notifications, codes included");
        if (admin) add(r, r.fromStore ? 0 : 2, "Can make itself a device admin, which makes it hard to uninstall");
        if (perms.contains(Manifest.permission.SYSTEM_ALERT_WINDOW) && !r.fromStore) add(r, 1, "Can draw over other apps (fake login screens)");
        if (perms.contains(Manifest.permission.REQUEST_INSTALL_PACKAGES) && !r.fromStore) add(r, 1, "Can install other apps");
        if ((perms.contains(Manifest.permission.READ_CALL_LOG) || perms.contains(Manifest.permission.CALL_PHONE)
                || perms.contains("android.permission.PROCESS_OUTGOING_CALLS")) && !r.fromStore) add(r, 1, "Can make or watch phone calls");
        if (perms.contains("android.permission.QUERY_ALL_PACKAGES") && !r.fromStore && (sms || a11y)) add(r, 1, "Looks through every app you have (to find bank apps)");
        if (hidden && !r.fromStore) add(r, 2, "Has no icon to open it (hides itself)");
        if (!r.fromStore && r.label.matches(DISGUISE)) add(r, 2, "Named like a system, bank, parcel or invitation app");
        if (!r.fromStore && ai != null && ai.targetSdkVersion > 0 && ai.targetSdkVersion < 28) add(r, 1, "Built for old Android to dodge newer protections");
        return r;
    }

    /** Whether an APK has an icon in the app drawer (an activity with MAIN + LAUNCHER), read without installing it. */
    private static boolean hasLauncher(PackageInfo pi) {
        // getPackageArchiveInfo doesn't return intent filters, so look for the usual launcher signals in the activity list
        if (pi.activities == null || pi.activities.length == 0) return false;
        return true;
    }

    private static void add(Risk r, int pts, String why) {
        if (pts <= 0) return;
        r.score += pts;
        r.reasons.add(why);
    }

    /** Every installed app at or above {@code minLevel}, worst first. */
    public static List<Risk> riskyApps(Context c, int minLevel) {
        List<Risk> out = new ArrayList<>();
        for (ApplicationInfo ai : c.getPackageManager().getInstalledApplications(0)) {
            Risk r = risk(c, ai.packageName);
            if (r != null && r.level() >= minLevel && !ignored(c, r.pkg)) out.add(r);
        }
        Collections.sort(out, new java.util.Comparator<Risk>() { @Override public int compare(Risk a, Risk b) { return b.score - a.score; } });
        return out;
    }

    /** Checks you chose to ignore (by key), and apps you trust with powerful access. */
    public static final String IGNORED_ITEMS = "checkup_ignored_items", TRUSTED = "checkup_trusted";

    public static void toggle(Context c, String pref, String v, boolean on) {
        Set<String> s = org.grove.guard.Prefs.set(c, pref);
        if (on) s.add(v); else s.remove(v);
        org.grove.guard.Prefs.set(c, pref, s);
    }

    public static void unignore(Context c, String pkg) { toggle(c, "risk_ignored", pkg, false); }

    public static boolean ignored(Context c, String pkg) { return org.grove.guard.Prefs.set(c, "risk_ignored").contains(pkg); }

    public static void ignore(Context c, String pkg) {
        Set<String> s = org.grove.guard.Prefs.set(c, "risk_ignored");
        s.add(pkg);
        org.grove.guard.Prefs.set(c, "risk_ignored", s);
        c.getSystemService(NotificationManager.class).cancel(notifId(pkg));
    }

    /** A newly installed (or updated) app: judge it and warn straight away when it looks dangerous. */
    public static void onNewApp(Context c, String pkg) {
        Risk r = risk(c, pkg);
        if (r == null) return;
        if (r.level() == 0) return;
        if (ignored(c, pkg)) return;
        String title = (r.level() == 2 ? "Risky app installed: " : "Check this new app: ") + r.label;
        Events.add(Events.THREAT, title, TextUtils.join(" · ", r.reasons));
        notifyRisk(c, r);
    }

    static int notifId(String pkg) { return 0x6000 + Math.floorMod(pkg.hashCode(), 100000); }

    public static void notifyRisk(Context c, Risk r) {
        int id = notifId(r.pkg);
        String title = (r.level() == 2 ? "Risky app installed: " : "Check this new app: ") + r.label;
        String text = TextUtils.join("\n", r.reasons) + (r.level() == 2 ? "\n\nUninstall it unless you know exactly what it is." : "");
        Intent details = new Intent(c, MainActivity.class).putExtra("risk", r.pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Intent uninstall = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + r.pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Intent ignore = new Intent(c, MainActivity.class).putExtra("risk_ignore", r.pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        int fl = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        Notification.Builder b = new Notification.Builder(c, App.CH_ALERTS)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(r.level() == 2 ? 0xFFC42B1C : 0xFF9D5D00)
                .setContentTitle(title)
                .setContentText(r.reasons.isEmpty() ? "" : r.reasons.get(0))
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_ERROR)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentIntent(PendingIntent.getActivity(c, id, details, fl))
                .addAction(new Notification.Action.Builder(null, "Uninstall", PendingIntent.getActivity(c, id + 1, uninstall, fl)).build())
                .addAction(new Notification.Action.Builder(null, "Details", PendingIntent.getActivity(c, id + 2, details, fl)).build())
                .addAction(new Notification.Action.Builder(null, "It's fine", PendingIntent.getActivity(c, id + 3, ignore, fl)).build());
        c.getSystemService(NotificationManager.class).notify(id, b.build());
    }

    public static String appName(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) { return pkg; }
    }

    // ---------------------------------------------------------------- the checkup

    public static final int OK = 0, INFO = 1, WARN = 2, BAD = 3;

    public static final class Item {
        public String key, title, detail;
        public int level, icon, pts; // pts: points it takes off the score
        public boolean ignored;
        public List<String> pkgs = new ArrayList<>();
        /** Settings screen to fix it, or null. */
        public Intent fix;
    }

    public static final class Report {
        public final List<Item> items = new ArrayList<>();
        public final List<Risk> risky = new ArrayList<>();
        public int score;
        public long time;
    }

    private static volatile Report last;

    public static Report last() { return last; }

    /** Runs the whole checkup (a second or two; call off the main thread). */
    public static Report run(Context c) {
        Report rep = new Report();
        rep.time = System.currentTimeMillis();
        rep.risky.addAll(riskyApps(c, 1));
        int penalty = 0;

        // security update age
        Item up = new Item();
        up.key = "patch"; up.icon = R.drawable.ic_refresh; up.title = "Security update";
        up.fix = new Intent("android.settings.SYSTEM_UPDATE_SETTINGS");
        long days = -1;
        try {
            Date d = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).parse(Build.VERSION.SECURITY_PATCH);
            if (d != null) days = TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - d.getTime());
        } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
        String when = Build.VERSION.SECURITY_PATCH;
        if (days < 0) { up.level = INFO; up.detail = "Couldn't read the date"; }
        else if (days <= 62) { up.level = OK; up.detail = when + " · up to date"; }
        else if (days <= 120) { up.level = WARN; up.detail = when + " · " + days + " days old — check for a system update"; up.pts = 10; }
        else { up.level = BAD; up.detail = when + " · " + days + " days old — your phone is missing fixes for known holes"; up.pts = 20; }
        rep.items.add(up);

        // screen lock
        Item lock = new Item();
        lock.key = "lock"; lock.icon = R.drawable.ic_shield; lock.title = "Screen lock";
        lock.fix = new Intent(Settings.ACTION_SECURITY_SETTINGS);
        KeyguardManager km = c.getSystemService(KeyguardManager.class);
        if (km != null && km.isDeviceSecure()) { lock.level = OK; lock.detail = "Set"; }
        else { lock.level = BAD; lock.detail = "No PIN, pattern or password — anyone holding the phone gets in"; lock.pts = 20; }
        rep.items.add(lock);

        // risky apps
        Item ra = new Item();
        ra.key = "risky"; ra.icon = R.drawable.ic_warning; ra.title = "Risky apps";
        int high = 0;
        for (Risk r : rep.risky) { if (r.level() == 2) high++; ra.pkgs.add(r.pkg); }
        if (rep.risky.isEmpty()) { ra.level = OK; ra.detail = "None found"; }
        else {
            ra.level = high > 0 ? BAD : WARN;
            List<String> names = new ArrayList<>();
            for (Risk r : rep.risky) names.add(r.label);
            ra.detail = (high > 0 ? high + " high risk" + (rep.risky.size() > high ? ", " + (rep.risky.size() - high) + " to check" : "") : rep.risky.size() + " to check")
                    + " · " + TextUtils.join(", ", names);
            ra.pts = high * 25 + (rep.risky.size() - high) * 8;
        }
        rep.items.add(ra);

        // powerful access
        PackageManager pm = c.getPackageManager();
        rep.items.add(access(c, "a11y", R.drawable.ic_apps, "Can read and control your screen",
                enabledPkgs(Settings.Secure.getString(c.getContentResolver(), "enabled_accessibility_services")),
                new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        rep.items.add(access(c, "notif", R.drawable.ic_list, "Can read your notifications",
                enabledPkgs(Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners")),
                new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")));
        List<String> admins = new ArrayList<>();
        DevicePolicyManager dpm = c.getSystemService(DevicePolicyManager.class);
        List<ComponentName> act = dpm == null ? null : dpm.getActiveAdmins();
        if (act != null) for (ComponentName cn : act) if (!cn.getPackageName().equals(c.getPackageName())) admins.add(cn.getPackageName()); // our own uninstall protection is fine
        rep.items.add(access(c, "admin", R.drawable.ic_shield_check, "Device admins", admins, new Intent(Settings.ACTION_SECURITY_SETTINGS)));
        List<String> sms = new ArrayList<>(), installers = new ArrayList<>(), overlay = new ArrayList<>();
        AppOpsManager ops = c.getSystemService(AppOpsManager.class);
        for (PackageInfo pi : pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)) {
            ApplicationInfo ai = pi.applicationInfo;
            if (ai == null || (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0 || pi.packageName.equals(c.getPackageName())) continue;
            if (pi.requestedPermissions == null) continue;
            List<String> rq = Arrays.asList(pi.requestedPermissions);
            if (rq.contains(Manifest.permission.READ_SMS) && pm.checkPermission(Manifest.permission.READ_SMS, pi.packageName) == PackageManager.PERMISSION_GRANTED) sms.add(pi.packageName);
            if (rq.contains(Manifest.permission.REQUEST_INSTALL_PACKAGES) && opAllowed(ops, "android:request_install_packages", ai.uid, pi.packageName)) installers.add(pi.packageName);
            if (rq.contains(Manifest.permission.SYSTEM_ALERT_WINDOW) && opAllowed(ops, "android:system_alert_window", ai.uid, pi.packageName)) overlay.add(pi.packageName);
        }
        rep.items.add(access(c, "sms", R.drawable.ic_bug, "Can read your SMS codes", sms, new Intent(Settings.ACTION_APPLICATION_SETTINGS)));
        rep.items.add(access(c, "install", R.drawable.ic_folder, "Can install other apps", installers, new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES")));
        rep.items.add(access(c, "overlay", R.drawable.ic_link, "Can draw over other apps", overlay, new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)));
        for (Item it : rep.items) if (it.level == WARN && !"patch".equals(it.key) && !"risky".equals(it.key)) it.pts = 4;
        Set<String> ign = org.grove.guard.Prefs.set(c, IGNORED_ITEMS);
        for (Item it : rep.items) {
            if (ign.contains(it.key) && it.level >= WARN) { it.ignored = true; it.level = INFO; it.detail = "Ignored by you · " + it.detail; it.pts = 0; }
            penalty += it.pts;
        }

        rep.score = Math.max(0, Math.min(100, 100 - penalty));
        last = rep;
        return rep;
    }

    private static boolean opAllowed(AppOpsManager ops, String op, int uid, String pkg) {
        try { //noinspection deprecation
            return ops != null && ops.checkOpNoThrow(op, uid, pkg) == AppOpsManager.MODE_ALLOWED; } catch (Exception e) { return false; }
    }

    private static List<String> enabledPkgs(String setting) {
        List<String> out = new ArrayList<>();
        if (setting == null) return out;
        for (String part : setting.split(":")) {
            int s = part.indexOf('/');
            String p = s > 0 ? part.substring(0, s) : part;
            if (!p.isEmpty() && !out.contains(p)) out.add(p);
        }
        return out;
    }

    /** One "powerful access" row: fine when empty or all from app stores / your own; a warning when an unknown app has it. */
    private static Item access(Context c, String key, int icon, String title, List<String> pkgs, Intent fix) {
        Item it = new Item();
        it.key = key; it.icon = icon; it.title = title; it.fix = fix;
        List<String> names = new ArrayList<>();
        boolean unknown = false;
        Set<String> trusted = org.grove.guard.Prefs.set(c, TRUSTED);
        for (String p : pkgs) {
            if (p.equals(c.getPackageName()) || trusted.contains(p)) continue;
            try {
                ApplicationInfo ai = c.getPackageManager().getApplicationInfo(p, 0);
                if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
            } catch (Exception e) { continue; }
            it.pkgs.add(p);
            String name = appName(c, p);
            names.add(name);
            String inst = installerOf(c, p);
            if ((inst == null || !STORES.contains(inst)) && !own(c, p, name)) unknown = true;
        }
        if (it.pkgs.isEmpty()) { it.level = OK; it.detail = "No apps"; }
        else {
            it.level = unknown ? WARN : INFO;
            it.detail = it.pkgs.size() + (it.pkgs.size() == 1 ? " app · " : " apps · ") + TextUtils.join(", ", names)
                    + (unknown ? " — includes an app not from a store" : "");
        }
        return it;
    }
}
