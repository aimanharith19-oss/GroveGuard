//! Groveguard's native core: WireGuard for Cloudflare WARP, using Cloudflare's own BoringTun.
//! The Java side owns the sockets and the tunnel; this only encrypts, decrypts and keeps the session alive.

use boringtun::noise::{Tunn, TunnResult};
use boringtun::x25519::{PublicKey, StaticSecret};
use jni::objects::{JByteArray, JClass, JLongArray};
use jni::sys::{jboolean, jint, jlong};
use jni::JNIEnv;
use std::sync::Mutex;

pub struct Wg { t: Mutex<Tunn> }

/// Result codes shared with Java: what the bytes written to `dst` are for.
pub const DONE: i32 = 0;
pub const TO_NETWORK: i32 = 1;
pub const TO_TUNNEL: i32 = 2;
pub const ERROR: i32 = -1;

impl Wg {
    pub fn new(private: [u8; 32], peer: [u8; 32], index: u32) -> Option<Wg> {
        let t = Tunn::new(StaticSecret::from(private), PublicKey::from(peer), None, None, index, None).ok()?;
        Some(Wg { t: Mutex::new(t) })
    }

    fn code(r: TunnResult, dst_len: &mut usize) -> i32 {
        match r {
            TunnResult::Done => DONE,
            TunnResult::Err(_) => ERROR,
            TunnResult::WriteToNetwork(b) => { *dst_len = b.len(); TO_NETWORK }
            TunnResult::WriteToTunnelV4(b, _) | TunnResult::WriteToTunnelV6(b, _) => { *dst_len = b.len(); TO_TUNNEL }
        }
    }

    /// An IP packet from the phone -> a WireGuard datagram for the network (or a handshake first).
    pub fn encrypt(&self, src: &[u8], dst: &mut [u8]) -> (i32, usize) {
        let mut n = 0; let mut t = self.t.lock().unwrap();
        let c = Self::code(t.encapsulate(src, dst), &mut n); (c, n)
    }

    /// A datagram from the network -> an IP packet for the phone, or something to send back.
    /// After TO_NETWORK, call again with an empty `src` until DONE (queued packets go out).
    pub fn decrypt(&self, src: &[u8], dst: &mut [u8]) -> (i32, usize) {
        let mut n = 0; let mut t = self.t.lock().unwrap();
        let c = Self::code(t.decapsulate(None, src, dst), &mut n); (c, n)
    }

    /// Timers: rekeying and retries. Call about once a second while in use.
    pub fn tick(&self, dst: &mut [u8]) -> (i32, usize) {
        let mut n = 0; let mut t = self.t.lock().unwrap();
        let c = Self::code(t.update_timers(dst), &mut n); (c, n)
    }

    /// A handshake now (after a network change), even if one was sent a moment ago.
    pub fn handshake(&self, dst: &mut [u8]) -> (i32, usize) {
        let mut n = 0; let mut t = self.t.lock().unwrap();
        let c = Self::code(t.format_handshake_initiation(dst, true), &mut n); (c, n)
    }

    /// [ms since the last handshake or -1, bytes sent, bytes received]
    pub fn stats(&self) -> [i64; 3] {
        let t = self.t.lock().unwrap();
        let (since, tx, rx, _, _) = t.stats();
        [since.map(|d| d.as_millis() as i64).unwrap_or(-1), tx as i64, rx as i64]
    }
}

// ------------------------------------------------------------------ JNI: org.grove.guard.fw.warp.Native

fn key(env: &mut JNIEnv, a: &JByteArray) -> Option<[u8; 32]> {
    let v = env.convert_byte_array(a).ok()?;
    if v.len() != 32 { return None; }
    let mut k = [0u8; 32]; k.copy_from_slice(&v); Some(k)
}

unsafe fn wg<'a>(h: jlong) -> Option<&'a Wg> { if h == 0 { None } else { Some(&*(h as *const Wg)) } }

