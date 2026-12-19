/*
 * Bastion — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Bastion contributors.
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
 * Bastion's app installer: open an APK (or a split bundle: .apks, .xapk, .apkm) with Bastion and it's checked
 * before anything is installed — known-malware fingerprints (main database + MalwareBazaar), what the app asks to do,
 * whether it's signed by the same developer as the version you have, and VirusTotal when a key is set. Only then the
 * Install button. With Shizuku it installs directly (works with Lockdown on); otherwise through Android's installer.
 */
public class InstallActivity extends Activity {
    private boolean closing;

    /** Closes the pop-up with its shrink-and-fade instead of vanishing. */
    @Override public void finish() {
        if (closing) { super.finish(); return; }
        closing = true;
        Ui.dismiss(this, new Runnable() { @Override public void run() { InstallActivity.super.finish(); } });
    }

    /** The installer that does the actual installing (InstallerX, built in and renamed to Bastion). */
    static final String INSTALLER = "org.grove.guard.installer.ui.activity.InstallerActivity";

    private Ui.Pal p;
    private LinearLayout col;
    private File work;
    private final List<File> apks = new ArrayList<>();
    private PackageInfo info;
    private String sourceName = "";
    private final List<Uri> queue = new ArrayList<>(); // several files shared at once: each is checked
    private volatile int qi;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.apply(this);
        p = Ui.pal(this);
        col = Ui.popup(this, new Runnable() { @Override public void run() { finish(); } });
        Intent in = getIntent();
        if (in.getData() != null) queue.add(in.getData());
        if (Intent.ACTION_SEND_MULTIPLE.equals(in.getAction())) {
            ArrayList<Uri> l = in.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (l != null) queue.addAll(l);
        } else if (in.getParcelableExtra(Intent.EXTRA_STREAM) != null) queue.add((Uri) in.getParcelableExtra(Intent.EXTRA_STREAM));
        if (queue.isEmpty() && in.getClipData() != null) for (int k = 0; k < in.getClipData().getItemCount(); k++) if (in.getClipData().getItemAt(k).getUri() != null) queue.add(in.getClipData().getItemAt(k).getUri());
        if (queue.isEmpty()) { forward(); return; }
        start(0);
    }

    private void start(int i) {
        qi = i;
        if (work != null) deleteTree(work);
        work = null; info = null; installed = null; malware = null; risk = null; signerNote = null; sha256 = null;
        apks.clear();
        status(queue.size() > 1 ? "Checking app " + (i + 1) + " of " + queue.size() + " for malware…" : "Checking for malware…");
        final Uri uri = queue.get(i);
        checkingFor = i;
        // its own thread: the check never waits behind database or block-list downloads
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                try { prepare(uri); }
                catch (Throwable e) { // even out of memory: never leave you stuck on "Checking…"
                    org.grove.guard.Io.fail(e);
                    runOnUiThread(new Runnable() { @Override public void run() { if (checkingFor == qi) slow("The check failed (" + e.getClass().getSimpleName() + ")."); } });
                }
            }
        }, "Bastion-install-check");
        t.setPriority(Thread.MAX_PRIORITY);
        t.start();
        App.MAIN.postDelayed(new Runnable() {
            @Override public void run() { if (checkingFor == i && !isFinishing()) slow("This is taking longer than usual."); }
        }, 30_000);
    }

    /** -1 when no check is running, else the app being checked. */
    private volatile int checkingFor = -1;

    /** The check is slow or failed: say so, and let you decide instead of waiting forever. */
    private void slow(String why) {
        col.removeAllViews();
        LinearLayout c = card();
        TextView t = Ui.text(this, why + " Big apps take longer to check; you can keep waiting, install without the check, or cancel.", 14, p.text);
        c.addView(t);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 48));
        bl.topMargin = Ui.dp(this, 14);
        c.addView(Ui.button(this, "Keep waiting", 1, new View.OnClickListener() {
            @Override public void onClick(View v) {
                status("Checking for malware…");
                final int i = qi;
                App.MAIN.postDelayed(new Runnable() { @Override public void run() { if (checkingFor == i && !isFinishing()) slow("Still checking."); } }, 30_000);
            }
        }), bl);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 48));
        b2.topMargin = Ui.dp(this, 8);
        c.addView(Ui.button(this, "Install without the check", 0, new View.OnClickListener() {
            @Override public void onClick(View v) { checkingFor = -1; Events.add(Events.SCAN, "Installed without the malware check", sourceName); next(true); }
        }), b2);
        LinearLayout.LayoutParams b3 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 48));
        b3.topMargin = Ui.dp(this, 8);
        c.addView(Ui.button(this, "Cancel", 0, new View.OnClickListener() { @Override public void onClick(View v) { checkingFor = -1; finish(); } }), b3);
        col.addView(c);
    }

    /** This file is fine (or you chose to install it anyway): check the next one, or hand everything to the installer. */
    private void next(boolean ok) {
        if (!ok) { finish(); return; }
        if (qi + 1 < queue.size()) start(qi + 1); else forward();
    }

    /** Opens the installer with exactly what was shared with Bastion. */
    private void forward() {
        try {
            Intent i = new Intent(getIntent());
            i.setComponent(new android.content.ComponentName(this, INSTALLER));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(i);
            overridePendingTransition(0, 0);
        } catch (Exception e) { Ui.toast(this, "Couldn't open the installer: " + e.getMessage()); }
        finish();
    }

    @Override protected void onDestroy() { super.onDestroy(); if (work != null) deleteTree(work); }

    private void prepare(Uri uri) {
        try {
            File base = getExternalCacheDir() != null ? getExternalCacheDir() : getCacheDir();
            work = new File(base, "install-" + System.currentTimeMillis());
            //noinspection ResultOfMethodCallIgnored
            org.grove.guard.Io.mkdirs(work);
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
                org.grove.guard.Io.delete(in);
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
            // can't read it here (unusual format): let the installer try; it shows its own errors
            org.grove.guard.Io.fail(e);
            runOnUiThread(new Runnable() { @Override public void run() { if (checkingFor == qi) { checkingFor = -1; next(true); } } });
        }
    }

    private String displayName(Uri u) {
        try (android.database.Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (SecurityException notShared) {
            // some file managers let us read the file but not ask its name: the link's own name is used instead
            android.util.Log.i("Bastion", "file name not shared by " + u.getAuthority());
        } catch (RuntimeException e) { org.grove.guard.Io.fail(e); }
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
        if (org.grove.guard.Io.installed(getPackageManager(), info.packageName)) try { // a fresh install has nothing to compare
            int f = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
            installed = getPackageManager().getPackageInfo(info.packageName, f);
        } catch (PackageManager.NameNotFoundException goneMeanwhile) { org.grove.guard.Io.fail(goneMeanwhile); }
        if (installed != null && !sameSigner(installed, info))
            signerNote = "Signed by a different developer than the " + Checkup.appName(this, info.packageName) + " you have. This can be a fake copy of it.";
        Events.add(malware != null ? Events.THREAT : Events.SCAN, (malware != null ? "Malware in an app you were installing: " : "Checked before installing: ") + label(),
                malware != null ? "Matched a " + malware + " fingerprint" : risk != null && risk.level() > 0 ? TextUtils.join(" · ", risk.reasons) : "No known malware");
        final boolean safe = malware == null && signerNote == null && (risk == null || risk.level() < 2);
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (checkingFor != qi) return; // you already chose (install without the check / cancel)
                checkingFor = -1;
                if (safe) next(true); else showResult();
            }
        });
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

    private void status(String s) {
        col.removeAllViews();
        LinearLayout c = card();
        LinearLayout r = Ui.row(this);
        r.addView(Ui.badge(this, R.drawable.ic_shield_check, p.primary, 0, 40));
        LinearLayout tt = Ui.col(this);
        tt.setPadding(Ui.dp(this, 14), 0, 0, 0);
        TextView h = Ui.text(this, "Bastion", 12, p.sub);
        tt.addView(h);
        TextView t = Ui.text(this, s, 18, p.text);
        t.setTypeface(Ui.semibold());
        tt.addView(t);
        r.addView(tt, Ui.lpW(1));
        c.addView(r);
        ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setIndeterminate(true);
        pb.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(p.primary));
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 6));
        pl.topMargin = Ui.dp(this, 14);
        c.addView(pb, pl);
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
        LinearLayout c = Ui.col(this); // a section of the dialog
        c.setPadding(Ui.dp(this, 24), Ui.dp(this, 12), Ui.dp(this, 24), Ui.dp(this, 12));
        return c;
    }

    private void showResult() {
        col.removeAllViews();
        TextView cap = Ui.text(this, "Checked by Bastion before installing", 12, p.sub);
        cap.setPadding(Ui.dp(this, 24), Ui.dp(this, 12), 0, 0);
        col.addView(cap);
        // app header
        LinearLayout head = card();
        LinearLayout row = Ui.row(this);
        ImageView icon = new ImageView(this);
        try { Drawable d = info.applicationInfo.loadIcon(getPackageManager()); icon.setImageDrawable(d); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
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
                        : "Checked what it asks to do. Download the malware database in Bastion to also check fingerprints.")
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
                    Ui.confirm(InstallActivity.this, "Install anyway?", "Bastion thinks this app is dangerous. It could steal passwords, bank codes or money.",
                            "Install anyway", new Runnable() { @Override public void run() { next(true); } });
                }
            });
            ((TextView) any).setTextColor(p.danger);
            bc.addView(full(any));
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

    private static void deleteTree(File f) {
        File[] k = f.listFiles();
        if (k != null) for (File x : k) deleteTree(x);
        //noinspection ResultOfMethodCallIgnored
        org.grove.guard.Io.delete(f);
    }

    /** Answers from Android's installer: ask you to confirm, then success or failure. */
}
