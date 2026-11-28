/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.fw;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;

import org.grove.guard.App;
import org.grove.guard.Events;
import org.grove.guard.MainActivity;
import org.grove.guard.Prefs;
import org.grove.guard.R;
import org.grove.guard.web.WebFilter;
import org.json.JSONObject;

import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * DNS protection, two ways:
 *
 *  - "Groveguard filter": a local VPN that carries ONLY DNS (the address book lookups apps make before connecting).
 *    Every lookup from every app is checked against Groveguard's lists (ads, trackers, dangerous sites, 18+, your
 *    rules), blocked ones get "doesn't exist", the rest are sent encrypted (DNS-over-HTTPS) to the provider you pick,
 *    and every lookup, allowed or blocked, with the app that made it, goes to Activity. Only tiny DNS packets pass
 *    through it, so it costs very little battery (no traffic is tunnelled).
 *  - "Private DNS only": sets Android's own Private DNS to the provider (through Shizuku), like ADNS does. Nothing
 *    runs in Groveguard, but there's no local log: the provider does the blocking.
 */
public final class Dns {
    private Dns() { }

    public static final String MODE = "dns_mode", PROVIDER = "dns_provider", NEXTDNS = "dns_nextdns_id", PREV_PDNS = "dns_prev_private";
    public static final int OFF = 0, FILTER = 1, PRIVATE = 2;

    /** name, DNS-over-HTTPS address, Private DNS host name. */
    public static final String[][] PROVIDERS = {
            {"Cloudflare", "https://cloudflare-dns.com/dns-query", "one.one.one.one"},
            {"Cloudflare for families (blocks malware + 18+)", "https://family.cloudflare-dns.com/dns-query", "family.cloudflare-dns.com"},
            {"Quad9 (blocks malware)", "https://dns.quad9.net/dns-query", "dns.quad9.net"},
            {"AdGuard (blocks ads)", "https://dns.adguard-dns.com/dns-query", "dns.adguard-dns.com"},
            {"AdGuard Family (ads + 18+)", "https://family.adguard-dns.com/dns-query", "family.adguard-dns.com"},
            {"Google", "https://dns.google/dns-query", "dns.google"},
            {"NextDNS (your profile)", "https://dns.nextdns.io/", ".dns.nextdns.io"},
    };

    public static int mode(Context c) { return Prefs.sp(c).getInt(MODE, OFF); }

    public static int provider(Context c) { return Math.min(Prefs.sp(c).getInt(PROVIDER, 1), PROVIDERS.length - 1); }

    static String dohUrl(Context c) {
        int p = provider(c);
        if (p == PROVIDERS.length - 1) return PROVIDERS[p][1] + Prefs.str(c, NEXTDNS, "").trim();
        return PROVIDERS[p][1];
    }

    static String privateHost(Context c) {
        int p = provider(c);
        if (p == PROVIDERS.length - 1) return Prefs.str(c, NEXTDNS, "").trim() + PROVIDERS[p][2];
        return PROVIDERS[p][2];
    }

    public static boolean running() { return Service.instance != null; }

    // ---------------------------------------------------------------- switching

    /** Applies the chosen mode. For FILTER the caller must have VPN consent (VpnService.prepare == null). Returns an error or null. Blocking. */
    public static String apply(Context ctx, int mode) {
        Context c = ctx.getApplicationContext();
        Prefs.sp(c).edit().putInt(MODE, mode).apply();
        if (mode != FILTER) c.stopService(new Intent(c, Service.class));
        if (mode == PRIVATE) {
            String host = privateHost(c);
            if (host.startsWith(".")) return "Enter your NextDNS profile ID first";
            savePrivateDns(c);
            Shell.Result r = Shell.run(c, "settings put global private_dns_mode hostname\nsettings put global private_dns_specifier " + Shell.q(host) + "\n");
            if (r == null) return "Setting Private DNS needs Shizuku. Or set it yourself: Settings → Network → Private DNS → " + host;
            Events.add(Events.FW, "Private DNS set", host);
            return null;
        }
        if (mode == FILTER) {
            // Android's Private DNS (DNS-over-TLS) would go around the filter: switch it off while the filter runs
            savePrivateDns(c);
            String pm = Settings.Global.getString(c.getContentResolver(), "private_dns_mode");
            if ("hostname".equals(pm) && Shell.run(c, "settings put global private_dns_mode opportunistic\n") == null)
                Events.add(Events.ERROR, "Private DNS is on", "It goes around Groveguard's DNS filter. Turn it off: Settings → Network → Private DNS → Automatic.");
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(new Intent(c, Service.class)); else c.startService(new Intent(c, Service.class));
            Events.add(Events.FW, "DNS filter on", "Every lookup is checked and logged in Activity");
            return null;
        }
        restorePrivateDns(c);
        Events.add(Events.FW, "DNS protection off", "");
        return null;
    }

