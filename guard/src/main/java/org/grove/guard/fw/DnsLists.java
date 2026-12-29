/*
 * Bastion — malware scanner, link guard and network filter for Android.
 * Copyright (C) 2026 Bastion contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.fw;

import android.content.Context;

import org.grove.guard.App;
import org.grove.guard.Events;
import org.grove.guard.Prefs;
import org.grove.guard.web.DomainSet;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Block lists for the DNS filter (the built-in VPN). A catalog of well-known, maintained lists — nothing is used
 * until you add it. Added lists are downloaded, kept compact on the phone and refreshed daily.
 */
public final class DnsLists {
    /** Guards the class-wide state (a private lock: other code can't hold it). */
    private static final Object CLASS_LOCK = new Object();

    private DnsLists() { }

    public static final class L {
        public final String id, group, name, desc, url, size;
        L(String id, String group, String name, String desc, String url, String size) {
            this.id = id; this.group = group; this.name = name; this.desc = desc; this.url = url; this.size = size;
        }
    }

    private static final String HZ = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/";
    private static final String BLP = "https://blocklistproject.github.io/Lists/alt-version/";
    private static final String SB = "https://raw.githubusercontent.com/StevenBlack/hosts/master/";

    public static final String[] GROUPS = {"Recommended", "All-in-one ads & trackers", "Security", "Phone & device trackers", "Content", "Apps & social media", "Bypass & misc"};

