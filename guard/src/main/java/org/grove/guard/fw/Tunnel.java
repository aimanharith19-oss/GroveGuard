/*
 * Bastion — malware scanner, link guard and network filter for Android.
 * Copyright (C) 2026 Bastion contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.fw;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;

import org.grove.guard.App;
import org.grove.guard.Io;
import org.grove.guard.Prefs;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Tunneling: websites, addresses and the home network that go around Bastion's VPN. Their names are asked from the
 * network's own DNS (your router), nothing is blocked, and with WARP or WireGuard on their traffic stays out of the tunnel.
 * (Apps that go around it are in {@link Dns#bypass}.)
 */
public final class Tunnel {
    private Tunnel() { }

    public static final String SITES = "tunnel_sites", LOCAL = "tunnel_local";
    /** "site|address" pairs met so far: a tunnel only knows addresses, so WARP and WireGuard need them. */
    private static final String MET = "tunnel_met";
    private static final Object LOCK = new Object();

    /** Private and link-local ranges: routers, printers, TVs, anything on your own Wi-Fi. */
    static final String[] PRIVATE = {"10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "169.254.0.0/16", "224.0.0.0/4", "255.255.255.255/32", "fc00::/7", "fe80::/10", "ff00::/8"};
    private static final String[] LOCAL_ENDS = {".local", ".lan", ".home", ".localdomain", ".home.arpa", ".router", ".internal", ".fritz.box"};
    /** Names that routers answer themselves: only the router's own DNS knows the right address. */
    private static final Set<String> ROUTERS = new HashSet<>(Arrays.asList("fritz.box", "tplinkwifi.net", "tplinklogin.net", "tplinkrepeater.net", "tplinkmodem.net", "tplinkap.net", "tplinkdeco.net",
            "router.asus.com", "asusrouter.com", "repeater.asus.com", "routerlogin.net", "routerlogin.com", "orbilogin.com", "orbilogin.net", "mywifiext.net", "miwifi.com", "router.miwifi.com",
            "tendawifi.com", "linksyssmartwifi.com", "myrouter.local", "mwlogin.net", "mwlogin.com", "melogin.cn", "falogin.cn", "re.tendawifi.com", "my.keenetic.net", "speedport.ip", "zte.home", "mobile.hotspot", "homerouter.cpe", "hi.link"));

    public static List<String> sites(Context c) { return new ArrayList<>(new TreeSet<>(Prefs.set(c, SITES))); }

    /** The home network goes around the VPN (on unless you switch it off). */
    public static boolean local(Context c) { return Prefs.on(c, LOCAL, true); }

    public static void setLocal(Context c, boolean on) { Prefs.set(c, LOCAL, on); Dns.changed(c); }

    /** Adds one site or address. Returns it as stored, or null when it isn't one. */
    public static String add(final Context ctx, String typed) {
        final Context c = ctx.getApplicationContext();
        final String s = clean(typed);
        if (s == null) return null;
        synchronized (LOCK) { Set<String> all = Prefs.set(c, SITES); all.add(s); Prefs.set(c, SITES, all); }
        App.IO.execute(new Runnable() { @Override public void run() { // learn its addresses first, so the new tunnel already leaves them out
            if (range(s) == null) for (String h : new String[]{s, "www." + s}) try { met(c, h, Arrays.asList(Dns.lookup(h, "Bastion"))); }
            catch (UnknownHostException e) { android.util.Log.i("GroveDNS", "no address for " + h); } // e.g. no www: nothing to leave out
            catch (java.io.IOException e) { Io.fail(e); }
            Dns.changed(c);
        } });
        return s;
    }

    public static void remove(Context c, String site) {
        synchronized (LOCK) {
            Set<String> all = Prefs.set(c, SITES); all.remove(site); Prefs.set(c, SITES, all);
            Set<String> m = Prefs.set(c, MET), keep = new HashSet<>();
            for (String x : m) if (!x.startsWith(site + "|")) keep.add(x);
            Prefs.set(c, MET, keep);
        }
        Dns.changed(c);
    }

    /** example.com, a full link, 192.168.1.1, 192.168.1.1:8080 or a range like 192.168.1.0/24 → what is stored; null = not an address. */
    static String clean(String t) {
        if (t == null) return null;
        String s = t.trim().toLowerCase(Locale.ROOT);
        if (s.matches("[0-9a-f:.]+/\\d{1,3}") && range(s) != null) return s;
        int i = s.indexOf("://");
        if (i >= 0) s = s.substring(i + 3);
        s = s.split("[/?#]", 2)[0];
        s = s.substring(s.indexOf('@') + 1);
        if (s.startsWith("[")) { int e = s.indexOf(']'); if (e < 0) return null; s = s.substring(1, e); }
        else if (s.indexOf(':') >= 0 && s.indexOf(':') == s.lastIndexOf(':')) s = s.substring(0, s.indexOf(':')); // port
        if (s.startsWith("*.")) s = s.substring(2);
        if (s.startsWith("www.") && s.indexOf('.', 4) > 0) s = s.substring(4);
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        if (isIp(s)) return s;
        if (s.matches("[0-9.]*")) return null; // half an address
        try { s = java.net.IDN.toASCII(s).toLowerCase(Locale.ROOT); } catch (IllegalArgumentException e) { return null; }
        return s.length() <= 253 && s.matches("[a-z0-9_]([a-z0-9_-]*[a-z0-9_])?(\\.[a-z0-9_]([a-z0-9_-]*[a-z0-9_])?)*") ? s : null;
    }

    // ---------------------------------------------------------------- who goes around

    /** This site or address goes around the VPN and every filter. */
    public static boolean skips(Context c, String host) {
        if (host == null || host.isEmpty()) return false;
        String h = host.toLowerCase(Locale.ROOT);
        if (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        if (isIp(h)) return (local(c) && in(h, PRIVATE)) || in(h, Prefs.set(c, SITES).toArray(new String[0]));
        return (local(c) && localName(h)) || siteOf(c, h) != null;
    }

    /** Names only the home network knows. */
    static boolean localName(String h) {
        if (h.indexOf('.') < 0 || ROUTERS.contains(h)) return true;
        for (String e : LOCAL_ENDS) if (h.endsWith(e)) return true;
        return false;
    }

    /** The listed site covering this name (itself or a parent), or null. */
    private static String siteOf(Context c, String h) {
        Set<String> s = Prefs.set(c, SITES);
        if (s.isEmpty()) return null;
        for (String x = h; ; ) {
            if (s.contains(x)) return x;
            int d = x.indexOf('.');
            if (d < 0) return null;
            x = x.substring(d + 1);
        }
    }

    /** Remembers a listed site's addresses. True when there are new ones (a running WARP/WireGuard tunnel must leave them out). */
    static boolean met(Context c, String host, List<InetAddress> addrs) {
        String site = siteOf(c, host);
        if (site == null || addrs.isEmpty()) return false;
        synchronized (LOCK) {
            Set<String> m = Prefs.set(c, MET);
            List<String> mine = new ArrayList<>();
            for (String x : m) if (x.startsWith(site + "|")) mine.add(x);
            boolean fresh = false;
            for (InetAddress a : addrs) if (!a.isAnyLocalAddress() && !a.isLoopbackAddress() && !m.contains(site + "|" + a.getHostAddress())) {
                if (!fresh && mine.size() > 60) m.removeAll(mine); // big sites change addresses all the time: start over
                fresh = true;
                m.add(site + "|" + a.getHostAddress());
            }
            if (fresh) Prefs.set(c, MET, m);
            return fresh;
        }
    }

    /** What the tunnel must leave out. {@code ownLan}: only the Wi-Fi's own ranges (a WireGuard server may use other private ones). */
    static List<String> outside(Context c, boolean ownLan) {
        Set<String> out = new java.util.LinkedHashSet<>();
        if (local(c)) out.addAll(ownLan ? lan(c) : Arrays.asList(PRIVATE));
        for (String s : Prefs.set(c, SITES)) if (range(s) != null) out.add(s.indexOf('/') < 0 ? s + (s.indexOf(':') < 0 ? "/32" : "/128") : s);
        for (String x : Prefs.set(c, MET)) { String a = x.substring(x.indexOf('|') + 1); out.add(a + (a.indexOf(':') < 0 ? "/32" : "/128")); }
        return new ArrayList<>(out);
    }

    /** Hosts browsers should not send to Bastion's HTTPS filter at all (Android's exclusion list). */
    static List<String> noProxy(Context c) {
        List<String> l = new ArrayList<>();
        l.add("localhost"); l.add("127.*");
        if (local(c)) {
            l.add("10.*"); l.add("192.168.*"); l.add("169.254.*");
            for (int i = 16; i < 32; i++) l.add("172." + i + ".*");
            for (String e : LOCAL_ENDS) l.add("*" + e);
            for (String r : ROUTERS) { l.add(r); }
        }
        for (String s : sites(c)) if (s.indexOf('/') < 0 && s.indexOf(':') < 0 && s.indexOf('_') < 0) { l.add(s); if (!isIp(s)) l.add("*." + s); }
        return l;
    }

    // ---------------------------------------------------------------- the home network

    private static List<LinkProperties> homeLinks(Context c) {
        List<LinkProperties> l = new ArrayList<>();
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            LinkProperties lp = cm.getLinkProperties(n);
            if (nc != null && lp != null && !nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    && (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) l.add(lp);
        }
        return l;
    }

    /** The router's address on this Wi-Fi, or null (mobile data). */
    public static String router(Context c) {
        for (LinkProperties lp : homeLinks(c)) for (RouteInfo r : lp.getRoutes())
            if (r.isDefaultRoute() && r.getGateway() instanceof Inet4Address && !r.getGateway().isAnyLocalAddress()) return r.getGateway().getHostAddress();
        return null;
    }

    /** The ranges of the Wi-Fi the phone is on. */
    static List<String> lan(Context c) {
        List<String> l = new ArrayList<>();
        for (LinkProperties lp : homeLinks(c)) for (RouteInfo r : lp.getRoutes()) if (!r.isDefaultRoute()) l.add(r.getDestination().toString());
        java.util.Collections.sort(l);
        return l;
    }

    // ---------------------------------------------------------------- addresses

    public static boolean isIp(String s) {
        if (s.indexOf(':') >= 0) return s.matches("[0-9a-f:.]{2,45}") && bytes(s) != null;
        if (!s.matches("\\d{1,3}(\\.\\d{1,3}){3}")) return false;
        for (String p : s.split("\\.")) if (Integer.parseInt(p) > 255) return false;
        return true;
    }

    /** Never looks anything up: only for text that already is an address. */
    private static byte[] bytes(String ip) { try { return InetAddress.getByName(ip).getAddress(); } catch (UnknownHostException e) { return null; } }

    /** {address bytes, bits} of an address or a range, or null. */
    static Object[] range(String s) {
        int i = s.indexOf('/');
        String ip = i < 0 ? s : s.substring(0, i);
        if (!isIp(ip)) return null;
        byte[] b = bytes(ip);
        int bits = b.length * 8;
        if (i >= 0) { try { bits = Integer.parseInt(s.substring(i + 1)); } catch (NumberFormatException e) { return null; } if (bits < 1 || bits > b.length * 8) return null; }
        return new Object[]{mask(b, bits), bits};
    }

    private static byte[] mask(byte[] b, int bits) {
        byte[] r = b.clone();
        for (int i = bits; i < r.length * 8; i++) r[i >> 3] &= (byte) ~(0x80 >> (i & 7));
        return r;
    }

    /** a/ab contains b/bb. */
    private static boolean covers(byte[] a, int ab, byte[] b, int bb) { return a.length == b.length && ab <= bb && Arrays.equals(mask(b, ab), mask(a, ab)); }

    static boolean in(String ip, String[] ranges) {
        byte[] b = bytes(ip);
        if (b == null) return false;
        for (String r : ranges) { Object[] x = range(r); if (x != null && covers((byte[]) x[0], (Integer) x[1], b, b.length * 8)) return true; }
        return false;
    }

    /** The route without the given ranges, as the fewest routes that cover the rest (Android 12 and older can't leave ranges out itself). */
    static List<String> without(String route, List<String> out) {
        Object[] r = range0(route);
        List<Object[]> x = new ArrayList<>();
        for (String o : out) { Object[] y = range(o); if (y != null) x.add(y); }
        List<String> l = new ArrayList<>();
        cut((byte[]) r[0], (Integer) r[1], x, l);
        return l;
    }

    private static Object[] range0(String s) { return s.endsWith("/0") ? new Object[]{new byte[s.indexOf(':') >= 0 ? 16 : 4], 0} : range(s); }

    private static void cut(byte[] net, int bits, List<Object[]> out, List<String> l) {
        List<Object[]> inside = new ArrayList<>();
        for (Object[] o : out) {
            if (covers((byte[]) o[0], (Integer) o[1], net, bits)) return;
            if (covers(net, bits, (byte[]) o[0], (Integer) o[1])) inside.add(o);
        }
        if (inside.isEmpty()) {
            try { l.add(InetAddress.getByAddress(net).getHostAddress() + "/" + bits); } catch (UnknownHostException e) { Io.fail(e); }
            return;
        }
        byte[] hi = net.clone();
        hi[bits >> 3] |= (byte) (0x80 >> (bits & 7));
        cut(net, bits + 1, inside, l);
        cut(hi, bits + 1, inside, l);
    }
}
