/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.fw.warp;

import android.content.Context;
import android.util.Base64;

import org.grove.guard.Prefs;
import org.json.JSONArray;
import org.json.JSONObject;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Your own WireGuard tunnels (Mullvad, Proton, a home server…), imported from a standard .conf file. One runs at a time. */
public final class Profiles {
    private Profiles() { }
    private static final String LIST = "wg_profiles", ACTIVE = "wg_active";

    public static final class Profile {
        public String name, endpoint;
        public byte[] priv, peer, psk;
        public final List<String> addresses = new ArrayList<>(), allowed = new ArrayList<>(), dns = new ArrayList<>();
        public int mtu = 1280, keepalive;
        public boolean full() { for (String a : allowed) if (a.startsWith("0.0.0.0/0") || a.startsWith("::/0")) return true; return allowed.isEmpty(); }
    }

    /** Reads a WireGuard config. Throws with a plain reason when something needed is missing. */
    public static Profile parse(String name, String conf) throws Exception {
        Profile p = new Profile();
        p.name = name;
        String sec = "";
        for (String raw : conf.split("\\r?\\n")) {
            String l = raw.trim();
            int hash = l.indexOf('#'); if (hash >= 0) l = l.substring(0, hash).trim();
            if (l.isEmpty()) continue;
            if (l.startsWith("[")) { sec = l.toLowerCase(Locale.ROOT); continue; }
            int eq = l.indexOf('=');
            if (eq < 0) continue;
            String k = l.substring(0, eq).trim().toLowerCase(Locale.ROOT), v = l.substring(eq + 1).trim();
            if (sec.equals("[interface]")) {
                if (k.equals("privatekey")) p.priv = key(v, "PrivateKey");
                else if (k.equals("address")) for (String a : v.split(",")) p.addresses.add(a.trim());
                else if (k.equals("dns")) for (String a : v.split(",")) p.dns.add(a.trim());
                else if (k.equals("mtu")) p.mtu = Math.max(1100, Math.min(1500, Integer.parseInt(v)));
            } else if (sec.equals("[peer]")) {
                if (p.peer != null && k.equals("publickey")) continue; // only the first peer is used
                if (k.equals("publickey")) p.peer = key(v, "PublicKey");
                else if (k.equals("presharedkey")) p.psk = key(v, "PresharedKey");
                else if (k.equals("endpoint")) p.endpoint = v;
                else if (k.equals("allowedips")) for (String a : v.split(",")) p.allowed.add(a.trim());
                else if (k.equals("persistentkeepalive")) p.keepalive = Integer.parseInt(v);
            }
        }
        if (p.priv == null) throw new Exception("No PrivateKey in [Interface]");
        if (p.peer == null) throw new Exception("No PublicKey in [Peer]");
        if (p.endpoint == null) throw new Exception("No Endpoint in [Peer]");
        if (p.addresses.isEmpty()) throw new Exception("No Address in [Interface]");
        return p;
    }

    private static byte[] key(String v, String what) throws Exception {
        byte[] b = Base64.decode(v, Base64.DEFAULT);
        if (b.length != 32) throw new Exception(what + " isn't a WireGuard key");
        return b;
    }

    public static List<Profile> all(Context c) {
        List<Profile> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(Prefs.str(c, LIST, "[]"));
            for (int i = 0; i < a.length(); i++) { JSONObject o = a.getJSONObject(i); try { out.add(parse(o.getString("name"), o.getString("conf"))); } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); } }
        } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
        return out;
    }

    /** Adds (or replaces, by name). Returns the error, or null. */
    public static String save(Context c, String name, String conf) {
        try { parse(name, conf); } catch (Exception e) { return e.getMessage(); }
        try {
            JSONArray a = new JSONArray(Prefs.str(c, LIST, "[]")), n = new JSONArray();
            for (int i = 0; i < a.length(); i++) if (!a.getJSONObject(i).getString("name").equals(name)) n.put(a.getJSONObject(i));
            n.put(new JSONObject().put("name", name).put("conf", conf));
            Prefs.sp(c).edit().putString(LIST, n.toString()).apply();
            return null;
        } catch (Exception e) { return e.getMessage(); }
    }

    public static void delete(Context c, String name) {
        try {
            JSONArray a = new JSONArray(Prefs.str(c, LIST, "[]")), n = new JSONArray();
            for (int i = 0; i < a.length(); i++) if (!a.getJSONObject(i).getString("name").equals(name)) n.put(a.getJSONObject(i));
            Prefs.sp(c).edit().putString(LIST, n.toString()).apply();
            if (name.equals(activeName(c))) setActive(c, null);
        } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
    }

    public static String activeName(Context c) { String n = Prefs.str(c, ACTIVE, ""); return n.isEmpty() ? null : n; }

    /** Turns a profile on (WARP goes off: one tunnel at a time), or all off with null. */
    public static void setActive(Context c, String name) {
        Prefs.sp(c).edit().putString(ACTIVE, name == null ? "" : name).apply();
        if (name != null) Prefs.set(c, Warp.ON, false);
    }

    public static Profile active(Context c) {
        String n = activeName(c);
        if (n == null) return null;
        for (Profile p : all(c)) if (p.name.equals(n)) return p;
        return null;
    }

    /** The server's addresses (IPv4 first). Blocking: resolves names. */
    public static List<InetSocketAddress> endpoints(Profile p) {
        List<InetSocketAddress> out = new ArrayList<>();
        String ep = p.endpoint;
        int k = ep.lastIndexOf(':');
        String host = k > 0 ? ep.substring(0, k) : ep;
        int port = k > 0 ? Integer.parseInt(ep.substring(k + 1)) : 51820;
        if (host.startsWith("[")) host = host.substring(1, host.length() - 1);
        try {
            InetAddress[] all = InetAddress.getAllByName(host);
            for (InetAddress a : all) if (a instanceof java.net.Inet4Address) out.add(new InetSocketAddress(a, port));
            for (InetAddress a : all) if (!(a instanceof java.net.Inet4Address)) out.add(new InetSocketAddress(a, port));
        } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
        return out;
    }
}