    public static final L[] CATALOG = {
            // Recommended
            new L("hz-multi", "Recommended", "HaGeZi Multi NORMAL", "Ads, trackers, telemetry, phishing, malware, scams, crypto mining. Balanced: rarely breaks anything.", HZ + "multi-onlydomains.txt", "~200k"),
            new L("hz-tif-mini", "Recommended", "HaGeZi Threat Intelligence (mini)", "Fresh malware, phishing, scam and spyware domains from many threat feeds.", HZ + "tif.mini-onlydomains.txt", "~150k"),
            new L("hz-popupads-r", "Recommended", "HaGeZi Pop-up ads", "Pop-up, pop-under and scam redirect ads.", HZ + "popupads-onlydomains.txt", "~60k"),
            // All-in-one
            new L("hz-light", "All-in-one ads & trackers", "HaGeZi Light", "Basic ad and tracker blocking, almost never breaks sites.", HZ + "light-onlydomains.txt", "~70k"),
            new L("hz-pro", "All-in-one ads & trackers", "HaGeZi Pro", "Stronger blocking. A few sites may need allowing.", HZ + "pro-onlydomains.txt", "~300k"),
            new L("hz-pro-plus", "All-in-one ads & trackers", "HaGeZi Pro++", "Aggressive. Some apps/links may break.", HZ + "pro.plus-onlydomains.txt", "~400k"),
            new L("hz-ultimate", "All-in-one ads & trackers", "HaGeZi Ultimate", "Strictest. Expect to allow some sites by hand.", HZ + "ultimate-onlydomains.txt", "~600k"),
            new L("oisd-small", "All-in-one ads & trackers", "OISD Small", "Ads, trackers, malware. Very low false positives.", "https://small.oisd.nl/", "~50k"),
            new L("oisd-big", "All-in-one ads & trackers", "OISD Big", "The well-known all-round list. Low false positives.", "https://big.oisd.nl/", "~200k"),
            new L("1hosts-lite", "All-in-one ads & trackers", "1Hosts Lite", "Ads, trackers, spyware. Balanced.", "https://raw.githubusercontent.com/badmojr/1Hosts/master/Lite/domains.wildcards", "~100k"),
            new L("1hosts-xtra", "All-in-one ads & trackers", "1Hosts Xtra", "Very aggressive version of 1Hosts.", "https://raw.githubusercontent.com/badmojr/1Hosts/master/Xtra/domains.wildcards", "~400k"),
            new L("adguard-dns", "All-in-one ads & trackers", "AdGuard DNS filter", "AdGuard's own DNS list: ads, trackers, mobile ads.", "https://adguardteam.github.io/HostlistsRegistry/assets/filter_1.txt", "~60k"),
            new L("stevenblack", "All-in-one ads & trackers", "StevenBlack Unified hosts", "Ads and malware from many sources merged.", SB + "hosts", "~80k"),
            new L("adaway", "All-in-one ads & trackers", "AdAway", "Mobile ad servers (the AdAway app's default).", "https://adaway.org/hosts.txt", "~6k"),
            new L("pgl", "All-in-one ads & trackers", "Peter Lowe's list", "Ad and tracking servers. Small and safe.", "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext", "~3k"),
            new L("someonewhocares", "All-in-one ads & trackers", "Dan Pollock's hosts", "Ads, trackers, banners, hijackers.", "https://someonewhocares.org/hosts/zero/hosts", "~15k"),
            new L("devdan-ads", "All-in-one ads & trackers", "Developer Dan · Ads & tracking", "Ads and tracking, extended.", "https://www.github.developerdan.com/hosts/lists/ads-and-tracking-extended.txt", "~200k"),
            new L("blp-ads", "All-in-one ads & trackers", "Block List Project · Ads", "Ad servers.", BLP + "ads-nl.txt", "~150k"),
            new L("blp-tracking", "All-in-one ads & trackers", "Block List Project · Tracking", "Tracking and analytics.", BLP + "tracking-nl.txt", "~15k"),
            new L("frogeye", "All-in-one ads & trackers", "Frogeye first-party trackers", "Trackers hidden as the site's own subdomain (CNAME cloaking).", "https://hostfiles.frogeye.fr/firstparty-trackers-hosts.txt", "~30k"),
            // Security
            new L("hz-tif", "Security", "HaGeZi Threat Intelligence (full)", "The full threat feed list: malware, phishing, scams, spam, C&C.", HZ + "tif-onlydomains.txt", "~1M"),
            new L("hz-tif-medium", "Security", "HaGeZi Threat Intelligence (medium)", "Between mini and full.", HZ + "tif.medium-onlydomains.txt", "~500k"),
            new L("hz-fake", "Security", "HaGeZi Fake", "Fake shops, fake streaming, scam and rip-off sites.", HZ + "fake-onlydomains.txt", "~10k"),
            new L("hz-dyndns", "Security", "HaGeZi Dynamic DNS", "Free dynamic-DNS names often used by malware.", HZ + "dyndns-onlydomains.txt", "~2k"),
            new L("hz-hoster", "Security", "HaGeZi Badware hoster", "Free hosting abused for malware and phishing.", HZ + "hoster-onlydomains.txt", "~2k"),
            new L("hz-urlshortener", "Security", "HaGeZi URL shorteners", "Link shorteners (hide where a link really goes). May break some links.", HZ + "urlshortener-onlydomains.txt", "~5k"),
            new L("urlhaus", "Security", "URLhaus (abuse.ch)", "Sites spreading malware right now.", "https://malware-filter.gitlab.io/malware-filter/urlhaus-filter-hosts-online.txt", "~3k"),
            new L("phishing-army", "Security", "Phishing Army (extended)", "Phishing sites.", "https://phishing.army/download/phishing_army_blocklist_extended.txt", "~150k"),
            new L("dandelion-malware", "Security", "DandelionSprout Anti-Malware", "Malware, scam and fake-antivirus sites.", "https://raw.githubusercontent.com/DandelionSprout/adfilt/master/Alternate%20versions%20Anti-Malware%20List/AntiMalwareHosts.txt", "~15k"),
            new L("blp-malware", "Security", "Block List Project · Malware", "Malware sites.", BLP + "malware-nl.txt", "~400k"),
            new L("blp-phishing", "Security", "Block List Project · Phishing", "Phishing sites.", BLP + "phishing-nl.txt", "~200k"),
            new L("blp-scam", "Security", "Block List Project · Scam", "Scam sites.", BLP + "scam-nl.txt", "~1k"),
            new L("blp-ransomware", "Security", "Block List Project · Ransomware", "Ransomware sites.", BLP + "ransomware-nl.txt", "~2k"),
            new L("blp-fraud", "Security", "Block List Project · Fraud", "Fraud sites.", BLP + "fraud-nl.txt", "~200k"),
            new L("blp-abuse", "Security", "Block List Project · Abuse", "Deceptive and abusive sites.", BLP + "abuse-nl.txt", "~400k"),
            new L("blp-crypto", "Security", "Block List Project · Crypto mining", "In-browser crypto miners.", BLP + "crypto-nl.txt", "~20k"),
            new L("blp-redirect", "Security", "Block List Project · Redirect", "Sites that redirect to scams.", BLP + "redirect-nl.txt", "~100k"),
            // device trackers
            new L("hz-native-xiaomi", "Phone & device trackers", "HaGeZi Native · Xiaomi", "Xiaomi/MIUI/HyperOS tracking and ads.", HZ + "native.xiaomi-onlydomains.txt", "~1k"),
            new L("hz-native-samsung", "Phone & device trackers", "HaGeZi Native · Samsung", "Samsung phone/TV tracking.", HZ + "native.samsung-onlydomains.txt", "~1k"),
            new L("hz-native-huawei", "Phone & device trackers", "HaGeZi Native · Huawei", "Huawei/Honor tracking.", HZ + "native.huawei-onlydomains.txt", "~1k"),
            new L("hz-native-oppo", "Phone & device trackers", "HaGeZi Native · OPPO/Realme/OnePlus", "OPPO, Realme and OnePlus tracking.", HZ + "native.oppo-realme-onlydomains.txt", "~1k"),
            new L("hz-native-vivo", "Phone & device trackers", "HaGeZi Native · Vivo", "Vivo/iQOO tracking.", HZ + "native.vivo-onlydomains.txt", "~1k"),
            new L("hz-native-apple", "Phone & device trackers", "HaGeZi Native · Apple", "Apple tracking.", HZ + "native.apple-onlydomains.txt", "~100"),
            new L("hz-native-amazon", "Phone & device trackers", "HaGeZi Native · Amazon", "Amazon devices and apps tracking.", HZ + "native.amazon-onlydomains.txt", "~500"),
            new L("hz-native-tiktok", "Phone & device trackers", "HaGeZi Native · TikTok", "TikTok tracking (TikTok still works).", HZ + "native.tiktok-onlydomains.txt", "~500"),
            new L("hz-native-tiktok-x", "Phone & device trackers", "HaGeZi Native · TikTok (extended)", "Stricter: may break TikTok.", HZ + "native.tiktok.extended-onlydomains.txt", "~1k"),
            new L("hz-native-win", "Phone & device trackers", "HaGeZi Native · Windows/Office", "Microsoft telemetry.", HZ + "native.winoffice-onlydomains.txt", "~500"),
            new L("hz-native-lg", "Phone & device trackers", "HaGeZi Native · LG webOS", "LG smart TV tracking.", HZ + "native.lgwebos-onlydomains.txt", "~100"),
            new L("hz-native-roku", "Phone & device trackers", "HaGeZi Native · Roku", "Roku tracking.", HZ + "native.roku-onlydomains.txt", "~100"),
            new L("perflyst-android", "Phone & device trackers", "Perflyst Android tracking", "Android apps' analytics and tracking.", "https://raw.githubusercontent.com/Perflyst/PiHoleBlocklist/master/android-tracking.txt", "~500"),
            new L("perflyst-tv", "Phone & device trackers", "Perflyst Smart TV", "Smart TV tracking and ads.", "https://raw.githubusercontent.com/Perflyst/PiHoleBlocklist/master/SmartTV.txt", "~300"),
            new L("blp-smarttv", "Phone & device trackers", "Block List Project · Smart TV", "Smart TV tracking.", BLP + "smart-tv-nl.txt", "~200"),
            new L("windows-spy", "Phone & device trackers", "WindowsSpyBlocker", "Windows spying and telemetry.", "https://raw.githubusercontent.com/crazy-max/WindowsSpyBlocker/master/data/hosts/spy.txt", "~400"),
            // content
            new L("hz-gambling", "Content", "HaGeZi Gambling", "Gambling and betting sites.", HZ + "gambling-onlydomains.txt", "~200k"),
            new L("hz-gambling-mini", "Content", "HaGeZi Gambling (mini)", "The most-visited gambling sites only.", HZ + "gambling.mini-onlydomains.txt", "~10k"),
            new L("blp-gambling", "Content", "Block List Project · Gambling", "Gambling sites.", BLP + "gambling-nl.txt", "~2k"),
            new L("hz-nsfw", "Content", "HaGeZi NSFW", "18+ sites (Bastion already always blocks 18+).", HZ + "nsfw-onlydomains.txt", "~80k"),
            new L("hz-piracy", "Content", "HaGeZi Anti-piracy", "Pirate streaming and download sites.", HZ + "anti.piracy-onlydomains.txt", "~10k"),
            new L("blp-piracy", "Content", "Block List Project · Piracy", "Piracy sites.", BLP + "piracy-nl.txt", "~2k"),
            new L("blp-torrent", "Content", "Block List Project · Torrent", "Torrent sites.", BLP + "torrent-nl.txt", "~2k"),
            new L("blp-drugs", "Content", "Block List Project · Drugs", "Drug sites.", BLP + "drugs-nl.txt", "~25k"),
            new L("blp-vaping", "Content", "Block List Project · Vaping", "Vape shops.", BLP + "vaping-nl.txt", "~500"),
            new L("sb-fakenews", "Content", "StevenBlack · Fake news", "Known fake-news sites.", SB + "alternates/fakenews-only/hosts", "~1k"),
            new L("devdan-hate", "Content", "Developer Dan · Hate & junk", "Hate and junk sites.", "https://www.github.developerdan.com/hosts/lists/hate-and-junk-extended.txt", "~1k"),
            new L("devdan-dating", "Content", "Developer Dan · Dating", "Dating sites and apps.", "https://www.github.developerdan.com/hosts/lists/dating-services-extended.txt", "~1k"),
            new L("hz-nosafesearch", "Content", "HaGeZi No Safe Search", "Search engines that can't be forced into Safe Search.", HZ + "nosafesearch-onlydomains.txt", "~300"),
            // apps & social
            new L("hz-social", "Apps & social media", "HaGeZi Social networks", "Facebook, Instagram, TikTok, X, Snapchat and others.", HZ + "social-onlydomains.txt", "~2k"),
            new L("sb-social", "Apps & social media", "StevenBlack · Social", "Social media sites.", SB + "alternates/social-only/hosts", "~3k"),
            new L("blp-facebook", "Apps & social media", "Block List Project · Facebook", "Facebook, Instagram, WhatsApp, Messenger.", BLP + "facebook-nl.txt", "~3k"),
            new L("devdan-facebook", "Apps & social media", "Developer Dan · Facebook", "Everything Meta/Facebook.", "https://www.github.developerdan.com/hosts/lists/facebook-extended.txt", "~3k"),
            new L("blp-tiktok", "Apps & social media", "Block List Project · TikTok", "TikTok completely.", BLP + "tiktok-nl.txt", "~3k"),
            new L("blp-twitter", "Apps & social media", "Block List Project · Twitter/X", "Twitter/X completely.", BLP + "twitter-nl.txt", "~100"),
            new L("blp-youtube", "Apps & social media", "Block List Project · YouTube", "YouTube completely.", BLP + "youtube-nl.txt", "~100"),
            new L("blp-whatsapp", "Apps & social media", "Block List Project · WhatsApp", "WhatsApp completely.", BLP + "whatsapp-nl.txt", "~100"),
            new L("blp-fortnite", "Apps & social media", "Block List Project · Fortnite", "Fortnite.", BLP + "fortnite-nl.txt", "~100"),
            new L("devdan-amp", "Apps & social media", "Developer Dan · Google AMP", "Google AMP pages (opens the real site instead).", "https://www.github.developerdan.com/hosts/lists/amp-hosts-extended.txt", "~5k"),
            // bypass
            new L("hz-bypass", "Bypass & misc", "HaGeZi DoH/VPN/TOR/Proxy bypass", "Stops apps going around the filter with their own encrypted DNS, VPNs or proxies.", HZ + "doh-vpn-proxy-bypass-onlydomains.txt", "~10k"),
            new L("hz-doh", "Bypass & misc", "HaGeZi Encrypted DNS servers", "Public DNS-over-HTTPS servers only.", HZ + "doh-onlydomains.txt", "~2k"),
    };

