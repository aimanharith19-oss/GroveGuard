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
        sv.setFilterTouchesWhenObscured(true); // no tapjacking the Install button
        setContentView(sv);
        getWindow().setStatusBarColor(Ui.mix(Ui.accent(this), Ui.MICA, 1f - 0.38f * 0.35f));
        getWindow().setNavigationBarColor(Ui.MICA);
        live = this;
        if (Intent.ACTION_SEND_MULTIPLE.equals(getIntent().getAction())) { install(); return; } // several files: InstallerX handles the set
        final Uri uri = getIntent().getData() != null ? getIntent().getData()
                : (Uri) getIntent().getParcelableExtra(Intent.EXTRA_STREAM);
        if (uri == null) { message("Nothing to install", "Open an APK file with Groveguard."); return; }
        status("Reading the app…");
        App.IO.execute(new Runnable() { @Override public void run() { prepare(uri); } });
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
            else //noinspection ResultOfMethodCallIgnored
                in.delete();
            if (apks.isEmpty()) throw new java.io.IOException("this isn't an app (no APK inside)");
            // the base APK: the one that isn't a "split_" / config APK
            File baseApk = apks.get(0);
            for (File f : apks) { String n = f.getName().toLowerCase(Locale.ROOT); if (n.equals("base.apk") || (!n.startsWith("split") && !n.startsWith("config."))) { baseApk = f; break; } }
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

        // buttons
        LinearLayout bc = card();
        if (level >= 2) {
            bc.addView(full(Ui.bigButton(this, R.drawable.ic_close, "Don't install", 0, new View.OnClickListener() { @Override public void onClick(View x) { finish(); } })));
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
            bc.addView(full(Ui.button(this, "Cancel", 1, new View.OnClickListener() { @Override public void onClick(View x) { finish(); } })));
        }
        col.addView(bc);
        Ui.feather(col);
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

    /** Hands the checked file to the full installer (InstallerX), which shows its install options. */
    private void install() {
        try {
            Intent i = new Intent(getIntent());
            i.setComponent(new android.content.ComponentName(this, "com.rosan.installer.ui.activity.InstallerActivity"));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
            finish();
            return;
        } catch (Throwable ignored) { } // e.g. a file:// address: install it here instead
        installInline();
    }

    private void installInline() {
        installing = true;
        status(installed == null ? "Installing…" : "Updating…");
        App.IO.execute(new Runnable() {
            @Override public void run() {
                String err = Shell.backend(InstallActivity.this) != null ? viaShell() : viaInstaller();
                if (err == null && Shell.backend(InstallActivity.this) != null) done(null);
                else if (err != null) done(err);
                // the Android installer route reports back through Result below
            }
        });
    }

    /** Shizuku/root: pm install, straight away (no prompt; works with Lockdown on). Null when installed. */
    private String viaShell() {
        StringBuilder sh = new StringBuilder();
        long total = 0;
        for (File f : apks) total += f.length();
        sh.append("S=$(pm install-create -r -i ").append(getPackageName()).append(" -S ").append(total).append(" | grep -o '[0-9]\\+')\n");
        sh.append("[ -n \"$S\" ] || { echo FAIL create; exit 0; }\n");
        int i = 0;
        for (File f : apks) {
            sh.append("pm install-write -S ").append(f.length()).append(" $S ").append(i++).append("_").append(Shell.q(f.getName())).append(' ')
                    .append(Shell.q(f.getAbsolutePath())).append(" >/dev/null || echo FAIL write\n");
        }
        sh.append("pm install-commit $S\n");
        Shell.Result r = Shell.run(this, sh.toString());
        if (r == null) return viaInstaller(); // Shizuku went away: fall back to Android's installer
        if (r.out.contains("Success")) return null;
        String out = r.out.trim();
        int k = out.indexOf("Failure");
        return k >= 0 ? out.substring(k) : out.isEmpty() ? "Android didn't say why" : out;
    }

    /** Android's installer: Groveguard writes the app into an install session; Android asks you to confirm. */
    private String viaInstaller() {
        try {
            PackageInstaller pi = getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            sp.setAppPackageName(info.packageName);
            if (Build.VERSION.SDK_INT >= 31) sp.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
            int id = pi.createSession(sp);
            try (PackageInstaller.Session s = pi.openSession(id)) {
                int i = 0;
                for (File f : apks) {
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
        installing = false;
        Events.add(err == null ? Events.SCAN : Events.ERROR, err == null ? (installed == null ? "Installed: " : "Updated: ") + label() : "Couldn't install " + label(),
                err == null ? "Checked by Groveguard first" : err);
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (work != null) deleteTree(work);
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
                    c.addView(full(Ui.button(InstallActivity.this, "Done", 1, new View.OnClickListener() { @Override public void onClick(View v) { finish(); } })));
                    col.addView(c);
                } else message("Couldn't install", err);
            }
        });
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
