/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.fw;

import android.Manifest;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Icon;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.provider.Settings;
import android.service.quicksettings.TileService;

import org.grove.guard.App;
import org.grove.guard.Events;
import org.grove.guard.Prefs;
import org.grove.guard.R;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Android's Private DNS (DNS-over-TLS), managed like ADNS: on/off/automatic with the chosen provider, a one-time
 * permission so it works without Shizuku running, a quick settings tile, and Wi-Fi rules (a different setting on
 * chosen Wi-Fi networks, back to normal when you leave). Every change is written to Activity.
 */
public final class PrivateDns {
    private PrivateDns() { }

    public static final String OFF = "off", AUTO = "opportunistic", HOST = "hostname";
    public static final String RULES = "pdns_wifi_rules", RULES_ON = "pdns_wifi_rules_on", RULE_ACTIVE = "pdns_rule_active", WANT = "pdns_want";

    public static String mode(Context c) {
        String m = Settings.Global.getString(c.getContentResolver(), "private_dns_mode");
        return m == null ? AUTO : m;
    }

    public static String host(Context c) { return Settings.Global.getString(c.getContentResolver(), "private_dns_specifier"); }

    /** True when the filter is on and Private DNS runs inside it (checked here, then sent encrypted to the provider). */
    public static boolean viaFilter(Context c) { return Dns.mode(c) == Dns.FILTER && HOST.equals(Prefs.str(c, WANT, null)); }

    public static boolean on(Context c) { return HOST.equals(mode(c)) || viaFilter(c); }

    /** Short text for the current state: "dns.adguard-dns.com", "Automatic" or "Off". */
    public static String label(Context c) {
        if (viaFilter(c)) { String h = chosenHost(c); return (h == null ? Dns.providerName(c) : h) + " · with the filter"; }
        String m = mode(c);
        if (HOST.equals(m)) { String h = host(c); return h == null || h.isEmpty() ? "On" : h; }
        return OFF.equals(m) ? "Off" : "Automatic";
    }

    public static boolean canWrite(Context c) {
        return c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED;
    }

    public static String adbCommand(Context c) { return "adb shell pm grant " + c.getPackageName() + " android.permission.WRITE_SECURE_SETTINGS"; }

    /** Grants the permission once through Shizuku or root, so Private DNS works afterwards without them. Blocking. */
    public static boolean grant(Context c) {
        Shell.Result r = Shell.run(c, "pm grant " + c.getPackageName() + " android.permission.WRITE_SECURE_SETTINGS\n");
        return r != null && canWrite(c);
    }

    /** Sets Android's Private DNS. Null when done, otherwise what went wrong. Blocking (may use Shizuku). */
    public static String set(Context c, String mode, String host, String why) {
        boolean ok = false;
        if (canWrite(c)) {
            try {
                if (HOST.equals(mode)) Settings.Global.putString(c.getContentResolver(), "private_dns_specifier", host);
                ok = Settings.Global.putString(c.getContentResolver(), "private_dns_mode", mode);
            } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
        }
        if (!ok) {
            String sh = (HOST.equals(mode) ? "settings put global private_dns_specifier " + Shell.q(host) + "\n" : "") + "settings put global private_dns_mode " + Shell.q(mode) + "\n";
            if (Shell.run(c, sh) == null) return "Groveguard needs permission to change Private DNS. Allow it once with Shizuku, or with a computer: " + adbCommand(c);
        }
        Events.add(Events.FW, HOST.equals(mode) ? "Private DNS on: " + host : OFF.equals(mode) ? "Private DNS off" : "Private DNS automatic", why == null ? "Private DNS" : why);
        App.MAIN.post(new Runnable() { @Override public void run() { Tile.refresh(App.ctx()); } });
        return null;
    }

    /** The chosen provider's host name (from DNS protection's provider list), or null. */
    public static String chosenHost(Context c) { return Dns.privateHost(c); }

    /** Your own choice (not a Wi-Fi rule): turn on with the chosen provider, or off/automatic. Blocking. */
    public static String choose(Context c, String mode) {
        String host = HOST.equals(mode) ? chosenHost(c) : null;
        if (HOST.equals(mode) && (host == null || host.isEmpty())) return "Pick a provider with a Private DNS address first";
        Prefs.set(c, WANT, mode);
        if (Dns.mode(c) == Dns.FILTER) {
            // Both at once: the filter checks every lookup on the phone, then sends it encrypted (DNS-over-HTTPS) to
            // this provider. Android's own Private DNS stays off meanwhile, otherwise apps' lookups would skip the filter.
            Events.add(Events.FW, HOST.equals(mode) ? "Private DNS on with the filter: " + Dns.providerName(c) : "Private DNS off", "Sent encrypted to the provider, then checked by Groveguard");
            Dns.restart(c);
            App.MAIN.post(new Runnable() { @Override public void run() { Tile.refresh(App.ctx()); } });
            return null;
        }
        if (HOST.equals(mode)) Prefs.sp(c).edit().putInt(Dns.MODE, Dns.PRIVATE).apply();
        else if (Dns.mode(c) == Dns.PRIVATE) Prefs.sp(c).edit().putInt(Dns.MODE, Dns.OFF).apply();
        String rule = activeRule(c);
        if (rule != null) return null; // a Wi-Fi rule is in charge right now; your choice applies when you leave that Wi-Fi
        return set(c, mode, host, "Your choice");
    }

    // ---------------------------------------------------------------- Wi-Fi rules

