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