    public static final String ADDED = "dnsl_added", PAUSED = "dnsl_paused", CUSTOM = "dnsl_custom", WEB = "dns_use_web_lists";

    public static Set<String> added(Context c) { return Prefs.set(c, ADDED); }

    public static boolean isAdded(Context c, String id) { return added(c).contains(id); }

    public static boolean paused(Context c, String id) { return Prefs.set(c, PAUSED).contains(id); }

    /** Custom lists you added by address: "url" entries, id "custom-<hash>". */
    public static List<L> custom(Context c) {
        List<L> out = new ArrayList<>();
        for (String u : Prefs.set(c, CUSTOM)) out.add(new L("custom-" + Integer.toHexString(u.hashCode()), "Your lists", host(u), u, u, ""));
        return out;
    }

    private static String host(String u) { try { return new URL(u).getHost() + new URL(u).getPath(); } catch (Exception e) { return u; } }

    public static L find(Context c, String id) {
        for (L l : CATALOG) if (l.id.equals(id)) return l;
        for (L l : custom(c)) if (l.id.equals(id)) return l;
        return null;
    }

    static File dir(Context c) { File d = new File(c.getFilesDir(), "dnslists"); //noinspection ResultOfMethodCallIgnored
        org.grove.guard.Io.mkdirs(d); return d; }