    private static void savePrivateDns(Context c) {
        if (Prefs.sp(c).contains(PREV_PDNS)) return;
        String m = Settings.Global.getString(c.getContentResolver(), "private_dns_mode");
        String s = Settings.Global.getString(c.getContentResolver(), "private_dns_specifier");
        Prefs.set(c, PREV_PDNS, (m == null ? "" : m) + "|" + (s == null ? "" : s));
    }

    private static void restorePrivateDns(Context c) {
        String prev = Prefs.str(c, PREV_PDNS, null);
        if (prev == null) return;
        String[] ps = prev.split("\\|", -1);
        StringBuilder sh = new StringBuilder();
        sh.append(ps[0].isEmpty() ? "settings delete global private_dns_mode\n" : "settings put global private_dns_mode " + Shell.q(ps[0]) + "\n");
        if (ps.length > 1 && !ps[1].isEmpty()) sh.append("settings put global private_dns_specifier ").append(Shell.q(ps[1])).append('\n');
        if (Shell.run(c, sh.toString()) != null) Prefs.sp(c).edit().remove(PREV_PDNS).apply();
    }

    /** After a restart: start the filter again if it was on (consent is remembered by Android). */
    public static void onBoot(Context c) {
        if (mode(c) == FILTER && VpnService.prepare(c) == null) {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(new Intent(c, Service.class)); else c.startService(new Intent(c, Service.class));
        }
    }

    // ---------------------------------------------------------------- the log

    public static final class Entry {
        public final long time;
        public final String host, type, app, why;
        public final boolean blocked;

        Entry(long time, String host, String type, String app, boolean blocked, String why) {
            this.time = time; this.host = host; this.type = type; this.app = app; this.blocked = blocked; this.why = why;
        }
    }

    private static final LinkedList<Entry> LOG = new LinkedList<>();
    private static final int KEEP = 5000;
    private static boolean logLoaded;
    private static int sinceFlush;
    private static long queries, blockedTotal;

    public static long queries() { return queries; }

    public static long blocked() { return blockedTotal; }

    private static File logFile(Context c) { return new File(c.getFilesDir(), "dns-log.jsonl"); }

