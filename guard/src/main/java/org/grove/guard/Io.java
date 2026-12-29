/*
 * Bastion — malware scanner, link guard and network filter for Android.
 * Copyright (C) 2026 Bastion contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard;

import android.util.Log;

import java.io.File;
import java.security.SecureRandom;

/** Small checked file helpers, one shared random source, and a place for failures that are safe to ignore. */
public final class Io {
    private Io() { }

    private static final String TAG = "Bastion";

    /** One strong random source for keys, ids and certificates. */
    public static final SecureRandom RNG = new SecureRandom();

    /**
     * Something failed. Never silent: written to the log (tag GroveFail) and kept in Settings → Problems,
     * grouped by where it happened, so a failure that keeps coming back is seen and fixed.
     */
    public static void fail(Throwable t) {
        if (t == null) return;
        StackTraceElement at = null;
        for (StackTraceElement e : new Throwable().getStackTrace()) if (!e.getClassName().equals(Io.class.getName())) { at = e; break; }
        String where = at == null ? "?" : at.getClassName().replace("org.grove.guard.", "") + "." + at.getMethodName() + ":" + at.getLineNumber();
        String what = t.getClass().getSimpleName() + (t.getMessage() == null ? "" : ": " + t.getMessage());
        boolean net = isNetwork(t);
        Log.w("GroveFail", (net ? "[network] " : "") + where + " — " + what);
        synchronized (PROBLEMS) {
            load();
            String key = where + "|" + t.getClass().getSimpleName();
            Object[] p = PROBLEMS.get(key);
            if (p == null) { if (PROBLEMS.size() >= 200) return; PROBLEMS.put(key, p = new Object[]{where, what, 0, 0L, net}); }
            p[1] = what; p[2] = (Integer) p[2] + 1; p[3] = System.currentTimeMillis();
        }
        saveSoon();
    }

    /**
     * The network let us down, not the app: no signal, a site or app closed the connection, a timeout, a blocked
     * name, an app that refused Bastion's certificate. Kept apart from app problems, still counted and shown.
     */
    public static boolean isNetwork(Throwable t) {
        for (Throwable x = t; x != null; x = x.getCause()) {
            if (x instanceof java.net.SocketException || x instanceof java.net.SocketTimeoutException
                    || x instanceof java.net.UnknownHostException || x instanceof javax.net.ssl.SSLException
                    || x instanceof java.io.EOFException || x instanceof NetEvent) return true;
            String m = x.getMessage();
            if (m != null && (m.contains("ENETUNREACH") || m.contains("ENOTCONN") || m.contains("ECONNRESET") || m.contains("EPIPE")
                    || m.contains("ETIMEDOUT") || m.contains("EHOSTUNREACH") || m.contains("ECONNREFUSED"))) return true;
        }
        return false;
    }

    /** A network event that isn't an exception from the system (e.g. a reply that came too late). */
    public static final class NetEvent extends RuntimeException { public NetEvent(String m) { super(m); } }

    /** where → {where, last message, count, last time, network?} */
    private static final java.util.LinkedHashMap<String, Object[]> PROBLEMS = new java.util.LinkedHashMap<>();
    private static boolean loaded;
    private static final Runnable SAVE = new Runnable() { @Override public void run() { save(); } };

    private static java.io.File problemsFile() { return new java.io.File(App.ctx().getFilesDir(), "problems.json"); }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try {
            java.io.File f = problemsFile();
            if (!f.exists()) return;
            org.json.JSONArray a = new org.json.JSONArray(new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8"));
            for (int i = 0; i < a.length(); i++) {
                org.json.JSONObject o = a.getJSONObject(i);
                PROBLEMS.put(o.getString("k"), new Object[]{o.getString("w"), o.getString("m"), o.getInt("n"), o.getLong("t"), o.optBoolean("net", false)});
            }
        } catch (java.io.IOException | org.json.JSONException | RuntimeException e) { Log.w("GroveFail", "problems list unreadable: " + e); }
    }

    private static void saveSoon() { App.MAIN.removeCallbacks(SAVE); App.MAIN.postDelayed(SAVE, 3000); }

    private static void save() {
        final org.json.JSONArray a = new org.json.JSONArray();
        synchronized (PROBLEMS) {
            load();
            try {
                for (java.util.Map.Entry<String, Object[]> e : PROBLEMS.entrySet())
                    a.put(new org.json.JSONObject().put("k", e.getKey()).put("w", e.getValue()[0]).put("m", e.getValue()[1]).put("n", e.getValue()[2]).put("t", e.getValue()[3]).put("net", e.getValue()[4]));
            } catch (org.json.JSONException e) { Log.w("GroveFail", "problems list: " + e); return; }
        }
        App.IO.execute(new Runnable() {
            @Override public void run() {
                try (java.io.FileOutputStream o = new java.io.FileOutputStream(problemsFile())) { o.write(a.toString().getBytes("UTF-8")); }
                catch (java.io.IOException e) { Log.w("GroveFail", "problems list not saved: " + e); }
            }
        });
    }

    /** Problems so far, most frequent first: {where, last message, count, last time}. */
    public static java.util.List<Object[]> problems() {
        java.util.List<Object[]> l;
        synchronized (PROBLEMS) { load(); l = new java.util.ArrayList<>(PROBLEMS.values()); }
        java.util.Collections.sort(l, new java.util.Comparator<Object[]>() {
            @Override public int compare(Object[] x, Object[] y) { return Integer.compare((Integer) y[2], (Integer) x[2]); }
        });
        return l;
    }

    public static void clearProblems() { synchronized (PROBLEMS) { load(); PROBLEMS.clear(); } save(); }

    /** True if the app is installed. "Not found" is the answer here, not a failure. */
    public static boolean installed(android.content.pm.PackageManager pm, String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        try { pm.getApplicationInfo(pkg, 0); return true; }
        catch (android.content.pm.PackageManager.NameNotFoundException notInstalled) { return false; }
    }

    /** Closes quietly only in the sense of not throwing: a failure is still recorded. */
    public static void close(java.io.Closeable c) {
        if (c == null) return;
        try { c.close(); } catch (java.io.IOException e) { fail(e); }
    }

    public static boolean delete(File f) {
        if (f == null || !f.exists() || f.delete()) return true;
        fail(new java.io.IOException("could not delete " + f));
        return false;
    }

    public static boolean mkdirs(File d) {
        if (d == null || d.isDirectory() || d.mkdirs()) return true;
        fail(new java.io.IOException("could not create " + d));
        return false;
    }

    public static boolean rename(File from, File to) {
        if (from.renameTo(to)) return true;
        fail(new java.io.IOException("could not rename " + from + " to " + to));
        return false;
    }

    public static void touch(File f, long time) {
        if (!f.setLastModified(time)) fail(new java.io.IOException("could not set time of " + f));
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
        } catch (RuntimeException e) { fail(e); }
        return out.toArray(new java.io.File[0]);
    }

    public static byte[] random(int n) { byte[] b = new byte[n]; RNG.nextBytes(b); return b; }
}
