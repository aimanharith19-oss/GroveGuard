/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.fw;

import android.content.Context;

import org.grove.guard.Prefs;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The NextDNS account API (https://nextdns.github.io/api/), used the way ADNS does: profiles, statistics, the query
 * log, allow/deny lists, security/privacy/parental settings, rewrites. Your API key stays on the phone.
 * Every call is blocking; run it off the main thread.
 */
public final class NextDns {
    /** Guards the class-wide state (a private lock: other code can't hold it). */
    private static final Object CLASS_LOCK = new Object();

    private NextDns() { }

    public static final String KEY = "nextdns_api_key", PROFILE = "nextdns_profile", PROFILE_NAME = "nextdns_profile_name";
    private static final String BASE = "https://api.nextdns.io/";

    public static final class Error extends Exception { public final int code; Error(int code, String m) { super(m); this.code = code; } }

    public static String key(Context c) { return Prefs.str(c, KEY, "").trim(); }

    public static String profile(Context c) { return Prefs.str(c, PROFILE, "").trim(); }

    public static boolean linked(Context c) { return !key(c).isEmpty(); }

    /** Calls the API. method GET/POST/PATCH/DELETE; body may be null. Returns the JSON reply (empty object for 204). */
    public static JSONObject call(Context c, String method, String path, Object body) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(BASE + path).openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(20000);
        h.setRequestMethod(method); // Android's HttpURLConnection accepts PATCH
        h.setRequestProperty("X-Api-Key", key(c));
        h.setRequestProperty("Accept", "application/json");
        if (body != null) {
            h.setDoOutput(true);
            h.setRequestProperty("Content-Type", "application/json");
            try (OutputStream os = h.getOutputStream()) { os.write(body.toString().getBytes("UTF-8")); }
        }
        int code = h.getResponseCode();
        InputStream is = code >= 400 ? h.getErrorStream() : h.getInputStream();
        String txt = "";
        if (is != null) {
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"))) {
                char[] buf = new char[8192];
                int n;
                while ((n = br.read(buf)) > 0) sb.append(buf, 0, n);
            }
            txt = sb.toString();
        }
        h.disconnect();
        JSONObject o = txt.trim().startsWith("{") ? new JSONObject(txt) : new JSONObject();
        if (code == 401 || code == 403) throw new Error(code, "NextDNS didn't accept the API key");
        if (code >= 400 || o.has("errors")) {
            String m = "NextDNS error " + code;
            JSONArray errs = o.optJSONArray("errors");
            if (errs != null && errs.length() > 0) {
                JSONObject e = errs.optJSONObject(0);
                if (e != null) m = e.optString("detail", e.optString("code", m));
            }
            throw new Error(code, m);
        }
        return o;
    }

    public static JSONObject get(Context c, String path) throws Exception { return call(c, "GET", path, null); }

    /** NextDNS addresses list items by "hex:" + the item's UTF-8 bytes in hex. */
    public static String hexId(String id) {
        StringBuilder sb = new StringBuilder("hex:");
        try { for (byte b : id.getBytes("UTF-8")) sb.append(String.format(Locale.ROOT, "%02x", b & 0xFF)); } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
        return sb.toString();
    }

    public static String p(Context c) { return "profiles/" + profile(c) + "/"; }

    // ---------------------------------------------------------------- query log → Activity

    private static final String LOG_FILE = "nextdns-log.jsonl";
    private static final int KEEP = 5000;
    private static final SimpleDateFormat ISO = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT);
    static { ISO.setTimeZone(TimeZone.getTimeZone("UTC")); }

    public static File logFile(Context c) { return new File(c.getFilesDir(), LOG_FILE); }

    private static long parseTime(String ts) {
        try { synchronized (ISO) { return ISO.parse(ts.length() > 19 ? ts.substring(0, 19) : ts).getTime(); } } catch (Exception e) { return 0; }
    }

    /** Downloads the newest entries of the NextDNS query log and keeps the new ones for Activity. Returns how many were added. */
    public static int syncLog(Context c) { synchronized (CLASS_LOCK) {
        if (!linked(c) || profile(c).isEmpty()) return 0;
        long since = Prefs.sp(c).getLong("nextdns_log_last", 0);
        List<String> lines = new ArrayList<>();
        long newest = since;
        try {
            JSONArray data = get(c, p(c) + "logs?limit=500").optJSONArray("data");
            if (data == null) return 0;
            for (int i = data.length() - 1; i >= 0; i--) {
                JSONObject e = data.getJSONObject(i);
                long t = parseTime(e.optString("timestamp"));
                if (t <= since) continue;
                newest = Math.max(newest, t);
                StringBuilder why = new StringBuilder();
                JSONArray rs = e.optJSONArray("reasons");
                if (rs != null) for (int k = 0; k < rs.length(); k++) { if (why.length() > 0) why.append(", "); why.append(rs.getJSONObject(k).optString("name")); }
                JSONObject dev = e.optJSONObject("device");
                lines.add(new JSONObject().put("t", t).put("host", e.optString("domain", e.optString("root")))
                        .put("blocked", "blocked".equalsIgnoreCase(e.optString("status")))
                        .put("why", why.toString()).put("device", dev == null ? e.optString("clientIp", "") : dev.optString("name", "")).toString());
            }
        } catch (Exception e) { return 0; }
        if (lines.isEmpty()) return 0;
        File f = logFile(c);
        List<String> all = new ArrayList<>();
        if (f.exists()) try (BufferedReader br = new BufferedReader(new FileReader(f))) { String l; while ((l = br.readLine()) != null) if (!l.isEmpty()) all.add(l); } catch (RuntimeException ignored) { org.grove.guard.Io.quiet(ignored); }
        all.addAll(lines);
        if (all.size() > KEEP) all = all.subList(all.size() - KEEP, all.size());
        try (FileWriter w = new FileWriter(f)) { for (String l : all) { w.write(l); w.write('\n'); } } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
        Prefs.sp(c).edit().putLong("nextdns_log_last", newest).apply();
        return lines.size();
    } }
}
