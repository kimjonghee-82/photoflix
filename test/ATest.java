package kr.photoflix.app;
import static org.junit.Assert.*;import org.junit.*;import org.junit.runner.*;import org.robolectric.*;import org.robolectric.annotation.Config;
@RunWith(RobolectricTestRunner.class) @Config(sdk=34)
public class ATest{
 @Test public void bridge(){MainActivity.Bridge b=Robolectric.buildActivity(MainActivity.class).setup().get().new Bridge();String r=b.fetch("https://photos.app.goo.gl/SHARE_LINK");assertTrue(r.substring(0,20),r.startsWith("200\n"));assertTrue(r.contains("\"76647426\":[261423"));assertEquals("403\n",b.fetch("https://example.com/"));}
 @Test public void life(){
  android.content.Intent i=new android.content.Intent(android.content.Intent.ACTION_SEND).putExtra(android.content.Intent.EXTRA_TEXT,"https://photos.app.goo.gl/x");
  org.robolectric.android.controller.ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class,i).setup();
  MainActivity a=c.get();android.view.ViewGroup root=(android.view.ViewGroup)((android.view.ViewGroup)a.findViewById(android.R.id.content)).getChildAt(0);
  android.webkit.WebView w=(android.webkit.WebView)root.getChildAt(0);org.robolectric.shadows.ShadowWebView s=Shadows.shadowOf(w);
  assertTrue(s.getLastLoadDataWithBaseURL().data.contains("PhotoflixNative"));
  s.getWebViewClient().onPageFinished(w,"x");assertTrue(s.getLastEvaluatedJavascript(),s.getLastEvaluatedJavascript().startsWith("fromShare("));
  boolean[] hid={false};s.getWebChromeClient().onShowCustomView(new android.view.View(a),()->hid[0]=true);assertEquals(2,root.getChildCount());
  a.onBackPressed();assertEquals(1,root.getChildCount());assertTrue(hid[0]);
  a.onBackPressed();assertEquals("goBack()",s.getLastEvaluatedJavascript());s.getLastEvaluatedJavascriptCallback().onReceiveValue("true");assertFalse(a.isFinishing());
  a.onBackPressed();s.getLastEvaluatedJavascriptCallback().onReceiveValue("false");assertTrue(a.isFinishing());
  c.pause().stop().destroy();}
 static String shown(MainActivity a){android.view.ViewGroup r=(android.view.ViewGroup)((android.view.ViewGroup)a.findViewById(android.R.id.content)).getChildAt(0);return Shadows.shadowOf((android.webkit.WebView)r.getChildAt(0)).getLastLoadDataWithBaseURL().data;}
 static MainActivity start(){return Robolectric.buildActivity(MainActivity.class).setup().get();}
 @Test public void update()throws Exception{
  MainActivity a=start();assertEquals(31,MainActivity.version(shown(a)));assertEquals("[]",a.new Bridge().seed().trim());
  assertFalse(a.save("<html>404"));assertFalse(a.save("<!DOCTYPE html>old<!--photoflix:3-->"));assertFalse(a.save("<!DOCTYPE html>cut off"));
  assertTrue(a.save("<!DOCTYPE html>new<!--photoflix:32-->\n"));
  a.new Bridge().apply();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();assertTrue(shown(a).contains("new"));a.new Bridge().ok();
  assertTrue(shown(start()).contains("new"));
  a=start();assertTrue(a.save("<!DOCTYPE html>broken<!--photoflix:33-->"));
  assertTrue(shown(start()).contains("broken"));/* ok() 없음 */ a=start();assertEquals(31,MainActivity.version(shown(a)));assertFalse(a.save("<!DOCTYPE html>broken<!--photoflix:33-->"));assertTrue(a.save("<!DOCTYPE html>fixed<!--photoflix:34-->"));
 }
 @Test public void relay()throws Exception{
  String page=start().new Bridge().fetch("https://photos.app.goo.gl/SHARE_LINK");java.util.regex.Matcher m=java.util.regex.Pattern.compile("https://lh3\\.googleusercontent\\.com/pw/[\\w-]+").matcher(page);assertTrue(m.find());
  android.webkit.WebResourceResponse r=MainActivity.relay(m.group()+"=mm,hls",null);assertEquals(200,r.getStatusCode());assertEquals("application/vnd.apple.mpegurl",r.getMimeType());assertTrue(MainActivity.text(r.getData()).startsWith("#EXTM3U"));
  r=MainActivity.relay(m.group()+"=w16",null);String fn=r.getResponseHeaders().get("X-File-Name");System.err.println("file name "+fn);assertTrue(fn.endsWith(".jpg"));r.getData().close();
  assertEquals("%ED%95%9C%EA%B8%80%20a.mp4",MainActivity.fileName("attachment; filename*=UTF-8''%ED%95%9C%EA%B8%80%20a.mp4"));assertEquals("%ED%95%9C%EA%B8%80%20a.mp4",MainActivity.fileName("inline;filename=\"한글 a.mp4\""));assertEquals("%ED%95%9C%EA%B8%80%20a.mp4",MainActivity.fileName("inline;filename=\""+new String("한글 a.mp4".getBytes("UTF-8"),"ISO-8859-1")+"\""));assertNull(MainActivity.fileName(null));assertNull(MainActivity.fileName("inline"));
  r=MainActivity.relay(m.group()+"=m37","bytes=100-199");assertEquals(206,r.getStatusCode());assertTrue(r.getResponseHeaders().get("Content-Range").startsWith("bytes 100-199/"));r.getData().close();
  assertEquals(403,MainActivity.relay("https://example.com/",null).getStatusCode());assertEquals(403,MainActivity.relay("https://evilgooglevideo.com/",null).getStatusCode());assertEquals(502,MainActivity.relay(null,null).getStatusCode());assertEquals(404,MainActivity.relay(m.group()+"=m59",null).getStatusCode());
 }
 static String js(MainActivity a)throws Exception{for(int k=0;k<50;k++){Thread.sleep(20);Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();String x=wv(a).getLastEvaluatedJavascript();if(x!=null&&x.startsWith("savedEvent"))return x;}return null;}
 static org.robolectric.shadows.ShadowWebView wv(MainActivity a){return Shadows.shadowOf((android.webkit.WebView)((android.view.ViewGroup)((android.view.ViewGroup)a.findViewById(android.R.id.content)).getChildAt(0)).getChildAt(0));}
 @Test public void fresh()throws Exception{
  String u=MainActivity.fresh("app.html");System.err.println(u);assertTrue(u.matches("https://raw\\.githubusercontent\\.com/kimjonghee-82/photoflix/[0-9a-f]{40}/app\\.html"));
  assertEquals(401,MainActivity.relay("https://api.themoviedb.org/3/configuration?api_key=wrong",null).getStatusCode());
  MainActivity a=start();wv(a).getWebViewClient().onPageFinished(null,"x");a.new Bridge().checkNow();String x=null;for(int k=0;k<300;k++){Thread.sleep(50);Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();x=wv(a).getLastEvaluatedJavascript();if(x!=null&&x.startsWith("updateEvent"))break;}assertEquals("updateEvent('same')",x);
  assertTrue(MainActivity.video(new java.net.URL("https://api.themoviedb.org/3/x"))&&MainActivity.video(new java.net.URL("https://image.tmdb.org/t/p/w500/a.jpg"))&&!MainActivity.video(new java.net.URL("https://themoviedb.org/"))&&!MainActivity.video(new java.net.URL("http://image.tmdb.org/")));
  a.save("<!DOCTYPE html>new<!--photoflix:99-->");a.new Bridge().checkNow();for(int k=0;k<300;k++){Thread.sleep(50);Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();x=wv(a).getLastEvaluatedJavascript();if(x.equals("updateEvent('new')"))break;}assertEquals("updateEvent('new')",x);
 }
 @Test public void backup()throws Exception{
  String body="{\"한글\":\""+new String(new char[300000]).replace("\0","가")+"\"}";
  for(int mode=0;mode<3;mode++){MainActivity a=start();wv(a).getWebViewClient().onPageFinished(null,"x");a.new Bridge().saveFile("포토플릭스-백업.json",body);Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
   android.content.Intent i=Shadows.shadowOf(a).getNextStartedActivityForResult().intent;assertEquals("android.intent.action.CREATE_DOCUMENT",i.getAction());assertEquals("포토플릭스-백업.json",i.getStringExtra(android.content.Intent.EXTRA_TITLE));
   android.net.Uri u=android.net.Uri.parse("content://t/"+mode);java.io.ByteArrayOutputStream o=new java.io.ByteArrayOutputStream();if(mode==0)Shadows.shadowOf(a.getContentResolver()).registerOutputStream(u,o);if(mode==2)Shadows.shadowOf(a.getContentResolver()).registerOutputStreamSupplier(u,()->{throw new RuntimeException("full");});
   a.onActivityResult(2,mode==1?0:-1,mode==1?null:new android.content.Intent().setData(u));
   assertEquals("savedEvent('"+new String[]{"ok","no","fail"}[mode]+"')",js(a));if(mode==0)assertEquals(body,o.toString("UTF-8"));assertFalse(new java.io.File(a.getCacheDir(),"backup.json").exists());}
 }
 @Test public void install()throws Exception{
  MainActivity a=start();assertEquals(9,a.new Bridge().appVersion());
  android.content.Intent ask=new android.content.Intent("ask");android.content.Intent i=new android.content.Intent().putExtra(android.content.pm.PackageInstaller.EXTRA_STATUS,-1).putExtra(android.content.Intent.EXTRA_INTENT,ask);
  new InstallReceiver().onReceive(a,i);assertEquals("ask",Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedActivity().getAction());
  boolean live=Boolean.getBoolean("live");if(!live)return;
  a.new Bridge().installApp();android.content.pm.PackageInstaller pi=a.getPackageManager().getPackageInstaller();
  for(int k=0;k<80&&pi.getMySessions().isEmpty();k++)Thread.sleep(100);assertEquals(1,pi.getMySessions().size());assertEquals("kr.photoflix.app",pi.getMySessions().get(0).getAppPackageName());
 }
}
