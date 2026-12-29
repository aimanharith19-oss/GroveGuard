/*
 * Bastion — malware scanner, link guard and network filter for Android.
 * Copyright (C) 2026 Bastion contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.fw;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.ChangedPackages;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import org.grove.guard.App;
import org.grove.guard.Events;
import org.grove.guard.Prefs;
import org.grove.guard.scan.Detect;

import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Apps that never get internet access, for good: Reddit apps and manga readers. While the DNS filter runs, every lookup
 * they make fails, Bastion's browser proxy refuses them, and they can't be put in Tunneling. There is no switch for it.
 * Also notices newly installed apps (for the risky-app check).
 */
public final class Locked {
    private Locked() { }

    /** Reddit's app and known third-party Reddit apps; anything else with "reddit" in its package or name is caught too. */
    private static final java.util.Set<String> REDDIT = new java.util.HashSet<>(java.util.Arrays.asList(
            "com.reddit.frontpage", "org.quantumbadger.redreader", "o.o.joey", "free.reddit.news", "reddit.news",
            "com.andrewshu.android.reddit", "com.andrewshu.android.redditdonation", "com.rubenmayayo.reddit",
            "com.laurencedawson.reddit_sync", "com.laurencedawson.reddit_sync.pro", "com.laurencedawson.reddit_sync.dev",
            "ml.docilealligator.infinityforreddit", "ml.ino6962.postinfinityforreddit", "me.ccrama.redditslide", "me.edgan.redditslide",
            "com.onelouder.baconreader", "com.onelouder.baconreader.premium", "com.phyora.apps.reddit_now", "com.cygery.continuum",
            "com.dbrady.redditnewslibrary", "com.dawson.reddit", "eu.toldi.infinityforreddit", "com.instantreddit", "com.narwhal.reddit"));

    /** Manga readers: Tachiyomi, TachiyomiSY, Mihon and the other forks (GroveMedia, your own, is never touched). */
    private static final java.util.Set<String> MANGA = new java.util.HashSet<>(java.util.Arrays.asList(
            "app.mihon", "app.mihon.debug", "eu.kanade.tachiyomi", "eu.kanade.tachiyomi.sy", "eu.kanade.tachiyomi.j2k", "eu.kanade.tachiyomi.az",
            "eu.kanade.tachiyomi.yokai", "eu.kanade.tachiyomi.yokai.nightly", "eu.kanade.tachiyomi.sy.debug", "eu.kanade.tachiyomi.debug",
            "app.komikku", "app.komikku.dev", "org.nekomanga.neko", "org.koitharu.kotatsu", "org.kotatsu.redo", "org.dokiteam.doki",
            "xyz.jmir.tachiyomi.mi", "xyz.jmir.tachiyomi.mi.debug", "xyz.secozzi.aniyomi", "com.programmersbox.mangaworld",
            "com.tachiyomi.tachimanga", "tachiyomi.mangadex", "app.tachiyomi.sy", "eu.kanade.tachiyomi.extension", "com.jakewharton.tachiyomi",
            "eu.kanade.tachiyomi.animiru", "xyz.jmir.tachiyomi.animiru", "app.komikku.nightly", "app.mangayomi", "com.kodjodevf.mangayomi"));
    private static final String[] MANGA_WORDS = {"tachiyomi", "mihon", "komikku", "kotatsu", "aniyomi", "animiru", "mangayomi"};

    private static boolean own(Context c, String pkg, String label) {
        // your own Grove apps (GroveMedia has Grove Book's manga reading built in) are never always-blocked
        return pkg.equals(c.getPackageName()) || pkg.toLowerCase(java.util.Locale.ROOT).contains("grove")
                || (label != null && label.toLowerCase(java.util.Locale.ROOT).contains("grove"));
    }

