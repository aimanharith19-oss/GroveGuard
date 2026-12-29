/*
 * Bastion — malware scanner, link guard and network filter for Android.
 * Copyright (C) 2026 Bastion contributors.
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
 *  - "Bastion filter": a local VPN that carries ONLY DNS (the address book lookups apps make before connecting).
 *    Every lookup from every app is checked against Bastion's lists (ads, trackers, dangerous sites, 18+, your
 *    rules), blocked ones get "doesn't exist", the rest are sent encrypted (DNS-over-HTTPS) to the provider you pick,
 *    and every lookup, allowed or blocked, with the app that made it, goes to Activity. Only tiny DNS packets pass
 *    through it, so it costs very little battery (no traffic is tunnelled).
 *  - "Private DNS only": sets Android's own Private DNS to the provider (needs a one-time permission), like ADNS does. Nothing
 *    runs in Bastion, but there's no local log: the provider does the blocking.
 */
public final class Dns {
    private Dns() { }

    public static final String MODE = "dns_mode", PROVIDER = "dns_provider2", NEXTDNS = "dns_nextdns_id", PREV_PDNS = "dns_prev_private";
    // provider index changed meaning in 1.18 (more providers): a new key so old choices don't point at the wrong one
    public static final int OFF = 0, FILTER = 1, PRIVATE = 2;

    /** name, what it blocks, DNS-over-HTTPS address (Bastion filter), Private DNS host name (null: no DNS-over-TLS). Same set as ADNS, plus more. */
    public static final String[][] PROVIDERS = {
            {"Cloudflare", "Fast, no blocking", "https://cloudflare-dns.com/dns-query", "one.one.one.one"},
            {"Cloudflare · malware", "Blocks malware", "https://security.cloudflare-dns.com/dns-query", "security.cloudflare-dns.com"},
            {"Cloudflare · family", "Blocks malware and 18+", "https://family.cloudflare-dns.com/dns-query", "family.cloudflare-dns.com"},
            {"AdGuard", "Blocks ads and trackers", "https://dns.adguard-dns.com/dns-query", "dns.adguard-dns.com"},
            {"AdGuard · family", "Ads, trackers, 18+, Safe Search", "https://family.adguard-dns.com/dns-query", "family.adguard-dns.com"},
            {"AdGuard · unfiltered", "No blocking", "https://unfiltered.adguard-dns.com/dns-query", "unfiltered.adguard-dns.com"},
            {"Quad9", "Blocks malware and phishing", "https://dns.quad9.net/dns-query", "dns.quad9.net"},
            {"Google", "No blocking", "https://dns.google/dns-query", "dns.google"},
            {"Mullvad", "Private, no blocking", "https://dns.mullvad.net/dns-query", "dns.mullvad.net"},
            {"Mullvad · ad block", "Blocks ads and trackers", "https://adblock.dns.mullvad.net/dns-query", "adblock.dns.mullvad.net"},
            {"Mullvad · family", "Ads, trackers, 18+, gambling", "https://family.dns.mullvad.net/dns-query", "family.dns.mullvad.net"},
            {"OpenDNS", "Cisco Umbrella, no blocking (filter mode only)", "https://doh.opendns.com/dns-query", null},
            {"OpenDNS · FamilyShield", "Blocks 18+ (filter mode only)", "https://doh.familyshield.opendns.com/dns-query", null},
            {"dnsforge.de", "Ads, trackers, malware (Germany)", "https://dnsforge.de/dns-query", "dnsforge.de"},
            {"NextDNS", "Your own profile and settings", "https://dns.nextdns.io/", ".dns.nextdns.io"},
            {"Custom", "Your own server", "", ""},
    };
    public static final int NEXT = 14, CUSTOM = 15;
    public static final String DEVICE = "dns_device_name", CUSTOM_DOH = "dns_custom_doh", CUSTOM_DOT = "dns_custom_dot";

    public static int mode(Context c) { return Prefs.sp(c).getInt(MODE, OFF); }

    public static int provider(Context c) { return Math.max(0, Math.min(Prefs.sp(c).getInt(PROVIDER, 2), PROVIDERS.length - 1)); }

    public static String providerName(Context c) { return PROVIDERS[provider(c)][0]; }

    private static String device(Context c) { return Prefs.str(c, DEVICE, "").trim().replaceAll("[^A-Za-z0-9-]", "-"); }

    public static String dohUrl(Context c) {
        int p = provider(c);
        if (p == NEXT) {
            String d = device(c);
            return PROVIDERS[p][2] + Prefs.str(c, NEXTDNS, "").trim() + (d.isEmpty() ? "" : "/" + d);
        }
        if (p == CUSTOM) return Prefs.str(c, CUSTOM_DOH, "").trim();
        return PROVIDERS[p][2];
    }

    /** The Private DNS host name, or null when this provider has none. */
    public static String privateHost(Context c) {
        int p = provider(c);
        if (p == NEXT) {
            String id = Prefs.str(c, NEXTDNS, "").trim(), d = device(c);
            return id.isEmpty() ? null : (d.isEmpty() ? "" : d + "-") + id + PROVIDERS[p][3];
        }
        if (p == CUSTOM) { String h = Prefs.str(c, CUSTOM_DOT, "").trim(); return h.isEmpty() ? null : h; }
        return PROVIDERS[p][3];
    }

    public static boolean running() { return Service.instance != null; }

    /**
     * Android can't use its own Private DNS while a VPN filter runs (it tries to reach the provider through the VPN
     * and fails, so there's no internet). When it's switched on anyway, Bastion takes that provider as the
     * filter's encrypted upstream and sets Android's switch back to Automatic. Blocking.
     */
    /**
     * Looks a name up through the filter, for Bastion's own HTTPS proxy (Bastion itself is outside the VPN, so
     * its normal lookups would skip the filter). Null = blocked or failed; falls back to the system when the filter is off.
     */
    public static java.net.InetAddress[] lookup(String host, String app) throws java.io.IOException {
        Service s = Service.instance;
        if (s == null || Tunnel.isIp(host)) return java.net.InetAddress.getAllByName(host); // an address like 192.168.1.1 needs no lookup
        java.util.List<java.net.InetAddress> out = new java.util.ArrayList<>();
        for (int t : new int[]{1, 28}) {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            int id = org.grove.guard.Io.RNG.nextInt(65535);
            b.write(id >> 8); b.write(id); b.write(1); b.write(0); b.write(0); b.write(1); for (int i = 0; i < 6; i++) b.write(0);
            for (String l : host.split("\\.")) { byte[] lb = l.getBytes(StandardCharsets.US_ASCII); if (lb.length == 0) continue; b.write(lb.length); b.write(lb, 0, lb.length); }
            b.write(0); b.write(0); b.write(t); b.write(0); b.write(1);
            byte[] a = s.resolve(b.toByteArray(), host, t == 1 ? "A" : "AAAA", app);
            if (a == null) continue;
            Service.Answer an = Service.parse(a);
            for (java.net.InetAddress x : an.addrs) if (!x.isAnyLocalAddress()) out.add(x);
            if (!out.isEmpty()) break; // IPv4 found: good enough
        }
        if (out.isEmpty()) throw new java.net.UnknownHostException(host + " (blocked or not found)");
        return out.toArray(new java.net.InetAddress[0]);
    }