/// Runs one operation: reads src[0..len], writes the result into dst, returns (code << 24) | length.
fn op(env: &mut JNIEnv, h: jlong, src: Option<(&JByteArray, jint)>, dst: &JByteArray, f: fn(&Wg, &[u8], &mut [u8]) -> (i32, usize)) -> jint {
    let w = match unsafe { wg(h) } { Some(w) => w, None => return ERROR };
    let input: Vec<u8> = match src {
        Some((a, len)) => match env.convert_byte_array(a) { Ok(mut v) => { v.truncate(len.max(0) as usize); v } Err(_) => return ERROR },
        None => Vec::new(),
    };
    let cap = match env.get_array_length(dst) { Ok(n) => n as usize, Err(_) => return ERROR };
    let mut out = vec![0u8; cap];
    let (code, n) = f(w, &input, &mut out);
    if code == TO_NETWORK || code == TO_TUNNEL {
        let signed: &[i8] = unsafe { std::slice::from_raw_parts(out.as_ptr() as *const i8, n) };
        if env.set_byte_array_region(dst, 0, signed).is_err() { return ERROR; }
        return (code << 24) | (n as i32 & 0xFF_FFFF);
    }
    code
}

#[no_mangle]
pub extern "system" fn Java_org_grove_guard_fw_warp_Native_wgNew(mut env: JNIEnv, _: JClass, private: JByteArray, peer: JByteArray, index: jint) -> jlong {
    match (key(&mut env, &private), key(&mut env, &peer)) {
        (Some(a), Some(b)) => match Wg::new(a, b, index as u32) { Some(w) => Box::into_raw(Box::new(w)) as jlong, None => 0 },
        _ => 0,
    }
}

#[no_mangle]
pub extern "system" fn Java_org_grove_guard_fw_warp_Native_wgFree(_: JNIEnv, _: JClass, h: jlong) {
    if h != 0 { unsafe { drop(Box::from_raw(h as *mut Wg)); } }
}

#[no_mangle]
pub extern "system" fn Java_org_grove_guard_fw_warp_Native_wgEncrypt(mut env: JNIEnv, _: JClass, h: jlong, src: JByteArray, len: jint, dst: JByteArray) -> jint {
    op(&mut env, h, Some((&src, len)), &dst, |w, s, d| w.encrypt(s, d))
}

#[no_mangle]
pub extern "system" fn Java_org_grove_guard_fw_warp_Native_wgDecrypt(mut env: JNIEnv, _: JClass, h: jlong, src: JByteArray, len: jint, dst: JByteArray) -> jint {
    op(&mut env, h, Some((&src, len)), &dst, |w, s, d| w.decrypt(s, d))
}

#[no_mangle]
pub extern "system" fn Java_org_grove_guard_fw_warp_Native_wgFlush(mut env: JNIEnv, _: JClass, h: jlong, dst: JByteArray) -> jint {
    op(&mut env, h, None, &dst, |w, _, d| w.decrypt(&[], d))
}

#[no_mangle]
pub extern "system" fn Java_org_grove_guard_fw_warp_Native_wgTick(mut env: JNIEnv, _: JClass, h: jlong, dst: JByteArray) -> jint {
    op(&mut env, h, None, &dst, |w, _, d| w.tick(d))
}

#[no_mangle]
pub extern "system" fn Java_org_grove_guard_fw_warp_Native_wgHandshake(mut env: JNIEnv, _: JClass, h: jlong, dst: JByteArray) -> jint {
    op(&mut env, h, None, &dst, |w, _, d| w.handshake(d))
}

