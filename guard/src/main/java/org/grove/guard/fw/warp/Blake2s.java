/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.fw.warp;

/** BLAKE2s-256 (RFC 7693), plus the HMAC and keyed MAC WireGuard uses. */
final class Blake2s {
    private Blake2s() { }
    private static final int[] IV = {0x6A09E667, 0xBB67AE85, 0x3C6EF372, 0xA54FF53A, 0x510E527F, 0x9B05688C, 0x1F83D9AB, 0x5BE0CD19};
    private static final byte[][] S = {
            {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15}, {14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3},
            {11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4}, {7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8},
            {9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13}, {2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9},
            {12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11}, {13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10},
            {6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5}, {10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0}};

    /** BLAKE2s with an output length (1..32) and an optional key (0..32 bytes). */
    static byte[] hash(int outLen, byte[] key, byte[]... parts) {
        int[] h = IV.clone();
        int kk = key == null ? 0 : key.length;
        h[0] ^= 0x01010000 ^ (kk << 8) ^ outLen;
        int total = 0; for (byte[] p : parts) total += p.length;
        byte[] m = new byte[(kk > 0 ? 64 : 0) + total];
        int o = 0;
        if (kk > 0) { System.arraycopy(key, 0, m, 0, kk); o = 64; }
        for (byte[] p : parts) { System.arraycopy(p, 0, m, o, p.length); o += p.length; }
        int blocks = Math.max(1, (m.length + 63) / 64);
        long t = 0;
        for (int b = 0; b < blocks; b++) {
            boolean last = b == blocks - 1;
            int len = last ? m.length - b * 64 : 64;
            byte[] blk = new byte[64];
            System.arraycopy(m, b * 64, blk, 0, Math.max(0, len));
            t += Math.max(0, len);
            compress(h, blk, t, last);
        }
        byte[] out = new byte[32];
        for (int i = 0; i < 8; i++) { out[i * 4] = (byte) h[i]; out[i * 4 + 1] = (byte) (h[i] >>> 8); out[i * 4 + 2] = (byte) (h[i] >>> 16); out[i * 4 + 3] = (byte) (h[i] >>> 24); }
        return outLen == 32 ? out : java.util.Arrays.copyOf(out, outLen);
    }

    private static void compress(int[] h, byte[] b, long t, boolean last) {
        int[] m = new int[16];
        for (int i = 0; i < 16; i++) m[i] = (b[i * 4] & 0xFF) | (b[i * 4 + 1] & 0xFF) << 8 | (b[i * 4 + 2] & 0xFF) << 16 | (b[i * 4 + 3] & 0xFF) << 24;
        int[] v = new int[16];
        System.arraycopy(h, 0, v, 0, 8); System.arraycopy(IV, 0, v, 8, 8);
        v[12] ^= (int) t; v[13] ^= (int) (t >>> 32);
        if (last) v[14] = ~v[14];
        for (int r = 0; r < 10; r++) {
            byte[] s = S[r];
            g(v, 0, 4, 8, 12, m[s[0]], m[s[1]]); g(v, 1, 5, 9, 13, m[s[2]], m[s[3]]);
            g(v, 2, 6, 10, 14, m[s[4]], m[s[5]]); g(v, 3, 7, 11, 15, m[s[6]], m[s[7]]);
            g(v, 0, 5, 10, 15, m[s[8]], m[s[9]]); g(v, 1, 6, 11, 12, m[s[10]], m[s[11]]);
            g(v, 2, 7, 8, 13, m[s[12]], m[s[13]]); g(v, 3, 4, 9, 14, m[s[14]], m[s[15]]);
        }
        for (int i = 0; i < 8; i++) h[i] ^= v[i] ^ v[i + 8];
    }

    private static void g(int[] v, int a, int b, int c, int d, int x, int y) {
        v[a] += v[b] + x; v[d] = Integer.rotateRight(v[d] ^ v[a], 16);
        v[c] += v[d]; v[b] = Integer.rotateRight(v[b] ^ v[c], 12);
        v[a] += v[b] + y; v[d] = Integer.rotateRight(v[d] ^ v[a], 8);
        v[c] += v[d]; v[b] = Integer.rotateRight(v[b] ^ v[c], 7);
    }

    static byte[] hash(byte[]... parts) { return hash(32, null, parts); }

    /** HMAC-BLAKE2s (block 64). */
    static byte[] hmac(byte[] key, byte[]... parts) {
        byte[] k = new byte[64], kk = key.length > 64 ? hash(key) : key;
        System.arraycopy(kk, 0, k, 0, kk.length);
        byte[] ipad = new byte[64], opad = new byte[64];
        for (int i = 0; i < 64; i++) { ipad[i] = (byte) (k[i] ^ 0x36); opad[i] = (byte) (k[i] ^ 0x5C); }
        byte[][] in = new byte[parts.length + 1][];
        in[0] = ipad; System.arraycopy(parts, 0, in, 1, parts.length);
        return hash(opad, hash(in));
    }
}
