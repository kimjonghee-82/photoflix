package kr.photoflix.app;
import static org.junit.Assert.*;import org.junit.*;import org.junit.runner.*;import org.robolectric.*;import org.robolectric.annotation.Config;import org.json.*;import java.io.*;import java.util.concurrent.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=34)
public class CastTest{
 @Test public void codec()throws Exception{String big=new String(new char[5000]).replace("\0","가");String[] m=Cast.decode(Cast.encode("s","d","n",big));assertEquals("s",m[2]);assertEquals("d",m[3]);assertEquals("n",m[4]);assertEquals(big,m[6]);
  byte[] hello=Cast.encode("sender-0","receiver-0","urn:x","{}");assertEquals(8,hello[0]);assertEquals(0x12,hello[2]);
  try{Cast.decode(new byte[]{0x12,127,1});fail();}catch(IOException e){}}
 @Test public void talk()throws Exception{
  int port=18009;Process tv=new ProcessBuilder("python3","fake_tv.py",""+port,"cert.pem","key.pem").redirectError(ProcessBuilder.Redirect.INHERIT).start();
  assertEquals("up",new BufferedReader(new InputStreamReader(tv.getInputStream())).readLine());
  BlockingQueue<String> ev=new LinkedBlockingQueue<>();Cast cast=new Cast(RuntimeEnvironment.getApplication(),e->ev.add(e.optString("k")+e.optString("data")+e.optString("name")));
  cast.connect("127.0.0.1|"+port);assertNull(ev.poll(300,TimeUnit.MILLISECONDS)); // 찾지 않은 기기는 거부
  android.net.nsd.NsdServiceInfo n=new android.net.nsd.NsdServiceInfo();n.setServiceName("Chromecast-1");n.setHost(java.net.InetAddress.getByName("127.0.0.1"));n.setPort(port);n.setAttribute("fn","거실 TV");n.setAttribute("ca","4101");cast.found(n);assertEquals("found거실 TV",ev.poll(1,TimeUnit.SECONDS));
  n.setAttribute("ca","4100");cast.found(n);assertNull(ev.poll(100,TimeUnit.MILLISECONDS));
  cast.connect("127.0.0.1|"+port);assertEquals("open",ev.poll(5,TimeUnit.SECONDS));assertTrue(cast.connected());
  cast.send("urn:x-cast:com.google.cast.receiver","receiver-0","{\"type\":\"LAUNCH\"}");assertTrue(ev.poll(5,TimeUnit.SECONDS).contains("거실 ok"));
  assertEquals("closed",ev.poll(5,TimeUnit.SECONDS));assertFalse(cast.connected());cast.scan();assertEquals("scanfail",ev.poll(1,TimeUnit.SECONDS));cast.stopScan();}
}