#[no_mangle]
pub extern "system" fn Java_org_grove_guard_fw_warp_Native_wgStats(env: JNIEnv, _: JClass, h: jlong, out: JLongArray) -> jboolean {
    match unsafe { wg(h) } {
        Some(w) => { let s = w.stats(); if env.set_long_array_region(&out, 0, &s).is_ok() { 1 } else { 0 } }
        None => 0,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    /// Two ends talk to each other: handshake, then an IP packet goes through and comes out the same.
    #[test]
    fn round_trip() {
        let a_priv = StaticSecret::random_from_rng(rand_core::OsRng);
        let b_priv = StaticSecret::random_from_rng(rand_core::OsRng);
        let a_pub = PublicKey::from(&a_priv); let b_pub = PublicKey::from(&b_priv);
        let a = Wg::new(a_priv.to_bytes(), b_pub.to_bytes(), 1).unwrap();
        let b = Wg::new(b_priv.to_bytes(), a_pub.to_bytes(), 2).unwrap();
        let mut buf = vec![0u8; 2048]; let mut buf2 = vec![0u8; 2048];
        // a starts a handshake
        let (c, n) = a.handshake(&mut buf); assert_eq!(c, TO_NETWORK);
        let (c, n2) = b.decrypt(&buf[..n], &mut buf2); assert_eq!(c, TO_NETWORK); // response
        let (c, _) = a.decrypt(&buf2[..n2], &mut buf); assert!(c == TO_NETWORK || c == DONE); // keepalive
        // an IPv4 packet a -> b
        let mut ip = vec![0u8; 40]; ip[0] = 0x45; ip[3] = 40; ip[9] = 17; ip[12..16].copy_from_slice(&[10, 0, 0, 1]); ip[16..20].copy_from_slice(&[10, 0, 0, 2]);
        let (c, n) = a.encrypt(&ip, &mut buf); assert_eq!(c, TO_NETWORK);
        let mut got = None;
        for _ in 0..3 { let (c, m) = b.decrypt(&buf[..n], &mut buf2); if c == TO_TUNNEL { got = Some(buf2[..m].to_vec()); break; } }
        assert_eq!(got.unwrap(), ip);
        assert!(a.stats()[0] >= 0);
    }
}

// ================================================================== signature filters (Bloom, Guava format) and block lists

pub mod sets {
    use std::fs::File;
    use std::io::{BufRead, BufReader, Read, Write};

    /// Guava's BloomFilter file (strategy MURMUR128_MITZ_64), checked exactly like Guava does.
    pub struct Bloom { bits: Vec<u64>, bit_size: u64, hashes: u32 }

    impl Bloom {
        pub fn load(path: &str) -> Option<Bloom> {
            let mut f = BufReader::with_capacity(1 << 20, File::open(path).ok()?);
            let mut head = [0u8; 6];
            f.read_exact(&mut head).ok()?;
            if head[0] != 1 { return None; }
            let hashes = head[1] as u32;
            let longs = u32::from_be_bytes([head[2], head[3], head[4], head[5]]) as usize;
            if hashes == 0 || longs == 0 || longs > 200_000_000 { return None; }
            let mut raw = vec![0u8; longs * 8];
            f.read_exact(&mut raw).ok()?;
            let bits: Vec<u64> = raw.chunks_exact(8).map(|c| u64::from_be_bytes(c.try_into().unwrap())).collect();
            Some(Bloom { bit_size: bits.len() as u64 * 64, bits, hashes })
        }

        pub fn might_contain(&self, s: &[u8]) -> bool {
            let (h1, h2) = murmur3_x64_128(s);
            let mut c = h1 as i64;
            for _ in 0..self.hashes {
                let idx = ((c & i64::MAX) as u64) % self.bit_size;
                if self.bits[(idx >> 6) as usize] & (1u64 << (idx & 63)) == 0 { return false; }
                c = c.wrapping_add(h2 as i64);
            }
            true
        }

        pub fn approx_count(&self) -> i64 {
            let set: u64 = self.bits.iter().map(|b| b.count_ones() as u64).sum();
            let frac = set as f64 / self.bit_size as f64;
            (-(-frac).ln_1p() * self.bit_size as f64 / self.hashes as f64).round() as i64
        }
    }

    const C1: u64 = 0x87c37b91114253d5; const C2: u64 = 0x4cf5ad432745937f;
    fn fmix(mut k: u64) -> u64 { k ^= k >> 33; k = k.wrapping_mul(0xff51afd7ed558ccd); k ^= k >> 33; k = k.wrapping_mul(0xc4ceb9fe1a85ec53); k ^ (k >> 33) }
    fn mk1(k: u64) -> u64 { k.wrapping_mul(C1).rotate_left(31).wrapping_mul(C2) }
    fn mk2(k: u64) -> u64 { k.wrapping_mul(C2).rotate_left(33).wrapping_mul(C1) }

    /// MurmurHash3 x64 128-bit, seed 0 (Guava's murmur3_128).
    pub fn murmur3_x64_128(d: &[u8]) -> (u64, u64) {
        let (mut h1, mut h2) = (0u64, 0u64);
        let blocks = d.len() / 16;
        for b in 0..blocks {
            let k1 = u64::from_le_bytes(d[b * 16..b * 16 + 8].try_into().unwrap());
            let k2 = u64::from_le_bytes(d[b * 16 + 8..b * 16 + 16].try_into().unwrap());
            h1 ^= mk1(k1); h1 = h1.rotate_left(27).wrapping_add(h2).wrapping_mul(5).wrapping_add(0x52dce729);
            h2 ^= mk2(k2); h2 = h2.rotate_left(31).wrapping_add(h1).wrapping_mul(5).wrapping_add(0x38495ab5);
        }
        let tail = &d[blocks * 16..];
        if !tail.is_empty() {
            let (mut k1, mut k2) = (0u64, 0u64);
            for (i, &b) in tail.iter().enumerate() { if i < 8 { k1 ^= (b as u64) << (8 * i); } else { k2 ^= (b as u64) << (8 * (i - 8)); } }
            h1 ^= mk1(k1); h2 ^= mk2(k2);
        }
        h1 ^= d.len() as u64; h2 ^= d.len() as u64;
        h1 = h1.wrapping_add(h2); h2 = h2.wrapping_add(h1);
        h1 = fmix(h1); h2 = fmix(h2);
        h1 = h1.wrapping_add(h2); h2 = h2.wrapping_add(h1);
        (h1, h2)
    }

    /// A block list: sorted FNV-1a hashes of its sites ("GGDS" file), matched against a name and its parent domains.
    pub struct Domains { h: Vec<u64> }

    pub fn fnv(s: &[u8]) -> u64 { let mut x: u64 = 0xcbf29ce484222325; for &b in s { x ^= b as u64; x = x.wrapping_mul(0x100000001b3); } x }

    impl Domains {
        pub fn load(path: &str) -> Option<Domains> {
            let mut raw = Vec::new();
            File::open(path).ok()?.read_to_end(&mut raw).ok()?;
            if raw.len() < 8 || &raw[0..4] != &0x47474453u32.to_be_bytes() { return None; }
            let n = u32::from_be_bytes(raw[4..8].try_into().unwrap()) as usize;
            if raw.len() < 8 + n * 8 { return None; }
            let h = raw[8..8 + n * 8].chunks_exact(8).map(|c| u64::from_be_bytes(c.try_into().unwrap())).collect();
            Some(Domains { h })
        }
        pub fn len(&self) -> usize { self.h.len() }
        /// The listed entry covering host (itself or a parent), or None. Never a bare TLD.
        pub fn find<'a>(&self, host: &'a str) -> Option<&'a str> {
            let mut s = host;
            loop {
                if self.h.binary_search(&fnv(s.as_bytes())).is_ok() { return Some(s); }
                let dot = s.find('.')?;
                if !s[dot + 1..].contains('.') { return None; }
                s = &s[dot + 1..];
            }
        }
    }

    /// The site in one block-list line (hosts, AdBlock "||site^", plain domains), like the Java parser.
    pub fn domain_of(line: &str) -> Option<String> {
        let mut s = line.trim();
        if s.is_empty() || s.starts_with('!') || s.starts_with('#') || s.starts_with('[') { return None; }
        if s.contains("##") || s.contains("#@#") || s.contains("#?#") || s.starts_with("@@") { return None; }
        if let Some(p) = s.find('#') { if p > 0 { s = s[..p].trim(); } }
        let mut d: String;
        if let Some(r) = s.strip_prefix("||") {
            let e = r.find(|c: char| "^/$|".contains(c)).unwrap_or(r.len());
            let rest = &r[e..];
            if !(rest.is_empty() || rest == "^" || rest.starts_with("^$") || rest == "^|") { return None; }
            d = r[..e].to_string();
        } else {
            let p: Vec<&str> = s.split_whitespace().collect();
            if p.len() >= 2 && matches!(p[0], "0.0.0.0" | "127.0.0.1" | "::" | "::1") { d = p[1].to_string(); }
            else if p.len() == 1 { d = p[0].to_string(); } else { return None; }
            if let Some(x) = d.strip_prefix("*.") { d = x.to_string(); } else if let Some(x) = d.strip_prefix('.') { d = x.to_string(); }
        }
        d = d.to_lowercase();
        if d.len() < 3 || !d.contains('.') || d == "localhost" || d == "0.0.0.0" { return None; }
        if !d.chars().all(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || c == '.' || c == '-' || c == '_') { return None; }
        Some(d)
    }

    /// Reads a downloaded list (text) and writes its compact "GGDS" file. Returns how many sites, or -1.
    pub fn compile(text_path: &str, out_path: &str) -> i64 {
        let f = match File::open(text_path) { Ok(f) => f, Err(_) => return -1 };
        let mut h: Vec<u64> = Vec::with_capacity(1 << 16);
        for line in BufReader::with_capacity(1 << 20, f).split(b'\n') {
            let line = match line { Ok(l) => l, Err(_) => return -1 };
            if let Some(d) = domain_of(&String::from_utf8_lossy(&line)) { h.push(fnv(d.as_bytes())); }
        }
        h.sort_unstable(); h.dedup();
        let tmp = format!("{}.tmp", out_path);
        let mut buf = Vec::with_capacity(8 + h.len() * 8);
        buf.extend_from_slice(&0x47474453u32.to_be_bytes()); buf.extend_from_slice(&(h.len() as u32).to_be_bytes());
        for v in &h { buf.extend_from_slice(&v.to_be_bytes()); }
        if File::create(&tmp).and_then(|mut o| o.write_all(&buf)).is_err() { return -1; }
        if std::fs::rename(&tmp, out_path).is_err() { return -1; }
        h.len() as i64
    }
}

