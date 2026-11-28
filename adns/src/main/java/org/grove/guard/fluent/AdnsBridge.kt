/*
 * Groveguard — puts ADNS's history (NextDNS query log and Private DNS changes) into Groveguard's Activity tab.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.fluent

import android.content.Context
import com.eyalm.adns.data.nextdns.logs.LogsQuery
import com.eyalm.adns.data.nextdns.logs.NextDnsLogsRepository
import com.eyalm.adns.data.nextdns.profile.NextDnsProfileRepository
import com.eyalm.adns.domain.nextdns.ApiResult
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** File: adns-log.jsonl, one JSON object per line: t, kind ("query"/"event"), host, blocked, why, device, title, detail. */
object AdnsBridge {
    private const val FILE = "adns-log.jsonl"
    private const val KEEP = 5000
    @Volatile private var app: Context? = null

    @JvmStatic fun init(c: Context) { app = c.applicationContext }

    private fun file(c: Context) = File(c.filesDir, FILE)

    @Synchronized
    private fun append(c: Context, lines: List<JSONObject>) {
        if (lines.isEmpty()) return
        val f = file(c)
        val old = if (f.exists()) f.readLines() else emptyList()
        val all = (old + lines.map { it.toString() }).takeLast(KEEP)
        f.writeText(all.joinToString("\n", postfix = "\n"))
    }

    /** Private DNS mode or address changed through ADNS (switch, tile, Wi-Fi rule). */
    @JvmStatic fun dnsChanged(mode: String?, host: String?) {
        val c = app ?: return
        val off = mode == null || mode == "off"
        val title = when {
            off -> "Private DNS turned off"
            mode == "opportunistic" -> "Private DNS set to automatic"
            else -> "Private DNS on" + (host?.let { ": $it" } ?: "")
        }
        append(c, listOf(JSONObject().put("t", System.currentTimeMillis()).put("kind", "event").put("title", title).put("detail", "Private DNS manager")))
    }

    private val ISO = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }

    private fun parse(ts: String): Long = try { synchronized(ISO) { ISO.parse(ts.take(19))!!.time } } catch (e: Exception) { 0L }

    /** Downloads the newest NextDNS query log (when a NextDNS account is linked) and keeps what's new. Blocking. Returns how many were added. */
    @JvmStatic fun sync(c: Context): Int {
        val profile = try { NextDnsProfileRepository(c.applicationContext).currentProfileId() } catch (e: Throwable) { null } ?: return 0
        val prefs = c.getSharedPreferences("guard", Context.MODE_PRIVATE)
        val since = prefs.getLong("adns_log_last", 0L)
        val result = try { runBlocking { NextDnsLogsRepository().getLogs(profile, LogsQuery()) } } catch (e: Throwable) { return 0 }
        if (result !is ApiResult.Success) return 0
        var newest = since
        val lines = ArrayList<JSONObject>()
        for (e in result.value.data.reversed()) {
            val t = parse(e.timestamp)
            if (t <= since) continue
            if (t > newest) newest = t
            val blocked = e.status.equals("blocked", true)
            lines += JSONObject().put("t", t).put("kind", "query")
                .put("host", e.domain ?: e.root ?: "")
                .put("blocked", blocked)
                .put("why", e.reasons.joinToString(", ") { it.name })
                .put("device", e.device?.name ?: e.client ?: "")
        }
        append(c, lines)
        prefs.edit().putLong("adns_log_last", newest).apply()
        return lines.size
    }

    @JvmStatic fun clear(c: Context) { file(c).delete() }
}
