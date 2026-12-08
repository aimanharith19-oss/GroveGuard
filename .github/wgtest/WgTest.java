package org.grove.guard.fw.warp;
import java.net.*; import java.util.*; import java.util.regex.*;
public class WgTest {
  static String get(String json, String key) { Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json); return m.find() ? m.group(1) : null; }
  public static void main(String[] a) throws Exception {
    System.out.println("native=" + Native.ok());
    byte[] pk = X25519.newPrivate();
    String body = "{\"install_id\":\"\",\"fcm_token\":\"\",\"tos\":\"2026-12-08T00:00:00.000Z\",\"key\":\"" + Base64.getEncoder().encodeToString(X25519.publicOf(pk)) + "\",\"type\":\"Android\",\"model\":\"Groveguard\",\"locale\":\"en_US\"}";
    HttpURLConnection h = (HttpURLConnection) new URL("https://api.cloudflareclient.com/v0a1922/reg").openConnection();
    h.setRequestMethod("POST"); h.setDoOutput(true);
    h.setRequestProperty("User-Agent", "okhttp/3.12.1"); h.setRequestProperty("CF-Client-Version", "a-6.3-1922"); h.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
    h.getOutputStream().write(body.getBytes("UTF-8"));
    String r = new String(h.getInputStream().readAllBytes(), "UTF-8");
    String peer = get(r, "public_key");
    for (int pass = 0; pass < 2; pass++) {
      WireGuard.useJava = pass == 1;
      if (pass == 1) Thread.sleep(10000);
      final byte[][] got = new byte[1][]; final Object lock = new Object();
      List<InetSocketAddress> eps = new ArrayList<>(); eps.add(new InetSocketAddress("162.159.192.1", 2408)); eps.add(new InetSocketAddress("162.159.192.1", 500));
      WireGuard wg = new WireGuard(pk, Base64.getDecoder().decode(peer), eps, null,
          (b, off, len) -> { synchronized (lock) { got[0] = Arrays.copyOfRange(b, off, off + len); lock.notifyAll(); } }, null);
      byte[] pkt = dns();
      if (pass == 1) wg.send(pkt, 0, pkt.length); // traffic before the handshake (like a phone right after start)
      for (int i = 0; i < 12 && !wg.connected(); i++) Thread.sleep(1000);
      System.out.println("pass " + pass + " engine=" + wg.engine() + " connected=" + wg.connected() + " status=" + wg.status + " hs=" + wg.dHs + " rx1/2/3/4=" + wg.dRx1 + "/" + wg.dRx2 + "/" + wg.dRx3 + "/" + wg.dRx4 + " err=" + wg.dErr);
      got[0] = null; wg.send(pkt, 0, pkt.length);
      synchronized (lock) { if (got[0] == null) lock.wait(5000); }
      System.out.println("  dns reply: " + (got[0] == null ? "NONE" : got[0].length + " bytes"));
      wg.networkChanged(null); // like switching Wi-Fi -> mobile
      got[0] = null;
      for (int i = 0; i < 15 && got[0] == null; i++) { wg.send(pkt, 0, pkt.length); synchronized (lock) { if (got[0] == null) lock.wait(3000); } }
      System.out.println("  after network change: " + (got[0] == null ? "NONE" : got[0].length + " bytes") + " status=" + wg.status);
      wg.close();
    }
    System.exit(0);
  }
  static byte[] dns() throws Exception {
    byte[] q = {0x12,0x34,1,0,0,1,0,0,0,0,0,0, 7,'e','x','a','m','p','l','e',3,'c','o','m',0, 0,1,0,1};
    byte[] p = new byte[28 + q.length];
    p[0] = 0x45; p[2] = (byte)(p.length >> 8); p[3] = (byte) p.length; p[8] = 64; p[9] = 17;
    System.arraycopy(new byte[]{(byte)172,16,0,2}, 0, p, 12, 4); System.arraycopy(new byte[]{1,1,1,1}, 0, p, 16, 4);
    int s = 0; for (int i = 0; i < 20; i += 2) s += ((p[i] & 255) << 8) | (p[i+1] & 255); while ((s >> 16) != 0) s = (s & 0xFFFF) + (s >> 16); s = ~s & 0xFFFF; p[10] = (byte)(s >> 8); p[11] = (byte) s;
    p[20] = (byte) 0xC3; p[21] = 0x50; p[23] = 53; int ul = 8 + q.length; p[24] = (byte)(ul >> 8); p[25] = (byte) ul;
    System.arraycopy(q, 0, p, 28, q.length); return p;
  }
}