    public static List<Entry> log(Context c) {
        synchronized (LOG) {
            if (!logLoaded) {
                logLoaded = true;
                try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(new FileInputStream(logFile(c)), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        try {
                            JSONObject o = new JSONObject(line);
                            LOG.addFirst(new Entry(o.getLong("t"), o.getString("h"), o.optString("q"), o.optString("a"), o.optBoolean("b"), o.optString("w")));
                        } catch (Exception ignored) { }
                    }
                    while (LOG.size() > KEEP) LOG.removeLast();
                } catch (Exception ignored) { }
            }
            return new ArrayList<>(LOG);
        }
    }

    public static void clearLog(Context c) {
        synchronized (LOG) { LOG.clear(); logLoaded = true; }
        //noinspection ResultOfMethodCallIgnored
        logFile(c).delete();
    }

    private static void add(Context c, Entry e) {
        synchronized (LOG) {
            if (!logLoaded) log(c);
            // the same name from the same app within 5 seconds counts once (apps repeat lookups a lot)
            Entry last = LOG.isEmpty() ? null : LOG.getFirst();
            if (last != null && last.host.equals(e.host) && last.app.equals(e.app) && e.time - last.time < 5000) return;
            LOG.addFirst(e);
            if (LOG.size() > KEEP) LOG.removeLast();
            if (++sinceFlush >= 25) { sinceFlush = 0; flush(c); }
        }
    }

    private static void flush(Context c) {
        List<Entry> copy = new ArrayList<>(LOG);
        try (BufferedWriter w = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(logFile(c)), StandardCharsets.UTF_8))) {
            for (int i = copy.size() - 1; i >= 0; i--) {
                Entry e = copy.get(i);
                JSONObject o = new JSONObject();
                o.put("t", e.time).put("h", e.host).put("q", e.type).put("a", e.app).put("b", e.blocked).put("w", e.why);
                w.write(o.toString());
                w.write('\n');
            }
        } catch (Exception ignored) { }
    }

    // ---------------------------------------------------------------- the VPN

    public static class Service extends VpnService {
        static volatile Service instance;
        private ParcelFileDescriptor tun;
        private Thread reader;
        private volatile boolean stop;
        private final ExecutorService pool = Executors.newFixedThreadPool(6);
        private static final String V4_ADDR = "10.111.222.1", V4_DNS = "10.111.222.2", V6_ADDR = "fd66:6767::1", V6_DNS = "fd66:6767::2";

        @Override public int onStartCommand(Intent i, int flags, int id) {
            Notification n = new Notification.Builder(this, App.CH_BACKGROUND)
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle("DNS filter on")
                    .setContentText("Checking every app's lookups · " + PROVIDERS[provider(this)][0].replaceAll(" \\(.*", ""))
                    .setOngoing(true)
                    .setContentIntent(PendingIntent.getActivity(this, 9, new Intent(this, MainActivity.class).putExtra("tab", 3), PendingIntent.FLAG_IMMUTABLE))
                    .build();
            if (Build.VERSION.SDK_INT >= 34) startForeground(0x3D5, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(0x3D5, n);
            if (tun == null) start();
            return START_STICKY;
        }

        private void start() {
            try {
                Builder b = new Builder();
                b.setSession("Groveguard DNS filter");
                b.addAddress(V4_ADDR, 32);
                b.addDnsServer(V4_DNS);
                b.addRoute(V4_DNS, 32); // only DNS goes through Groveguard; everything else uses the network directly
                try { b.addAddress(V6_ADDR, 128); b.addDnsServer(V6_DNS); b.addRoute(V6_DNS, 128); } catch (Exception ignored) { }
                b.setBlocking(true);
                b.setMtu(1500);
                try { b.addDisallowedApplication(getPackageName()); } catch (PackageManager.NameNotFoundException ignored) { }
                if (Build.VERSION.SDK_INT >= 29) b.setMetered(false);
                tun = b.establish();
                if (tun == null) { Events.add(Events.ERROR, "DNS filter couldn't start", "Allow Groveguard's VPN connection and try again."); stopSelf(); return; }
            } catch (Exception e) {
                Events.add(Events.ERROR, "DNS filter couldn't start", String.valueOf(e.getMessage()));
                stopSelf();
                return;
            }
            instance = this;
            stop = false;
            android.util.Log.i("GroveDNS", "tunnel up");
            reader = new Thread(new Runnable() { @Override public void run() { loop(); } }, "dns-filter");
            reader.start();
        }

        @Override public void onRevoke() {
            Events.add(Events.FW, "DNS filter stopped", "Another VPN took over, or it was turned off in Android's settings");
            Prefs.sp(this).edit().putInt(MODE, OFF).apply();
            shutdown();
            super.onRevoke();
        }

        @Override public void onDestroy() { shutdown(); super.onDestroy(); }

        private void shutdown() {
            stop = true;
            instance = null;
            try { if (tun != null) tun.close(); } catch (Exception ignored) { }
            tun = null;
            pool.shutdownNow();
            synchronized (LOG) { flush(this); }
            stopForeground(true);
        }

        private void loop() {
            FileInputStream in = new FileInputStream(tun.getFileDescriptor());
            final FileOutputStream out = new FileOutputStream(tun.getFileDescriptor());
            byte[] buf = new byte[32767];
            while (!stop) {
                int n;
                try { n = in.read(buf); } catch (Exception e) { break; }
                if (n <= 0) continue;
                if (queries < 3) android.util.Log.d("GroveDNS", "packet " + n + " bytes, v" + ((buf[0] >> 4) & 0xF));
                final byte[] pkt = java.util.Arrays.copyOf(buf, n);
                try { pool.execute(new Runnable() { @Override public void run() { handle(pkt, out); } }); } catch (Exception ignored) { }
            }
        }

        /** One packet from the tunnel: a DNS question over UDP (IPv4 or IPv6). */
        private void handle(byte[] p, FileOutputStream out) {
            try {
                int ver = (p[0] >> 4) & 0xF, ipHdr, proto;
                if (ver == 4) { ipHdr = (p[0] & 0xF) * 4; proto = p[9] & 0xFF; }
                else if (ver == 6) { ipHdr = 40; proto = p[6] & 0xFF; }
                else return;
                if (proto != 17 || p.length < ipHdr + 8 + 12) return; // UDP only
                int dport = ((p[ipHdr + 2] & 0xFF) << 8) | (p[ipHdr + 3] & 0xFF);
                if (dport != 53) return;
                byte[] q = java.util.Arrays.copyOfRange(p, ipHdr + 8, p.length);
                String[] qq = question(q);
                if (qq == null) return;
                String host = qq[0], type = qq[1];
                String app = appFor(p, ver, ipHdr);
                WebFilter.Verdict v = WebFilter.decideDns(this, host);
                queries++;
                byte[] answer;
                if (v.block) { blockedTotal++; answer = blockedAnswer(q); }
                else answer = forward(q);
                add(this, new Entry(System.currentTimeMillis(), host, type, app, v.block, v.block ? v.why : ""));
                android.util.Log.d("GroveDNS", (v.block ? "blocked " : "allowed ") + host + " " + type + " app=" + app + (answer == null ? " (no answer)" : ""));
                if (answer == null) return;
                byte[] reply = ver == 4 ? wrap4(p, ipHdr, answer) : wrap6(p, answer);
                synchronized (out) { out.write(reply); }
            } catch (Exception ignored) { }
        }

        /** The asked name and record type, or null. */
        private static String[] question(byte[] q) {
            int qd = ((q[4] & 0xFF) << 8) | (q[5] & 0xFF);
            if (qd < 1) return null;
            StringBuilder sb = new StringBuilder();
            int i = 12;
            while (i < q.length) {
                int len = q[i] & 0xFF;
                if (len == 0) { i++; break; }
                if ((len & 0xC0) != 0 || i + 1 + len > q.length) return null;
                if (sb.length() > 0) sb.append('.');
                sb.append(new String(q, i + 1, len, StandardCharsets.US_ASCII));
                i += 1 + len;
            }
            if (i + 2 > q.length) return null;
            int t = ((q[i] & 0xFF) << 8) | (q[i + 1] & 0xFF);
            String type = t == 1 ? "A" : t == 28 ? "AAAA" : t == 65 ? "HTTPS" : t == 5 ? "CNAME" : t == 16 ? "TXT" : t == 12 ? "PTR" : String.valueOf(t);
            return new String[]{sb.toString().toLowerCase(Locale.ROOT), type};
        }

        /** "This name doesn't exist" (NXDOMAIN), echoing the question. */
        private static byte[] blockedAnswer(byte[] q) {
            byte[] r = q.clone();
            r[2] = (byte) (0x80 | (q[2] & 0x79)); // QR=1, keep opcode + RD
            r[3] = (byte) 0x83;                    // RA=1, rcode 3
            r[6] = r[7] = r[8] = r[9] = r[10] = r[11] = 0;
            return r;
        }

        private byte[] forward(byte[] q) {
            HttpURLConnection con = null;
            try {
                con = (HttpURLConnection) new URL(dohUrl(this)).openConnection();
                con.setConnectTimeout(5000);
                con.setReadTimeout(5000);
                con.setDoOutput(true);
                con.setRequestMethod("POST");
                con.setRequestProperty("Content-Type", "application/dns-message");
                con.setRequestProperty("Accept", "application/dns-message");
                try (OutputStream os = con.getOutputStream()) { os.write(q); }
                if (con.getResponseCode() != 200) return null;
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                try (InputStream is = con.getInputStream()) {
                    byte[] b = new byte[4096];
                    int n;
                    while ((n = is.read(b)) > 0) { o.write(b, 0, n); if (o.size() > 65535) return null; }
                }
                byte[] a = o.toByteArray();
                if (a.length >= 2) { a[0] = q[0]; a[1] = q[1]; } // same ID as the question
                return a;
            } catch (Exception e) {
                return null;
            } finally {
                if (con != null) con.disconnect();
            }
        }

        /** Which app asked (Android 10+ can tell a VPN the owner of a connection). */
        private String appFor(byte[] p, int ver, int ipHdr) {
            if (Build.VERSION.SDK_INT < 29) return "";
            try {
                int sport = ((p[ipHdr] & 0xFF) << 8) | (p[ipHdr + 1] & 0xFF);
                InetAddress src, dst;
                if (ver == 4) { src = InetAddress.getByAddress(java.util.Arrays.copyOfRange(p, 12, 16)); dst = InetAddress.getByAddress(java.util.Arrays.copyOfRange(p, 16, 20)); }
                else { src = InetAddress.getByAddress(java.util.Arrays.copyOfRange(p, 8, 24)); dst = InetAddress.getByAddress(java.util.Arrays.copyOfRange(p, 24, 40)); }
                ConnectivityManager cm = getSystemService(ConnectivityManager.class);
                int uid = cm.getConnectionOwnerUid(17, new InetSocketAddress(src, sport), new InetSocketAddress(dst, 53));
                if (uid < 0) return "";
                String[] pk = getPackageManager().getPackagesForUid(uid);
                if (pk == null || pk.length == 0) return uid == 1000 ? "Android" : "";
                try { return getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pk[0], 0)).toString(); }
                catch (Exception e) { return pk[0]; }
            } catch (Exception e) { return ""; }
        }

        private static byte[] wrap4(byte[] q, int ipHdr, byte[] dns) {
            int len = 20 + 8 + dns.length;
            byte[] r = new byte[len];
            r[0] = 0x45; r[2] = (byte) (len >> 8); r[3] = (byte) len; r[8] = 64; r[9] = 17;
            System.arraycopy(q, 16, r, 12, 4); // from the DNS address
            System.arraycopy(q, 12, r, 16, 4); // to the app
            int sum = 0;
            for (int i = 0; i < 20; i += 2) sum += ((r[i] & 0xFF) << 8) | (r[i + 1] & 0xFF);
            while ((sum >> 16) != 0) sum = (sum & 0xFFFF) + (sum >> 16);
            sum = ~sum & 0xFFFF;
            r[10] = (byte) (sum >> 8); r[11] = (byte) sum;
            udp(q, ipHdr, r, 20, dns);
            return r; // UDP checksum 0 = none, allowed over IPv4
        }

        private static byte[] wrap6(byte[] q, byte[] dns) {
            int ulen = 8 + dns.length;
            byte[] r = new byte[40 + ulen];
            r[0] = 0x60; r[4] = (byte) (ulen >> 8); r[5] = (byte) ulen; r[6] = 17; r[7] = 64;
            System.arraycopy(q, 24, r, 8, 16);
            System.arraycopy(q, 8, r, 24, 16);
            udp(q, 40, r, 40, dns);
            // IPv6 needs the UDP checksum: pseudo header + UDP
            long sum = 0;
            for (int i = 8; i < 40; i += 2) sum += ((r[i] & 0xFF) << 8) | (r[i + 1] & 0xFF);
            sum += ulen + 17;
            for (int i = 40; i < r.length; i += 2) sum += ((r[i] & 0xFF) << 8) | (i + 1 < r.length ? (r[i + 1] & 0xFF) : 0);
            while ((sum >> 16) != 0) sum = (sum & 0xFFFF) + (sum >> 16);
            int cs = (int) (~sum & 0xFFFF);
            if (cs == 0) cs = 0xFFFF;
            r[46] = (byte) (cs >> 8); r[47] = (byte) cs;
            return r;
        }

        private static void udp(byte[] q, int qIp, byte[] r, int rIp, byte[] dns) {
            r[rIp] = q[qIp + 2]; r[rIp + 1] = q[qIp + 3];     // from port 53
            r[rIp + 2] = q[qIp]; r[rIp + 3] = q[qIp + 1];     // to the app's port
            int ulen = 8 + dns.length;
            r[rIp + 4] = (byte) (ulen >> 8); r[rIp + 5] = (byte) ulen;
            System.arraycopy(dns, 0, r, rIp + 8, dns.length);
        }
    }
}
