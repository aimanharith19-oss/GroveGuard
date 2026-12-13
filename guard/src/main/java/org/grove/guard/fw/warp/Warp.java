/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.fw.warp;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.grove.guard.Prefs;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Cloudflare WARP account: free registration, optional WARP+ key, and the WireGuard settings it hands out. */
public final class Warp {
    /** Guards the class-wide state (a private lock: other code can't hold it). */
    private static final Object CLASS_LOCK = new Object();

    private Warp() { }

    public static final String ON = "warp_on", KEY = "warp_license";
    private static final String API = "https://api.cloudflareclient.com/v0a1922", PRIV = "warp_priv", ID = "warp_id", TOKEN = "warp_token",
            PEER = "warp_peer", EP = "warp_endpoint", V4 = "warp_v4", V6 = "warp_v6", RES = "warp_reserved", PLUS = "warp_plus", TYPE = "warp_type";
    public static final String DEFAULT_PEER = "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo=";

    public static boolean on(Context c) { return Prefs.on(c, ON, false) && android.os.Build.VERSION.SDK_INT >= 28; }
    public static boolean registered(Context c) { return Prefs.str(c, TOKEN, null) != null; }
    public static boolean plus(Context c) { return Prefs.on(c, PLUS, false); }
    public static String type(Context c) { return Prefs.str(c, TYPE, null); }
    public static String key(Context c) { return Prefs.str(c, KEY, ""); }
    public static String v4(Context c) { return Prefs.str(c, V4, "172.16.0.2"); }
    public static String v6(Context c) { return Prefs.str(c, V6, null); }
    public static byte[] priv(Context c) { return Base64.decode(Prefs.str(c, PRIV, ""), Base64.NO_WRAP); }
    public static byte[] peer(Context c) { return Base64.decode(Prefs.str(c, PEER, DEFAULT_PEER), Base64.DEFAULT); }
    public static byte[] reserved(Context c) { String r = Prefs.str(c, RES, null); return r == null ? null : Base64.decode(r, Base64.DEFAULT); }

    private static final int[] PORTS = {2408, 500, 1701, 4500, 854, 908, 1002, 2506, 3138, 8854};

    /** Where to send WireGuard packets, IPv4 first, over several ports in case one is blocked (resolved outside the VPN). */
    public static java.util.List<InetSocketAddress> endpoints(Context c) {
        java.util.List<InetAddress> hosts = new java.util.ArrayList<>();
        String ep = Prefs.str(c, EP, "engage.cloudflareclient.com:2408");
        int k = ep.lastIndexOf(':');
        try { for (InetAddress a : InetAddress.getAllByName(k > 0 ? ep.substring(0, k) : ep)) if (a instanceof java.net.Inet4Address) hosts.add(a); } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
        for (String ip : new String[]{"162.159.192.1", "162.159.193.10", "188.114.97.1"}) try { InetAddress a = InetAddress.getByName(ip); if (!hosts.contains(a)) hosts.add(a); } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
        java.util.List<InetSocketAddress> out = new java.util.ArrayList<>();
        for (int port : PORTS) for (InetAddress h : hosts) out.add(new InetSocketAddress(h, port));
        // last working one first
        String ok = Prefs.str(c, "warp_ok_ep", null);
        if (ok != null) for (int i = 0; i < out.size(); i++) {
            InetSocketAddress a = out.get(i);
            if ((a.getAddress().getHostAddress() + ":" + a.getPort()).equals(ok)) { out.remove(i); out.add(0, a); break; }
        }
        return out;
    }

    /** Creates a free WARP account (once) and applies a saved WARP+ key. Network: call off the main thread. Null = OK. */
    public static String ensure(Context c) { synchronized (CLASS_LOCK) {
        try {
            if (!registered(c)) {
                byte[] pk = X25519.newPrivate();
                SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.000'Z'", Locale.ROOT); f.setTimeZone(TimeZone.getTimeZone("UTC"));
                JSONObject body = new JSONObject().put("install_id", "").put("fcm_token", "").put("tos", f.format(new Date()))
                        .put("key", Base64.encodeToString(X25519.publicOf(pk), Base64.NO_WRAP)).put("type", "Android").put("model", "Groveguard").put("locale", "en_US");
                JSONObject r = call("POST", "/reg", null, body);
                JSONObject cfg = r.getJSONObject("config");
                SharedPreferences.Editor e = Prefs.sp(c).edit()
                        .putString(PRIV, Base64.encodeToString(pk, Base64.NO_WRAP)).putString(ID, r.getString("id")).putString(TOKEN, r.getString("token"));
                saveConfig(e, cfg);
                e.apply();
                org.grove.guard.Events.add(org.grove.guard.Events.FW, "WARP account created", "Free Cloudflare WARP");
                String k = key(c);
                if (!k.isEmpty()) setKey(c, k);
                else try { refresh(c); } catch (Exception e2) { android.util.Log.w("GroveWARP", "account refresh failed", e2); }
            }
            return null;
        } catch (Exception e) {
            android.util.Log.w("GroveWARP", "register failed", e);
            return "Couldn't reach Cloudflare WARP: " + e.getMessage();
        }
    } }