// ------------------------------------------------------------------ JNI: org.grove.guard.scan.NativeSets

use jni::objects::JString;

fn jstr(env: &mut JNIEnv, s: &JString) -> Option<String> { env.get_string(s).ok().map(|x| x.into()) }

#[no_mangle]
pub extern "system" fn Java_org_grove_guard_scan_NativeSets_bloomLoad(mut env: JNIEnv, _: JClass, path: JString) -> jlong {
    match jstr(&mut env, &path).and_then(|p| sets::Bloom::load(&p)) { Some(b) => Box::into_raw(Box::new(b)) as jlong, None => 0 }
}
#[no_mangle]
pub extern "system" fn Java_org_grove_guard_scan_NativeSets_bloomHas(mut env: JNIEnv, _: JClass, h: jlong, s: JString) -> jboolean {
    if h == 0 { return 0; }
    let b = unsafe { &*(h as *const sets::Bloom) };
    match jstr(&mut env, &s) { Some(v) => b.might_contain(v.as_bytes()) as jboolean, None => 0 }
}
#[no_mangle]
pub extern "system" fn Java_org_grove_guard_scan_NativeSets_bloomCount(_: JNIEnv, _: JClass, h: jlong) -> jlong {
    if h == 0 { 0 } else { unsafe { &*(h as *const sets::Bloom) }.approx_count() }
}
#[no_mangle]
pub extern "system" fn Java_org_grove_guard_scan_NativeSets_bloomFree(_: JNIEnv, _: JClass, h: jlong) {
    if h != 0 { unsafe { drop(Box::from_raw(h as *mut sets::Bloom)); } }
}
#[no_mangle]
pub extern "system" fn Java_org_grove_guard_scan_NativeSets_domainsLoad(mut env: JNIEnv, _: JClass, path: JString) -> jlong {
    match jstr(&mut env, &path).and_then(|p| sets::Domains::load(&p)) { Some(d) => Box::into_raw(Box::new(d)) as jlong, None => 0 }
}
#[no_mangle]
pub extern "system" fn Java_org_grove_guard_scan_NativeSets_domainsSize(_: JNIEnv, _: JClass, h: jlong) -> jint {
    if h == 0 { 0 } else { unsafe { &*(h as *const sets::Domains) }.len() as jint }
}
/// The listed entry covering host (or null).
#[no_mangle]
pub extern "system" fn Java_org_grove_guard_scan_NativeSets_domainsFind<'a>(mut env: JNIEnv<'a>, _: JClass, h: jlong, host: JString) -> JString<'a> {
    if h == 0 { return JString::default(); }
    let d = unsafe { &*(h as *const sets::Domains) };
    let host = match jstr(&mut env, &host) { Some(s) => s.to_lowercase(), None => return JString::default() };
    match d.find(&host) { Some(m) => env.new_string(m).unwrap_or_default(), None => JString::default() }
}
#[no_mangle]
pub extern "system" fn Java_org_grove_guard_scan_NativeSets_domainsFree(_: JNIEnv, _: JClass, h: jlong) {
    if h != 0 { unsafe { drop(Box::from_raw(h as *mut sets::Domains)); } }
}
#[no_mangle]
pub extern "system" fn Java_org_grove_guard_scan_NativeSets_compileList(mut env: JNIEnv, _: JClass, text: JString, out: JString) -> jlong {
    match (jstr(&mut env, &text), jstr(&mut env, &out)) { (Some(a), Some(b)) => sets::compile(&a, &b), _ => -1 }
}

