/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.fw;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;

import java.net.InetAddress;

/** What DNS this phone is using right now, in plain words, for the Home screen. */
public final class NetStatus {
    private NetStatus() { }

    /** {title, detail}: e.g. {"Cloudflare", "Checked by Groveguard first, then sent encrypted"}. */
    public static String[] dns(Context c) {
        if (bypassed(c)) {
            String h = PrivateDns.host(c);
            return new String[]{h == null ? "Private DNS" : h, "Android's Private DNS is on, so lookups skip Groveguard's filter"};
        }
        if (Dns.mode(c) == Dns.FILTER && Dns.running()) {
            String up = upstream(c);
            return new String[]{up, "Asked encrypted, then checked by Groveguard's filter"};
        }
        if (PrivateDns.HOST.equals(PrivateDns.mode(c))) {
            String h = PrivateDns.host(c);
            return new String[]{h == null || h.isEmpty() ? "Private DNS" : h, "Android's Private DNS (encrypted) · not checked by Groveguard"};
        }
        String net = networkDns(c);
        boolean auto = PrivateDns.AUTO.equals(PrivateDns.mode(c));
        return new String[]{net == null ? "Your network's DNS" : net,
                (net == null ? "From your Wi‑Fi or mobile network" : "From your Wi‑Fi or mobile network") + (auto ? " · encrypted only if it supports it" : " · not encrypted")};
    }

    /** The filter is running but Android's Private DNS (a hostname) sends lookups around it. */
    public static boolean bypassed(Context c) {
        return Dns.mode(c) == Dns.FILTER && Dns.running() && PrivateDns.HOST.equals(PrivateDns.mode(c));
    }

    /** "Working · last lookup 3 s ago", or why not. */
    public static String health(Context c) {
        if (!(Dns.mode(c) == Dns.FILTER && Dns.running())) return null;
        if (bypassed(c)) return "Not working — Android's Private DNS goes around the filter";
        long t = Dns.lastQuery;
        if (t == 0) return "Waiting for the first lookup…";
        long s = (System.currentTimeMillis() - t) / 1000;
        return "Working · last lookup " + (s < 60 ? s + " s" : s / 60 + " min") + " ago";
    }

    /** The provider the filter sends lookups to. */
    public static String upstream(Context c) {
        if (PrivateDns.viaFilter(c)) { String h = PrivateDns.chosenHost(c); if (h != null && !h.isEmpty()) return h; }
        return Dns.providerName(c);
    }

    /** DNS servers of the real (non-VPN) network, e.g. "192.168.1.1, 8.8.8.8". */
    public static String networkDns(Context c) {
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                if (nc == null || nc.hasTransport(NetworkCapabilities.TRANSPORT_VPN) || !nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue;
                LinkProperties lp = cm.getLinkProperties(n);
                if (lp == null) continue;
                StringBuilder sb = new StringBuilder();
                for (InetAddress a : lp.getDnsServers()) {
                    if (sb.length() > 0) sb.append(", ");
                    sb.append(a.getHostAddress());
                    if (sb.length() > 40) break;
                }
                if (sb.length() > 0) return sb.toString();
            }
        } catch (Exception ignored) { }
        return null;
    }
}