    /** Applies a WARP+ key ("" = back to free WARP). Null = OK, else what went wrong. */
    public static String setKey(Context c, String key) { synchronized (CLASS_LOCK) {
        key = key == null ? "" : key.trim();
        Prefs.sp(c).edit().putString(KEY, key).apply();
        if (!registered(c)) return ensure(c);
        try {
            if (!key.isEmpty()) call("PUT", "/reg/" + Prefs.str(c, ID, "") + "/account", Prefs.str(c, TOKEN, ""), new JSONObject().put("license", key));
            refresh(c);
            if (!key.isEmpty() && !plus(c)) return "Cloudflare accepted the key but WARP+ isn't on for it (no data left, or the key is used on too many devices)";
            org.grove.guard.Events.add(org.grove.guard.Events.FW, plus(c) ? "WARP+ on" : "WARP key saved", "Cloudflare WARP");
            return null;
        } catch (Exception e) {
            String m = e.getMessage();
            return m != null && m.contains("403") ? "Cloudflare refused this key — check it, or it's on too many devices (max 5)" : "Couldn't apply the key: " + m;
        }
    } }

    /** Reads the account (WARP or WARP+) and the latest connection settings. */
    public static void refresh(Context c) throws Exception {
        String id = Prefs.str(c, ID, ""), tok = Prefs.str(c, TOKEN, "");
        JSONObject a = call("GET", "/reg/" + id + "/account", tok, null);
        SharedPreferences.Editor e = Prefs.sp(c).edit().putBoolean(PLUS, a.optBoolean("warp_plus", false) && !"free".equals(a.optString("account_type", "free"))).putString(TYPE, a.optString("account_type", "free"));
        try { saveConfig(e, call("GET", "/reg/" + id, tok, null).getJSONObject("config")); } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
        e.apply();
    }

    /** Forgets the account (a fresh one is made next time). */
    public static void reset(Context c) {
        Prefs.sp(c).edit().remove(PRIV).remove(ID).remove(TOKEN).remove(PEER).remove(EP).remove(V4).remove(V6).remove(RES).remove(PLUS).remove(TYPE).apply();
    }

    private static void saveConfig(SharedPreferences.Editor e, JSONObject cfg) throws Exception {
        JSONObject peer = cfg.getJSONArray("peers").getJSONObject(0);
        e.putString(PEER, peer.optString("public_key", DEFAULT_PEER));
        JSONObject ep = peer.optJSONObject("endpoint");
        if (ep != null) e.putString(EP, ep.optString("host", "engage.cloudflareclient.com:2408"));
        JSONObject ad = cfg.getJSONObject("interface").getJSONObject("addresses");
        e.putString(V4, ad.optString("v4", "172.16.0.2"));
        if (ad.has("v6")) e.putString(V6, ad.getString("v6"));
        String cid = cfg.optString("client_id", "");
        if (!cid.isEmpty()) e.putString(RES, cid);
    }

    private static JSONObject call(String method, String path, String token, JSONObject body) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(API + path).openConnection();
        h.setRequestMethod(method);
        h.setConnectTimeout(10_000); h.setReadTimeout(15_000);
        h.setRequestProperty("User-Agent", "okhttp/3.12.1");
        h.setRequestProperty("CF-Client-Version", "a-6.3-1922");
        h.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        if (token != null) h.setRequestProperty("Authorization", "Bearer " + token);
        if (body != null) { h.setDoOutput(true); try (OutputStream o = h.getOutputStream()) { o.write(body.toString().getBytes("UTF-8")); } }
        int code = h.getResponseCode();
        InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        if (in != null) { byte[] buf = new byte[8192]; int n; while ((n = in.read(buf)) > 0) b.write(buf, 0, n); in.close(); }
        if (code >= 400) throw new java.io.IOException("HTTP " + code);
        String s = b.toString("UTF-8");
        return s.isEmpty() ? new JSONObject() : new JSONObject(s);
    }
}