    /** This local connection to Bastion's proxy comes from an app that is blocked for good. */
    public static boolean fromLocked(java.net.Socket so) {
        Service s = Service.instance;
        if (s == null || Build.VERSION.SDK_INT < 29 || Locked.installed(s).isEmpty()) return false;
        try {
            int uid = s.getSystemService(ConnectivityManager.class).getConnectionOwnerUid(6, (InetSocketAddress) so.getRemoteSocketAddress(), (InetSocketAddress) so.getLocalSocketAddress());
            return Locked.uid(s, uid);
        } catch (RuntimeException e) { org.grove.guard.Io.fail(e); return false; }
    }

    /** Keeps one of Bastion's own connections out of the tunnel (for sites that go around it). */
    public static void outside(java.net.Socket so) throws java.io.IOException {
        Service s = Service.instance;
        if (s == null || !s.warpMode) return; // the DNS filter alone carries no traffic
        so.bind(new InetSocketAddress(0)); // makes the socket exist, so it can be marked
        if (!s.protect(so)) org.grove.guard.Io.fail(new java.io.IOException("couldn't keep a connection out of the tunnel"));
    }

    /** WARP couldn't connect on this network: running the DNS filter alone until the network changes or you switch WARP again. */
    static volatile boolean warpOff;
    public static volatile String warpProblem;
    public static boolean warpOff() { return warpOff; }
    /** Switching WARP by hand clears a fallback. */
    public static void warpRetry() { warpOff = false; warpProblem = null; Service.rustFailed = false; }
    public static boolean rustFailed() { return Service.rustFailed; }

    /** Name of the WireGuard profile running now, or null (WARP or no tunnel). */
    public static String profileName() { Service s = Service.instance; return s == null || s.profile == null || s.wg == null ? null : s.profile.name; }

    /** The running WARP tunnel, or null. */
    public static org.grove.guard.fw.warp.WireGuard warp() { Service s = Service.instance; return s == null ? null : s.wg; }

    /** When the filter last answered a lookup (0 = not yet). */
    public static volatile long lastQuery;

    public static void adoptPrivateDns(Context c) {
        if (mode(c) != FILTER) return;
        String m = Settings.Global.getString(c.getContentResolver(), "private_dns_mode");
        if (!"hostname".equals(m)) return;
        String h = Settings.Global.getString(c.getContentResolver(), "private_dns_specifier");
        if (h != null && !h.trim().isEmpty()) {
            h = h.trim().toLowerCase(java.util.Locale.ROOT);
            int found = -1;
            for (int i = 0; i < PROVIDERS.length; i++) if (i != NEXT && i != CUSTOM && h.equals(PROVIDERS[i][3])) found = i;
            android.content.SharedPreferences.Editor e = Prefs.sp(c).edit();
            if (found >= 0) e.putInt(PROVIDER, found);
            else if (h.endsWith(".dns.nextdns.io")) {
                String left = h.substring(0, h.length() - ".dns.nextdns.io".length());
                int k = left.lastIndexOf('-');
                e.putInt(PROVIDER, NEXT).putString(NEXTDNS, k >= 0 ? left.substring(k + 1) : left);
                if (k > 0) e.putString(DEVICE, left.substring(0, k));
            } else if (!h.equals(privateHost(c))) e.putInt(PROVIDER, CUSTOM).putString(CUSTOM_DOT, h).putString(CUSTOM_DOH, "https://" + h + "/dns-query");
            e.putString(PrivateDns.WANT, PrivateDns.HOST).apply();
        }
        String err = PrivateDns.set(c, PrivateDns.AUTO, null, "Runs inside Bastion's filter now");
        if (err != null) {
            android.app.Notification n = new android.app.Notification.Builder(c, App.CH_FIREWALL)
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle("Set Android's Private DNS to Automatic")
                    .setContentText("With Bastion's filter on, Private DNS runs inside the filter (" + providerName(c) + "). Android's own switch breaks the internet while a VPN is on.")
                    .setStyle(new android.app.Notification.BigTextStyle())
                    .setAutoCancel(true)
                    .setContentIntent(PendingIntent.getActivity(c, 11, new Intent(Settings.ACTION_WIRELESS_SETTINGS), PendingIntent.FLAG_IMMUTABLE))
                    .build();
            c.getSystemService(android.app.NotificationManager.class).notify(0x3D7, n);
        } else Events.add(Events.FW, "Private DNS moved into the filter: " + providerName(c), "Sent encrypted to the provider, then checked by Bastion");
    }

    // ---------------------------------------------------------------- switching

    /** Applies the chosen mode. For FILTER the caller must have VPN consent (VpnService.prepare == null). Returns an error or null. Blocking. */
    // ---------------------------------------------------------------- apps that skip the filter

    public static final String BYPASS = "dns_bypass";
    /** Apps known to break behind a VPN; skipped from the start (you can change it). */
    public static final String[] BYPASS_DEFAULT = {"com.google.android.projection.gearhead"};

    public static java.util.Set<String> bypass(Context c) {
        if (!Prefs.sp(c).contains(BYPASS)) return new java.util.HashSet<>(java.util.Arrays.asList(BYPASS_DEFAULT));
        java.util.Set<String> s = Prefs.set(c, BYPASS);
        s.removeAll(Locked.installed(c)); // blocked for good: they can't go around the filter
        return s;
    }

    private static Runnable pendingRestart;

    /** Saves the list and restarts the filter (a second later, so several taps restart it once). */
    public static void setBypass(Context ctx, java.util.Set<String> pkgs) {
        final Context c = ctx.getApplicationContext();
        Prefs.set(c, BYPASS, pkgs);
        changed(c);
    }

    /** What goes around the VPN changed: rebuild it in a second. */
    static void changed(Context ctx) {
        final Context c = ctx.getApplicationContext();
        synchronized (Service.CACHE) { Service.CACHE.clear(); }
        App.MAIN.post(new Runnable() { @Override public void run() { restartSoon(c); } }); // the timer is only touched on the main thread
    }

    private static void restartSoon(final Context c) {
        if (pendingRestart != null) App.MAIN.removeCallbacks(pendingRestart);
        pendingRestart = new Runnable() { @Override public void run() { pendingRestart = null; restart(c); } };
        App.MAIN.postDelayed(pendingRestart, 1200);
    }

    /** Rebuilds the VPN so a changed app list takes effect. */
    public static void restart(final Context c) {
        if (mode(c) != FILTER || !running()) return;
        App.MAIN.post(new Runnable() { @Override public void run() {
            Service s = Service.instance;
            if (s != null) s.rebuild(); else ensure(c); // new settings: rebuild the tunnel in place (stopping the service raced with starting it again)
        } });
    }

