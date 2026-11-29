/*
 * Groveguard — malware scanner, link guard and firewall for Android.
 * Copyright (C) 2026 Groveguard contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.fw.warp;

import java.math.BigInteger;
import java.security.SecureRandom;

/** Curve25519 Diffie-Hellman (RFC 7748). Only used for handshakes, so a simple BigInteger ladder is fast enough. */
public final class X25519 {
    private X25519() { }
    private static final BigInteger P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19)), A24 = BigInteger.valueOf(121665);

    public static byte[] newPrivate() {
        byte[] k = new byte[32]; new SecureRandom().nextBytes(k);
        k[0] &= (byte) 248; k[31] &= 127; k[31] |= 64;
        return k;
    }

    public static byte[] publicOf(byte[] priv) { byte[] nine = new byte[32]; nine[0] = 9; return mul(priv, nine); }

    public static byte[] mul(byte[] scalar, byte[] point) {
        byte[] k = scalar.clone(); k[0] &= (byte) 248; k[31] &= 127; k[31] |= 64;
        byte[] u = point.clone(); u[31] &= 127;
        BigInteger x1 = le(u), x2 = BigInteger.ONE, z2 = BigInteger.ZERO, x3 = x1, z3 = BigInteger.ONE;
        int swap = 0;
        for (int t = 254; t >= 0; t--) {
            int kt = (k[t >>> 3] >>> (t & 7)) & 1;
            swap ^= kt;
            if (swap == 1) { BigInteger a = x2; x2 = x3; x3 = a; a = z2; z2 = z3; z3 = a; }
            swap = kt;
            BigInteger A = x2.add(z2), AA = A.multiply(A).mod(P), B = x2.subtract(z2), BB = B.multiply(B).mod(P), E = AA.subtract(BB),
                    C = x3.add(z3), D = x3.subtract(z3), DA = D.multiply(A).mod(P), CB = C.multiply(B).mod(P);
            x3 = DA.add(CB).pow(2).mod(P);
            z3 = x1.multiply(DA.subtract(CB).pow(2)).mod(P);
            x2 = AA.multiply(BB).mod(P);
            z2 = E.multiply(AA.add(A24.multiply(E))).mod(P);
        }
        if (swap == 1) { x2 = x3; z2 = z3; }
        BigInteger r = x2.multiply(z2.modPow(P.subtract(BigInteger.valueOf(2)), P)).mod(P);
        byte[] be = r.toByteArray(), out = new byte[32];
        for (int i = 0; i < 32 && i < be.length; i++) out[i] = be[be.length - 1 - i];
        return out;
    }

    private static BigInteger le(byte[] b) { byte[] be = new byte[33]; for (int i = 0; i < 32; i++) be[32 - i] = b[i]; return new BigInteger(be); }
}
