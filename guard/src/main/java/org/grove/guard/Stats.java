/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Block counters for Grove Launcher's widget (and Groveguard itself): DNS lookups and blocks today and all time,
 * and which block list (source) stopped the most. Kept on the phone; counted in memory and saved every few seconds.
 */
public final class Stats {
    /** Guards the class-wide state (a private lock: other code can't hold it). */
    private static final Object CLASS_LOCK = new Object();

    private Stats() { }

    private static final String FILE = "stats";
    private static boolean loaded;
    private static String day = "";
    private static long queriesToday, blockedToday, queriesTotal, blockedTotal;
    private static final Map<String, Long> srcToday = new HashMap<>(), srcTotal = new HashMap<>(), daily = new HashMap<>(); // daily: yyyyMMdd → blocked
    private static boolean flushPending;
    /** Blocked lookups per hour of today (for the Home chart). */
    private static final long[] hours = new long[24];

    private static String today() { return new SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(new Date()); }

    private static SharedPreferences sp(Context c) { return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE); }

    private static void load(Context c) {
        if (loaded) return;
        loaded = true;
        SharedPreferences s = sp(c);
        day = s.getString("day", today());
        queriesToday = s.getLong("q_today", 0); blockedToday = s.getLong("b_today", 0);
        queriesTotal = s.getLong("q_total", 0); blockedTotal = s.getLong("b_total", 0);
        read(s.getString("src_today", "{}"), srcToday);
        read(s.getString("src_total", "{}"), srcTotal);
        read(s.getString("daily", "{}"), daily);
        if (daily.isEmpty() && blockedToday > 0) daily.put(day, blockedToday); // first run with day history: start from today's count
        String hs = s.getString("hours", "");
        String[] hp = hs.split(",");
        for (int i = 0; i < 24 && i < hp.length; i++) try { hours[i] = Long.parseLong(hp[i]); } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
        roll();
    }

    private static void read(String json, Map<String, Long> into) {
        into.clear();
        try { JSONObject o = new JSONObject(json); Iterator<String> it = o.keys(); while (it.hasNext()) { String k = it.next(); into.put(k, o.getLong(k)); } } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
    }

    private static void roll() {
        String t = today();
        if (!t.equals(day)) { day = t; queriesToday = 0; blockedToday = 0; srcToday.clear(); java.util.Arrays.fill(hours, 0); }
    }

    /** A short name for what blocked a lookup: the list's name, or "18+ list", "Dangerous sites", "Your block list", "Web filter lists". */
    public static String source(String kind, String why) {
        if ("list".equals(kind)) return why;
        if ("adult".equals(kind)) return "18+ list";
        if ("danger".equals(kind)) return "Dangerous sites";
        if ("you".equals(kind)) return "Your block list";
        if ("filter".equals(kind)) return "Web filter lists";
        return why == null || why.isEmpty() ? "Other" : why;
    }

    /** One DNS lookup went through the filter. */
    public static void dns(Context c, boolean blocked, String source) { synchronized (CLASS_LOCK) {
        load(c);
        roll();
        queriesToday++; queriesTotal++;
        if (blocked) {
            blockedToday++; blockedTotal++;
            inc(daily, day);
            hours[java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)]++;
            if (source != null) { inc(srcToday, source); inc(srcTotal, source); }
        }
        scheduleFlush(c);
    } }

    private static void inc(Map<String, Long> m, String k) { Long v = m.get(k); m.put(k, v == null ? 1 : v + 1); }

    private static void scheduleFlush(final Context c) {
        if (flushPending) return;
        flushPending = true;
        App.MAIN.postDelayed(new Runnable() {
            @Override public void run() {
                synchronized (CLASS_LOCK) { flushPending = false; save(c); }
                StatusProvider.changed(c);
            }
        }, 60_000); // once a minute is plenty: fewer wake-ups for the widget and launcher
    }

    private static void save(Context c) {
        sp(c).edit().putString("day", day).putLong("q_today", queriesToday).putLong("b_today", blockedToday)
                .putLong("q_total", queriesTotal).putLong("b_total", blockedTotal)
                .putString("src_today", new JSONObject(new HashMap<String, Object>(srcToday)).toString())
                .putString("src_total", new JSONObject(new HashMap<String, Object>(srcTotal)).toString())
                .putString("hours", joinHours())
                .putString("daily", new JSONObject(new HashMap<String, Object>(trim(daily))).toString()).apply();
    }

    private static String joinHours() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 24; i++) { if (i > 0) b.append(','); b.append(hours[i]); }
        return b.toString();
    }

    /** Blocked lookups in each hour of today (index 0 = midnight). */
    public static long[] hourly(Context c) { synchronized (CLASS_LOCK) {
        load(c); roll();
        return hours.clone();
    } }

    public static long[] dnsCounts(Context c) { synchronized (CLASS_LOCK) {
        load(c); roll();
        return new long[]{queriesToday, blockedToday, queriesTotal, blockedTotal};
    } }

    /** Sources sorted by blocks (today, else all time): name, today, total. */
    public static List<Object[]> top(Context c, int n) { synchronized (CLASS_LOCK) {
        load(c); roll();
        final boolean useToday = !srcToday.isEmpty();
        List<String> keys = new ArrayList<>(srcTotal.keySet());
        for (String k : srcToday.keySet()) if (!keys.contains(k)) keys.add(k);
        final Map<String, Long> a = srcToday, b = srcTotal;
        Collections.sort(keys, new Comparator<String>() {
            @Override public int compare(String x, String y) {
                long vx = useToday ? val(a, x) : val(b, x), vy = useToday ? val(a, y) : val(b, y);
                if (vx != vy) return Long.compare(vy, vx);
                return Long.compare(val(b, y), val(b, x));
            }
        });
        List<Object[]> out = new ArrayList<>();
        for (int i = 0; i < keys.size() && i < n; i++) out.add(new Object[]{keys.get(i), val(a, keys.get(i)), val(b, keys.get(i))});
        return out;
    } }

    private static long val(Map<String, Long> m, String k) { Long v = m.get(k); return v == null ? 0 : v; }

    /** Keeps about two years of days. */
    private static Map<String, Long> trim(Map<String, Long> m) {
        if (m.size() > 800) { List<String> k = new ArrayList<>(m.keySet()); Collections.sort(k); for (int i = 0; i < k.size() - 800; i++) m.remove(k.get(i)); }
        return m;
    }

    /** Blocked per day (yyyyMMdd → count), kept since 3.6.0. */
    public static Map<String, Long> daily(Context c) { synchronized (CLASS_LOCK) { load(c); roll(); return new HashMap<>(daily); } }

    public static void reset(Context c) { synchronized (CLASS_LOCK) {
        load(c);
        queriesToday = blockedToday = queriesTotal = blockedTotal = 0;
        srcToday.clear(); srcTotal.clear(); daily.clear(); java.util.Arrays.fill(hours, 0);
        save(c);
        StatusProvider.changed(c);
    } }
}