    public static String apply(Context ctx, int mode) {
        Context c = ctx.getApplicationContext();
        Prefs.sp(c).edit().putInt(MODE, mode).apply();
        if (mode != FILTER) c.stopService(new Intent(c, Service.class));
        if (mode == PRIVATE) {
            String host = privateHost(c);
            if (host == null) return provider(c) == NEXT ? "Enter your NextDNS profile ID first" : providerName(c) + " has no Private DNS address. Use the Bastion filter with it, or pick another provider.";
            savePrivateDns(c);
            Prefs.set(c, PrivateDns.WANT, PrivateDns.HOST);
            return PrivateDns.set(c, PrivateDns.HOST, host, "DNS protection");
        }
        if (mode == FILTER) {
            // Android's Private DNS (DNS-over-TLS) would go around the filter: switch it off while the filter runs
            savePrivateDns(c);
            String pm = Settings.Global.getString(c.getContentResolver(), "private_dns_mode");
            if ("hostname".equals(pm) && PrivateDns.set(c, PrivateDns.AUTO, null, "Bastion DNS filter turned on") != null)
                Events.add(Events.ERROR, "Private DNS is on", "It goes around Bastion's DNS filter. Turn it off: Settings → Network → Private DNS → Automatic.");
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
        String m = ps[0].isEmpty() ? PrivateDns.AUTO : ps[0];
        String h = ps.length > 1 ? ps[1] : null;
        if (PrivateDns.HOST.equals(Prefs.str(c, PrivateDns.WANT, null)) && privateHost(c) != null) { m = PrivateDns.HOST; h = privateHost(c); } // Private DNS was on with the filter: keep it on
        Prefs.set(c, PrivateDns.WANT, m);
        if (PrivateDns.set(c, m, h, "DNS filter off") == null) Prefs.sp(c).edit().remove(PREV_PDNS).apply();
    }

    /** After a restart: start the filter again if it was on (consent is remembered by Android). */
    public static void onBoot(Context c) { ensure(c); }

    /**
     * Keeps the filter running whenever it's switched on: called at app start, after restarts and updates, on
     * network changes and every 15 minutes. If another VPN took Android's VPN slot, a notification asks you to
     * switch Bastion's back on (Android needs a tap for that).
     */
    public static void ensure(Context ctx) {
        Context c = ctx.getApplicationContext();
        if (mode(c) != FILTER || running()) return;
        try {
            if (VpnService.prepare(c) == null) {
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(new Intent(c, Service.class)); else c.startService(new Intent(c, Service.class));
            } else notifyOff(c);
        } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
    }

    private static void notifyOff(Context c) {
        long last = Prefs.sp(c).getLong("dns_off_notified", 0);
        if (System.currentTimeMillis() - last < 3 * 3600 * 1000L) return;
        Prefs.sp(c).edit().putLong("dns_off_notified", System.currentTimeMillis()).apply();
        Notification n = new Notification.Builder(c, App.CH_FIREWALL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("DNS filter is off")
                .setContentText("Another VPN is using Android's VPN slot. Tap to turn Bastion's filter back on.")
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(c, 10, new Intent(c, MainActivity.class).putExtra("tab", 12).putExtra("dns_mode", FILTER),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .build();
        c.getSystemService(android.app.NotificationManager.class).notify(0x3D6, n);
    }

    /** Android's own "Always-on VPN" for Bastion: Android starts the filter at boot and restarts it if it stops. */
    public static boolean alwaysOn(Context c) {
        try { return c.getPackageName().equals(Settings.Secure.getString(c.getContentResolver(), "always_on_vpn_app")); }
        catch (Exception e) { return Prefs.on(c, "dns_always_on", false); } // Android hides this setting from apps; go by what we set
    }

    /** Turns Android's Always-on VPN for Bastion on or off (needs the Private DNS permission). Blocking. */
    public static String setAlwaysOn(Context c, boolean on) {
        String v = on ? c.getPackageName() : null;
        try {
            if (PrivateDns.canWrite(c)) {
                Settings.Secure.putString(c.getContentResolver(), "always_on_vpn_app", v);
                Settings.Secure.putString(c.getContentResolver(), "always_on_vpn_lockdown", "0");
                Prefs.set(c, "dns_always_on", on);
                return null;
            }
        } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
        return "Android doesn't let apps change this. Open Android's VPN settings, tap the gear next to Bastion, and switch on Always-on VPN.";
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
    private static long lastFlush = System.currentTimeMillis();
    private static final java.util.concurrent.atomic.AtomicLong queries = new java.util.concurrent.atomic.AtomicLong(), blockedTotal = new java.util.concurrent.atomic.AtomicLong();

    public static long queries() { return queries.get(); }

    public static long blocked() { return blockedTotal.get(); }

    private static File logFile(Context c) { return new File(c.getFilesDir(), "dns-log.jsonl"); }

    /** App name → package, for showing app icons of who looked something up. */
    static final java.util.concurrent.ConcurrentHashMap<String, String> PKG = new java.util.concurrent.ConcurrentHashMap<>();
    /** The package behind an app name seen in the log, if known. */
    public static String pkgFor(String label) { return label == null ? null : PKG.get(label); }

    /** Packages of the apps that made the latest lookups (newest first, each once); blocked = only lookups that were blocked. */
    public static List<String> recentApps(Context c, boolean blocked, int max) {
        List<String> out = new ArrayList<>();
        PackageManager pm = c.getPackageManager();
        for (Entry e : log(c)) {
            if (out.size() >= max) break;
            if (blocked && !e.blocked || e.app == null || e.app.isEmpty()) continue;
            String pk = PKG.get(e.app);
            if (pk == null) { // after a restart: find the package by its name once
                for (android.content.pm.ApplicationInfo ai : pm.getInstalledApplications(0)) if (e.app.contentEquals(pm.getApplicationLabel(ai))) { pk = ai.packageName; break; }
                String had = PKG.putIfAbsent(e.app, pk == null ? "" : pk);
                if (had != null) pk = had;
            }
            if (pk != null && !pk.isEmpty() && !out.contains(pk)) out.add(pk);
        }
        return out;
    }

    public static List<Entry> log(Context c) {
        synchronized (LOG) {
            if (!logLoaded) {
                logLoaded = true;
                if (logFile(c).exists()) try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(new FileInputStream(logFile(c)), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        try {
                            JSONObject o = new JSONObject(line);
                            LOG.addFirst(new Entry(o.getLong("t"), o.getString("h"), o.optString("q"), o.optString("a"), o.optBoolean("b"), o.optString("w")));
                        } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
                    }
                    while (LOG.size() > KEEP) LOG.removeLast();
                } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
            }
            return new ArrayList<>(LOG);
        }
    }

    public static void clearLog(Context c) {
        synchronized (LOG) { LOG.clear(); logLoaded = true; }
        //noinspection ResultOfMethodCallIgnored
        org.grove.guard.Io.delete(logFile(c));
    }

    /** Told about every lookup as it happens (on the main thread): app package (or null) and whether it was blocked. */
    public interface Live { void lookup(String pkg, boolean blocked); }
    private static final java.util.concurrent.CopyOnWriteArrayList<Live> LIVE = new java.util.concurrent.CopyOnWriteArrayList<>();
    public static void listen(Live l) { LIVE.add(l); }
    public static void unlisten(Live l) { LIVE.remove(l); }

    private static void add(Context c, Entry e) {
        if (!LIVE.isEmpty()) {
            final String pk = e.app == null ? null : PKG.get(e.app);
            final boolean b = e.blocked;
            App.MAIN.post(new Runnable() { @Override public void run() { for (Live l : LIVE) l.lookup(pk == null || pk.isEmpty() ? null : pk, b); } });
        }
        synchronized (LOG) {
            if (!logLoaded) log(c);
            // the same name from the same app within 5 seconds counts once (apps repeat lookups a lot)
            Entry last = LOG.isEmpty() ? null : LOG.getFirst();
            if (last != null && last.host.equals(e.host) && last.app.equals(e.app) && e.time - last.time < 5000) return;
            LOG.addFirst(e);
            if (LOG.size() > KEEP) LOG.removeLast();
            sinceFlush++;
            long now = System.currentTimeMillis();
            if (now - lastFlush > 120_000L) { // the whole log is written at most every 2 minutes (was every 25 lookups: lots of CPU and disk)
                lastFlush = now; sinceFlush = 0;
                final Context ac = c.getApplicationContext();
                App.IO.execute(new Runnable() { @Override public void run() { synchronized (LOG) { flush(ac); } } });
            }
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
        } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
    }

    // ---------------------------------------------------------------- the VPN

    public static class Service extends VpnService {
        static volatile Service instance;
        private ParcelFileDescriptor tun;
        private Thread reader;
        private volatile boolean stop;
        private final ExecutorService pool = Executors.newFixedThreadPool(32); // lookups wait on the network: many at once
        private static final String V4_ADDR = "10.111.222.1", V4_DNS = "10.111.222.2", V6_ADDR = "fd66:6767::1", V6_DNS = "fd66:6767::2";

        @Override public int onStartCommand(Intent i, int flags, int id) {
            if (i != null && SERVICE_INTERFACE.equals(i.getAction())) Prefs.sp(this).edit().putInt(MODE, FILTER).apply(); // started by Android (Always-on VPN)
            if (mode(this) != FILTER) { stopSelf(); return START_NOT_STICKY; }
            Notification n = new Notification.Builder(this, App.CH_BACKGROUND)
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle("DNS filter on")
                    .setContentText("Checking every app's lookups · " + providerName(this))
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
                b.setSession("Bastion DNS filter");
                profile = org.grove.guard.fw.warp.Profiles.active(this);
                warpMode = !warpOff && (profile != null || (org.grove.guard.fw.warp.Warp.on(this) && org.grove.guard.fw.warp.Warp.registered(this)));
                if (profile == null && org.grove.guard.fw.warp.Warp.on(this) && !warpMode && !warpOff) { // first time: make the free WARP account, then restart with it
                    final Context ac0 = getApplicationContext();
                    App.IO.execute(new Runnable() { @Override public void run() {
                        String err = null;
                        for (int i = 0; i < 5; i++) { // the network can be busy right after the VPN starts: retry a few times
                            err = org.grove.guard.fw.warp.Warp.ensure(ac0);
                            if (err == null) break;
                            try { Thread.sleep(3000L * (i + 1)); } catch (InterruptedException e) { break; }
                        }
                        android.util.Log.i("GroveWARP", "account: " + (err == null ? "ok" : err));
                        if (err == null) restart(ac0); else Events.add(Events.ERROR, "WARP couldn't start", err);
                    } });
                }
                java.util.List<String> out = warpMode ? Tunnel.outside(this, profile != null) : new java.util.ArrayList<String>(); // sites and the home network that go around the tunnel
                if (profile != null) out.removeAll(profile.allowed); // a range the profile asks for by name goes through it
                lanWas = Tunnel.lan(this);
                if (warpMode && profile != null) { // your own WireGuard tunnel: its addresses and routes; lookups still filtered here
                    boolean v6ok = false;
                    for (String a : profile.addresses) { String[] ap = a.split("/"); try { b.addAddress(ap[0], ap.length > 1 ? Integer.parseInt(ap[1]) : (ap[0].contains(":") ? 128 : 32)); if (ap[0].contains(":")) v6ok = true; } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); } }
                    if (profile.allowed.isEmpty()) route(b, "0.0.0.0/0", out);
                    for (String r : profile.allowed) { String[] rp = r.split("/"); try { if (rp[0].contains(":") && !v6ok) continue; route(b, rp.length > 1 ? r : r + (rp[0].contains(":") ? "/128" : "/32"), out); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); } }
                    b.addDnsServer(V4_DNS);
                    if (!profile.full()) try { b.addAddress(V4_ADDR, 32); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
                    b.addRoute(V4_DNS, 32); // lookups always come here
                    b.setMtu(profile.mtu);
                } else if (warpMode) { // everything goes through Bastion: lookups are filtered here, the rest is sent through Cloudflare WARP
                    b.addAddress(org.grove.guard.fw.warp.Warp.v4(this), 32);
                    route(b, "0.0.0.0/0", out);
                    b.addDnsServer(V4_DNS); b.addRoute(V4_DNS, 32); // lookups always come here, even with 10.x left out
                    String v6 = org.grove.guard.fw.warp.Warp.v6(this);
                    if (v6 != null) try { b.addAddress(v6, 128); route(b, "::/0", out); b.addDnsServer(V6_DNS); b.addRoute(V6_DNS, 128); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
                    b.setMtu(1280);
                } else {
                    b.addAddress(V4_ADDR, 32);
                    b.addDnsServer(V4_DNS);
                    b.addRoute(V4_DNS, 32); // only DNS goes through Bastion; everything else uses the network directly
                    try { b.addAddress(V6_ADDR, 128); b.addDnsServer(V6_DNS); b.addRoute(V6_DNS, 128); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
                    b.setMtu(1500);
                }
                b.setBlocking(true);
                // Bastion stays outside its own filter, except with WARP: then its HTTPS-filter traffic (your browser's) must go
                // through WARP too. Its encrypted DNS still goes straight out over the real network (see doh), so nothing loops.
                if (!warpMode) try { b.addDisallowedApplication(getPackageName()); } catch (PackageManager.NameNotFoundException ignored) { org.grove.guard.Io.fail(ignored); }
                for (String p : bypass(this)) { // apps that skip the filter (e.g. Android Auto), chosen in Settings
                    if (!org.grove.guard.Io.installed(getPackageManager(), p)) continue; // uninstalled since it was chosen
                    try { b.addDisallowedApplication(p); } catch (PackageManager.NameNotFoundException e) { org.grove.guard.Io.fail(e); }
                }
                if (Build.VERSION.SDK_INT >= 29) b.setMetered(false);
                if (Build.VERSION.SDK_INT >= 29 && org.grove.guard.web.HttpsProxy.enabled(this)) { // HTTPS filtering: browsers send web requests through Bastion's local proxy
                    int port = org.grove.guard.web.HttpsProxy.start(getApplicationContext());
                    if (port > 0) b.setHttpProxy(android.net.ProxyInfo.buildDirectProxy("127.0.0.1", port, Tunnel.noProxy(this)));
                }
                tun = b.establish();
                if (tun == null) { Events.add(Events.ERROR, "DNS filter couldn't start", "Allow Bastion's VPN connection and try again."); stopSelf(); return; }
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
            if (warpMode) new Thread(new Runnable() { @Override public void run() { startWarp(); } }, "warp-start").start(); // own thread: never waits behind downloads
            App.MAIN.postDelayed(dailyLists, 3 * 3600_000L);
            unwatchNetwork(); watchNetwork();
            final Context ac = getApplicationContext();
            App.IO.execute(new Runnable() { @Override public void run() { adoptPrivateDns(ac); DnsLists.load(ac); DnsLists.addDefaults(ac); DnsLists.boost(ac); DnsLists.updateAll(ac, false); } });
            // Android's Private DNS switched on while the filter runs (Settings, a tile, another app)? Take it over.
            pdnsWatch = new android.database.ContentObserver(new android.os.Handler(android.os.Looper.getMainLooper())) {
                @Override public void onChange(boolean self) { App.IO.execute(new Runnable() { @Override public void run() { adoptPrivateDns(ac); } }); }
            };
            try {
                getContentResolver().registerContentObserver(Settings.Global.getUriFor("private_dns_mode"), false, pdnsWatch);
                getContentResolver().registerContentObserver(Settings.Global.getUriFor("private_dns_specifier"), false, pdnsWatch);
            } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
        }

        /** Sends a range through the tunnel, minus what goes around it. */
        private static void route(Builder b, String r, java.util.List<String> out) throws Exception {
            boolean v6 = r.contains(":");
            if (Build.VERSION.SDK_INT >= 33) {
                String[] p = r.split("/");
                b.addRoute(p[0], Integer.parseInt(p[1]));
                for (String o : out) if (o.contains(":") == v6) {
                    Object[] x = Tunnel.range(o);
                    if (x != null) b.excludeRoute(new android.net.IpPrefix(InetAddress.getByAddress((byte[]) x[0]), (Integer) x[1]));
                }
            } else for (String w : Tunnel.without(r, out)) { String[] p = w.split("/"); b.addRoute(p[0], Integer.parseInt(p[1])); }
        }

        /** The Wi-Fi's ranges when the tunnel was built. */
        private java.util.List<String> lanWas = new java.util.ArrayList<>();

        private android.database.ContentObserver pdnsWatch;

        @Override public void onRevoke() {
            // stays switched on in Bastion: the watchdog brings it back when Android allows it
            Events.add(Events.FW, "DNS filter paused", "Another VPN took Android's VPN slot, or it was stopped in Android's settings");
            shutdown();
            super.onRevoke();
        }

        @Override public void onDestroy() { shutdown(); super.onDestroy(); }

        /** Rebuilds the tunnel with the current settings (WARP, bypass apps, HTTPS filter) without stopping the service. */
        void rebuild() {
            stop = true;
            App.MAIN.removeCallbacks(dailyLists);
            if (wg != null) { wg.close(); wg = null; }
            tunOut = null;
            try { if (pdnsWatch != null) getContentResolver().unregisterContentObserver(pdnsWatch); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
            pdnsWatch = null;
            try { if (tun != null) tun.close(); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
            tun = null;
            start();
        }

        private void shutdown() {
            boolean current = instance == this || instance == null; // a restart may already have the new filter running: leave its proxy alone
            if (current) org.grove.guard.web.HttpsProxy.stop();
            try { if (pdnsWatch != null) getContentResolver().unregisterContentObserver(pdnsWatch); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
            pdnsWatch = null;
            stop = true;
            App.MAIN.removeCallbacks(dailyLists);
            unwatchNetwork();
            if (wg != null) { wg.close(); wg = null; }
            tunOut = null;
            if (instance == this) instance = null;
            try { if (tun != null) tun.close(); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
            tun = null;
            pool.shutdownNow();
            synchronized (LOG) { flush(this); }
            stopForeground(true);
        }

        // Wi-Fi ⇄ mobile data: reconnect WARP on the new network and forget the old one
        private android.net.ConnectivityManager.NetworkCallback netWatch;
        private volatile String lastNet;
        private final Runnable onNetChange = new Runnable() {
            @Override public void run() {
                under = null;
                android.net.Network n = underlying();
                String key = n == null ? "none" : n.toString();
                if (key.equals(lastNet)) return;
                String before = lastNet;
                lastNet = key;
                org.grove.guard.web.HttpsProxy.networkChanged();
                if (before == null) return; // the first report after starting isn't a change
                if (warpOff && n != null) { // new network: give WARP another go
                    warpOff = false; warpProblem = null;
                    if (org.grove.guard.fw.warp.Warp.on(Service.this) || org.grove.guard.fw.warp.Profiles.activeName(Service.this) != null) { rebuild(); return; }
                }
                try { setUnderlyingNetworks(n == null ? null : new android.net.Network[]{n}); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); } // tells Android which network the VPN rides on
                if (warpMode && profile != null && n != null && !Tunnel.lan(Service.this).equals(lanWas)) { rebuild(); return; } // another home network to leave out
                org.grove.guard.fw.warp.WireGuard w = wg;
                if (w != null && n != null) { // a new socket and a handshake: never on the main thread
                    android.util.Log.i("GroveWARP", "network changed: reconnecting");
                    final org.grove.guard.fw.warp.WireGuard fw = w; final android.net.Network fn = n;
                    App.IO.execute(new Runnable() { @Override public void run() { fw.networkChanged(fn); } });
                }
            }
        };

        private void watchNetwork() {
            try {
                android.net.ConnectivityManager cm = getSystemService(android.net.ConnectivityManager.class);
                android.net.NetworkRequest req = new android.net.NetworkRequest.Builder()
                        .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build();
                netWatch = new android.net.ConnectivityManager.NetworkCallback() {
                    private void poke() { App.MAIN.removeCallbacks(onNetChange); App.MAIN.postDelayed(onNetChange, 800); }
                    @Override public void onAvailable(android.net.Network n) { poke(); }
                    @Override public void onLost(android.net.Network n) { poke(); }
                    @Override public void onCapabilitiesChanged(android.net.Network n, android.net.NetworkCapabilities c) { poke(); }
                };
                cm.registerNetworkCallback(req, netWatch);
            } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
        }

        private void unwatchNetwork() {
            try { if (netWatch != null) getSystemService(android.net.ConnectivityManager.class).unregisterNetworkCallback(netWatch); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
            netWatch = null;
            App.MAIN.removeCallbacks(onNetChange);
        }

        /** Block lists refresh themselves every day while the filter runs (checked every 3 hours). */
        private final Runnable dailyLists = new Runnable() {
            @Override public void run() {
                if (stop) return;
                final Context ac = getApplicationContext();
                App.IO.execute(new Runnable() { @Override public void run() {
                    List<String> errs = DnsLists.updateAll(ac, false);
                    if (!errs.isEmpty()) android.util.Log.w("GroveDNS", "list update: " + errs);
                } });
                App.MAIN.postDelayed(this, 3 * 3600_000L);
            }
        };

        private volatile boolean warpMode; // read by the tunnel thread
        /** Your own WireGuard profile when one is on (instead of WARP), or null. */
        private org.grove.guard.fw.warp.Profiles.Profile profile;
        volatile org.grove.guard.fw.warp.WireGuard wg;
        private FileOutputStream tunOut;

        /** The Rust engine got no answer earlier: stay on Java until you switch the Rust option again. */
        static volatile boolean rustFailed;

        private void startWarp() {
            final Context c = getApplicationContext();
            org.grove.guard.fw.warp.WireGuard.useJava = !Prefs.on(c, "warp_rust", false) || rustFailed || !org.grove.guard.fw.warp.Native.ok();
            try {
                final org.grove.guard.fw.warp.Profiles.Profile pf = profile;
                org.grove.guard.fw.warp.WireGuard.Sink sink0 = new org.grove.guard.fw.warp.WireGuard.Sink() {
                    @Override public void packet(byte[] b, int off, int len) {
                        if (warpDnsReply(b, off, len)) return;
                        FileOutputStream o = tunOut;
                        if (o != null) try { synchronized (o) { o.write(b, off, len); } } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
                    }
                };
                if (pf != null) {
                    java.util.List<java.net.InetSocketAddress> eps = org.grove.guard.fw.warp.Profiles.endpoints(pf);
                    if (eps.isEmpty()) throw new Exception("Can't find the server " + pf.endpoint);
                    wg = new org.grove.guard.fw.warp.WireGuard(pf.priv, pf.peer, eps, pf.psk, pf.keepalive, sink0, new org.grove.guard.fw.warp.WireGuard.Protector() {
                        @Override public void protect(java.net.DatagramSocket s) { Service.this.protect(s); }
                    });
                } else
                wg = new org.grove.guard.fw.warp.WireGuard(org.grove.guard.fw.warp.Warp.priv(c), org.grove.guard.fw.warp.Warp.peer(c), org.grove.guard.fw.warp.Warp.endpoints(c),
                        null /* WARP's reserved bytes break the handshake */, new org.grove.guard.fw.warp.WireGuard.Sink() {
                            @Override public void packet(byte[] b, int off, int len) {
                                if (warpDnsReply(b, off, len)) return;
                                FileOutputStream o = tunOut;
                                if (o != null) try { synchronized (o) { o.write(b, off, len); } } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
                            }
                        }, new org.grove.guard.fw.warp.WireGuard.Protector() {
                            @Override public void protect(java.net.DatagramSocket s) { Service.this.protect(s); }
                        });
                if (stop) wg.close();
                android.util.Log.i("GroveWARP", "WARP started");
                final org.grove.guard.fw.warp.WireGuard w0 = wg;
                new Thread(new Runnable() { @Override public void run() {
                    for (int i = 0; i < 45 && !stop && w0 == wg; i++) { // remember the address that answered, try it first next time
                        if (w0.connected()) {
                            String st = w0.status();
                            if (st.startsWith("Connected via ")) { String ep = st.substring(14); int k = ep.indexOf(' '); Prefs.sp(c).edit().putString("warp_ok_ep", k > 0 ? ep.substring(0, k) : ep).apply(); }
                            android.util.Log.i("GroveWARP", st);
                            warpProblem = null;
                            return;
                        }
                        try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
                    }
                    if (stop || w0 != wg) return;
                    // never leave the phone without internet: try the other engine once, then fall back to the DNS filter alone
                    if (!org.grove.guard.fw.warp.WireGuard.useJava && !"Java".equals(w0.engine())) {
                        android.util.Log.w("GroveWARP", "Rust engine got no answer (" + w0.status() + "): trying the Java engine");
                        org.grove.guard.fw.warp.WireGuard.useJava = true; rustFailed = true;
                        Events.add(Events.ERROR, "Rust engine couldn't connect", "Cloudflare didn't answer BoringTun · switched to the Java engine");
                    } else {
                        android.util.Log.w("GroveWARP", "no answer: " + w0.status() + " — DNS filter only for now");
                        warpOff = true;
                        warpProblem = "Couldn't reach " + (profile != null ? "your WireGuard server" : "Cloudflare WARP") + " on this network (" + w0.status() + "). Using the DNS filter only so the internet keeps working — it tries again when the network changes.";
                        Events.add(Events.ERROR, "WARP couldn't connect", warpProblem);
                    }
                    App.MAIN.post(new Runnable() { @Override public void run() { if (instance == Service.this) rebuild(); } });
                } }, "warp-watch").start();
                Events.add(Events.FW, pf != null ? "WireGuard on: " + pf.name : "WARP on", pf != null ? pf.endpoint : org.grove.guard.fw.warp.Warp.plus(c) ? "Cloudflare WARP+" : "Cloudflare WARP");
            } catch (Exception e) {
                android.util.Log.w("GroveWARP", "WARP failed", e);
                Events.add(Events.ERROR, "WARP couldn't start", String.valueOf(e.getMessage()));
            }
        }

        private static boolean isDns(byte[] p, int n) {
            int ver = (p[0] >> 4) & 0xF, h, proto;
            if (ver == 4) { h = (p[0] & 0xF) * 4; proto = p[9] & 0xFF; } else if (ver == 6) { h = 40; proto = p[6] & 0xFF; } else return false;
            return proto == 17 && n >= h + 8 && (((p[h + 2] & 0xFF) << 8) | (p[h + 3] & 0xFF)) == 53;
        }

        private void loop() {
            final ParcelFileDescriptor mine = tun; // this reader belongs to this tunnel only: it ends when the tunnel is replaced or closed
            if (mine == null) return;
            FileInputStream in = new FileInputStream(mine.getFileDescriptor());
            final FileOutputStream out = new FileOutputStream(mine.getFileDescriptor());
            tunOut = out;
            byte[] buf = new byte[32767];
            int empty = 0;
            while (!stop && tun == mine) {
                int n;
                try { n = in.read(buf); } catch (Exception e) { break; }
                if (n < 0) break; // closed: never spin on it
                if (n == 0) { if (++empty > 50) try { Thread.sleep(20); } catch (InterruptedException e) { break; } continue; }
                empty = 0;
                if (warpMode && !isDns(buf, n)) { org.grove.guard.fw.warp.WireGuard w = wg; if (w != null) w.send(buf, 0, n); continue; } // through WARP, in order
                final byte[] pkt = java.util.Arrays.copyOf(buf, n);
                try { pool.execute(new Runnable() { @Override public void run() { handle(pkt, out); } }); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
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
                byte[] answer = resolve(q, host, type, app);
                byte[] reply = ver == 4 ? wrap4(p, ipHdr, answer) : wrap6(p, answer);
                synchronized (out) { out.write(reply); }
            } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
        }

        /** One lookup through the provider and the filter (counted and logged). Returns the answer to give back. */
        byte[] resolve(byte[] q, String host, String type, String app) {
                // 1. ask your DNS provider first (its own blocking applies), 2. then Bastion's filter checks the
                //    name and every name the answer points to (trackers hidden behind a CNAME)
                queries.incrementAndGet(); lastQuery = System.currentTimeMillis();
                String gone = app == null || app.isEmpty() || Locked.installed(this).isEmpty() ? null : Locked.kind(this, PKG.get(app));
                if (gone != null) { // Reddit apps and manga readers: no internet. "Try again" rather than "doesn't exist": Android would remember that for other apps too
                    org.grove.guard.Stats.dns(this, true, "Always-blocked apps");
                    blockedTotal.incrementAndGet();
                    add(this, new Entry(System.currentTimeMillis(), host, type, app, true, gone + " \u00b7 blocked for good"));
                    return failAnswer(q);
                }
                if (Tunnel.skips(this, host)) return around(q, host, type, app);
                WebFilter.Verdict v = WebFilter.decideDns(this, host);
                byte[] up = null;
                if (!v.block) { // blocked names never go out: no radio wake-up, no data, for every ad request apps repeat
                    up = cached(q);
                    if (up == null) { up = forward(q); if (up != null) remember(q, up); }
                }
                boolean byProvider = false;
                if (up != null) {
                    Answer an = parse(up);
                    if (!v.block) for (String cn : an.cnames) {
                        String cl = DnsLists.match(this, cn); // block lists only: ad rules would catch shared CDNs and break sites
                        WebFilter.Verdict cv = cl == null ? new WebFilter.Verdict(false, "", "") : new WebFilter.Verdict(true, "list", cl);
                        if (cv.block) { v = new WebFilter.Verdict(true, cv.kind, cv.why + " · hidden as " + cn); break; }
                    }
                    byProvider = !v.block && an.sinkholed;
                }
                boolean blocked = v.block || byProvider;
                String why = v.block ? v.why : byProvider ? "blocked by " + providerName(this) : "";
                org.grove.guard.Stats.dns(this, blocked, v.block ? org.grove.guard.Stats.source(v.kind, v.why) : byProvider ? providerName(this) : null);
                byte[] answer = v.block ? blockedAnswer(q) : up != null ? up : failAnswer(q); // the provider's own block answer passes through; no answer → "try again" at once instead of a hang
                if (blocked) blockedTotal.incrementAndGet();
                add(this, new Entry(System.currentTimeMillis(), host, type, app, blocked, why));
                return answer;
        }

        /** A site that goes around the VPN: asked from the network's own DNS (a router's name is only known there), never blocked. */
        private byte[] around(byte[] q, String host, String type, String app) {
            byte[] a = networkLookup(q);
            if (a == null && !Tunnel.localName(host)) a = forward(q); // local names never leave the house
            if (a != null && Tunnel.met(this, host, parse(a).addrs) && warpMode) Dns.changed(this); // new addresses: the tunnel must leave them out too
            org.grove.guard.Stats.dns(this, false, null);
            add(this, new Entry(System.currentTimeMillis(), host, type, app, false, "tunneling"));
            return a != null ? a : failAnswer(q);
        }

        /** Asks the DNS servers of the Wi-Fi or mobile network directly. Null = no answer. */
        private byte[] networkLookup(byte[] q) {
            android.net.Network n = underlying();
            android.net.LinkProperties lp = n == null ? null : getSystemService(ConnectivityManager.class).getLinkProperties(n);
            if (lp == null) return null;
            for (InetAddress server : lp.getDnsServers()) {
                try (java.net.DatagramSocket s = new java.net.DatagramSocket()) {
                    protect(s);
                    n.bindSocket(s);
                    s.setSoTimeout(2000);
                    s.connect(server, 53); // only this server may answer
                    s.send(new java.net.DatagramPacket(q, q.length));
                    java.net.DatagramPacket r = new java.net.DatagramPacket(new byte[4096], 4096);
                    long end = android.os.SystemClock.elapsedRealtime() + 2000;
                    while (android.os.SystemClock.elapsedRealtime() < end) {
                        s.receive(r);
                        if (r.getLength() >= 12 && r.getData()[0] == q[0] && r.getData()[1] == q[1]) return java.util.Arrays.copyOf(r.getData(), r.getLength());
                    }
                } catch (java.io.IOException e) { org.grove.guard.Io.fail(e); } // the next server may answer
            }
            return null;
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
        static final class Answer { boolean sinkholed; final java.util.List<String> cnames = new java.util.ArrayList<>(); final java.util.List<java.net.InetAddress> addrs = new java.util.ArrayList<>(); }

        /** Reads an answer: CNAME targets, and whether the provider "sinkholed" it (0.0.0.0 / :: = blocked by them). */
        static Answer parse(byte[] m) {
            Answer a = new Answer();
            try {
                int qd = ((m[4] & 0xFF) << 8) | (m[5] & 0xFF), an = ((m[6] & 0xFF) << 8) | (m[7] & 0xFF);
                int i = 12;
                for (int k = 0; k < qd; k++) { i = skipName(m, i) + 4; }
                for (int k = 0; k < an && i < m.length; k++) {
                    i = skipName(m, i);
                    int type = ((m[i] & 0xFF) << 8) | (m[i + 1] & 0xFF);
                    int len = ((m[i + 8] & 0xFF) << 8) | (m[i + 9] & 0xFF);
                    int d = i + 10;
                    if ((type == 1 && len == 4) || (type == 28 && len == 16)) try { a.addrs.add(java.net.InetAddress.getByAddress(java.util.Arrays.copyOfRange(m, d, d + len))); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
                    if (type == 5) a.cnames.add(readName(m, d).toLowerCase(Locale.ROOT));
                    else if (type == 1 && len == 4 && m[d] == 0 && m[d + 1] == 0 && m[d + 2] == 0 && m[d + 3] == 0) a.sinkholed = true;
                    else if (type == 28 && len == 16) { boolean z = true; for (int j = 0; j < 16; j++) if (m[d + j] != 0) z = false; if (z) a.sinkholed = true; }
                    i = d + len;
                }
            } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
            return a;
        }

        private static int skipName(byte[] m, int i) {
            while (i < m.length) {
                int l = m[i] & 0xFF;
                if (l == 0) return i + 1;
                if ((l & 0xC0) == 0xC0) return i + 2;
                i += 1 + l;
            }
            return i;
        }

        private static String readName(byte[] m, int i) {
            StringBuilder sb = new StringBuilder();
            int jumps = 0;
            while (i < m.length && jumps < 20) {
                int l = m[i] & 0xFF;
                if (l == 0) break;
                if ((l & 0xC0) == 0xC0) { i = ((l & 0x3F) << 8) | (m[i + 1] & 0xFF); jumps++; continue; }
                if (sb.length() > 0) sb.append('.');
                sb.append(new String(m, i + 1, l, StandardCharsets.US_ASCII));
                i += 1 + l;
            }
            return sb.toString();
        }

        /** SERVFAIL: apps retry straight away instead of waiting for a timeout. */
        private static byte[] failAnswer(byte[] q) {
            byte[] r = q.clone();
            r[2] = (byte) (0x80 | (q[2] & 0x01)); r[3] = (byte) 0x82;
            for (int i = 6; i < 12; i++) r[i] = 0;
            return r;
        }

        // a short answer cache (60 s): pages ask the same names many times
        private static final java.util.Map<String, Object[]> CACHE = new java.util.LinkedHashMap<String, Object[]>(256, 0.75f, true) {
            @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, Object[]> e) { return size() > 1000; }
        };

        private static String key(byte[] q) { return new String(q, 2, q.length - 2, StandardCharsets.ISO_8859_1); }

        private static byte[] cached(byte[] q) {
            Object[] e;
            synchronized (CACHE) { e = CACHE.get(key(q)); }
            if (e == null || System.currentTimeMillis() > (Long) e[1]) return null;
            byte[] a = ((byte[]) e[0]).clone();
            a[0] = q[0]; a[1] = q[1];
            return a;
        }

        private static void remember(byte[] q, byte[] a) {
            if (a.length < 12 || (a[3] & 0x0F) != 0) return; // only good answers
            long ttl = Math.max(120, Math.min(3600, minTtl(a))); // the answer's own lifetime (2 min – 1 h): fewer trips over the radio
            synchronized (CACHE) { CACHE.put(key(q), new Object[]{a, System.currentTimeMillis() + ttl * 1000L}); }
        }

        /** Smallest TTL among the answer's records (seconds), or 300 if it can't be read. */
        private static long minTtl(byte[] m) {
            try {
                int qd = ((m[4] & 0xFF) << 8) | (m[5] & 0xFF), an = ((m[6] & 0xFF) << 8) | (m[7] & 0xFF), i = 12;
                for (int k = 0; k < qd; k++) i = skipName(m, i) + 4;
                long min = Long.MAX_VALUE;
                for (int k = 0; k < an; k++) {
                    i = skipName(m, i);
                    long ttl = ((long) (m[i + 4] & 0xFF) << 24) | ((m[i + 5] & 0xFF) << 16) | ((m[i + 6] & 0xFF) << 8) | (m[i + 7] & 0xFF);
                    int rd = ((m[i + 8] & 0xFF) << 8) | (m[i + 9] & 0xFF);
                    min = Math.min(min, ttl);
                    i += 10 + rd;
                }
                return min == Long.MAX_VALUE ? 300 : min;
            } catch (Exception e) { return 300; }
        }

        private static byte[] blockedAnswer(byte[] q) {
            try { // header + question + an SOA (minimum 1 h): Android caches "no such site" for 5 min and apps stop asking every few seconds
                int end = skipName(q, 12) + 4;
                byte[] r = new byte[end + 2 + 10 + 22];
                System.arraycopy(q, 0, r, 0, end);
                r[2] = (byte) (0x80 | (q[2] & 0x79)); r[3] = (byte) 0x83;
                r[4] = 0; r[5] = 1; r[6] = r[7] = 0; r[8] = 0; r[9] = 1; r[10] = r[11] = 0;
                int i = end;
                r[i++] = (byte) 0xC0; r[i++] = 12;         // the asked name
                r[i++] = 0; r[i++] = 6; r[i++] = 0; r[i++] = 1; // SOA, IN
                r[i++] = 0; r[i++] = 0; r[i++] = 0x01; r[i++] = 0x2C; // TTL 300 (5 min: an allow you add takes effect quickly)
                r[i++] = 0; r[i++] = 22;
                r[i++] = 0; r[i++] = 0;                     // mname ".", rname "."
                int[] v = {1, 3600, 600, 86400, 300};      // serial, refresh, retry, expire, minimum
                for (int x : v) { r[i++] = (byte) (x >> 24); r[i++] = (byte) (x >> 16); r[i++] = (byte) (x >> 8); r[i++] = (byte) x; }
                return r;
            } catch (Exception e) { /* odd question: plain NXDOMAIN below */ org.grove.guard.Io.fail(e); }
            byte[] r = q.clone();
            r[2] = (byte) (0x80 | (q[2] & 0x79)); // QR=1, keep opcode + RD
            r[3] = (byte) 0x83;                    // RA=1, rcode 3
            r[6] = r[7] = r[8] = r[9] = r[10] = r[11] = 0;
            return r;
        }

        private volatile long lastFallbackNote;

        /** Sends the question encrypted to your provider; if it can't be reached, to Cloudflare, so the internet keeps working. */
        // ---- lookups through WARP: Cloudflare's resolvers are asked inside the tunnel, like the official app does
        private final java.util.concurrent.ConcurrentHashMap<Integer, java.util.concurrent.ArrayBlockingQueue<byte[]>> warpDns = new java.util.concurrent.ConcurrentHashMap<>();
        private final java.util.Random rnd = new java.util.Random();
        private boolean warpDnsLogged;

        /** Cloudflare's plain resolver address for the chosen provider (same filtering), or null for other providers. */
        private String warpResolver(String doh) {
            if (doh == null) return "1.1.1.1";
            if (doh.contains("//security.cloudflare-dns.com")) return "1.1.1.2";
            if (doh.contains("//family.cloudflare-dns.com")) return "1.1.1.3";
            if (doh.contains("//cloudflare-dns.com") || doh.contains("//1.1.1.1") || doh.contains("//one.one.one.one")) return "1.1.1.1";
            return null;
        }

        private byte[] viaWarp(byte[] q, String ip) {
            org.grove.guard.fw.warp.WireGuard w = wg;
            if (w == null || !w.connected()) return null;
            try {
                byte[] src = java.net.InetAddress.getByName(org.grove.guard.fw.warp.Warp.v4(this)).getAddress(), dst = java.net.InetAddress.getByName(ip).getAddress();
                int sport = 40000 + rnd.nextInt(20000);
                java.util.concurrent.ArrayBlockingQueue<byte[]> box = new java.util.concurrent.ArrayBlockingQueue<>(1);
                warpDns.put(sport, box);
                byte[] p = new byte[28 + q.length];
                p[0] = 0x45; p[2] = (byte) (p.length >> 8); p[3] = (byte) p.length; p[8] = 64; p[9] = 17;
                System.arraycopy(src, 0, p, 12, 4); System.arraycopy(dst, 0, p, 16, 4);
                int sum = 0; for (int i = 0; i < 20; i += 2) sum += ((p[i] & 0xFF) << 8) | (p[i + 1] & 0xFF);
                while ((sum >> 16) != 0) sum = (sum & 0xFFFF) + (sum >> 16);
                sum = ~sum & 0xFFFF; p[10] = (byte) (sum >> 8); p[11] = (byte) sum;
                p[20] = (byte) (sport >> 8); p[21] = (byte) sport; p[23] = 53;
                int ul = 8 + q.length; p[24] = (byte) (ul >> 8); p[25] = (byte) ul; // UDP checksum 0: allowed on IPv4
                System.arraycopy(q, 0, p, 28, q.length);
                w.send(p, 0, p.length);
                byte[] a = box.poll(2500, java.util.concurrent.TimeUnit.MILLISECONDS);
                warpDns.remove(sport);
                return a;
            } catch (Exception e) { return null; }
        }

        /** A packet from WARP: if it answers one of our lookups, take it (true); otherwise it's for an app. */
        private boolean warpDnsReply(byte[] b, int off, int len) {
            if (warpDns.isEmpty() || len < 28 || (b[off] & 0xF0) != 0x40 || (b[off + 9] & 0xFF) != 17) return false;
            int h = (b[off] & 0xF) * 4;
            if (len < h + 8 || (((b[off + h] & 0xFF) << 8) | (b[off + h + 1] & 0xFF)) != 53) return false;
            int dport = ((b[off + h + 2] & 0xFF) << 8) | (b[off + h + 3] & 0xFF);
            java.util.concurrent.ArrayBlockingQueue<byte[]> box = warpDns.get(dport);
            if (box == null) return false;
            if (!box.offer(java.util.Arrays.copyOfRange(b, off + h + 8, off + len))) org.grove.guard.Io.fail(new org.grove.guard.Io.NetEvent("WARP DNS reply came after the lookup gave up"));
            return true;
        }

        private byte[] forward(byte[] q) {
            if (warpMode && profile == null) { // with WARP on, ask Cloudflare inside the tunnel ("DNS over WARP")
                String ip = warpResolver(dohUrl(this));
                if (ip != null) { byte[] a = viaWarp(q, ip); if (a != null) { if (!warpDnsLogged) { warpDnsLogged = true; android.util.Log.i("GroveWARP", "DNS over WARP ok via " + ip); } return a; } }
            }
            String u = dohUrl(this);
            byte[] a = u == null || u.isEmpty() ? null : doh(u, q);
            if (a != null) return a;
            a = doh("https://cloudflare-dns.com/dns-query", q);
            if (a == null && System.currentTimeMillis() - lastFailLog > 10_000) { lastFailLog = System.currentTimeMillis(); android.util.Log.w("GroveDNS", "lookup failed on " + underlying()); }
            if (a != null && System.currentTimeMillis() - lastFallbackNote > 3600_000L) {
                lastFallbackNote = System.currentTimeMillis();
                Events.add(Events.ERROR, providerName(this) + " couldn't be reached", "Lookups went to Cloudflare meanwhile, so the internet kept working");
            }
            return a;
        }

        private long lastFailLog;
        private volatile android.net.Network under;
        private volatile long underAt;

        /** The real network (Wi-Fi or mobile) under the VPN, checked at most every 10 s. */
        private android.net.Network underlying() {
            long now = System.currentTimeMillis();
            if (under != null && now - underAt < 10_000) return under;
            android.net.Network found = null;
            try {
                android.net.ConnectivityManager cm = getSystemService(android.net.ConnectivityManager.class);
                int best = -1;
                for (android.net.Network n : cm.getAllNetworks()) { // like Android: working Wi-Fi first, then wired, then mobile data
                    android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                    if (nc == null || nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) || !nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue;
                    int score = (nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) ? 10 : 0)
                            + (nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ? 3 : nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) ? 2 : 1);
                    if (score > best) { best = score; found = n; }
                }
            } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
            under = found; underAt = now;
            return found;
        }

        private byte[] doh(String url, byte[] q) {
            HttpURLConnection con = null;
            try {
                android.net.Network net = underlying(); // per-network connections: after Wi-Fi ⇄ mobile no dead ones from the old network are reused
                con = (HttpURLConnection) (net != null ? net.openConnection(new URL(url)) : new URL(url).openConnection());
                con.setConnectTimeout(3000);
                con.setReadTimeout(4000);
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
                try { String lb = getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pk[0], 0)).toString(); PKG.put(lb, pk[0]); return lb; }
                catch (Exception e) { PKG.put(pk[0], pk[0]); return pk[0]; }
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