    public static File file(Context c, String id) { return new File(dir(c), id + ".bin"); }

    // ---------------------------------------------------------------- loaded sets

    private static volatile List<DomainSet> sets = new ArrayList<>();
    private static volatile List<String> names = new ArrayList<>();
    private static volatile boolean loaded;
    private static volatile int total;

    public static int total() { return total; }

    public static int count(Context c, String id) {
        try { return file(c, id).exists() ? DomainSet.load(file(c, id)).size() : -1; } catch (Exception e) { return -1; }
    }

    /** Loads every added, not paused list. Blocking. */
    public static void load(Context c) { synchronized (CLASS_LOCK) {
        List<DomainSet> s = new ArrayList<>();
        List<String> n = new ArrayList<>();
        int t = 0;
        Set<String> p = Prefs.set(c, PAUSED);
        for (String id : added(c)) {
            if (p.contains(id)) continue;
            L l = find(c, id);
            File f = file(c, id);
            if (l == null || !f.exists()) continue;
            try { DomainSet d = DomainSet.load(f); s.add(d); n.add(l.name); t += d.size(); } catch (Throwable ignored) { org.grove.guard.Io.fail(ignored); }
        }
        sets = s; names = n; total = t; loaded = true;
    } }

    /** Which added list blocks this name, or null. */
    public static String match(Context c, String host) {
        if (!loaded) load(c);
        List<DomainSet> s = sets; List<String> n = names;
        for (int i = 0; i < s.size() && i < n.size(); i++) if (s.get(i).match(host) != null) return n.get(i);
        return null;
    }

