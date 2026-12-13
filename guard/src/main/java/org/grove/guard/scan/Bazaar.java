/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.scan;

import android.content.Context;

import org.grove.guard.Events;
import org.grove.guard.Prefs;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Locale;

/**
 * MalwareBazaar (abuse.ch): millions of malware fingerprints that security researchers share every day, Android
 * banking trojans included. Groveguard's GitHub job turns the daily dump into a compact list (the first 8 bytes of
 * each SHA-256, sorted) that's downloaded here and checked alongside the main database.
 */
public final class Bazaar {
    /** Guards the class-wide state (a private lock: other code can't hold it). */
    private static final Object CLASS_LOCK = new Object();

    private Bazaar() { }

    private static final String BASE = "https://raw.githubusercontent.com/aimanharith19-oss/GroveGuard/sigs/";
    private static volatile long[] keys;
    private static volatile int count;

    public static int count() { return count; }

    public static boolean loaded() { return keys != null; }

    private static File file(Context c) { return new File(Sigs.dir(c), "malwarebazaar.bin"); }

    public static boolean match(String sha256) {
        long[] k = keys;
        if (k == null || sha256 == null || sha256.length() < 16) return false;
        long v = Long.parseUnsignedLong(sha256.substring(0, 16), 16);
        return Arrays.binarySearch(k, v ^ Long.MIN_VALUE) >= 0;
    }

    /** Loads the downloaded list into memory. */
    public static void load(Context c) { synchronized (CLASS_LOCK) {
        File f = file(c);
        if (!f.exists()) return;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f), 1 << 16))) {
            byte[] magic = new byte[8];
            in.readFully(magic);
            if (!new String(magic, 0, 5, "US-ASCII").equals("GGMB1")) throw new java.io.IOException("not a MalwareBazaar list");
            int n = in.readInt();
            long[] k = new long[n];
            // stored sorted as unsigned bytes; flipping the sign bit keeps that order for a signed binary search
            for (int i = 0; i < n; i++) k[i] = in.readLong() ^ Long.MIN_VALUE;
            keys = k;
            count = n;
        } catch (Exception e) {
            Events.add(Events.ERROR, "Couldn't load the MalwareBazaar list", String.valueOf(e.getMessage()));
        }
    } }

    /** Downloads a newer list when there is one (checked against the published fingerprint). Blocking. */
    public static boolean update(Context c) {
        try {
            JSONObject info = new JSONObject(new String(get(BASE + "mb-info.json", 1 << 16), "UTF-8"));
            String want = info.getString("sha256");
            if (want.equals(Prefs.str(c, "mb_sha", "")) && file(c).exists()) { if (keys == null) load(c); return false; }
            byte[] data = get(BASE + "mb-sha256-8.bin", 64 << 20);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            String got = PgpVerify.hex(md.digest(data)).toLowerCase(Locale.ROOT);
            if (!got.equals(want.toLowerCase(Locale.ROOT))) throw new java.io.IOException("download didn't match its fingerprint");
            File tmp = new File(Sigs.dir(c), "malwarebazaar.tmp");
            try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(data); }
            if (!tmp.renameTo(file(c))) throw new java.io.IOException("couldn't save it");
            Prefs.set(c, "mb_sha", want);
            load(c);
            Events.add(Events.DB, "MalwareBazaar list updated", String.format(Locale.getDefault(), "%,d malware fingerprints", count));
            return true;
        } catch (Exception e) {
            Events.add(Events.ERROR, "MalwareBazaar update failed", String.valueOf(e.getMessage()));
            return false;
        }
    }

    private static byte[] get(String url, int max) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        con.setConnectTimeout(20000);
        con.setReadTimeout(60000);
        try {
            if (con.getResponseCode() != 200) throw new java.io.IOException("server said " + con.getResponseCode());
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            try (InputStream in = con.getInputStream()) {
                byte[] b = new byte[1 << 16];
                int n;
                while ((n = in.read(b)) > 0) { o.write(b, 0, n); if (o.size() > max) throw new java.io.IOException("too big"); }
            }
            return o.toByteArray();
        } finally { con.disconnect(); }
    }
}
