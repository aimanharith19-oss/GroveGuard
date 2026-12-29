/*
 * Bastion — malware scanner, link guard and network filter for Android.
 * Copyright (C) 2026 Bastion contributors.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package org.grove.guard.web;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/**
 * Bastion's own certificate authority for HTTPS filtering. It is made on this phone, its private key never leaves
 * it, and it only works once you install it yourself. Leaf certificates for each site are signed on the fly.
 */
public final class Certs {
    /** Guards the class-wide state (a private lock: other code can't hold it). */
    private static final Object CLASS_LOCK = new Object();

    private Certs() { }

    private static PrivateKey caKey, leafKey;
    private static PublicKey leafPub;
    private static X509Certificate caCert;
    private static final Map<String, SSLContext> CACHE = new LinkedHashMap<String, SSLContext>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, SSLContext> e) { return size() > 200; }
    };

    private static File dir(Context c) { File d = new File(c.getFilesDir(), "https"); //noinspection ResultOfMethodCallIgnored
        org.grove.guard.Io.mkdirs(d); return d; }

    /** Creates the authority on first use (RSA 2048, 10 years), else loads it. */
    public static void ensure(Context c) throws Exception { synchronized (CLASS_LOCK) {
        if (caCert != null) return;
        File kf = new File(dir(c), "ca.key"), cf = new File(dir(c), "ca.der"), lk = new File(dir(c), "leaf.key"), lp = new File(dir(c), "leaf.pub");
        KeyFactory rsa = KeyFactory.getInstance("RSA");
        if (!kf.exists() || !cf.exists()) {
            KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
            g.initialize(2048);
            KeyPair ca = g.generateKeyPair(), leaf = g.generateKeyPair();
            byte[] cert = makeCert("Bastion HTTPS filter", ca.getPublic(), ca.getPrivate(), null, true, null, 3650);
            write(kf, ca.getPrivate().getEncoded()); write(cf, cert);
            write(lk, leaf.getPrivate().getEncoded()); write(lp, leaf.getPublic().getEncoded());
        }
        caKey = rsa.generatePrivate(new PKCS8EncodedKeySpec(read(kf)));
        caCert = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new java.io.ByteArrayInputStream(read(cf)));
        leafKey = rsa.generatePrivate(new PKCS8EncodedKeySpec(read(lk)));
        leafPub = rsa.generatePublic(new X509EncodedKeySpec(read(lp)));
    } }

    public static boolean exists(Context c) { return new File(dir(c), "ca.der").exists(); }

    /** A server-side TLS context that shows a certificate for this host, signed by Bastion's authority. */
    public static SSLContext serverFor(Context c, String host) throws Exception { synchronized (CLASS_LOCK) {
        ensure(c);
        SSLContext ctx = CACHE.get(host);
        if (ctx != null) return ctx;
        // the issuer must be the installed authority's exact name (it was made before the app was renamed on some phones)
        byte[] der = makeCert(host, leafPub, caKey, caCert.getSubjectX500Principal().getEncoded(), false, host, 365);
        X509Certificate leaf = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new java.io.ByteArrayInputStream(der));
        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null, null);
        char[] pw = "g".toCharArray();
        ks.setKeyEntry("k", leafKey, pw, new java.security.cert.Certificate[]{leaf, caCert});
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, pw);
        ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), null, null);
        CACHE.put(host, ctx);
        return ctx;
    } }

    /** Saves the authority's certificate to Downloads (Bastion-HTTPS.crt) so you can install it. Returns where. */
    public static String export(Context c) throws Exception {
        ensure(c);
        byte[] der = caCert.getEncoded();
        String pem = "-----BEGIN CERTIFICATE-----\n" + Base64.encodeToString(der, Base64.DEFAULT) + "-----END CERTIFICATE-----\n";
        String name = "Bastion-HTTPS.crt";
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Downloads.DISPLAY_NAME, name);
            v.put(MediaStore.Downloads.MIME_TYPE, "application/x-x509-ca-cert");
            Uri u = c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (u == null) throw new java.io.IOException("Couldn't save to Downloads");
            try (OutputStream os = c.getContentResolver().openOutputStream(u)) { os.write(pem.getBytes("US-ASCII")); }
        } else {
            File f = new File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), name);
            try (OutputStream os = new FileOutputStream(f)) { os.write(pem.getBytes("US-ASCII")); }
        }
        return "Downloads/" + name;
    }

    public static byte[] caDer(Context c) throws Exception { ensure(c); return caCert.getEncoded(); }

    // ---------------------------------------------------------------- a tiny X.509 writer (DER)

    /** issuer: the signing authority's encoded name, or null for a self-signed authority. */
    private static byte[] makeCert(String cn, PublicKey pub, PrivateKey signer, byte[] issuer, boolean ca, String san, int days) throws Exception {
        byte[] alg = seq(oid("1.2.840.113549.1.1.11"), new byte[]{0x05, 0x00});
        byte[] serial = tlv(0x02, new BigInteger(1, rnd(16)).setBit(127).toByteArray());
        long now = System.currentTimeMillis();
        byte[] validity = seq(time(new Date(now - 86400000L)), time(new Date(now + days * 86400000L)));
        byte[] subjectName = name(cn, ca ? "Bastion" : null), issuerName = issuer != null ? issuer : subjectName;
        ByteArrayOutputStream ext = new ByteArrayOutputStream();
        if (ca) {
            ext.write(extension("2.5.29.19", true, seq(new byte[]{0x01, 0x01, (byte) 0xFF})));
            ext.write(extension("2.5.29.15", true, new byte[]{0x03, 0x02, 0x01, 0x06}));
        } else {
            ext.write(extension("2.5.29.19", false, seq()));
            ext.write(extension("2.5.29.15", true, new byte[]{0x03, 0x02, 0x05, (byte) 0xA0}));
            ext.write(extension("2.5.29.37", false, seq(oid("1.3.6.1.5.5.7.3.1"))));
            ext.write(extension("2.5.29.17", false, seq(tlv(0x82, san.getBytes("US-ASCII")))));
        }
        ext.write(extension("2.5.29.14", false, tlv(0x04, sha1(pub.getEncoded()))));
        byte[] tbs = seq(tlv(0xA0, tlv(0x02, new byte[]{2})), serial, alg, issuerName, validity, subjectName, pub.getEncoded(), tlv(0xA3, seq(ext.toByteArray())));
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(signer);
        s.update(tbs);
        byte[] sig = s.sign();
        byte[] bits = new byte[sig.length + 1];
        System.arraycopy(sig, 0, bits, 1, sig.length);
        return seq(tbs, alg, tlv(0x03, bits));
    }

    private static byte[] name(String cn, String org) throws Exception {
        byte[] c = set(seq(oid("2.5.4.3"), tlv(0x0C, cn.getBytes("UTF-8"))));
        return org == null ? seq(c) : seq(set(seq(oid("2.5.4.10"), tlv(0x0C, org.getBytes("UTF-8")))), c);
    }

    private static byte[] extension(String id, boolean critical, byte[] value) throws Exception {
        return critical ? seq(oid(id), new byte[]{0x01, 0x01, (byte) 0xFF}, tlv(0x04, value)) : seq(oid(id), tlv(0x04, value));
    }

    private static byte[] time(Date d) throws Exception {
        SimpleDateFormat f = new SimpleDateFormat("yyMMddHHmmss'Z'", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return tlv(0x17, f.format(d).getBytes("US-ASCII"));
    }

    private static byte[] oid(String s) {
        String[] p = s.split("\\.");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(Integer.parseInt(p[0]) * 40 + Integer.parseInt(p[1]));
        for (int i = 2; i < p.length; i++) {
            long v = Long.parseLong(p[i]);
            byte[] tmp = new byte[10];
            int n = 0;
            do { tmp[n++] = (byte) (v & 0x7F); v >>= 7; } while (v > 0);
            for (int k = n - 1; k >= 0; k--) o.write(tmp[k] | (k > 0 ? 0x80 : 0));
        }
        return tlv(0x06, o.toByteArray());
    }

    private static byte[] seq(byte[]... parts) { return tlv(0x30, cat(parts)); }

    private static byte[] set(byte[]... parts) { return tlv(0x31, cat(parts)); }

    private static byte[] cat(byte[]... parts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] b : parts) o.write(b, 0, b.length);
        return o.toByteArray();
    }

    private static byte[] tlv(int tag, byte[] v) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(tag);
        int n = v.length;
        if (n < 128) o.write(n);
        else if (n < 256) { o.write(0x81); o.write(n); }
        else if (n < 65536) { o.write(0x82); o.write(n >> 8); o.write(n & 0xFF); }
        else { o.write(0x83); o.write(n >> 16); o.write((n >> 8) & 0xFF); o.write(n & 0xFF); }
        o.write(v, 0, n);
        return o.toByteArray();
    }

    private static byte[] rnd(int n) { return org.grove.guard.Io.random(n); }

    private static byte[] sha1(byte[] b) throws Exception { return MessageDigest.getInstance("SHA-1").digest(b); }

    private static void write(File f, byte[] b) throws Exception { try (FileOutputStream o = new FileOutputStream(f)) { o.write(b); } }

    private static byte[] read(File f) throws Exception { return Files.readAllBytes(f.toPath()); }
}
