/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.scan;

/** Rust (libgrovecore): virus-signature filters and block lists kept outside Java's memory, with faster loading and matching. */
public final class NativeSets {
    private NativeSets() { }
    public static boolean ok() { return org.grove.guard.fw.warp.Native.ok(); } // same library

    static native long bloomLoad(String path);
    static native boolean bloomHas(long h, String s);
    static native long bloomCount(long h);
    static native void bloomFree(long h);
    public static native long domainsLoad(String path);
    public static native int domainsSize(long h);
    public static native String domainsFind(long h, String host);
    public static native void domainsFree(long h);
    /** Text block list → compact file. Number of sites, or -1. */
    public static native long compileList(String textPath, String outPath);
}
