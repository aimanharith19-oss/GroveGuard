/*
 * Bastion — malware scanner, link guard and network filter for Android.
 * Copyright (C) 2026 Bastion contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.web;

import android.content.Context;

import org.grove.guard.Prefs;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * HTTPS filtering: a local web proxy Android hands to apps through the VPN. Browsers (and only browsers) get their
 * HTTPS opened with Bastion's own certificate, so each request's full address can be checked against the ad and
 * tracker rules, like AdGuard. Everything else is tunnelled untouched. A site that refuses our certificate (pinning,
 * certificate not installed) is remembered and tunnelled untouched from then on, so nothing breaks.
 */
public final class HttpsProxy {
    /** Guards the class-wide state (a private lock: other code can't hold it). */
    private static final Object CLASS_LOCK = new Object();

    private HttpsProxy() { }

    public static final String PREF = "https_filter";
    private static ServerSocket server;
    private static ExecutorService pool;
    private static final Map<String, Long> NO_MITM = new ConcurrentHashMap<>();
    private static final java.util.concurrent.atomic.AtomicInteger filtered = new java.util.concurrent.atomic.AtomicInteger(), blocked = new java.util.concurrent.atomic.AtomicInteger();
    /** Bytes of browser traffic carried through Bastion (Android counts these against Bastion's battery use). */
    public static final java.util.concurrent.atomic.AtomicLong BYTES = new java.util.concurrent.atomic.AtomicLong();

    public static boolean enabled(Context c) { return Prefs.on(c, PREF, false); }

    public static boolean running() { return server != null; }

    public static int[] counts() { return new int[]{filtered.get(), blocked.get()}; }

