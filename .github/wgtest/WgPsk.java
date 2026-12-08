package org.grove.guard.fw.warp;
import java.net.*; import java.util.*;
public class WgPsk {
  public static void main(String[] a) throws Exception {
    byte[] priv = Base64.getDecoder().decode(a[0]), peer = Base64.getDecoder().decode(a[1]), psk = Base64.getDecoder().decode(a[2]);
    final byte[][] got = new byte[1][]; final Object lock = new Object();
    WireGuard wg = new WireGuard(priv, peer, Collections.singletonList(new InetSocketAddress("127.0.0.1", 51820)), psk, 25,
        (b, off, len) -> { synchronized (lock) { got[0] = Arrays.copyOfRange(b, off, off + len); lock.notifyAll(); } }, null);
    for (int i = 0; i < 10 && !wg.connected(); i++) Thread.sleep(500);
    System.out.println("PSK engine=" + wg.engine() + " connected=" + wg.connected() + " status=" + wg.status);
    // ICMP echo 10.9.0.2 -> 10.9.0.1
    byte[] p = new byte[28]; p[0]=0x45; p[3]=28; p[8]=64; p[9]=1;
    p[12]=10;p[13]=9;p[14]=0;p[15]=2; p[16]=10;p[17]=9;p[18]=0;p[19]=1;
    int s=0; for(int i=0;i<20;i+=2) s+=((p[i]&255)<<8)|(p[i+1]&255); while((s>>16)!=0) s=(s&0xFFFF)+(s>>16); s=~s&0xFFFF; p[10]=(byte)(s>>8); p[11]=(byte)s;
    p[20]=8; p[24]=0x12; p[25]=0x34; p[27]=1;
    s=0; for(int i=20;i<28;i+=2) s+=((p[i]&255)<<8)|(p[i+1]&255); while((s>>16)!=0) s=(s&0xFFFF)+(s>>16); s=~s&0xFFFF; p[22]=(byte)(s>>8); p[23]=(byte)s;
    wg.send(p, 0, p.length);
    synchronized (lock) { if (got[0] == null) lock.wait(4000); }
    System.out.println("PSK ping reply: " + (got[0] == null ? "NONE" : (got[0][20] == 0 ? "echo reply OK" : "type " + got[0][20])));
    System.exit(0);
  }
}