    // ---------------------------------------------------------------- adding, removing, updating

    private static final Object DOWNLOAD = new Object();
    private static final java.util.concurrent.ConcurrentHashMap<String, Long> FETCHED = new java.util.concurrent.ConcurrentHashMap<>();

    /** Downloads one list into its compact file. Null when done, else the error. Blocking. One at a time: two at once would mix up their files. */
    public static String download(Context c, L l) {
        long asked = android.os.SystemClock.elapsedRealtime();
        synchronized (DOWNLOAD) {
            Long t = FETCHED.get(l.id);
            if (t != null && t > asked && file(c, l.id).exists()) return null; // someone else fetched it while this waited
            String e = fetch(c, l);
            if (e != null && e.endsWith(PARTIAL)) e = fetch(c, l); // cut off half-way: once more
            if (e == null) FETCHED.put(l.id, android.os.SystemClock.elapsedRealtime());
            return e;
        }
    }

    private static final String PARTIAL = "only part of the list arrived";

    /** Fewest sites a complete copy can have: a fortieth of what the catalogue says (its numbers are rough), or a quarter of the last good copy. */
    private static int fewest(Context c, L l) {
        int about = 0;
        String n = l.size.replace("~", "").trim();
        try {
            if (n.endsWith("M")) about = (int) (Double.parseDouble(n.substring(0, n.length() - 1)) * 1e6);
            else if (n.endsWith("k")) about = (int) (Double.parseDouble(n.substring(0, n.length() - 1)) * 1e3);
        } catch (NumberFormatException e) { org.grove.guard.Io.fail(e); }
        return about >= 1000 ? about / 40 : Math.max(0, size(c, l.id)) / 4;
    }

    private static String fetch(Context c, L l) {
        HttpURLConnection con = null;
        try {
            con = (HttpURLConnection) new URL(l.url).openConnection();
            con.setConnectTimeout(20000);
            con.setReadTimeout(60000);
            con.setRequestProperty("User-Agent", "Bastion");
            if (con.getResponseCode() != 200) return l.name + ": HTTP " + con.getResponseCode();
            File tmp = new File(dir(c), l.id + ".tmp");
            int count;
            try (java.io.InputStream in = con.getInputStream()) { count = DomainSet.compile(in, tmp); }
            if (count == 0) { //noinspection ResultOfMethodCallIgnored
                org.grove.guard.Io.delete(tmp); return l.name + ": the list was empty"; }
            if (count < fewest(c, l)) { org.grove.guard.Io.delete(tmp); return l.name + ": " + PARTIAL; } // the old copy stays in use
            File f = file(c, l.id);
            if (!tmp.renameTo(f)) return l.name + ": couldn't save";
            Prefs.sp(c).edit().putLong("dnsl_upd_" + l.id, System.currentTimeMillis()).putInt("dnsl_n_" + l.id, count).apply();
            return null;
        } catch (Throwable e) {
            return l.name + ": " + (e.getMessage() == null ? e.toString() : e.getMessage());
        } finally { if (con != null) con.disconnect(); }
    }

