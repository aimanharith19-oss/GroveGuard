/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.fw.warp;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayDeque;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * A small WireGuard client (Noise IKpsk2 handshake + transport) for one peer — enough for Cloudflare WARP.
 * Packets from the tunnel go in through {@link #send}; decrypted packets come back through {@link Sink}.
 */
public final class WireGuard {
    public interface Sink { void packet(byte[] b, int off, int len); }
    public interface Protector { void protect(DatagramSocket s); }

    private static final byte[] CONSTRUCTION = "Noise_IKpsk2_25519_ChaChaPoly_BLAKE2s".getBytes(StandardCharsets.US_ASCII),
            IDENTIFIER = "WireGuard v1 zx2c4 Jason@zx2c4.com".getBytes(StandardCharsets.US_ASCII),
            LABEL_MAC1 = "mac1----".getBytes(StandardCharsets.US_ASCII);
    private static final long REKEY_MS = 120_000, KEEPALIVE_MS = 25_000, RETRY_MS = 5_000;

    private final byte[] priv, pub, peer, mac1Key, reserved;
    private final java.util.List<InetSocketAddress> endpoints;
    private volatile int epIdx;
    private final java.util.concurrent.atomic.AtomicInteger attempts = new java.util.concurrent.atomic.AtomicInteger();
    /** What it's doing, for the screen ("Connected via 162.159.192.1:2408", "Trying …"). */
    private volatile String status = "Starting";
    public String status() { return status; }
    private final Sink sink;
    private volatile DatagramSocket sock;
    private final Protector protector;
    private final SecureRandom rnd = new SecureRandom();
    private volatile boolean closed;

    // handshake in flight
    private byte[] hsEphPriv, hsCk, hsH; private int hsIdx; private volatile long hsSent; // read by the timer thread without the lock
    // current session
    private static final class Session { byte[] sendKey, recvKey; int localIdx, remoteIdx; long sendCtr, born; Cipher enc, dec; }
    private volatile Session cur, prev;
    private final ArrayDeque<byte[]> waiting = new ArrayDeque<>();
    private volatile long lastSent, lastRecv;
    private volatile long rx, tx, handshakeAt;
    public long rx() { return rx; }
    public long tx() { return tx; }
    public long handshakeAt() { return handshakeAt; }
    /** Diagnostics: datagrams received by type, decrypt errors, handshakes sent. */
    /** Set when the Rust engine couldn't connect on this phone: the next tunnel uses the Java engine. */
    public static volatile boolean useJava = true;
    private boolean useJavaHere; // Rust (BoringTun) handshakes were unreliable with Cloudflare in testing
    /** The Rust engine (BoringTun), or 0 when running the Java one. */
    private volatile long nh;
    /** "Rust" or "Java": which engine runs this tunnel. */
    public String engine() { return nh != 0 ? "Rust" : "Java"; }

    /** Pre-shared key (32 zero bytes = none) and keep-alive interval in seconds (0 = only when needed), for your own WireGuard servers. */
    private byte[] psk = new byte[32];
    private int keepaliveSec;

    public WireGuard(byte[] privateKey, byte[] peerPublic, java.util.List<InetSocketAddress> endpoints, byte[] psk, int keepaliveSec, Sink sink, Protector p) throws Exception {
        this(privateKey, peerPublic, endpoints, null, sink, p, psk, keepaliveSec);
    }

    public WireGuard(byte[] privateKey, byte[] peerPublic, java.util.List<InetSocketAddress> endpoints, byte[] reserved, Sink sink, Protector p) throws Exception {
        this(privateKey, peerPublic, endpoints, reserved, sink, p, null, 0);
    }

    private WireGuard(byte[] privateKey, byte[] peerPublic, java.util.List<InetSocketAddress> endpoints, byte[] reserved, Sink sink, Protector p, byte[] psk, int keepaliveSec) throws Exception {
        if (psk != null && psk.length == 32) this.psk = psk;
        this.keepaliveSec = keepaliveSec;
        if (psk != null || keepaliveSec > 0) useJavaHere = true;
        this.priv = privateKey; this.pub = X25519.publicOf(privateKey); this.peer = peerPublic; this.endpoints = endpoints;
        this.reserved = reserved == null || reserved.length != 3 ? new byte[3] : reserved;
        this.sink = sink;
        this.mac1Key = Blake2s.hash(LABEL_MAC1, peer);
        protector = p;
        if (!useJava && !useJavaHere && Native.ok()) try { nh = Native.wgNew(privateKey, peerPublic, rnd.nextInt() >>> 8); } catch (Throwable t) { nh = 0; }
        sock = new DatagramSocket();
        if (p != null) p.protect(sock);
        Thread r = new Thread(new Runnable() { @Override public void run() { receiveLoop(); } }, "warp-rx"); r.setDaemon(true); r.start();
        Thread t = new Thread(new Runnable() { @Override public void run() { timerLoop(); } }, "warp-timer"); t.setDaemon(true); t.start();
        initiate();
    }

    public boolean connected() {
        long now = System.currentTimeMillis();
        if (nh != 0) return handshakeAt > 0 && (now - lastRecv < 180_000 || now - lastSent > 120_000);
        Session s = cur;
        return s != null && (now - lastRecv < 180_000 || now - lastSent > 120_000); // idle with a session = ready (it reconnects on the next packet)
    }

    public void close() {
        closed = true; sock.close();
        final long h = nh; nh = 0;
        if (h != 0) new Thread(new Runnable() { @Override public void run() { // free once the other threads are surely out of it
            try { Thread.sleep(3000); } catch (InterruptedException ignored) { org.grove.guard.Io.quiet(ignored); }
            Native.wgFree(h);
        } }).start();
    }

    /** The phone switched networks (Wi-Fi ⇄ mobile): new socket on the new network and a fresh handshake right away. */
    public void networkChanged(android.net.Network net) {
        if (closed) return;
        try {
            DatagramSocket old = sock, n = new DatagramSocket();
            if (protector != null) protector.protect(n);
            if (net != null) try { net.bindSocket(n); } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); } // pinned to the network that works
            sock = n;
            old.close(); // the receive loop picks up the new socket
        } catch (RuntimeException ignored) { org.grove.guard.Io.quiet(ignored); }
        // Like WireGuard's roaming: keep the session and just say hello from the new network (a keepalive).
        // Cloudflare ignores a new handshake that comes soon after the last one, so forcing one here cut the internet.
        status = "Reconnecting";
        lastSent = System.currentTimeMillis();
        long h = nh;
        try {
            if (h != 0) {
                byte[] out = new byte[64];
                int r = Native.wgEncrypt(h, new byte[0], 0, out);
                if (Native.code(r) == 1) sock.send(new DatagramPacket(out, Native.len(r), endpoints.get(epIdx)));
            } else if (cur != null) transmit(cur, new byte[0], 0, 0);
        } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
        // Cloudflare ties a session to the address it came from, so a new network needs a new handshake. If one was made
        // moments ago Cloudflare ignores the next for a short while: the timer keeps retrying every few seconds until it answers.
        synchronized (this) { hsEphPriv = null; hsSent = 0; }
        initiate();
    }

    /** One IP packet from the tunnel, to the internet through WARP. */
    public void send(byte[] p, int off, int len) {
        long h = nh;
        if (h != 0) {
            try {
                byte[] src = off == 0 ? p : java.util.Arrays.copyOfRange(p, off, off + len);
                byte[] out = new byte[len + 160];
                int r = Native.wgEncrypt(h, src, len, out);
                if (Native.code(r) == 1) { sock.send(new DatagramPacket(out, Native.len(r), endpoints.get(epIdx))); lastSent = System.currentTimeMillis(); tx += len; }
            } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
            return;
        }
        Session s = cur;
        if (s == null || System.currentTimeMillis() - s.born > 180_000) {
            synchronized (waiting) { if (waiting.size() < 64) waiting.add(java.util.Arrays.copyOfRange(p, off, off + len)); }
            initiate();
            return;
        }
        try { transmit(s, p, off, len); } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
    }

    private void transmit(Session s, byte[] p, int off, int len) throws Exception {
        int padded = (len + 15) & ~15;
        byte[] plain = new byte[padded];
        System.arraycopy(p, off, plain, 0, len);
        byte[] out = new byte[16 + padded + 16];
        long ctr;
        synchronized (s) {
            ctr = s.sendCtr++;
            s.enc.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(s.sendKey, "ChaCha20"), new IvParameterSpec(nonce(ctr)));
            s.enc.doFinal(plain, 0, padded, out, 16);
        }
        out[0] = 4; System.arraycopy(reserved, 0, out, 1, 3);
        le32(out, 4, s.remoteIdx); le64(out, 8, ctr);
        sock.send(new DatagramPacket(out, out.length, endpoints.get(epIdx)));
        lastSent = System.currentTimeMillis(); tx += len;
    }

    // ------------------------------------------------------------ handshake

    private synchronized void initiate() {
        long now = System.currentTimeMillis();
        if (nh != 0) {
            if (closed || now - hsSent < RETRY_MS) return;
            try {
                if (attempts.get() >= 3 && endpoints.size() > 1 && handshakeAt == 0) { epIdx = (epIdx + 1) % endpoints.size(); attempts.set(0); } // only while never connected
                attempts.incrementAndGet();
                hsSent = now;
                status = "Trying " + endpoints.get(epIdx).getAddress().getHostAddress() + ":" + endpoints.get(epIdx).getPort();
                byte[] out = new byte[256];
                int r = Native.wgHandshake(nh, out);
                if (Native.code(r) == 1) sock.send(new DatagramPacket(out, Native.len(r), endpoints.get(epIdx)));
            } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
            return;
        }
        if (closed || (hsEphPriv != null && now - hsSent < RETRY_MS)) return;
        try {
            byte[] ck = Blake2s.hash(CONSTRUCTION), h = Blake2s.hash(Blake2s.hash(ck, IDENTIFIER), peer);
            byte[] eph = X25519.newPrivate(), ephPub = X25519.publicOf(eph);
            ck = kdf(ck, ephPub, 1)[0];
            h = Blake2s.hash(h, ephPub);
            byte[][] r = kdf(ck, X25519.mul(eph, peer), 2); ck = r[0];
            byte[] encStatic = aead(true, r[1], 0, pub, h);
            h = Blake2s.hash(h, encStatic);
            r = kdf(ck, X25519.mul(priv, peer), 2); ck = r[0];
            byte[] encTime = aead(true, r[1], 0, tai64n(), h);
            h = Blake2s.hash(h, encTime);
            int idx = rnd.nextInt();
            byte[] m = new byte[148];
            m[0] = 1; System.arraycopy(reserved, 0, m, 1, 3);
            le32(m, 4, idx);
            System.arraycopy(ephPub, 0, m, 8, 32);
            System.arraycopy(encStatic, 0, m, 40, 48);
            System.arraycopy(encTime, 0, m, 88, 28);
            System.arraycopy(Blake2s.hash(16, mac1Key, java.util.Arrays.copyOf(m, 116)), 0, m, 116, 16);
            hsEphPriv = eph; hsCk = ck; hsH = h; hsIdx = idx; hsSent = now;
            if (attempts.get() >= 2 && endpoints.size() > 1) { epIdx = (epIdx + 1) % endpoints.size(); attempts.set(0); } // no answer: try the next address/port
            attempts.incrementAndGet();
            status = "Trying " + endpoints.get(epIdx).getAddress().getHostAddress() + ":" + endpoints.get(epIdx).getPort();
            sock.send(new DatagramPacket(m, m.length, endpoints.get(epIdx)));
        } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
    }

    private synchronized void onResponse(byte[] m, int len) throws Exception {
        if (len != 92 || hsEphPriv == null || le32(m, 8) != hsIdx) return;
        byte[] ephR = java.util.Arrays.copyOfRange(m, 12, 44), empty = java.util.Arrays.copyOfRange(m, 44, 60);
        byte[] ck = kdf(hsCk, ephR, 1)[0], h = Blake2s.hash(hsH, ephR);
        ck = kdf(ck, X25519.mul(hsEphPriv, ephR), 1)[0];
        ck = kdf(ck, X25519.mul(priv, ephR), 1)[0];
        byte[][] r = kdf(ck, psk, 3); ck = r[0];
        h = Blake2s.hash(h, r[1]);
        aead(false, r[2], 0, empty, h); // throws if it doesn't check out
        byte[][] keys = kdf(ck, new byte[0], 2);
        Session s = new Session();
        s.sendKey = keys[0]; s.recvKey = keys[1]; s.localIdx = hsIdx; s.remoteIdx = le32(m, 4); s.born = System.currentTimeMillis();
        s.enc = cipher(); s.dec = cipher();
        prev = cur; cur = s; hsEphPriv = null; handshakeAt = s.born; lastRecv = s.born; attempts.set(0);
        status = "Connected via " + endpoints.get(epIdx).getAddress().getHostAddress() + ":" + endpoints.get(epIdx).getPort();
        byte[][] q;
        synchronized (waiting) { q = waiting.toArray(new byte[0][]); waiting.clear(); }
        if (q.length == 0) transmit(s, new byte[0], 0, 0); // keepalive confirms the session
        for (byte[] p : q) transmit(s, p, 0, p.length);
    }

    private void onData(byte[] m, int len) throws Exception {
        if (len < 32) return;
        int idx = le32(m, 4);
        Session s = cur != null && cur.localIdx == idx ? cur : prev != null && prev.localIdx == idx ? prev : null;
        if (s == null) return;
        long ctr = le64(m, 8);
        byte[] plain = new byte[len - 32];
        synchronized (s.dec) {
            s.dec.init(Cipher.DECRYPT_MODE, new SecretKeySpec(s.recvKey, "ChaCha20"), new IvParameterSpec(nonce(ctr)));
            s.dec.doFinal(m, 16, len - 16, plain, 0);
        }
        lastRecv = System.currentTimeMillis();
        if (status.startsWith("Reconnecting")) status = "Connected via " + endpoints.get(epIdx).getAddress().getHostAddress() + ":" + endpoints.get(epIdx).getPort();
        if (plain.length == 0) return; // keepalive
        int v = (plain[0] >> 4) & 0xF, n;
        if (v == 4) n = ((plain[2] & 0xFF) << 8) | (plain[3] & 0xFF);
        else if (v == 6) n = 40 + (((plain[4] & 0xFF) << 8) | (plain[5] & 0xFF));
        else return;
        if (n > plain.length) return;
        rx += n;
        sink.packet(plain, 0, n);
    }

    private final byte[] nOut = new byte[65535 + 64];

    /** A datagram for the Rust engine: packets for the phone go to the tunnel, replies go back out. */
    private void onNative(byte[] buf, int len, int type) throws Exception {
        long h = nh; if (h == 0) return;
        int r = Native.wgDecrypt(h, java.util.Arrays.copyOf(buf, len), len, nOut);
        while (true) {
            int c = Native.code(r), n = Native.len(r);
            if (c == 1) { sock.send(new DatagramPacket(nOut, n, endpoints.get(epIdx))); lastSent = System.currentTimeMillis(); r = Native.wgFlush(h, nOut); continue; }
            if (c == 2) { lastRecv = System.currentTimeMillis(); rx += n; sink.packet(nOut, 0, n); }
            break;
        }
        if (type == 2 || type == 4) {
            lastRecv = System.currentTimeMillis();
            if (type == 2 || handshakeAt == 0 || status.startsWith("Reconnecting")) {
                handshakeAt = lastRecv; attempts.set(0);
                status = "Connected via " + endpoints.get(epIdx).getAddress().getHostAddress() + ":" + endpoints.get(epIdx).getPort() + " · Rust";
            }
        }
    }

    private void receiveLoop() {
        byte[] buf = new byte[65535];
        DatagramPacket dp = new DatagramPacket(buf, buf.length);
        while (!closed) {
            try {
                dp.setLength(buf.length);
                DatagramSocket so = sock;
                so.receive(dp);
                int t = buf[0] & 0xFF;
                if (nh != 0) { onNative(buf, dp.getLength(), t); continue; }
                if (t == 4) onData(buf, dp.getLength());
                else if (t == 2) onResponse(java.util.Arrays.copyOf(buf, dp.getLength()), dp.getLength());
            } catch (Exception e) { if (closed) return; try { Thread.sleep(50); } catch (InterruptedException ie) { return; } }
        }
    }

    private void timerLoop() {
        while (!closed) {
            try { Thread.sleep(now0() - lastSent < 30_000 ? 1000 : 5000); } catch (InterruptedException e) { return; } // check less often when idle
            long now = System.currentTimeMillis();
            if (nh != 0) {
                try {
                    byte[] out = new byte[256];
                    int r = Native.wgTick(nh, out);
                    if (Native.code(r) == 1) sock.send(new DatagramPacket(out, Native.len(r), endpoints.get(epIdx)));
                } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); }
                boolean busy = now - lastSent < REKEY_MS;
                if (handshakeAt == 0 && busy) initiate(); // not connected yet: keep trying (and move to the next address)
                else if (now - lastRecv > 8_000 && now - lastSent < 4_000 && now - hsSent > RETRY_MS) { status = "Reconnecting"; initiate(); }
                continue;
            }
            Session s = cur;
            boolean busy = now - lastSent < REKEY_MS || keepaliveSec > 0; // only work while apps are using the network (unless the profile asks for keep-alives)
            if (s == null) { if (busy) initiate(); }
            else if (now - s.born > REKEY_MS) { if (busy) initiate(); }
            else if (now - lastRecv > 8_000 && now - lastSent < 4_000 && now - hsSent > RETRY_MS) { status = "Reconnecting"; initiate(); } // no answers lately
            else if (lastRecv > lastSent && now - lastRecv > 10_000 && now - lastRecv < 12_000) try { transmit(s, new byte[0], 0, 0); } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); } // one passive keepalive, like WireGuard
            else if (keepaliveSec > 0 && now - lastSent > keepaliveSec * 1000L) try { transmit(s, new byte[0], 0, 0); } catch (Exception ignored) { org.grove.guard.Io.quiet(ignored); } // PersistentKeepalive from your profile
        }
    }

    // ------------------------------------------------------------ helpers

    private static long now0() { return System.currentTimeMillis(); }

    private static byte[][] kdf(byte[] key, byte[] input, int n) {
        byte[] t0 = Blake2s.hmac(key, input);
        byte[][] out = new byte[n][];
        byte[] prevT = new byte[0];
        for (int i = 0; i < n; i++) { prevT = Blake2s.hmac(t0, prevT, new byte[]{(byte) (i + 1)}); out[i] = prevT; }
        return out;
    }

    private static Cipher cipher() throws Exception {
        try { return Cipher.getInstance("ChaCha20/Poly1305/NoPadding"); } catch (Exception e) { return Cipher.getInstance("ChaCha20-Poly1305"); }
    }

    private static byte[] aead(boolean enc, byte[] key, long ctr, byte[] data, byte[] ad) throws Exception {
        Cipher c = cipher();
        c.init(enc ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE, new SecretKeySpec(key, "ChaCha20"), new IvParameterSpec(nonce(ctr)));
        c.updateAAD(ad);
        return c.doFinal(data);
    }

    private static byte[] nonce(long ctr) { byte[] n = new byte[12]; le64(n, 4, ctr); return n; }

    private static byte[] tai64n() {
        long ms = System.currentTimeMillis(), sec = (1L << 62) + ms / 1000 + 10; int ns = (int) (ms % 1000) * 1_000_000;
        byte[] t = new byte[12];
        for (int i = 0; i < 8; i++) t[i] = (byte) (sec >> (56 - 8 * i));
        for (int i = 0; i < 4; i++) t[8 + i] = (byte) (ns >> (24 - 8 * i));
        return t;
    }

    private static void le32(byte[] b, int o, int v) { for (int i = 0; i < 4; i++) b[o + i] = (byte) (v >> (8 * i)); }
    private static int le32(byte[] b, int o) { return (b[o] & 0xFF) | (b[o + 1] & 0xFF) << 8 | (b[o + 2] & 0xFF) << 16 | (b[o + 3] & 0xFF) << 24; }
    private static void le64(byte[] b, int o, long v) { for (int i = 0; i < 8; i++) b[o + i] = (byte) (v >> (8 * i)); }
    private static long le64(byte[] b, int o) { long v = 0; for (int i = 7; i >= 0; i--) v = (v << 8) | (b[o + i] & 0xFF); return v; }
}