    public static final class Rule {
        public String ssid;
        public String mode;  // off / opportunistic / hostname
        public String host;  // for hostname; empty = the chosen provider
        public JSONObject json() { try { return new JSONObject().put("ssid", ssid).put("mode", mode).put("host", host == null ? "" : host); } catch (Exception e) { return new JSONObject(); } }
        public String describe() { return HOST.equals(mode) ? "Private DNS on" + (host == null || host.isEmpty() ? " (your provider)" : ": " + host) : OFF.equals(mode) ? "Private DNS off" : "Automatic"; }
    }

    public static List<Rule> rules(Context c) {
        List<Rule> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(Prefs.str(c, RULES, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Rule r = new Rule();
                r.ssid = o.optString("ssid"); r.mode = o.optString("mode", OFF); r.host = o.optString("host", "");
                out.add(r);
            }
        } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
        return out;
    }

    public static void saveRules(Context c, List<Rule> rules) {
        JSONArray a = new JSONArray();
        for (Rule r : rules) a.put(r.json());
        Prefs.set(c, RULES, a.toString());
        watch(c);
        recheck(c);
    }

    public static boolean rulesOn(Context c) { return Prefs.on(c, RULES_ON, true) && !rules(c).isEmpty(); }

    public static boolean hasLocation(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasBackgroundLocation(Context c) {
        return Build.VERSION.SDK_INT < 29 || c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** The Wi-Fi network name now, or null (not on Wi-Fi, or Android hides it without location access). */
    @SuppressWarnings("deprecation")
    public static String currentSsid(Context c) {
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            NetworkCapabilities nc = cm.getNetworkCapabilities(cm.getActiveNetwork());
            if (nc == null || !nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return null;
            WifiInfo wi = c.getApplicationContext().getSystemService(WifiManager.class).getConnectionInfo();
            String s = wi == null ? null : wi.getSSID();
            if (s == null || s.equals(WifiManager.UNKNOWN_SSID)) return null;
            if (s.length() > 1 && s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length() - 1);
            return s;
        } catch (Exception e) { return null; }
    }

    private static String activeRule(Context c) { return Prefs.str(c, RULE_ACTIVE, null); }

    /** Looks at the current network and applies the matching Wi-Fi rule, or your own choice when none matches. Blocking. */
    public static void recheck(Context ctx) {
        final Context c = ctx.getApplicationContext();
        if (Dns.mode(c) == Dns.FILTER) return; // the filter handles DNS (with your provider); Android's setting stays off
        String ssid = rulesOn(c) ? currentSsid(c) : null;
        Rule match = null;
        if (ssid != null) for (Rule r : rules(c)) if (r.ssid.equals(ssid)) { match = r; break; }
        String was = activeRule(c);
        if (match != null) {
            String host = HOST.equals(match.mode) ? (match.host == null || match.host.isEmpty() ? chosenHost(c) : match.host) : null;
            boolean same = match.mode.equals(mode(c)) && (!HOST.equals(match.mode) || (host != null && host.equals(host(c))));
            Prefs.set(c, RULE_ACTIVE, match.ssid);
            if (!same && (!HOST.equals(match.mode) || host != null)) set(c, match.mode, host, "Wi-Fi rule: " + match.ssid);
        } else if (was != null) {
            Prefs.sp(c).edit().remove(RULE_ACTIVE).apply();
            String want = Prefs.str(c, WANT, null);
            if (want != null) {
                String host = HOST.equals(want) ? chosenHost(c) : null;
                if (!HOST.equals(want) || host != null) set(c, want, host, "Left Wi-Fi " + was);
            }
        }
    }

    /** Asks Android to tell us about network changes even while Groveguard isn't running (no service needed). */
    public static void watch(Context ctx) {
        Context c = ctx.getApplicationContext();
        try {
            ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
            PendingIntent pi = PendingIntent.getBroadcast(c, 0x5D45, new Intent(c, NetChange.class),
                    PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0));
            try { cm.unregisterNetworkCallback(pi); } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
            if (rules(c).isEmpty() || !Prefs.on(c, RULES_ON, true)) return;
            cm.registerNetworkCallback(new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), pi);
            cm.registerNetworkCallback(new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR).build(), pi);
        } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
    }

    public static class NetChange extends BroadcastReceiver {
        @Override public void onReceive(Context ctx, Intent i) {
            final Context c = ctx.getApplicationContext();
            final PendingResult pr = goAsync();
            App.IO.execute(new Runnable() {
                @Override public void run() {
                    try { Thread.sleep(1500); recheck(c); } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); } finally { pr.finish(); }
                }
            });
        }
    }

    // ---------------------------------------------------------------- quick settings tile

    public static class Tile extends TileService {
        static void refresh(Context c) {
            try { TileService.requestListeningState(c, new ComponentName(c, Tile.class)); } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
        }

        @Override public void onStartListening() { update(); }

        private void update() {
            android.service.quicksettings.Tile t = getQsTile();
            if (t == null) return;
            boolean on = on(this);
            t.setState(on ? android.service.quicksettings.Tile.STATE_ACTIVE : android.service.quicksettings.Tile.STATE_INACTIVE);
            t.setLabel("Private DNS");
            if (Build.VERSION.SDK_INT >= 29) t.setSubtitle(label(this));
            t.setIcon(Icon.createWithResource(this, R.drawable.ic_link));
            t.updateTile();
        }

        @Override public void onClick() {
            final Context c = getApplicationContext();
            final boolean turnOn = !on(c);
            App.IO.execute(new Runnable() {
                @Override public void run() {
                    String err = choose(c, turnOn ? HOST : OFF);
                    if (err != null) Events.add(Events.ERROR, "Couldn't change Private DNS", err);
                    App.MAIN.post(new Runnable() { @Override public void run() { update(); } });
                }
            });
        }
    }
}