    public static long updated(Context c, String id) { return Prefs.sp(c).getLong("dnsl_upd_" + id, 0); }

    public static int size(Context c, String id) { return Prefs.sp(c).getInt("dnsl_n_" + id, -1); }

    public interface Done { void done(String err); }

    /** "Filter more in apps": the first time the filter runs with no lists, add the recommended ones. */
    public static void addDefaults(Context c) {
        if (Prefs.on(c, "dnsl_defaults_done", false)) return;
        Prefs.set(c, "dnsl_defaults_done", true);
        if (!added(c).isEmpty()) return;
        for (String id : new String[]{"hz-multi", "hz-tif-mini", "hz-popupads-r"}) { L l = find(c, id); if (l != null) add(c, l, null); }
    }

    /** Stronger ad blocking in apps (3.4.0), once: HaGeZi Pro++ and OISD Big replace Multi NORMAL; apps' own encrypted DNS is blocked. */
    public static void boost(Context c) {
        if (Prefs.on(c, "dnsl_boost_done", false)) return;
        Prefs.set(c, "dnsl_boost_done", true);
        Set<String> a = added(c);
        for (String id : new String[]{"hz-pro-plus", "oisd-big", "hz-bypass", "hz-popupads-r"}) if (!a.contains(id)) { L l = find(c, id); if (l != null) add(c, l, null); }
        if (a.contains("hz-multi")) remove(c, "hz-multi"); // covered by Pro++
    }

    public static void add(final Context ctx, final L l, final Done done) {
        final Context c = ctx.getApplicationContext();
        Set<String> a = added(c); a.add(l.id); Prefs.set(c, ADDED, a);
        App.IO.execute(new Runnable() {
            @Override public void run() {
                final String err = download(c, l);
                load(c);
                Events.add(err == null ? Events.FW : Events.ERROR, err == null ? "DNS list added: " + l.name : "Couldn't download " + l.name, err == null ? String.format(java.util.Locale.getDefault(), "%,d sites", size(c, l.id)) : err);
                if (done != null) App.MAIN.post(new Runnable() { @Override public void run() { done.done(err); } });
            }
        });
    }

    public static void addCustom(Context c, String url, Done done) {
        Set<String> s = Prefs.set(c, CUSTOM); s.add(url); Prefs.set(c, CUSTOM, s);
        add(c, new L("custom-" + Integer.toHexString(url.hashCode()), "Your lists", host(url), url, url, ""), done);
    }

    public static void remove(final Context ctx, String id) {
        Context c = ctx.getApplicationContext();
        Set<String> a = added(c); a.remove(id); Prefs.set(c, ADDED, a);
        Set<String> p = Prefs.set(c, PAUSED); p.remove(id); Prefs.set(c, PAUSED, p);
        L l = find(c, id);
        if (id.startsWith("custom-") && l != null) { Set<String> cu = Prefs.set(c, CUSTOM); cu.remove(l.url); Prefs.set(c, CUSTOM, cu); }
        //noinspection ResultOfMethodCallIgnored
        org.grove.guard.Io.delete(file(c, id));
        final Context fc = c;
        App.IO.execute(new Runnable() { @Override public void run() { load(fc); } });
        if (l != null) Events.add(Events.FW, "DNS list removed: " + l.name, "");
    }

    public static void setPaused(final Context ctx, String id, boolean pause) {
        final Context c = ctx.getApplicationContext();
        Set<String> p = Prefs.set(c, PAUSED);
        if (pause) p.add(id); else p.remove(id);
        Prefs.set(c, PAUSED, p);
        App.IO.execute(new Runnable() { @Override public void run() { load(c); } });
    }

    /** Refreshes added lists older than a day (or all when forced). Blocking. Returns errors. */
    public static List<String> updateAll(Context c, boolean force) {
        List<String> errs = new ArrayList<>();
        for (String id : added(c)) {
            L l = find(c, id);
            if (l == null) continue;
            if (!force && file(c, id).exists() && size(c, id) >= fewest(c, l) && System.currentTimeMillis() - updated(c, id) < 24 * 3600 * 1000L) continue;
            String e = download(c, l);
            if (e != null) errs.add(e);
        }
        load(c);
        return errs;
    }
}
