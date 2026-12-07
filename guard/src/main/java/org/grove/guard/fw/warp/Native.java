/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.fw.warp;

/** Groveguard's Rust core (libgrovecore.so): WireGuard from Cloudflare's BoringTun. Falls back to Java when it can't load. */
public final class Native {
    private Native() { }
    private static final boolean OK;
    static {
        boolean ok;
        try { System.loadLibrary("grovecore"); ok = true; } catch (Throwable t) { ok = false; }
        OK = ok;
    }
    public static boolean ok() { return OK; }

    /** Result of an operation: (code << 24) | length. code 0 = nothing to do, 1 = send to the network, 2 = give to the phone, -1 = error. */
    public static int code(int r) { return r < 0 ? -1 : r >>> 24; }
    public static int len(int r) { return r < 0 ? 0 : r & 0xFFFFFF; }

    static native long wgNew(byte[] priv, byte[] peer, int index);
    static native void wgFree(long h);
    static native int wgEncrypt(long h, byte[] src, int len, byte[] dst);
    static native int wgDecrypt(long h, byte[] src, int len, byte[] dst);
    static native int wgFlush(long h, byte[] dst);
    static native int wgTick(long h, byte[] dst);
    static native int wgHandshake(long h, byte[] dst);
    static native boolean wgStats(long h, long[] out);
}