#[cfg(test)]
mod set_tests {
    use super::sets::*;
    #[test]
    fn murmur_and_lists() {
        // Guava murmur3_128 of "" is 0,0; of "hello" known values checked against Java below
        assert_eq!(murmur3_x64_128(b""), (0, 0));
        assert_eq!(domain_of("0.0.0.0 ads.example.com").as_deref(), Some("ads.example.com"));
        assert_eq!(domain_of("||tracker.net^").as_deref(), Some("tracker.net"));
        assert_eq!(domain_of("||x.com/path"), None);
        assert_eq!(domain_of("*.bad.org").as_deref(), Some("bad.org"));
        let dir = std::env::temp_dir();
        let t = dir.join("l.txt"); let o = dir.join("l.ggds");
        std::fs::write(&t, "# c\n0.0.0.0 ads.example.com\n||tracker.net^\nfoo\n").unwrap();
        assert_eq!(compile(t.to_str().unwrap(), o.to_str().unwrap()), 2);
        let d = Domains::load(o.to_str().unwrap()).unwrap();
        assert_eq!(d.find("x.ads.example.com"), Some("ads.example.com"));
        assert_eq!(d.find("cdn.tracker.net"), Some("tracker.net"));
        assert_eq!(d.find("example.com"), None);
        println!("hello={:?}", murmur3_x64_128(b"hello"));
        println!("long={:?}", murmur3_x64_128(b"903616d0dbe074aa363d2d49c03f7362"));
        println!("fnv={}", fnv(b"ads.example.com") as i64);
    }
}