    /** Starts the proxy (once) and returns its port, or -1. */
    public static int start(final Context c) { synchronized (CLASS_LOCK) {
        if (server != null) return server.getLocalPort();
        try {
            Certs.ensure(c);
            server = new ServerSocket();
            // the same port every time: browsers remember it, and a new one after each restart would cut them off
            int want = Prefs.sp(c).getInt("https_port", 0);
            server.setReuseAddress(true);
            try { server.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), want), 256); }
            catch (IOException e) { // taken by another app: use any free one
                org.grove.guard.Io.fail(e);
                close(server);
                server = new ServerSocket();
                server.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 256);
            }
            if (server.getLocalPort() != want) Prefs.sp(c).edit().putInt("https_port", server.getLocalPort()).apply();
            pool = Executors.newCachedThreadPool();
            final ServerSocket s = server;
            final ExecutorService p = pool;
            pool.execute(new Runnable() {
                @Override public void run() {
                    while (!s.isClosed()) {
                        try {
                            final Socket cl = s.accept();
                            p.execute(new Runnable() { @Override public void run() { serve(c, cl); } });
                        } catch (IOException | java.util.concurrent.RejectedExecutionException e) {
                            if (s.isClosed()) break;
                            org.grove.guard.Io.fail(e); // e.g. too many open files for a moment: keep serving
                            android.os.SystemClock.sleep(200);
                        }
                    }
                }
            });
            return server.getLocalPort();
        } catch (Exception e) {
            android.util.Log.w("GroveHTTPS", "proxy failed", e);
            stop();
            return -1;
        }
    } }

    public static void stop() { synchronized (CLASS_LOCK) {
        try { if (server != null) server.close(); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
        server = null;
        if (pool != null) pool.shutdownNow();
        pool = null;
    } }

    // ---------------------------------------------------------------- one client connection

    private static void serve(Context c, Socket cl) {
        Socket up = null;
        SSLSocket tls = null;
        try {
            cl.setSoTimeout(120_000);
            cl.setTcpNoDelay(true);
            if (org.grove.guard.fw.Dns.fromLocked(cl)) return; // Reddit apps and manga readers: no internet
            InputStream in = cl.getInputStream();
            OutputStream out = cl.getOutputStream();
            Head h = Head.read(in);
            if (h == null) return;
            if (!"CONNECT".equals(h.method)) { plain(c, cl, h); return; }
            String hp = h.target; int colon = hp.lastIndexOf(':');
            String host = (colon > 0 ? hp.substring(0, colon) : hp).toLowerCase(Locale.ROOT).replace("[", "").replace("]", "");
            int port = colon > 0 ? Integer.parseInt(hp.substring(colon + 1)) : 443;
            boolean around = org.grove.guard.fw.Tunnel.skips(c, host); // your router, or a site you let go around the VPN: untouched
            if (!around && WebFilter.decideDns(c, host).block) { // blocked: answer at once instead of failing a lookup (apps retry these constantly)
                blocked.incrementAndGet();
                out.write("HTTP/1.1 403 Blocked by Bastion\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes("US-ASCII"));
                out.flush();
                return;
            }
            String ua = h.get("user-agent");
            boolean ipLiteral = host.matches("[0-9.]+") || host.contains(":"); // certificates can't be made for bare IPs: tunnel those
            boolean mitm = !around && !ipLiteral && port == 443 && ua != null && ua.contains("Mozilla/") && !skip(host) && !distrusts(ua);
            if (!mitm) {
                try { up = connect(host, port, around); }
                catch (IOException e) {
                    org.grove.guard.Io.fail(e);
                    out.write("HTTP/1.1 502 Site not reachable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes("US-ASCII"));
                    out.flush();
                    return;
                }
                out.write("HTTP/1.1 200 Connection established\r\n\r\n".getBytes("US-ASCII"));
                out.flush();
                pipe(cl, up);
                return;
            }
            out.write("HTTP/1.1 200 Connection established\r\n\r\n".getBytes("US-ASCII"));
            out.flush();
            Head first;
            try {
                SSLSocketFactory f = Certs.serverFor(c, host).getSocketFactory();
                tls = (SSLSocket) f.createSocket(cl, host, port, true);
                tls.setUseClientMode(false);
                tls.setSoTimeout(120_000);
                tls.startHandshake();
                first = Head.read(tls.getInputStream()); // with TLS 1.3 a refused certificate only shows here
            } catch (javax.net.ssl.SSLException e) { refused(c, host, ua, e); return; }
            catch (java.net.SocketTimeoutException e) { return; } // opened ahead of time by the browser and never used
            catch (java.net.SocketException e) { refused(c, host, ua, e); return; }
            if (first == null) { refused(c, host, ua, new java.io.EOFException("closed before asking for anything")); return; }
            TRUSTS.add(ua);
            REFUSED.remove(ua);
            filtered.incrementAndGet();
            https(c, tls, first, host, port);
        } catch (Exception e) { org.grove.guard.Io.fail(e); } finally {
            close(tls); // says goodbye properly first, so the browser doesn't see a reset
            close(cl); close(up);
        }
    }

    // ---- who doesn't accept Bastion's certificate

    /** Browsers (by user agent) that accepted the certificate, and the sites where others refused it. */
    private static final java.util.Set<String> TRUSTS = ConcurrentHashMap.newKeySet();
    private static final Map<String, java.util.Set<String>> REFUSED = new ConcurrentHashMap<>();

    private static boolean skip(String host) { Long t = NO_MITM.get(host); return t != null && System.currentTimeMillis() - t < 24 * 3600_000L; }

    /** This browser refused the certificate on several sites and never accepted it: leave its traffic alone (for an hour) instead of breaking every site. */
    private static boolean distrusts(String ua) {
        Long t = LEFT_ALONE.get(ua);
        if (t == null || TRUSTS.contains(ua)) return false;
        if (System.currentTimeMillis() - t < 3600_000L) return true;
        LEFT_ALONE.remove(ua); REFUSED.remove(ua); QUIET.remove(ua); // maybe the certificate was installed since: try again
        return false;
    }

    private static final Map<String, Long> LEFT_ALONE = new ConcurrentHashMap<>();
    /** Sites a browser hung up on without saying why, by user agent. */
    private static final Map<String, java.util.Set<String>> QUIET = new ConcurrentHashMap<>();

    private static int count(Map<String, java.util.Set<String>> m, String ua, String host) {
        java.util.Set<String> r = m.get(ua);
        if (r == null) { r = ConcurrentHashMap.newKeySet(); m.put(ua, r); }
        r.add(host);
        return r.size();
    }

    private static void refused(Context c, String host, String ua, Exception e) {
        String m = String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
        boolean said = m.contains("alert") || m.contains("certificate"), trusts = TRUSTS.contains(ua);
        android.util.Log.i("GroveHTTPS", host + (said ? " refused: " : " hung up: ") + e);
        if (said) { NO_MITM.put(host, System.currentTimeMillis()); org.grove.guard.Io.fail(e); }
        if (trusts) return; // the certificate is fine there: only this site is picky, or the page was cancelled
        boolean give = said ? count(REFUSED, ua, host) >= 2 : count(QUIET, ua, host) >= 3; // a cancelled page also hangs up, so that takes more
        if (give && LEFT_ALONE.put(ua, System.currentTimeMillis()) == null) org.grove.guard.Events.add(org.grove.guard.Events.ERROR, "A browser doesn't accept Bastion's certificate",
                "Its pages now load without HTTPS filtering. Install the certificate again, or use a browser that accepts your own certificates.");
    }

    // ---- requests

    /** Goes up when the phone changes network: connections kept from before are not used again. */
    private static volatile int epoch;
    public static void networkChanged() { epoch++; }

    /** Counts what the browser was sent, to know whether an answer has begun. */
    private static final class Out extends java.io.FilterOutputStream {
        long n;
        Out(OutputStream o) { super(new java.io.BufferedOutputStream(o, 16384)); }
        @Override public void write(int b) throws IOException { n++; out.write(b); }
        @Override public void write(byte[] b, int off, int len) throws IOException { n += len; out.write(b, off, len); }
    }

    private static boolean hasBody(Head h) {
        String cl = h.get("content-length");
        return (cl != null && !cl.trim().equals("0")) || h.get("transfer-encoding") != null;
    }

    /** Requests inside an opened HTTPS connection: check each, forward the allowed ones over a real TLS connection. */
    private static void https(Context c, SSLSocket cl, Head first, String host, int port) throws Exception {
        InputStream cin = cl.getInputStream();
        Out cout = new Out(cl.getOutputStream());
        SSLSocket up = null;
        long used = 0;
        int net = epoch;
        try {
            for (Head h = first; ; h = next(cin)) {
                if (h == null) return;
                String url = "https://" + host + (port == 443 ? "" : ":" + port) + (h.target.startsWith("/") ? h.target : "/" + h.target);
                if (h.target.startsWith(GG_PATH)) { serveOwn(c, h, cout); skipBody(cin, h); continue; } // Bastion's own ad-hiding script
                if (blockedReq(c, h, url, cout)) { skipBody(cin, h); continue; }
                Context page = isPage(h) && WebFilter.enabled(c) ? c : null;
                boolean main = isPage(h), body = hasBody(h);
                // sites quietly close kept connections; a form or upload can't be sent twice, so it only uses a fresh one
                long idle = android.os.SystemClock.elapsedRealtime() - used;
                if (up != null && (up.isClosed() || net != epoch || idle > (body ? 3_000 : 30_000))) { close(up); up = null; }
                long mark = cout.n;
                boolean ok = false;
                long began = android.os.SystemClock.elapsedRealtime();
                for (int turn = 0; ; turn++) {
                    boolean sending = false;
                    try {
                        if (up == null) { net = epoch; up = open(host, port); }
                        sending = true;
                        ok = exchange(h, cin, cout, up.getInputStream(), up.getOutputStream(), page, host);
                        break;
                    } catch (IOException e) {
                        close(up); up = null;
                        if (cout.n != mark) { // the answer had begun: the browser sees where it ends and asks again itself
                            cout.flush();
                            if (!"closed".equals(e.getMessage())) org.grove.guard.Io.fail(e);
                            return;
                        }
                        boolean badCert = !sending && certProblem(e);
                        if (!badCert && turn < 2 && !(sending && body) && android.os.SystemClock.elapsedRealtime() - began < 15_000) { // nothing sent yet: try again on a new connection
                            android.os.SystemClock.sleep(200L * turn);
                            continue;
                        }
                        if (!sending && e instanceof javax.net.ssl.SSLException) badCert = true; // it won't talk to Bastion at all
                        org.grove.guard.Io.fail(e);
                        if (badCert) NO_MITM.put(host, System.currentTimeMillis()); // next time straight through, so the browser itself judges the site's certificate
                        unreachable(cout, host, main, badCert);
                        if (body) drain(cl, cin);
                        return;
                    }
                }
                used = android.os.SystemClock.elapsedRealtime();
                if (!ok) { pipe(cl, up); return; }
                if (Boolean.TRUE.equals(CLOSE.get())) { close(up); up = null; } // the site said it closes this connection
            }
        } finally { close(up); }
    }

    private static boolean certProblem(Throwable e) {
        for (Throwable x = e; x != null; x = x.getCause()) if (x instanceof java.security.cert.CertificateException || x instanceof javax.net.ssl.SSLPeerUnverifiedException) return true;
        return false;
    }

    /** The browser's next request on this connection, or null when it's done with it. */
    private static Head next(InputStream in) throws IOException {
        try { return Head.read(in); }
        catch (java.net.SocketTimeoutException | javax.net.ssl.SSLException | java.net.SocketException e) { return null; } // idle, or the browser closed it: normal
    }

    /** The site can't be reached: a page that says so, instead of a cut connection. */
    private static void unreachable(OutputStream out, String host, boolean main, boolean reload) throws IOException {
        byte[] b = !main ? new byte[0] : (reload ? "<!doctype html><meta name=viewport content='width=device-width'><body style='background:#000'><script>location.reload()</script>"
                : "<!doctype html><meta name=viewport content='width=device-width'><body style='font-family:sans-serif;background:#000;color:#fff;padding:24px;margin:0'>"
                + "<h1 style='font-weight:500;font-size:32px'>Can't reach this site</h1><p style='color:#8e8e8e'>" + esc(host) + " didn't answer after 3 tries. Check the address and your connection.</p>"
                + "<p><a href='javascript:location.reload()' style='color:#fff'>Try again</a></p></body>").getBytes("UTF-8");
        out.write(("HTTP/1.1 502 Bad Gateway\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + b.length + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes("US-ASCII"));
        out.write(b);
        out.flush();
    }

    /** Takes in what the browser is still sending (2 seconds at most): closing on unread data would reset the connection and lose our answer. */
    private static void drain(Socket s, InputStream in) {
        long end = android.os.SystemClock.elapsedRealtime() + 2000;
        byte[] buf = new byte[16384];
        try { s.setSoTimeout(300); while (android.os.SystemClock.elapsedRealtime() < end && in.read(buf) >= 0) BYTES.incrementAndGet(); }
        catch (IOException e) { android.util.Log.d("GroveHTTPS", "drained"); } // the browser has stopped sending: done
    }

    private static SSLSocket open(String host, int port) throws IOException {
        SSLSocket up = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(connect(host, port), host, port, true); // SNI = host
        try {
            up.setSoTimeout(30_000);
            up.startHandshake();
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, up.getSession())) throw new javax.net.ssl.SSLPeerUnverifiedException("bad certificate for " + host);
            up.setSoTimeout(300_000); // chats and live pages can be quiet for minutes
            return up;
        } catch (IOException e) { close(up); throw e; }
    }

    /** Whether the last response said the site closes the connection (per thread: one client connection per thread). */
    private static final ThreadLocal<Boolean> CLOSE = new ThreadLocal<>();
    private static void setClose(boolean v) { CLOSE.set(v); }

    /** Plain http:// through the proxy: one request, then close. */
    private static void plain(Context c, Socket cl, Head h) throws Exception {
        URI u = new URI(h.target);
        String host = u.getHost();
        if (host == null) { unreachable(cl.getOutputStream(), String.valueOf(u.getRawAuthority()), isPage(h), false); return; }
        host = host.replace("[", "").replace("]", "");
        boolean around = org.grove.guard.fw.Tunnel.skips(c, host);
        int port = u.getPort() > 0 ? u.getPort() : 80;
        if (!around && blockedReq(c, h, h.target, cl.getOutputStream())) return;
        h.target = (u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : u.getRawPath()) + (u.getRawQuery() == null ? "" : "?" + u.getRawQuery());
        h.remove("proxy-connection");
        h.set("Connection", "close");
        Socket link;
        try { link = connect(host, port, around); }
        catch (IOException e) { org.grove.guard.Io.fail(e); unreachable(cl.getOutputStream(), host, isPage(h), false); return; }
        try (Socket up = link) {
            up.setSoTimeout(300_000);
            if (!exchange(h, cl.getInputStream(), cl.getOutputStream(), up.getInputStream(), up.getOutputStream(), null, host)) pipe(cl, up);
        }
    }

    private static boolean blockedReq(Context c, Head h, String url, OutputStream cout) throws IOException {
        String dest = h.get("sec-fetch-dest"), accept = h.get("accept");
        boolean main = "document".equals(dest) || (dest == null && accept != null && accept.contains("text/html") && "GET".equals(h.method));
        String ref = h.get("referer"), page = null;
        if (ref != null) try { page = new URI(ref).getHost(); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); }
        WebFilter.Verdict v = WebFilter.check(c, url, page, main, dest == null ? "request" : dest, "Browser (HTTPS filter)");
        if (!v.block) return false;
        blocked.incrementAndGet();
        boolean frame = "iframe".equals(dest) || "frame".equals(dest);
        byte[] body = frame ? "<!doctype html><body style=display:none><script>parent.postMessage('gg-blocked','*')</script>".getBytes("UTF-8") : main
                ? ("<!doctype html><meta name=viewport content='width=device-width'><body style='font-family:sans-serif;background:#000;color:#fff;padding:24px;margin:0'><h1 style='font-weight:500;font-size:32px'>Blocked by Bastion</h1><p style='color:#8e8e8e'>" + esc(v.why) + "</p></body>").getBytes("UTF-8")
                : new byte[0];
        cout.write(("HTTP/1.1 " + (main ? "403 Forbidden" : frame ? "200 OK" : "204 No Content") + "\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + body.length + "\r\nCache-Control: no-store\r\n\r\n").getBytes("US-ASCII"));
        cout.write(body);
        cout.flush();
        return true;
    }

    /** Sends one request upstream and the response back. False when the connection becomes a raw pipe (WebSocket). */
    private static final String GG_PATH = "/__groveguard/";
    private static final int MAX_PAGE = 6 * 1024 * 1024;

    private static boolean isPage(Head h) {
        String dest = h.get("sec-fetch-dest"), accept = h.get("accept");
        return "GET".equals(h.method) && ("document".equals(dest) || "iframe".equals(dest) || (dest == null && accept != null && accept.contains("text/html")));
    }

    /** /__groveguard/s.js: the generic element hider (same for every site, so the browser caches it). */
    private static void serveOwn(Context c, Head h, OutputStream out) throws IOException {
        String js = WebFilter.surveyor(c);
        byte[] b = (js == null ? "" : js).getBytes("UTF-8");
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/javascript; charset=utf-8\r\nCache-Control: public, max-age=86400\r\nContent-Length: " + b.length + "\r\n\r\n").getBytes("US-ASCII"));
        out.write(b);
        out.flush();
    }

    /** What goes at the top of each page: hide this site's ads, switch off ad scripts, and fold away the empty space they leave. */
    private static byte[] inject(Context c, String host) throws IOException {
        StringBuilder sb = new StringBuilder();
        String css = WebFilter.css(c, host);
        sb.append("<style id=\"gg-hide\">").append(css == null ? "" : css.replace("</", "<\\/")).append("</style>");
        sb.append("<script>window.__ggx=").append(WebFilter.cosmeticExceptions(c, host)).append(";");
        String sl = WebFilter.scriptlets(c, host);
        if (sl != null) sb.append(sl.replace("</script", "<\\/script"));
        sb.append(COLLAPSE).append("</script>");
        sb.append("<script src=\"").append(GG_PATH).append("s.js?v=").append(WebFilter.surveyorVersion()).append("\"></script>");
        return sb.toString().getBytes("UTF-8");
    }

    /**
     * Folds away ad space: images and frames that were blocked disappear, and so do the boxes around them when nothing
     * else is left inside (the empty gaps where ads were). Blocked frames tell the page through postMessage.
     */
    private static final String COLLAPSE = "(function(){if(window.__ggc)return;window.__ggc=1;"
            + "function gone(e){e.style.setProperty('display','none','important');var p=e.parentElement,i=0;"
            + "while(p&&i<4&&p!==document.body&&p!==document.documentElement){var v=false;for(var k=0;k<p.children.length;k++){var ch=p.children[k];"
            + "if(ch.offsetWidth>0||ch.offsetHeight>0){v=true;break}}"
            + "if(v||(p.innerText||'').trim().length>0)break;p.style.setProperty('display','none','important');p=p.parentElement;i++}}"
            + "window.addEventListener('error',function(ev){var t=ev.target;if(t&&(t.tagName==='IMG'||t.tagName==='IFRAME'||t.tagName==='EMBED'))gone(t)},true);"
            + "window.addEventListener('message',function(ev){if(ev.data!=='gg-blocked')return;var f=document.getElementsByTagName('iframe');"
            + "for(var i=0;i<f.length;i++)if(f[i].contentWindow===ev.source){gone(f[i]);break}});"
            + "function sweep(){var a=document.querySelectorAll('ins.adsbygoogle,[id^=google_ads],[id^=div-gpt-ad],[class*=ad-slot],[class*=ad-container],[class*=adunit],[data-ad-slot]');"
            + "for(var i=0;i<a.length;i++){var e=a[i];if(e.offsetHeight<5||!(e.innerText||'').trim())gone(e)}}"
            + "document.addEventListener('DOMContentLoaded',function(){sweep();setTimeout(sweep,1500);setTimeout(sweep,5000)});})();";

    private static boolean exchange(Head h, InputStream cin, OutputStream cout, InputStream uin, OutputStream uout, Context page, String host) throws IOException {
        h.remove("proxy-connection");
        if (page != null) h.set("Accept-Encoding", "gzip"); // so the page can be read and cleaned
        boolean expect = h.get("expect") != null;
        if (expect) { h.remove("expect"); cout.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes("US-ASCII")); cout.flush(); }
        uout.write(h.bytes());
        copyBody(cin, uout, h, false, false);
        uout.flush();
        Head r = Head.read(uin);
        if (r == null) throw new IOException("no response");
        while (r.status >= 100 && r.status < 200 && r.status != 101 && writeHead(cout, r)) { r = Head.read(uin); if (r == null) throw new IOException("no response"); }
        String conn = r.get("connection");
        setClose((conn != null && conn.toLowerCase(Locale.ROOT).contains("close")) || "HTTP/1.0".equals(r.version));
        if (r.status == 101) { cout.write(r.bytes()); cout.flush(); return false; }
        boolean noBody = "HEAD".equals(h.method) || r.status == 204 || r.status == 304;
        String ct = r.get("content-type"), ce = r.get("content-encoding");
        if (page != null && !noBody && r.status == 200 && ct != null && ct.toLowerCase(Locale.ROOT).contains("text/html")
                && (ce == null || ce.equalsIgnoreCase("gzip") || ce.equalsIgnoreCase("identity"))) {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            boolean closed = false;
            try { copyBody(uin, body, r, true, true, true); } // just the data, without chunk framing
            catch (IOException e) { if (!"closed".equals(e.getMessage())) throw e; closed = true; } // body ran to the end of the connection; a cut-off body is never sent as if whole
            byte[] raw = body.toByteArray(), b = raw;
            if (ce != null && ce.equalsIgnoreCase("gzip")) b = gunzip(raw);
            if (b == null || b.length >= MAX_PAGE) { // can't clean this one: send it exactly as it came
                r.remove("transfer-encoding"); r.set("Content-Length", String.valueOf(raw.length));
                cout.write(r.bytes()); cout.write(raw); cout.flush();
                if (closed) throw new IOException("closed");
                return true;
            }
            {
                b = addToHead(b, inject(page, host));
                r.remove("content-encoding"); r.remove("transfer-encoding"); r.remove("content-length");
                r.remove("content-security-policy"); r.remove("content-security-policy-report-only"); // so the cleaner may run
                r.set("Content-Length", String.valueOf(b.length));
                cout.write(r.bytes()); cout.write(b); cout.flush();
                if (closed) throw new IOException("closed");
                return true;
            }
        }
        cout.write(r.bytes());
        if (!noBody) copyBody(uin, cout, r, true, true);
        cout.flush();
        return true;
    }

    private static byte[] gunzip(byte[] b) {
        try (java.util.zip.GZIPInputStream in = new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(b))) {
            ByteArrayOutputStream o = new ByteArrayOutputStream(b.length * 4);
            byte[] buf = new byte[16384]; int n;
            while ((n = in.read(buf)) > 0) { o.write(buf, 0, n); if (o.size() > MAX_PAGE) return null; }
            return o.toByteArray();
        } catch (IOException e) { return null; }
    }

    /** Puts our snippet right after <head …> (or the start of the page). */
    private static byte[] addToHead(byte[] page, byte[] add) {
        int scan = Math.min(page.length, 65536);
        String start = new String(page, 0, scan, java.nio.charset.StandardCharsets.ISO_8859_1).toLowerCase(Locale.ROOT);
        int at = 0, hd = start.indexOf("<head");
        if (hd >= 0) { int gt = start.indexOf('>', hd); if (gt > 0) at = gt + 1; }
        else { int html = start.indexOf("<html"); if (html >= 0) { int gt = start.indexOf('>', html); if (gt > 0) at = gt + 1; } }
        byte[] out = new byte[page.length + add.length];
        System.arraycopy(page, 0, out, 0, at);
        System.arraycopy(add, 0, out, at, add.length);
        System.arraycopy(page, at, out, at + add.length, page.length - at);
        return out;
    }

    private static boolean writeHead(OutputStream o, Head r) throws IOException { o.write(r.bytes()); o.flush(); return true; }

    private static void skipBody(InputStream in, Head h) throws IOException { copyBody(in, null, h, false, false); }

    /** Copies a message body (Content-Length, chunked, or — for responses — until the connection closes). */
    private static void copyBody(InputStream in, OutputStream out, Head h, boolean response, boolean untilClose) throws IOException {
        copyBody(in, out, h, response, untilClose, false);
    }

    /** With dataOnly, chunk sizes and trailers are left out, so out gets just the body. */
    private static void copyBody(InputStream in, OutputStream out, Head h, boolean response, boolean untilClose, boolean dataOnly) throws IOException {
        OutputStream frame = dataOnly ? null : out;
        String te = h.get("transfer-encoding"), cl = h.get("content-length");
        byte[] buf = new byte[16384];
        if (te != null && te.toLowerCase(Locale.ROOT).contains("chunked")) {
            while (true) {
                String line = readLine(in);
                if (line == null) throw new IOException("eof");
                if (frame != null) frame.write((line + "\r\n").getBytes("US-ASCII"));
                int semi = line.indexOf(';');
                long n = Long.parseLong((semi >= 0 ? line.substring(0, semi) : line).trim(), 16);
                if (n == 0) { // trailers until an empty line
                    String t;
                    do { t = readLine(in); if (t == null) break; if (frame != null) frame.write((t + "\r\n").getBytes("US-ASCII")); } while (!t.isEmpty());
                    return;
                }
                copyN(in, out, n, buf);
                String crlf = readLine(in);
                if (frame != null) frame.write("\r\n".getBytes("US-ASCII"));
                if (crlf == null) throw new IOException("eof");
            }
        } else if (cl != null) {
            copyN(in, out, Long.parseLong(cl.trim()), buf);
        } else if (response && untilClose) {
            int n;
            while ((n = in.read(buf)) > 0) { if (out != null) { out.write(buf, 0, n); out.flush(); } BYTES.addAndGet(n); }
            throw new IOException("closed"); // body ended with the connection: start a new one next time
        }
    }

    private static void copyN(InputStream in, OutputStream out, long n, byte[] buf) throws IOException {
        while (n > 0) {
            int r = in.read(buf, 0, (int) Math.min(buf.length, n));
            if (r < 0) throw new IOException("eof");
            if (out != null) { out.write(buf, 0, r); out.flush(); } // at once: live pages send a little at a time
            BYTES.addAndGet(r);
            n -= r;
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int ch;
        while ((ch = in.read()) >= 0) {
            if (ch == '\n') { String s = b.toString("ISO-8859-1"); return s.endsWith("\r") ? s.substring(0, s.length() - 1) : s; }
            b.write(ch);
            if (b.size() > 65536) throw new IOException("line too long");
        }
        return b.size() == 0 ? null : b.toString("ISO-8859-1");
    }

    /** Both directions, raw, until either side closes. */
    private static void pipe(final Socket a, final Socket b) {
        Thread t = new Thread(new Runnable() { @Override public void run() { copyAll(b, a); } }, "https-pipe");
        t.start();
        copyAll(a, b);
        try { t.join(); } catch (InterruptedException ignored) { org.grove.guard.Io.fail(ignored); }
    }

    private static void copyAll(Socket from, Socket to) {
        try {
            from.setSoTimeout(0);
            InputStream in = from.getInputStream(); OutputStream out = to.getOutputStream();
            byte[] buf = new byte[16384]; int n;
            while ((n = in.read(buf)) > 0) { out.write(buf, 0, n); out.flush(); BYTES.addAndGet(n); }
        } catch (Exception e) { org.grove.guard.Io.fail(e); }
        finally { // tell the other side we're done, unless that connection is already gone
            if (!to.isClosed() && to.isConnected() && !to.isOutputShutdown()) try { to.shutdownOutput(); } catch (IOException e) { org.grove.guard.Io.fail(e); }
        }
    }

    private static void close(ServerSocket s) { try { s.close(); } catch (IOException e) { org.grove.guard.Io.fail(e); } }

    /** Connects using a lookup through Bastion's filter (Bastion is outside its own VPN). */
    private static Socket connect(String host, int port) throws IOException { return connect(host, port, false); }

    private static Socket connect(String host, int port, boolean around) throws IOException {
        IOException last = null;
        InetAddress[] all = org.grove.guard.fw.Dns.lookup(host, "Browser");
        java.util.Arrays.sort(all, new java.util.Comparator<InetAddress>() { // IPv4 first: many networks have no IPv6 route
            @Override public int compare(InetAddress x, InetAddress y) { return Boolean.compare(x instanceof java.net.Inet6Address, y instanceof java.net.Inet6Address); }
        });
        for (InetAddress a : all) {
            Socket s = new Socket();
            try { if (around) org.grove.guard.fw.Dns.outside(s); s.connect(new InetSocketAddress(a, port), 10_000); return s; } catch (IOException e) { last = e; close(s); }
        }
        throw last != null ? last : new IOException("no address");
    }

    private static void close(Socket s) { try { if (s != null) s.close(); } catch (Exception ignored) { org.grove.guard.Io.fail(ignored); } }

    private static String esc(String s) { return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;"); }

    /** A request or response head. */
    static final class Head {
        String method, target, version, reason; int status;
        final List<String[]> headers = new ArrayList<>();

        static Head read(InputStream in) throws IOException {
            String first;
            do { first = readLine(in); if (first == null) return null; } while (first.isEmpty());
            Head h = new Head();
            String[] p = first.split(" ", 3);
            if (p[0].startsWith("HTTP/")) {
                h.version = p[0]; h.status = p.length > 1 ? Integer.parseInt(p[1].trim()) : 0; h.reason = p.length > 2 ? p[2] : "";
            } else {
                if (p.length < 3) throw new IOException("bad request");
                h.method = p[0]; h.target = p[1]; h.version = p[2];
            }
            String l;
            while ((l = readLine(in)) != null && !l.isEmpty()) {
                int i = l.indexOf(':');
                if (i > 0) h.headers.add(new String[]{l.substring(0, i).trim(), l.substring(i + 1).trim()});
                if (h.headers.size() > 500) throw new IOException("too many headers");
            }
            return h;
        }

        String get(String k) { for (String[] x : headers) if (x[0].equalsIgnoreCase(k)) return x[1]; return null; }

        void remove(String k) { for (int i = headers.size() - 1; i >= 0; i--) if (headers.get(i)[0].equalsIgnoreCase(k)) headers.remove(i); }

        void set(String k, String v) { remove(k); headers.add(new String[]{k, v}); }

        byte[] bytes() throws IOException {
            StringBuilder sb = new StringBuilder();
            if (method != null) sb.append(method).append(' ').append(target).append(' ').append(version);
            else sb.append(version).append(' ').append(status).append(' ').append(reason);
            sb.append("\r\n");
            for (String[] x : headers) sb.append(x[0]).append(": ").append(x[1]).append("\r\n");
            sb.append("\r\n");
            return sb.toString().getBytes("ISO-8859-1");
        }
    }
}
