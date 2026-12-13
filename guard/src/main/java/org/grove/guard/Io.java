/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard;

import android.util.Log;

import java.io.File;
import java.security.SecureRandom;

/** Small checked file helpers, one shared random source, and a place for failures that are safe to ignore. */
public final class Io {
    private Io() { }

    private static final String TAG = "Groveguard";

    /** One strong random source for keys, ids and certificates. */
    public static final SecureRandom RNG = new SecureRandom();

    /** Something optional failed; it doesn't change what the user sees. Logged when debug logging is on. */
    public static void quiet(Throwable t) {
        if (t != null && Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, "ignored: " + t);
    }

    public static boolean delete(File f) {
        if (f == null || !f.exists() || f.delete()) return true;
        quiet(new java.io.IOException("could not delete " + f));
        return false;
    }

    public static boolean mkdirs(File d) {
        if (d == null || d.isDirectory() || d.mkdirs()) return true;
        quiet(new java.io.IOException("could not create " + d));
        return false;
    }

    public static boolean rename(File from, File to) {
        if (from.renameTo(to)) return true;
        quiet(new java.io.IOException("could not rename " + from + " to " + to));
        return false;
    }

    public static void touch(File f, long time) {
        if (!f.setLastModified(time)) quiet(new java.io.IOException("could not set time of " + f));
    }

    /** Removable storage (SD cards, USB drives) as Android reports it. */
    public static java.io.File[] volumes() {
        java.util.List<java.io.File> out = new java.util.ArrayList<>();
        try { // each volume holds an app folder <volume>/Android/data/<pkg>/files: its root is the volume
            java.io.File[] dirs = App.ctx().getExternalFilesDirs(null);
            for (int i = 1; i < dirs.length; i++) { // [0] is the phone's own storage
                if (dirs[i] == null) continue;
                String p = dirs[i].getAbsolutePath();
                int k = p.indexOf("/Android/data/");
                if (k > 0) out.add(new java.io.File(p.substring(0, k)));
            }
        } catch (RuntimeException e) { quiet(e); }
        return out.toArray(new java.io.File[0]);
    }

    public static byte[] random(int n) { byte[] b = new byte[n]; RNG.nextBytes(b); return b; }
}
