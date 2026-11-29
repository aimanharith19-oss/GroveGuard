/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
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
 * HTTPS opened with Groveguard's own certificate, so each request's full address can be checked against the ad and
 * tracker rules, like AdGuard. Everything else is tunnelled untouched. A site that refuses our certificate (pinning,
 * certificate not installed) is remembered and tunnelled untouched from then on, so nothing breaks.
 */
public final class HttpsProxy {
    private HttpsProxy() { }

    public static final String PREF = "https_filter";
    private static ServerSocket server;
    private static ExecutorService pool;
    private static final Map<String, Long> NO_MITM = new ConcurrentHashMap<>();
    private static volatile int filtered, blocked;
    /** Bytes of browser traffic carried through Groveguard (Android counts these against Groveguard's battery use). */
    public static final java.util.concurrent.atomic.AtomicLong BYTES = new java.util.concurrent.atomic.AtomicLong();

    public static boolean enabled(Context c) { return Prefs.on(c, PREF, false); }

    public static boolean running() { return server != null; }

    public static int[] counts() { return new int[]{filtered, blocked}; }

    /** Starts the proxy (once) and returns its port, or -1. */
    public static synchronized int start(final Context c) {
        if (server != null) return server.getLocalPort();
        try {
            Certs.ensure(c);
            server = new ServerSocket();
            server.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 64);
            pool = Executors.newCachedThreadPool();
            final ServerSocket s = server;
            pool.execute(new Runnable() {
                @Override public void run() {
                    while (!s.isClosed()) {
                        try {
                            final Socket cl = s.accept();
                            pool.execute(new Runnable() { @Override public void run() { serve(c, cl); } });
                        } catch (IOException e) { break; }
                    }
                }
            });
            return server.getLocalPort();
        } catch (Exception e) {
            android.util.Log.w("GroveHTTPS", "proxy failed", e);
            stop();
            return -1;
        }
    }

    public static synchronized void stop() {
        try { if (server != null) server.close(); } catch (Exception ignored) { }
        server = null;
        if (pool != null) pool.shutdownNow();
        pool = null;
    }

    // ---------------------------------------------------------------- one client connection

    private static void serve(Context c, Socket cl) {
        Socket up = null;
        try {
            cl.setSoTimeout(120_000);
            InputStream in = cl.getInputStream();
            OutputStream out = cl.getOutputStream();
            Head h = Head.read(in);
            if (h == null) return;
            if ("CONNECT".equals(h.method)) {
                String hp = h.target; int colon = hp.lastIndexOf(':');
                String host = (colon > 0 ? hp.substring(0, colon) : hp).toLowerCase(Locale.ROOT).replace("[", "").replace("]", "");
                int port = colon > 0 ? Integer.parseInt(hp.substring(colon + 1)) : 443;
                String ua = h.get("user-agent");
                Long bad = NO_MITM.get(host);
                boolean mitm = port == 443 && ua != null && ua.contains("Mozilla/") && (bad == null || System.currentTimeMillis() - bad > 6 * 3600_000L);
                if (!mitm) {
                    up = connect(host, port);
                    out.write("HTTP/1.1 200 Connection established\r\n\r\n".getBytes("US-ASCII"));
                    out.flush();
                    pipe(cl, up);
                    return;
                }
                out.write("HTTP/1.1 200 Connection established\r\n\r\n".getBytes("US-ASCII"));
                out.flush();
                SSLSocket tls;
                try {
                    SSLSocketFactory f = Certs.serverFor(c, host).getSocketFactory();
                    tls = (SSLSocket) f.createSocket(cl, host, port, true);
                    tls.setUseClientMode(false);
                    tls.startHandshake();
                } catch (Exception e) { // the browser doesn't trust our certificate (not installed, or the site is pinned)
                    NO_MITM.put(host, System.currentTimeMillis());
                    return;
                }
                filtered++;
                https(c, tls, host, port);
            } else {
                plain(c, cl, h);
            }
        } catch (Exception ignored) {
        } finally {
            close(cl); close(up);
        }
    }

    /** Requests inside an opened HTTPS connection: check each, forward the allowed ones over a real TLS connection. */
    private static void https(Context c, SSLSocket cl, String host, int port) throws Exception {
        InputStream cin = cl.getInputStream();
        OutputStream cout = cl.getOutputStream();
        SSLSocket up = null;
        try {
            while (true) {
                Head h = Head.read(cin);
                if (h == null) return;
                String url = "https://" + host + (port == 443 ? "" : ":" + port) + (h.target.startsWith("/") ? h.target : "/" + h.target);
                if (blockedReq(c, h, url, cout)) { skipBody(cin, h); continue; }
                if (up == null || up.isClosed()) {
                    up = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(connect(host, port), host, port, true); // SNI = host
                    up.setSoTimeout(120_000);
                    up.startHandshake();
                    if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, up.getSession())) throw new IOException("bad certificate for " + host);
                }
                if (!exchange(h, cin, cout, up.getInputStream(), up.getOutputStream())) { pipe(cl, up); return; }
            }
        } finally { close(up); }
    }

    /** Plain http:// through the proxy: one request, then close. */
    private static void plain(Context c, Socket cl, Head h) throws Exception {
        URI u = new URI(h.target);
        String host = u.getHost();
        if (host == null) return;
        int port = u.getPort() > 0 ? u.getPort() : 80;
        if (blockedReq(c, h, h.target, cl.getOutputStream())) return;
        h.target = (u.getRawPath() == null || u.getRawPath().isEmpty() ? "/" : u.getRawPath()) + (u.getRawQuery() == null ? "" : "?" + u.getRawQuery());
        h.remove("proxy-connection");
        h.set("Connection", "close");
        try (Socket up = connect(host, port)) {
            up.setSoTimeout(120_000);
            if (!exchange(h, cl.getInputStream(), cl.getOutputStream(), up.getInputStream(), up.getOutputStream())) pipe(cl, up);
        }
    }

    private static boolean blockedReq(Context c, Head h, String url, OutputStream cout) throws IOException {
        String dest = h.get("sec-fetch-dest"), accept = h.get("accept");
        boolean main = "document".equals(dest) || (dest == null && accept != null && accept.contains("text/html") && "GET".equals(h.method));
        String ref = h.get("referer"), page = null;
        if (ref != null) try { page = new URI(ref).getHost(); } catch (Exception ignored) { }
        WebFilter.Verdict v = WebFilter.check(c, url, page, main, dest == null ? "request" : dest, "Browser (HTTPS filter)");
        if (!v.block) return false;
        blocked++;
        byte[] body = main
                ? ("<!doctype html><meta name=viewport content='width=device-width'><body style='font-family:sans-serif;background:#202020;color:#fff;padding:24px'><h2>Blocked by Groveguard</h2><p>" + esc(v.why) + "</p></body>").getBytes("UTF-8")
                : new byte[0];
        cout.write(("HTTP/1.1 " + (main ? "403 Forbidden" : "204 No Content") + "\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + body.length + "\r\nCache-Control: no-store\r\n\r\n").getBytes("US-ASCII"));
        cout.write(body);
        cout.flush();
        return true;
    }

    /** Sends one request upstream and the response back. False when the connection becomes a raw pipe (WebSocket). */
    private static boolean exchange(Head h, InputStream cin, OutputStream cout, InputStream uin, OutputStream uout) throws IOException {
        h.remove("proxy-connection");
        boolean expect = h.get("expect") != null;
        if (expect) { h.remove("expect"); cout.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes("US-ASCII")); cout.flush(); }
        uout.write(h.bytes());
        copyBody(cin, uout, h, false, false);
        uout.flush();
        Head r;
        do { r = Head.read(uin); if (r == null) throw new IOException("no response"); }
        while (r.status >= 100 && r.status < 200 && r.status != 101 && writeHead(cout, r));
        cout.write(r.bytes());
        if (r.status == 101) { cout.flush(); return false; }
        boolean noBody = "HEAD".equals(h.method) || r.status == 204 || r.status == 304;
        if (!noBody) copyBody(uin, cout, r, true, true);
        cout.flush();
        return true;
    }

    private static boolean writeHead(OutputStream o, Head r) throws IOException { o.write(r.bytes()); o.flush(); return true; }

    private static void skipBody(InputStream in, Head h) throws IOException { copyBody(in, null, h, false, false); }

    /** Copies a message body (Content-Length, chunked, or — for responses — until the connection closes). */
    private static void copyBody(InputStream in, OutputStream out, Head h, boolean response, boolean untilClose) throws IOException {
        String te = h.get("transfer-encoding"), cl = h.get("content-length");
        byte[] buf = new byte[16384];
        if (te != null && te.toLowerCase(Locale.ROOT).contains("chunked")) {
            while (true) {
                String line = readLine(in);
                if (line == null) throw new IOException("eof");
                if (out != null) out.write((line + "\r\n").getBytes("US-ASCII"));
                int semi = line.indexOf(';');
                long n = Long.parseLong((semi >= 0 ? line.substring(0, semi) : line).trim(), 16);
                if (n == 0) { // trailers until an empty line
                    String t;
                    do { t = readLine(in); if (t == null) break; if (out != null) out.write((t + "\r\n").getBytes("US-ASCII")); } while (!t.isEmpty());
                    return;
                }
                copyN(in, out, n, buf);
                String crlf = readLine(in);
                if (out != null) out.write("\r\n".getBytes("US-ASCII"));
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
            if (out != null) out.write(buf, 0, r);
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
        try { t.join(); } catch (InterruptedException ignored) { }
    }

    private static void copyAll(Socket from, Socket to) {
        try {
            from.setSoTimeout(0);
            InputStream in = from.getInputStream(); OutputStream out = to.getOutputStream();
            byte[] buf = new byte[16384]; int n;
            while ((n = in.read(buf)) > 0) { out.write(buf, 0, n); out.flush(); BYTES.addAndGet(n); }
        } catch (Exception ignored) {
        } finally { try { to.shutdownOutput(); } catch (Exception ignored) { } }
    }

    /** Connects using a lookup through Groveguard's filter (Groveguard is outside its own VPN). */
    private static Socket connect(String host, int port) throws IOException {
        IOException last = null;
        for (InetAddress a : org.grove.guard.fw.Dns.lookup(host, "Browser")) {
            Socket s = new Socket();
            try { s.connect(new InetSocketAddress(a, port), 10_000); return s; } catch (IOException e) { last = e; close(s); }
        }
        throw last != null ? last : new IOException("no address");
    }

    private static void close(Socket s) { try { if (s != null) s.close(); } catch (Exception ignored) { } }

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
                if (h.headers.size() > 200) throw new IOException("too many headers");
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