    private static String labelOf(Context c, String pkg) {
        try { CharSequence l = c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(pkg, 0)); return l == null ? null : l.toString(); }
        catch (Exception e) { return null; }
    }

    private static String find(Context c, String pkg) {
        if (pkg == null) return null;
        String label = labelOf(c, pkg);
        if (own(c, pkg, label)) return null;
        String low = pkg.toLowerCase(java.util.Locale.ROOT), l = label == null ? "" : label.toLowerCase(java.util.Locale.ROOT);
        if (REDDIT.contains(pkg) || low.contains("reddit") || l.contains("reddit")) return "Reddit";
        if (isManga(c, pkg)) return "Manga reader"; // Tachiyomi, Mihon and every fork: always blocked, for good (Grove Media is never touched)
        return null;
    }

    private static boolean isManga(Context c, String pkg) {
        String low = pkg.toLowerCase(java.util.Locale.ROOT), label = labelOf(c, pkg), l = label == null ? "" : label.toLowerCase(java.util.Locale.ROOT);
        if (own(c, pkg, label)) return false;
        if (MANGA.contains(pkg) || low.startsWith("eu.kanade.tachiyomi") || low.startsWith("app.mihon")) return true;
        for (String w : MANGA_WORDS) if (low.contains(w) || l.contains(w)) return true;
        return false;
    }


    private static final Map<String, String> KINDS = new ConcurrentHashMap<>();

    /** "Reddit", "Manga reader", or null when the app isn't blocked for good. Remembered: this is asked for every lookup. */
    public static String kind(Context c, String pkg) {
        if (pkg == null || pkg.isEmpty()) return null;
        String k = KINDS.get(pkg);
        if (k == null) { k = find(c, pkg); k = k == null ? "" : k; KINDS.put(pkg, k); }
        return k.isEmpty() ? null : k;
    }

    /** Any app under this user id is blocked for good. */
    static boolean uid(Context c, int uid) {
        String[] ps = uid < android.os.Process.FIRST_APPLICATION_UID ? null : c.getPackageManager().getPackagesForUid(uid);
        if (ps != null) for (String p : ps) if (kind(c, p) != null) return true;
        return false;
    }

    private static volatile Set<String> installed;

    /** The blocked-for-good apps on this phone. */
    public static Set<String> installed(Context c) {
        Set<String> s = installed;
        if (s != null) return s;
        s = new TreeSet<>();
        for (ApplicationInfo ai : c.getPackageManager().getInstalledApplications(0)) if (kind(c, ai.packageName) != null) s.add(ai.packageName);
        return installed = s;
    }

    /** An app came or went: look again. */
    public static void changed() { KINDS.clear(); installed = null; }

    // ---------------------------------------------------------------- new apps

    public static void onAppInstalled(final Context ctx, final String pkg) {
        final Context c = ctx.getApplicationContext();
        if (pkg == null || pkg.equals(c.getPackageName())) return;
        changed();
        App.IO.execute(new Runnable() {
            @Override public void run() {
                try { org.grove.guard.scan.Checkup.onNewApp(c, pkg); } catch (Exception e) { org.grove.guard.Io.fail(e); }
                String k = kind(c, pkg);
                if (k != null) Events.add(Events.FW, k + " blocked for good: " + Detect.appName(c, pkg), "No internet access while the DNS filter is on");
            }
        });
    }

    /** Catches apps installed while Bastion wasn't running. Blocking. */
    public static void checkChangedPackages(Context c) {
        PackageManager pm = c.getPackageManager();
        int seq = Prefs.sp(c).getInt("fw_pkg_seq", -1);
        ChangedPackages ch = pm.getChangedPackages(Math.max(0, seq));
        if (ch == null) return;
        Prefs.sp(c).edit().putInt("fw_pkg_seq", ch.getSequenceNumber()).apply();
        if (seq < 0) return; // first run: just remember where we are
        long since = Prefs.sp(c).getLong("fw_pkg_check_time", 0);
        Prefs.sp(c).edit().putLong("fw_pkg_check_time", System.currentTimeMillis()).apply();
        for (String p : ch.getPackageNames()) {
            if (!org.grove.guard.Io.installed(pm, p)) continue; // a change can be an uninstall
            try {
                PackageInfo pi = pm.getPackageInfo(p, 0);
                if (pi.firstInstallTime >= since - 60000 && pi.firstInstallTime == pi.lastUpdateTime) onAppInstalled(c, p);
            } catch (PackageManager.NameNotFoundException goneMeanwhile) { org.grove.guard.Io.fail(goneMeanwhile); }
        }
    }

    // ---------------------------------------------------------------- left over from the Shizuku versions

    static final String NOTE = "after_shizuku_note";

    /** What the removed Shizuku features may have left switched on in Android, or null. Shown once on Home. */
    public static String leftovers(Context c) { return Prefs.str(c, NOTE, null); }

    public static void dismissLeftovers(Context c) { Prefs.sp(c).edit().remove(NOTE).apply(); }

    /** First start without Shizuku: forget its settings, and note what only you can switch back in Android. */
    public static void cleanUp(Context c) {
        android.content.SharedPreferences sp = Prefs.sp(c);
        if (sp.getBoolean("shizuku_gone", false)) return;
        StringBuilder n = new StringBuilder();
        boolean inst = sp.getBoolean("ld_installs", false), over = sp.getBoolean("ld_overlay", false), sms = sp.getBoolean("ld_sms", false);
        if (sp.contains("fw_applied") || sp.contains("fw_applied_met")) n.append("\u2022 Firewall: restart your phone once. Apps it cut off get their internet back.\n");
        if (inst) n.append("\u2022 Installing from browsers and chats: Android Settings \u2192 Apps \u2192 Special app access \u2192 Install unknown apps.\n");
        if (over) n.append("\u2022 Pop-ups over other apps: Special app access \u2192 Display over other apps.\n");
        if (sms) n.append("\u2022 SMS: switch an app's SMS permission off and on again.\n");
        if (!Prefs.set(c, "bg_restricted").isEmpty()) n.append("\u2022 Background limits: App info \u2192 Battery \u2192 Optimized, for ").append(Prefs.set(c, "bg_restricted").size()).append(Prefs.set(c, "bg_restricted").size() == 1 ? " app.\n" : " apps.\n");
        int gone = 0;
        if (n.length() > 0 || sp.contains("apps_filter")) for (ApplicationInfo ai : c.getPackageManager().getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES))
            if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0 && (ai.flags & ApplicationInfo.FLAG_INSTALLED) == 0) gone++;
        if (gone > 0) n.append("\u2022 ").append(gone).append(gone == 1 ? " removed system app" : " removed system apps").append(": only a computer can bring them back, with adb shell cmd package install-existing and the app's package name.\n");
        android.content.SharedPreferences.Editor e = sp.edit();
        for (String k : sp.getAll().keySet()) if (k.startsWith("fw_") && !k.startsWith("fw_pkg_") || k.startsWith("ld_") || k.equals("bg_restricted") || k.equals("scan_appdata") || k.equals("apps_filter")) e.remove(k);
        if (n.length() > 0) e.putString(NOTE, n.toString().trim());
        e.putBoolean("shizuku_gone", true).apply();
    }
}
