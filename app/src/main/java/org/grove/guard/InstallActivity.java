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
import android.content.pm.Signature;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.grove.guard.fw.Shell;
import org.grove.guard.scan.Bazaar;
import org.grove.guard.scan.Checkup;
import org.grove.guard.scan.Scanner;
import org.grove.guard.scan.Sigs;
import org.grove.guard.scan.VirusTotal;
import org.grove.guard.ui.Ui;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Groveguard's app installer: open an APK (or a split bundle: .apks, .xapk, .apkm) with Groveguard and it's checked
 * before anything is installed — known-malware fingerprints (main database + MalwareBazaar), what the app asks to do,
 * whether it's signed by the same developer as the version you have, and VirusTotal when a key is set. Only then the
 * Install button. With Shizuku it installs directly (works with Lockdown on); otherwise through Android's installer.
 */
public class InstallActivity extends Activity {
    private Ui.Pal p;
    private LinearLayout col;
    private File work;
    private final List<File> apks = new ArrayList<>();
    private PackageInfo info;
    private String sourceName = "";
    private static InstallActivity live;
    private final List<Uri> queue = new ArrayList<>(); // several files shared at once: one after another
    private int qi;
    private Uri current;
    private final java.util.Set<File> chosen = new java.util.HashSet<>(); // the parts of a bundle that get installed
    private File baseApk;
    private File bundleZip;                            // kept when an .xapk carries OBB data files
    private final List<String> obbs = new ArrayList<>();
    private final java.util.TreeSet<String> abis = new java.util.TreeSet<>();
    // install options (start from the defaults in Groveguard → App installer)
    boolean oDowngrade, oGrant, oAllUsers, oLowSdk, oDontKill, oTest, oPlay, oDexopt, oDelete, oClose;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.apply(this);
        p = Ui.pal(this);
        col = Ui.sheet(this, new Runnable() { @Override public void run() { if (!installing) finish(); } });
        live = this;
        Intent in = getIntent();
        if (in.getData() != null) queue.add(in.getData());
        if (Intent.ACTION_SEND_MULTIPLE.equals(in.getAction())) {
            ArrayList<Uri> l = in.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (l != null) queue.addAll(l);
        } else if (in.getParcelableExtra(Intent.EXTRA_STREAM) != null) queue.add((Uri) in.getParcelableExtra(Intent.EXTRA_STREAM));
        if (queue.isEmpty() && in.getClipData() != null) for (int k = 0; k < in.getClipData().getItemCount(); k++) if (in.getClipData().getItemAt(k).getUri() != null) queue.add(in.getClipData().getItemAt(k).getUri());
        if (queue.isEmpty()) { message("Nothing to install", "Open an APK file with Groveguard."); return; }
        start(0);
    }

    /** Starts on file number i of what was shared (usually just one). */
    private void start(int i) {
        qi = i;
        current = queue.get(i);
        if (work != null) deleteTree(work);
        work = null; info = null; installed = null; malware = null; risk = null; signerNote = null; sha256 = null; bundleZip = null;
        apks.clear(); chosen.clear(); obbs.clear(); abis.clear();
        oDowngrade = Prefs.on(this, "inst_downgrade", false); oGrant = Prefs.on(this, "inst_grant", false); oAllUsers = Prefs.on(this, "inst_allusers", false);
        oLowSdk = Prefs.on(this, "inst_lowsdk", true); oDontKill = Prefs.on(this, "inst_dontkill", false); oTest = Prefs.on(this, "inst_test", true);
        oPlay = Prefs.on(this, "inst_play", false); oDexopt = Prefs.on(this, "inst_dexopt", false); oDelete = Prefs.on(this, "inst_delete", false); oClose = Prefs.on(this, "inst_close", false);
        status(queue.size() > 1 ? "Reading app " + (i + 1) + " of " + queue.size() + "…" : "Reading the app…");
        final Uri uri = current;
        App.IO.execute(new Runnable() { @Override public void run() { prepare(uri); } });
    }

    /** Next shared file, or close. */
    private void next() {
        if (qi + 1 < queue.size()) start(qi + 1); else finish();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (live == this) live = null;
        if (isFinishing() && work != null && !installing) deleteTree(work);
    }

    // ---------------------------------------------------------------- reading the file

    private void prepare(Uri uri) {
        try {
            File base = getExternalCacheDir() != null ? getExternalCacheDir() : getCacheDir();
            work = new File(base, "install-" + System.currentTimeMillis());
            //noinspection ResultOfMethodCallIgnored
            work.mkdirs();
            sourceName = displayName(uri);
            File in = new File(work, "in.bin");
            try (InputStream is = getContentResolver().openInputStream(uri); OutputStream os = new FileOutputStream(in)) {
                if (is == null) throw new java.io.IOException("couldn't open the file");
                byte[] buf = new byte[1 << 16];
                int n;
                long total = 0;
                while ((n = is.read(buf)) > 0) { os.write(buf, 0, n); total += n; if (total > 4L << 30) throw new java.io.IOException("file is too big"); }
            }
            // a plain APK, or a bundle of APKs (.apks / .xapk / .apkm)
            boolean bundle = false;
            try (ZipFile z = new ZipFile(in)) {
                if (z.getEntry("AndroidManifest.xml") == null) {
                    bundle = true;
                    Enumeration<? extends ZipEntry> en = z.entries();
                    while (en.hasMoreElements()) {
                        ZipEntry e = en.nextElement();
                        String nm = e.getName();
                        if (!e.isDirectory() && nm.toLowerCase(Locale.ROOT).endsWith(".obb") && !nm.contains("..")) { obbs.add(nm); continue; }
                        if (e.isDirectory() || !nm.toLowerCase(Locale.ROOT).endsWith(".apk") || nm.contains("..")) continue;
                        File out = new File(work, new File(nm).getName());
                        try (InputStream zs = z.getInputStream(e); OutputStream os = new FileOutputStream(out)) {
                            byte[] buf = new byte[1 << 16];
                            int n;
                            while ((n = zs.read(buf)) > 0) os.write(buf, 0, n);
                        }
                        apks.add(out);
                    }
                }
            }
            if (!bundle) { File apk = new File(work, "base.apk"); if (!in.renameTo(apk)) throw new java.io.IOException("couldn't prepare the file"); apks.add(apk); }
            else if (!obbs.isEmpty()) bundleZip = in;
            else //noinspection ResultOfMethodCallIgnored
                in.delete();
            if (apks.isEmpty()) throw new java.io.IOException("this isn't an app (no APK inside)");
            // the base APK: the one that isn't a "split_" / config APK
            baseApk = apks.get(0);
            for (File f : apks) { String n = f.getName().toLowerCase(Locale.ROOT); if (n.equals("base.apk") || (!n.startsWith("split") && !n.startsWith("config."))) { baseApk = f; break; } }
            pickSplits();
            try (ZipFile bz = new ZipFile(baseApk)) {
                Enumeration<? extends ZipEntry> en = bz.entries();
                while (en.hasMoreElements()) { String n = en.nextElement().getName(); if (n.startsWith("lib/")) { int k = n.indexOf('/', 4); if (k > 4) abis.add(n.substring(4, k)); } }
            } catch (Exception ignored) { }
            int flags = PackageManager.GET_PERMISSIONS | PackageManager.GET_SERVICES | PackageManager.GET_RECEIVERS | PackageManager.GET_ACTIVITIES;
            if (Build.VERSION.SDK_INT >= 28) flags |= PackageManager.GET_SIGNING_CERTIFICATES; else flags |= PackageManager.GET_SIGNATURES;
            info = getPackageManager().getPackageArchiveInfo(baseApk.getAbsolutePath(), flags);
            if (info == null) throw new java.io.IOException("Android can't read this app (damaged or not an APK)");
            if (info.applicationInfo != null) { info.applicationInfo.sourceDir = baseApk.getAbsolutePath(); info.applicationInfo.publicSourceDir = baseApk.getAbsolutePath(); }
            runOnUiThread(new Runnable() { @Override public void run() { status("Checking it for malware…"); } });
            check();
        } catch (final Exception e) {
            runOnUiThread(new Runnable() { @Override public void run() { message("Can't install this", String.valueOf(e.getMessage())); } });
        }
    }

    private String displayName(Uri u) {
        try (android.database.Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) { }
        String s = u.getLastPathSegment();
        return s == null ? "" : s;
    }

    /** What a part of a bundle is: "" for the base, or e.g. "arm64_v8a", "xxhdpi", "en". */
    private static String splitKey(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT).replace(".apk", "");
        int k = n.lastIndexOf("config.");
        return k >= 0 ? n.substring(k + 7) : "";
    }

    private static final String[] ABIS = {"arm64_v8a", "armeabi_v7a", "armeabi", "x86_64", "x86", "mips", "mips64"};
    private static final String[] DENS = {"ldpi", "mdpi", "tvdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"};
    private static final int[] DENS_V = {120, 160, 213, 240, 320, 480, 640};

    /** Pre-selects the parts this phone needs: its processor type, its screen density, its languages, and every feature part. */
    private void pickSplits() {
        chosen.clear();
        List<String> dev = new ArrayList<>();
        for (String x : Build.SUPPORTED_ABIS) dev.add(x.replace('-', '_').toLowerCase(Locale.ROOT));
        String abiPick = null;
        for (String d : dev) { for (File f : apks) if (splitKey(f).equals(d)) { abiPick = d; break; } if (abiPick != null) break; }
        int dpi = getResources().getDisplayMetrics().densityDpi;
        String densPick = null; int best = Integer.MAX_VALUE;
        for (File f : apks) { int k = Arrays.asList(DENS).indexOf(splitKey(f)); if (k >= 0 && Math.abs(DENS_V[k] - dpi) < best) { best = Math.abs(DENS_V[k] - dpi); densPick = DENS[k]; } }
        java.util.Set<String> langs = new java.util.HashSet<>();
        android.os.LocaleList ll = getResources().getConfiguration().getLocales();
        for (int i = 0; i < ll.size(); i++) langs.add(ll.get(i).getLanguage());
        langs.add("en");
        for (File f : apks) {
            String k = splitKey(f);
            boolean pick;
            if (k.isEmpty()) pick = true;
            else if (Arrays.asList(ABIS).contains(k)) pick = k.equals(abiPick);
            else if (Arrays.asList(DENS).contains(k)) pick = k.equals(densPick);
            else if (k.length() <= 3 || k.matches("[a-z]{2,3}_[a-z]{2}")) pick = langs.contains(k.substring(0, Math.min(k.length(), k.indexOf('_') > 0 ? k.indexOf('_') : k.length())));
            else pick = true;
            if (pick || f == baseApk) chosen.add(f);
        }
    }

    private List<File> toInstall() {
        List<File> out = new ArrayList<>();
        out.add(baseApk);
        for (File f : apks) if (f != baseApk && chosen.contains(f)) out.add(f);
        return out;
    }

    // ---------------------------------------------------------------- checking

    private String malware;       // signature match, or null
    private Checkup.Risk risk;
    private String signerNote;    // set when the developer key differs from the installed app's
    private PackageInfo installed;
    private String sha256;

    private void check() {
        if (!Sigs.loaded() && Sigs.downloaded(this)) Sigs.loadNow(getApplicationContext());
        if (!Bazaar.loaded()) Bazaar.load(getApplicationContext());
        for (File f : apks) {
            Scanner.Hashes h = Scanner.hash(f);
            if (h == null) continue;
            if (sha256 == null) sha256 = h.sha256;
            String m = Scanner.match(h);
            if (m != null) { malware = m; sha256 = h.sha256; break; }
        }
        risk = Checkup.riskOf(this, info, null, true);
        try {
            int f = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
            installed = getPackageManager().getPackageInfo(info.packageName, f);
        } catch (PackageManager.NameNotFoundException ignored) { }
        if (installed != null && !sameSigner(installed, info))
            signerNote = "Signed by a different developer than the " + Checkup.appName(this, info.packageName) + " you have. This can be a fake copy of it.";
        Events.add(malware != null ? Events.THREAT : Events.SCAN, (malware != null ? "Malware in an app you were installing: " : "Checked before installing: ") + label(),
                malware != null ? "Matched a " + malware + " fingerprint" : risk != null && risk.level() > 0 ? TextUtils.join(" · ", risk.reasons) : "No known malware");
        runOnUiThread(new Runnable() { @Override public void run() { showResult(); } });
    }

    private static boolean sameSigner(PackageInfo a, PackageInfo b) {
        return Arrays.equals(digests(a), digests(b));
    }

    private static String[] digests(PackageInfo pi) {
        Signature[] sigs;
        if (Build.VERSION.SDK_INT >= 28 && pi.signingInfo != null)
            sigs = pi.signingInfo.hasMultipleSigners() ? pi.signingInfo.getApkContentsSigners() : pi.signingInfo.getSigningCertificateHistory();
        else sigs = pi.signatures;
        if (sigs == null) return new String[0];
        // compare the newest certificate of each (history can grow with key rotation)
        Signature s = sigs[sigs.length - 1];
        try {
            return new String[]{org.grove.guard.scan.PgpVerify.hex(MessageDigest.getInstance("SHA-256").digest(s.toByteArray()))};
        } catch (Exception e) { return new String[0]; }
    }

    private String label() {
        if (info == null) return sourceName;
        ApplicationInfo ai = info.applicationInfo;
        CharSequence l = ai == null ? null : getPackageManager().getApplicationLabel(ai);
        return l == null ? info.packageName : l.toString();
    }

    // ---------------------------------------------------------------- the screen

    private void status(String s) {
        col.removeAllViews();
        LinearLayout c = card();
        ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setIndeterminate(true);
        pb.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(p.primary));
        c.addView(Ui.title(this, s, 18));
        c.addView(pb, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 10)));
        col.addView(c);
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

    private LinearLayout card() {
        LinearLayout c = Ui.col(this);
        c.setBackground(Ui.layer(this, Ui.LAYER));
        c.setPadding(Ui.dp(this, 20), Ui.dp(this, 20), Ui.dp(this, 20), Ui.dp(this, 20));
        c.setLayoutParams(Ui.margins(this, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT), 16, 8, 16, 8));
        return c;
    }

    private void showResult() {
        col.removeAllViews();
        TextView cap = Ui.text(this, "Groveguard installer", 12, p.sub);
        cap.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), 0, 0);
        col.addView(cap);
        // app header
        LinearLayout head = card();
        LinearLayout row = Ui.row(this);
        ImageView icon = new ImageView(this);
        try { Drawable d = info.applicationInfo.loadIcon(getPackageManager()); icon.setImageDrawable(d); } catch (Exception ignored) { }
        row.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 56), Ui.dp(this, 56)));
        LinearLayout tt = Ui.col(this);
        tt.setPadding(Ui.dp(this, 14), 0, 0, 0);
        TextView name = Ui.text(this, label(), 20, p.text);
        name.setTypeface(Ui.semibold());
        tt.addView(name);
        String ver = info.versionName == null ? "" : info.versionName;
        String line = installed == null ? "New app · " + ver : "Update · " + (installed.versionName == null ? "?" : installed.versionName) + " → " + ver;
        if (installed != null && Build.VERSION.SDK_INT >= 28 && installed.getLongVersionCode() > info.getLongVersionCode()) line = "Older version · " + installed.versionName + " → " + ver;
        tt.addView(Ui.text(this, line, 13, p.sub));
        tt.addView(Ui.text(this, info.packageName + (apks.size() > 1 ? " · " + apks.size() + " parts" : ""), 12, p.sub));
        row.addView(tt, Ui.lpW(1));
        head.addView(row);
        col.addView(head);

        // verdict
        int level = malware != null ? 3 : signerNote != null ? 2 : risk == null ? 0 : risk.level();
        LinearLayout v = card();
        LinearLayout vr = Ui.row(this);
        int fg = level >= 2 ? p.danger : level == 1 ? p.warn : p.primary;
        vr.addView(Ui.badge(this, level == 0 ? R.drawable.ic_shield_check : R.drawable.ic_warning, fg, 0, 44));
        LinearLayout vt = Ui.col(this);
        vt.setPadding(Ui.dp(this, 14), 0, 0, 0);
        String vtitle = malware != null ? "Malware" : signerNote != null ? "Possible fake copy" : level == 2 ? "High risk" : level == 1 ? "Suspicious" : "No malware found";
        TextView vtt = Ui.text(this, vtitle, 20, fg);
        vtt.setTypeface(Ui.semibold());
        vt.addView(vtt);
        vt.addView(Ui.text(this, malware != null ? "It matches a known-malware fingerprint (" + malware + "). Don't install it."
                : level == 0 ? (Sigs.count() + Bazaar.count() > 0 ? "Checked against " + shortCount(Sigs.count() + Bazaar.count()) + " malware fingerprints and what it asks to do."
                        : "Checked what it asks to do. Download the malware database in Groveguard to also check fingerprints.")
                : "Read why below before you decide.", 13, p.sub));
        vr.addView(vt, Ui.lpW(1));
        v.addView(vr);
        if (signerNote != null) bullet(v, signerNote, p.danger);
        if (risk != null) for (String why : risk.reasons) bullet(v, why, risk.level() >= 1 ? p.text : p.sub);
        final TextView vtLine = Ui.text(this, VirusTotal.configured(this) ? "VirusTotal: checking…" : "Tip: add a free VirusTotal key in Settings to also see what Kaspersky, Malwarebytes and 70 other antivirus engines say.", 13, p.sub);
        vtLine.setPadding(0, Ui.dp(this, 12), 0, 0);
        v.addView(vtLine);
        if (VirusTotal.configured(this) && sha256 != null) {
            final String h = sha256;
            App.IO.execute(new Runnable() {
                @Override public void run() {
                    final VirusTotal.Result r = VirusTotal.lookup(getApplicationContext(), h);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            vtLine.setText(r == null ? "VirusTotal: couldn't check right now" : "VirusTotal: " + r.summary());
                            if (r != null && r.bad(InstallActivity.this)) vtLine.setTextColor(p.danger);
                        }
                    });
                }
            });
        }
        col.addView(v);
        addDetails();
        if (apks.size() > 1) addParts();
        addOptions();

        // buttons
        LinearLayout bc = card();
        if (level >= 2) {
            bc.addView(full(Ui.bigButton(this, R.drawable.ic_close, "Don't install", 0, new View.OnClickListener() { @Override public void onClick(View x) { next(); } })));
            View any = Ui.button(this, "Install anyway", 2, new View.OnClickListener() {
                @Override public void onClick(View x) {
                    Ui.confirm(InstallActivity.this, "Install anyway?", "Groveguard thinks this app is dangerous. It could steal passwords, bank codes or money.",
                            "Install anyway", new Runnable() { @Override public void run() { install(); } });
                }
            });
            ((TextView) any).setTextColor(p.danger);
            bc.addView(full(any));
        } else {
            bc.addView(full(Ui.bigButton(this, R.drawable.ic_check, installed == null ? "Install" : "Update", 0, new View.OnClickListener() { @Override public void onClick(View x) { install(); } })));
            bc.addView(full(Ui.button(this, queue.size() > qi + 1 ? "Skip" : "Cancel", 1, new View.OnClickListener() { @Override public void onClick(View x) { next(); } })));
        }
        col.addView(bc);
        Ui.feather(col);
    }

    private void addDetails() {
        LinearLayout c = card();
        c.addView(Ui.title(this, "Details", 16));
        long size = 0;
        for (File f : toInstall()) size += f.length();
        ApplicationInfo ai = info.applicationInfo;
        String[][] rows = {
                {"Version", (info.versionName == null ? "?" : info.versionName) + " (" + (Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode) + ")"
                        + (installed == null ? "" : " · you have " + installed.versionName)},
                {"Android", ai == null ? "?" : "needs " + sdkName(Build.VERSION.SDK_INT >= 24 ? ai.minSdkVersion : 0) + " · made for " + sdkName(ai.targetSdkVersion)},
                {"Size", android.text.format.Formatter.formatShortFileSize(this, size) + (obbs.isEmpty() ? "" : " + " + obbs.size() + " data file" + (obbs.size() == 1 ? "" : "s"))},
                {"Processor", abis.isEmpty() ? "any" : TextUtils.join(", ", abis)},
                {"Developer key", installed == null ? "new app" : signerNote == null ? "same as the app you have" : "different from the app you have"},
                {"From", sourceName},
        };
        for (String[] r : rows) {
            LinearLayout l = Ui.row(this);
            l.setPadding(0, Ui.dp(this, 6), 0, 0);
            l.addView(Ui.text(this, r[0], 13, p.sub), new LinearLayout.LayoutParams(Ui.dp(this, 110), ViewGroup.LayoutParams.WRAP_CONTENT));
            l.addView(Ui.text(this, r[1], 13, p.text), Ui.lpW(1));
            c.addView(l);
        }
        final String[] perms = info.requestedPermissions == null ? new String[0] : info.requestedPermissions;
        if (perms.length > 0) {
            final LinearLayout plist = Ui.col(this);
            plist.setVisibility(View.GONE);
            int danger = 0;
            PackageManager pm = getPackageManager();
            for (String perm : perms) {
                boolean d = false;
                String lab = perm.replace("android.permission.", "");
                try {
                    android.content.pm.PermissionInfo pi = pm.getPermissionInfo(perm, 0);
                    d = (pi.getProtection() & android.content.pm.PermissionInfo.PROTECTION_DANGEROUS) != 0;
                    CharSequence cs = pi.loadLabel(pm);
                    if (cs != null && !cs.toString().equals(perm)) lab = cs.toString();
                } catch (Exception ignored) { }
                if (d) danger++;
                TextView t = Ui.text(this, (d ? "\u26A0  " : "•  ") + lab, 13, d ? p.warn : p.sub);
                t.setPadding(0, Ui.dp(this, 3), 0, 0);
                plist.addView(t);
            }
            final TextView tog = Ui.button(this, "Permissions: " + perms.length + (danger > 0 ? " (" + danger + " sensitive)" : "") + " · show", 2, null);
            tog.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View x) { boolean show = plist.getVisibility() != View.VISIBLE; plist.setVisibility(show ? View.VISIBLE : View.GONE); }
            });
            c.addView(full(tog));
            c.addView(plist);
        }
        col.addView(c);
    }

    private static String sdkName(int api) {
        String[] n = {"", "1.0", "1.1", "1.5", "1.6", "2.0", "2.0.1", "2.1", "2.2", "2.3", "2.3.3", "3.0", "3.1", "3.2", "4.0", "4.0.3", "4.1", "4.2", "4.3", "4.4", "4.4W",
                "5.0", "5.1", "6", "7", "7.1", "8", "8.1", "9", "10", "11", "12", "12L", "13", "14", "15", "16", "17"};
        return api > 0 && api < n.length ? "Android " + n[api] : api == 0 ? "?" : "API " + api;
    }

    private void addParts() {
        LinearLayout c = card();
        c.addView(Ui.title(this, "Parts", 16));
        TextView t = Ui.text(this, "Groveguard picked what this phone needs. Change it only if you know why.", 13, p.sub);
        t.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
        c.addView(t);
        for (final File f : apks) {
            String k = splitKey(f);
            String title = f == baseApk ? "Base app (always)" : k.isEmpty() ? f.getName() : Arrays.asList(ABIS).contains(k) ? "Processor: " + k
                    : Arrays.asList(DENS).contains(k) ? "Screen: " + k : k.length() <= 6 ? "Language: " + new Locale(k.replace('_', '-')).getDisplayName() : "Feature: " + k;
            LinearLayout it = Ui.item(this, 0, title, android.text.format.Formatter.formatShortFileSize(this, f.length()), chosen.contains(f), null);
            if (f != baseApk) it.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View x) {
                    if (!chosen.remove(f)) chosen.add(f);
                    android.widget.Switch sw = Ui.switchOf(x);
                    if (sw != null) sw.setChecked(chosen.contains(f));
                }
            });
            c.addView(it);
        }
        col.addView(c);
    }

    private interface Flag { void set(boolean v); }

    private void opt(LinearLayout c, String title, String sub, boolean v, final Flag f) {
        LinearLayout it = Ui.item(this, 0, title, sub, v, null);
        it.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View x) {
                android.widget.Switch sw = Ui.switchOf(x);
                boolean nv = sw == null || !sw.isChecked();
                if (sw != null) sw.setChecked(nv);
                f.set(nv);
            }
        });
        c.addView(it);
    }

    private void addOptions() {
        LinearLayout c = card();
        c.addView(Ui.title(this, "Options", 16));
        TextView keep = Ui.text(this, "Your choices are remembered for the next apps too.", 12, p.sub);
        keep.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 4));
        c.addView(keep);
        boolean sh = Shell.backend(this) != null && !Prefs.on(this, "inst_system", false);
        if (sh) {
            opt(c, "Allow older version", "Install even if it's older than the one you have", oDowngrade, new Flag() { @Override public void set(boolean v) { oDowngrade = v; Prefs.set(InstallActivity.this, "inst_downgrade", v); } });
            opt(c, "Grant all permissions", "Give it every permission it asks for", oGrant, new Flag() { @Override public void set(boolean v) { oGrant = v; Prefs.set(InstallActivity.this, "inst_grant", v); } });
            opt(c, "All users", "Install for every user / work profile on the phone", oAllUsers, new Flag() { @Override public void set(boolean v) { oAllUsers = v; Prefs.set(InstallActivity.this, "inst_allusers", v); } });
            opt(c, "Allow old apps", "Install apps made for very old Android versions", oLowSdk, new Flag() { @Override public void set(boolean v) { oLowSdk = v; Prefs.set(InstallActivity.this, "inst_lowsdk", v); } });
            opt(c, "Allow test builds", "Apps marked as test-only by their developer", oTest, new Flag() { @Override public void set(boolean v) { oTest = v; Prefs.set(InstallActivity.this, "inst_test", v); } });
            opt(c, "Don't close the app", "Update it without stopping it, when possible", oDontKill, new Flag() { @Override public void set(boolean v) { oDontKill = v; Prefs.set(InstallActivity.this, "inst_dontkill", v); } });
            opt(c, "Show as from Play Store", "Some apps only work when installed by Google Play", oPlay, new Flag() { @Override public void set(boolean v) { oPlay = v; Prefs.set(InstallActivity.this, "inst_play", v); } });
            opt(c, "Optimise after installing", "Compiles it fully so it starts faster (takes a moment)", oDexopt, new Flag() { @Override public void set(boolean v) { oDexopt = v; Prefs.set(InstallActivity.this, "inst_dexopt", v); } });
        } else {
            TextView t = Ui.text(this, "Start Shizuku for more options (older versions, all permissions, all users, Play Store source…).", 13, p.sub);
            t.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
            c.addView(t);
        }
        opt(c, "Delete the APK file after installing", "Only the downloaded file (" + sourceName + ") — the app stays installed", oDelete, new Flag() { @Override public void set(boolean v) { oDelete = v; Prefs.set(InstallActivity.this, "inst_delete", v); } });
        opt(c, "Close when done", null, oClose, new Flag() { @Override public void set(boolean v) { oClose = v; Prefs.set(InstallActivity.this, "inst_close", v); } });
        col.addView(c);
    }

    private void bullet(LinearLayout c, String s, int color) {
        TextView t = Ui.text(this, "•  " + s, 14, color);
        t.setPadding(0, Ui.dp(this, 8), 0, 0);
        c.addView(t);
    }

    private View full(View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 8);
        v.setLayoutParams(lp);
        return v;
    }

    private static String shortCount(long n) {
        if (n >= 1_000_000) return String.format(Locale.getDefault(), "%.1f million", n / 1e6);
        if (n >= 1000) return (n / 1000) + " thousand";
        return String.valueOf(n);
    }

    // ---------------------------------------------------------------- installing

    private volatile boolean installing;

    private void install() {
        installing = true;
        status(installed == null ? "Installing…" : "Updating…");
        App.IO.execute(new Runnable() {
            @Override public void run() {
                final boolean direct = Shell.backend(InstallActivity.this) != null && !Prefs.on(InstallActivity.this, "inst_system", false);
                String err = direct ? viaShell() : viaInstaller();
                if (err == null && direct) done(null);
                else if (err != null) done(err);
                // the Android installer route reports back through Result below
            }
        });
    }

    /** Shizuku/root: pm install, straight away (no prompt; works with Lockdown on). Null when installed. */
    private String viaShell() {
        StringBuilder sh = new StringBuilder();
        long total = 0;
        List<File> parts = toInstall();
        for (File f : parts) total += f.length();
        StringBuilder fl = new StringBuilder("-r");
        if (oDowngrade) fl.append(" -d");
        if (oGrant) fl.append(" -g");
        if (oTest) fl.append(" -t");
        if (oDontKill) fl.append(" --dont-kill");
        if (oLowSdk && Build.VERSION.SDK_INT >= 34) fl.append(" --bypass-low-target-sdk-block");
        if (!oAllUsers) fl.append(" --user current");
        fl.append(" -i ").append(oPlay ? "com.android.vending" : getPackageName());
        if (oPlay && Build.VERSION.SDK_INT >= 30) fl.append(" --install-reason 4");
        // Shizuku: create the install session; if this Android rejects one of the options, try again with fewer
        String[] tries = {fl.toString(), "-r" + (oDowngrade ? " -d" : "") + (oGrant ? " -g" : "") + " -t -i " + (oPlay ? "com.android.vending" : getPackageName()), "-r -t", "-r"};
        sh.append("S=\n");
        for (String t : tries) {
            sh.append("[ -n \"$S\" ] || { O=$(pm install-create ").append(t).append(" -S ").append(total)
                    .append(" 2>&1); S=$(echo \"$O\" | grep -o 'session \\[[0-9]*\\]' | grep -o '[0-9]\\+'); [ -n \"$S\" ] || echo \"create: $O\"; }\n");
        }
        sh.append("[ -n \"$S\" ] || { echo FAIL create; exit 0; }\n");
        int i = 0;
        for (File f : parts) {
            sh.append("pm install-write -S ").append(f.length()).append(" $S ").append(i++).append("_").append(Shell.q(f.getName())).append(' ')
                    .append(Shell.q(f.getAbsolutePath())).append(" >/dev/null 2>&1 || cat ").append(Shell.q(f.getAbsolutePath()))
                    .append(" | pm install-write -S ").append(f.length()).append(" $S ").append(i - 1).append("_").append(Shell.q(f.getName())).append(" - >/dev/null || echo FAIL write\n");
        }
        sh.append("pm install-commit $S\n");
        Shell.Result r = Shell.run(this, sh.toString());
        if (r == null) return viaInstaller(); // Shizuku went away: fall back to Android's installer
        if (r.out.contains("Success")) return null;
        String out = r.out.trim();
        int k = out.indexOf("Failure");
        if (k < 0 && out.contains("FAIL create")) { // Shizuku couldn't start an install here: let Android's installer do it
            Events.add(Events.ERROR, "Shizuku couldn't install " + label(), out.replace("FAIL create", "").trim());
            return viaInstaller();
        }
        return k >= 0 ? out.substring(k) : out.isEmpty() ? "Android didn't say why" : out;
    }

    /** Android's installer: Groveguard writes the app into an install session; Android asks you to confirm. */
    private String viaInstaller() {
        try {
            PackageInstaller pi = getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            sp.setAppPackageName(info.packageName);
            if (Build.VERSION.SDK_INT >= 26) sp.setInstallReason(android.content.pm.PackageManager.INSTALL_REASON_USER);
            if (Build.VERSION.SDK_INT >= 31) sp.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
            int id = pi.createSession(sp);
            try (PackageInstaller.Session s = pi.openSession(id)) {
                int i = 0;
                for (File f : toInstall()) {
                    try (OutputStream os = s.openWrite((i++) + "_" + f.getName(), 0, f.length()); InputStream is = new java.io.FileInputStream(f)) {
                        byte[] buf = new byte[1 << 16];
                        int n;
                        while ((n = is.read(buf)) > 0) os.write(buf, 0, n);
                        s.fsync(os);
                    }
                }
                Intent cb = new Intent(this, Result.class).putExtra("label", label());
                int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                s.commit(PendingIntent.getBroadcast(this, id, cb, fl).getIntentSender());
            }
            return null;
        } catch (Exception e) {
            return "Android's installer refused: " + e.getMessage() + (e instanceof SecurityException ? " — allow Groveguard to install apps in Android's settings" : "");
        }
    }

    void done(final String err) {
        if (err == null && android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            App.IO.execute(new Runnable() { @Override public void run() { done(null); } });
            return;
        }
        if (err == null) afterInstall();
        installing = false;
        Events.add(err == null ? Events.SCAN : Events.ERROR, err == null ? (installed == null ? "Installed: " : "Updated: ") + label() : "Couldn't install " + label(),
                err == null ? "Checked by Groveguard first" : err);
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (work != null) deleteTree(work);
                work = null;
                if (err == null && (oClose || qi + 1 < queue.size())) {
                    Ui.toast(InstallActivity.this, (installed == null ? "Installed " : "Updated ") + label());
                    next();
                    return;
                }
                if (err == null) {
                    col.removeAllViews();
                    LinearLayout c = card();
                    c.addView(Ui.title(InstallActivity.this, installed == null ? "Installed" : "Updated", 20));
                    TextView t = Ui.text(InstallActivity.this, label() + " is ready.", 14, p.sub);
                    t.setPadding(0, Ui.dp(InstallActivity.this, 6), 0, Ui.dp(InstallActivity.this, 14));
                    c.addView(t);
                    final Intent launch = getPackageManager().getLaunchIntentForPackage(info.packageName);
                    if (launch != null) c.addView(full(Ui.bigButton(InstallActivity.this, R.drawable.ic_play, "Open", 0, new View.OnClickListener() {
                        @Override public void onClick(View v) { startActivity(launch); finish(); }
                    })));
                    c.addView(full(Ui.button(InstallActivity.this, "Done", 1, new View.OnClickListener() { @Override public void onClick(View v) { next(); } })));
                    col.addView(c);
                } else message("Couldn't install", err);
            }
        });
    }

    /** OBB data files, optimising, deleting the downloaded file. Runs on a background thread. */
    private void afterInstall() {
        final String pkg = info.packageName;
        if (bundleZip != null && !obbs.isEmpty()) {
            File dir = new File(android.os.Environment.getExternalStorageDirectory(), "Android/obb/" + pkg);
            StringBuilder sh = new StringBuilder();
            try (ZipFile z = new ZipFile(bundleZip)) {
                File tmp = new File(work, "obb");
                //noinspection ResultOfMethodCallIgnored
                tmp.mkdirs();
                for (String nm : obbs) {
                    File out = new File(tmp, new File(nm).getName());
                    try (InputStream zs = z.getInputStream(z.getEntry(nm)); OutputStream os = new FileOutputStream(out)) {
                        byte[] buf = new byte[1 << 16];
                        int n;
                        while ((n = zs.read(buf)) > 0) os.write(buf, 0, n);
                    }
                    File dest = new File(dir, out.getName());
                    //noinspection ResultOfMethodCallIgnored
                    dir.mkdirs();
                    if (!out.renameTo(dest)) sh.append("mkdir -p ").append(Shell.q(dir.getAbsolutePath())).append(" && cp ").append(Shell.q(out.getAbsolutePath())).append(' ').append(Shell.q(dest.getAbsolutePath())).append('\n');
                }
                if (sh.length() > 0 && Shell.run(this, sh.toString()) == null) Events.add(Events.ERROR, "Couldn't copy the game data of " + label(), "Start Shizuku and install it again");
            } catch (Exception e) { Events.add(Events.ERROR, "Couldn't copy the game data of " + label(), String.valueOf(e.getMessage())); }
        }
        if (oDexopt) Shell.run(this, "cmd package compile -m speed -f " + Shell.q(pkg) + "\n");
        if (oDelete && current != null) deleteApk();
    }

    /** Deletes the downloaded APK / bundle file you opened (never the installed app). Tries every way Android allows. */
    private void deleteApk() {
        long size = -1;
        try (android.database.Cursor cu = getContentResolver().query(current, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (cu != null && cu.moveToFirst() && !cu.isNull(0)) size = cu.getLong(0);
        } catch (Exception ignored) { }
        File f = realFile(current, size);
        if (f != null) { // never touch installed apps or the system — only a downloaded file in your storage
            String ap = f.getAbsolutePath();
            if (ap.startsWith("/data/") || ap.startsWith("/system") || ap.startsWith("/product") || ap.startsWith("/vendor") || ap.startsWith("/apex")) f = null;
        }
        boolean ok = false;
        if (f != null) {
            ok = f.delete() || !f.exists();
            if (!ok && Shell.backend(this) != null) { Shell.run(this, "rm -f " + Shell.q(f.getAbsolutePath()) + "\n"); ok = !f.exists(); }
            if (ok) try { android.media.MediaScannerConnection.scanFile(this, new String[]{f.getAbsolutePath()}, null, null); } catch (Exception ignored) { }
        }
        if (!ok) try { ok = android.provider.DocumentsContract.deleteDocument(getContentResolver(), current); } catch (Exception ignored) { }
        if (!ok) try { ok = getContentResolver().delete(current, null, null) > 0; } catch (Exception ignored) { }
        Events.add(ok ? Events.INFO : Events.ERROR, ok ? "Deleted the APK file: " + sourceName : "Couldn't delete the APK file " + sourceName,
                ok ? "After installing " + label() : "Allow Groveguard \u201CAll files access\u201D in Settings, or delete it yourself");
    }

    /** Finds the file on storage behind a content:// address (file managers, Downloads, chat apps). */
    private File realFile(Uri u, long size) {
        if ("file".equals(u.getScheme()) && u.getPath() != null) return new File(u.getPath());
        List<String> cand = new ArrayList<>();
        try (android.database.Cursor cu = getContentResolver().query(u, new String[]{"_data"}, null, null, null)) {
            if (cu != null && cu.moveToFirst() && !cu.isNull(0)) cand.add(cu.getString(0));
        } catch (Exception ignored) { }
        try {
            String id = android.provider.DocumentsContract.getDocumentId(u);
            if (id.startsWith("raw:")) cand.add(id.substring(4));
            else if (id.startsWith("primary:")) cand.add(android.os.Environment.getExternalStorageDirectory() + "/" + id.substring(8));
            else if (id.contains(":")) cand.add("/storage/" + id.replace(":", "/"));
        } catch (Exception ignored) { }
        String path = Uri.decode(u.getEncodedPath() == null ? "" : u.getEncodedPath());
        int k = path.indexOf("/storage/");
        if (k < 0) k = path.indexOf("/sdcard/");
        if (k >= 0) cand.add(path.substring(k));
        for (String cp : cand) { File f = new File(cp); if (f.isFile() && (size < 0 || f.length() == size)) return f; }
        // last resort: a file with the same name and size in the usual download folders
        if (sourceName == null || sourceName.isEmpty()) return null;
        File root = android.os.Environment.getExternalStorageDirectory();
        String[] dirs = {"Download", "Downloads", "Download/Telegram", "Telegram/Telegram Documents", "Android/media/org.telegram.messenger/Telegram/Telegram Documents",
                "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents", "Documents", "Download/Browser", "Download/Nearby Share", "Bluetooth"};
        for (String d : dirs) {
            File f = new File(new File(root, d), sourceName);
            if (f.isFile() && (size < 0 || f.length() == size)) return f;
        }
        return null;
    }

    private static void deleteTree(File f) {
        File[] k = f.listFiles();
        if (k != null) for (File x : k) deleteTree(x);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    /** Answers from Android's installer: ask you to confirm, then success or failure. */
    public static class Result extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) { confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); try { c.startActivity(confirm); } catch (Exception ignored) { } }
                return;
            }
            InstallActivity a = live;
            String msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            String err = st == PackageInstaller.STATUS_SUCCESS ? null : (msg == null || msg.isEmpty() ? "Cancelled or refused" : msg);
            if (a != null) a.done(err);
            else Events.add(err == null ? Events.SCAN : Events.ERROR, err == null ? "Installed: " + i.getStringExtra("label") : "Couldn't install " + i.getStringExtra("label"), err == null ? "Checked by Groveguard first" : err);
        }
    }
}
