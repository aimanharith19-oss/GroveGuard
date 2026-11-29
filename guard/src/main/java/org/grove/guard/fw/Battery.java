/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.fw;

import android.content.Context;
import android.content.pm.PackageManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Which apps used the most battery since the last full charge, read from Android's battery stats through Shizuku or root. */
public final class Battery {
    private Battery() { }

    public static final class App {
        public final int uid; public final String pkg, name; public final double mah, radio; public double pct;
        App(int uid, String pkg, String name, double mah, double radio) { this.uid = uid; this.pkg = pkg; this.name = name; this.mah = mah; this.radio = radio; }
    }

    public static final class Report {
        public final List<App> apps = new ArrayList<>();
        public double total, screen;
        public long time;
        public String error;
        public App find(int uid) { for (App a : apps) if (a.uid == uid) return a; return null; }
    }

    private static volatile Report last;

    public static Report last() { return last; }

    private static final Pattern UID = Pattern.compile("^\\s*UID (u(\\d+)a(\\d+)|\\d+): ([\\d.]+)(.*)$"),
            DRAIN = Pattern.compile("Computed drain: ([\\d.]+)"), SCREEN = Pattern.compile("^\\s*screen: ([\\d.]+)"),
            PART = Pattern.compile("(wifi|mobile_radio|bluetooth)=([\\d.]+)");

    /** Reads the stats (blocking: call off the main thread). */
    public static Report read(Context c) {
        Report r = new Report();
        r.time = System.currentTimeMillis();
        if (Shell.backend(c) == null) { r.error = "shizuku"; last = r; return r; }
        Shell.Result res = Shell.run(c, "dumpsys batterystats --charged 2>/dev/null | grep -E 'Computed drain|^ +UID |^ +screen: ' | head -400\n");
        if (res == null || res.out.isEmpty()) { r.error = "Couldn't read Android's battery stats"; last = r; return r; }
        PackageManager pm = c.getPackageManager();
        boolean screenSeen = false;
        for (String line : res.out.split("\n")) {
            Matcher m = DRAIN.matcher(line);
            if (m.find()) { r.total = Double.parseDouble(m.group(1)); continue; }
            m = SCREEN.matcher(line);
            if (m.find() && !screenSeen) { r.screen = Double.parseDouble(m.group(1)); screenSeen = true; continue; }
            m = UID.matcher(line);
            if (!m.find()) continue;
            int uid;
            if (m.group(2) != null) { if (!"0".equals(m.group(2))) continue; uid = 10000 + Integer.parseInt(m.group(3)); }
            else uid = Integer.parseInt(m.group(1));
            double mah = Double.parseDouble(m.group(4)), radio = 0;
            Matcher pm2 = PART.matcher(m.group(5));
            while (pm2.find()) radio += Double.parseDouble(pm2.group(2));
            if (mah <= 0) continue;
            String pkg = null, name;
            String[] ps = pm.getPackagesForUid(uid);
            if (ps != null && ps.length > 0) pkg = ps[0];
            if (uid == 0) name = "Kernel"; else if (uid == 1000) name = "Android system"; else if (pkg == null) name = "App " + uid;
            else try { name = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString(); } catch (Exception e) { name = pkg; }
            App a = r.find(uid);
            if (a == null) r.apps.add(new App(uid, pkg, name, mah, radio));
        }
        double sum = r.screen; for (App a : r.apps) sum += a.mah;
        if (r.total <= 0) r.total = sum;
        for (App a : r.apps) a.pct = r.total > 0 ? a.mah * 100 / r.total : 0;
        Collections.sort(r.apps, new Comparator<App>() { @Override public int compare(App x, App y) { return Double.compare(y.mah, x.mah); } });
        if (r.apps.isEmpty()) r.error = "Android hasn't collected battery stats since the last charge yet";
        last = r;
        return r;
    }
}
