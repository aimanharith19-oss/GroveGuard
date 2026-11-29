package org.grove.guard.fw.warp;
import java.net.*; import java.io.*; import java.util.*; import java.util.regex.*;
public class WgTest {
  static String get(String json, String key) { Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json); return m.find() ? m.group(1) : null; }
  public static void main(String[] a) throws Exception {
    byte[] pk = X25519.newPrivate();
    String body = "{\"install_id\":\"\",\"fcm_token\":\"\",\"tos\":\"2026-11-30T00:00:00.000Z\",\"key\":\"" + Base64.getEncoder().encodeToString(X25519.publicOf(pk)) + "\",\"type\":\"Android\",\"model\":\"Groveguard\",\"locale\":\"en_US\"}";
    HttpURLConnection h = (HttpURLConnection) new URL("https://api.cloudflareclient.com/v0a1922/reg").openConnection();
    h.setRequestMethod("POST"); h.setDoOutput(true);
    h.setRequestProperty("User-Agent", "okhttp/3.12.1"); h.setRequestProperty("CF-Client-Version", "a-6.3-1922"); h.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
    h.getOutputStream().write(body.getBytes("UTF-8"));
    int code = h.getResponseCode();
    String r = new String((code >= 400 ? h.getErrorStream() : h.getInputStream()).readAllBytes(), "UTF-8");
    System.out.println("reg " + code + " " + r.replaceAll("\"token\":\"[^\"]*\"", "\"token\":\"…\"").substring(0, Math.min(900, r.length())));
    String peer = get(r, "public_key"), v4 = get(r, "v4"), host = get(r, "host"), cid = get(r, "client_id");
    System.out.println("peer=" + peer + " v4=" + v4 + " host=" + host + " cid=" + cid);
    final Object lock = new Object(); final byte[][] got = new byte[1][];
    for (int pass = 0; pass < 2; pass++) {
      byte[] res = pass == 0 || cid == null ? null : Base64.getDecoder().decode(cid);
      System.out.println("pass " + pass + " reserved=" + (res != null));
      WireGuard wg = new WireGuard(pk, Base64.getDecoder().decode(peer), new InetSocketAddress("162.159.192.1", 2408), res,
          (b, off, len) -> { synchronized (lock) { got[0] = Arrays.copyOfRange(b, off, off + len); lock.notifyAll(); } }, null);
      Thread.sleep(3000);
      System.out.println("handshakeAt=" + wg.handshakeAt + " connected=" + wg.connected());
      byte[] pkt = dnsPacket(v4);
      got[0] = null;
      wg.send(pkt, 0, pkt.length);
      synchronized (lock) { if (got[0] == null) lock.wait(5000); }
      System.out.println("reply " + (got[0] == null ? "NONE" : got[0].length + " bytes from " + (got[0][12] & 255) + "." + (got[0][13] & 255) + "." + (got[0][14] & 255) + "." + (got[0][15] & 255)));
      wg.close();
    }
  }
  static byte[] dnsPacket(String src) throws Exception {
    byte[] q = {0x12,0x34,1,0,0,1,0,0,0,0,0,0, 7,'e','x','a','m','p','l','e',3,'c','o','m',0, 0,1,0,1};
    byte[] p = new byte[28 + q.length];
    p[0] = 0x45; int tl = p.length; p[2] = (byte)(tl >> 8); p[3] = (byte) tl; p[8] = 64; p[9] = 17;
    System.arraycopy(InetAddress.getByName(src).getAddress(), 0, p, 12, 4);
    System.arraycopy(new byte[]{1,1,1,1}, 0, p, 16, 4);
    int s = 0; for (int i = 0; i < 20; i += 2) s += ((p[i] & 255) << 8) | (p[i+1] & 255); while ((s >> 16) != 0) s = (s & 0xFFFF) + (s >> 16); s = ~s & 0xFFFF; p[10] = (byte)(s >> 8); p[11] = (byte) s;
    p[20] = (byte) 0xC3; p[21] = 0x50; p[22] = 0; p[23] = 53; int ul = 8 + q.length; p[24] = (byte)(ul >> 8); p[25] = (byte) ul;
    System.arraycopy(q, 0, p, 28, q.length);
    return p;
  }
}
