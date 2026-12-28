package kr.photoflix.app;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInstaller;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;

/** 화면은 HTML(내장본 또는 GitHub에서 받은 새 버전)이 그리고, 이 클래스는 공유 페이지 읽기, 전체 화면, 파일 선택, 업데이트를 맡는다. */
public class MainActivity extends Activity {
    static final String REPO = "kimjonghee-82/photoflix";
    static final String UPDATE_PATH = "app.html", APK_PATH = "release/photoflix.apk";
    private static final long CHECK_GAP = 30000;
    private long checkedAt;
    private int showing;
    private static MainActivity current;
    private static final int PICK = 1, SAVE = 2;
    private SharedPreferences prefs;
    private ValueCallback<Uri[]> picker;
    private WebView web;
    private FrameLayout root;
    private View full;
    private WebChromeClient.CustomViewCallback fullCallback;
    Cast cast;
    private boolean ready;
    private boolean updated;
    private String shared;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        current = this;
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        web.addJavascriptInterface(new Bridge(), "PhotoflixNative");
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, String url) { return true; }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (!"photoflix.invalid".equals(u.getHost()) || !"/p".equals(u.getPath())) return null;
                return relay(u.getQueryParameter("u"), r.getRequestHeaders().get("Range"));
            }
            @Override public void onPageFinished(WebView v, String url) { ready = true; sendShared(); }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onShowCustomView(View view, CustomViewCallback cb) {
                if (full != null) { cb.onCustomViewHidden(); return; }
                full = view;
                fullCallback = cb;
                root.addView(view, new FrameLayout.LayoutParams(-1, -1));
                web.setVisibility(View.GONE);
                root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR);
            }
            @Override public void onHideCustomView() { leaveFull(); }
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (picker != null) picker.onReceiveValue(null);
                picker = cb;
                try {
                    startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK);
                } catch (android.content.ActivityNotFoundException e) {
                    picker = null;
                    return false;
                }
                return true;
            }
        });
        readShare(getIntent());
        prefs = getSharedPreferences("update", 0);
        cast = new Cast(getApplicationContext(), new Cast.Listener() {
            @Override public void onCast(final JSONObject e) {
                runOnUiThread(new Runnable() { @Override public void run() {
                    if (ready && !isDestroyed()) web.evaluateJavascript("castEvent(" + e + ")", null);
                } });
            }
        });
        loadPage();
    }

    /** 받아 둔 새 버전이 있으면 그것을, 없거나 지난번에 열리지 않았으면 내장본을 연다. */
    private void loadPage() {
        ready = false;
        try {
            String page = text(getAssets().open("index.html"));
            File f = new File(getFilesDir(), "app.html");
            if (f.exists()) {
                String fresh = text(new FileInputStream(f));
                int v = version(fresh);
                if (prefs.getInt("trying", 0) == v) { // 지난번에 이 버전이 끝까지 열리지 못했다
                    prefs.edit().putInt("bad", v).remove("trying").commit();
                    f.delete();
                } else if (v > version(page)) {
                    if (prefs.getInt("good", 0) != v) prefs.edit().putInt("trying", v).commit();
                    page = fresh;
                }
            }
            showing = version(page);
            web.loadDataWithBaseURL("https://photoflix.invalid/", page, "text/html", "utf-8", null);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    static int version(String page) {
        Matcher m = Pattern.compile("<!--photoflix:(\\d{1,8})-->\\s*$").matcher(page);
        return page.startsWith("<!DOCTYPE html>") && m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    /** GitHub의 app.html 이 더 새것이면 저장하고 화면에 알린다. 실패하면 조용히 다음 실행 때 다시 한다. */
    private void checkUpdate(boolean tell) {
        String state = "fail";
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(fresh(UPDATE_PATH)).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            if (c.getResponseCode() == 200) {
                save(text(c.getInputStream()));
                File f = new File(getFilesDir(), "app.html");
                boolean newer = f.exists() && version(text(new FileInputStream(f))) > showing;
                state = newer ? "new" : "same";
                if (newer) runOnUiThread(new Runnable() { @Override public void run() { updated = true; sendShared(); } });
            }
        } catch (Exception ignored) { }
        if (tell) tellPage("updateEvent('" + state + "')");
    }

    /** main 주소는 GitHub 가 몇 분 전 것을 줄 때가 있어, 가장 새 커밋을 물어 그 주소로 받는다. */
    static String fresh(String path) {
        String at = "main";
        try {
            HttpURLConnection c = (HttpURLConnection) new URL("https://github.com/" + REPO + ".git/info/refs?service=git-upload-pack").openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            if (c.getResponseCode() == 200) {
                Matcher m = Pattern.compile("([0-9a-f]{40}) refs/heads/main\\s").matcher(text(c.getInputStream()));
                if (m.find()) at = m.group(1);
            }
        } catch (Exception ignored) { }
        return "https://raw.githubusercontent.com/" + REPO + "/" + at + "/" + path;
    }

    private void startCheck(final boolean tell) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (!tell && checkedAt > 0 && now - checkedAt < CHECK_GAP) return;
        checkedAt = now;
        new Thread(new Runnable() { @Override public void run() { checkUpdate(tell); } }).start();
    }

    boolean save(String page) throws IOException {
        File f = new File(getFilesDir(), "app.html");
        int v = version(page);
        int have = version(text(getAssets().open("index.html")));
        if (f.exists()) have = Math.max(have, version(text(new FileInputStream(f))));
        if (v <= have || v == prefs.getInt("bad", 0)) return false;
        File tmp = new File(getFilesDir(), "app.tmp");
        FileOutputStream out = new FileOutputStream(tmp);
        try { out.write(page.getBytes("UTF-8")); } finally { out.close(); }
        if (!tmp.renameTo(f)) return false;
        return true;
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        if (code == SAVE) { writeBackup(result == RESULT_OK && data != null ? data.getData() : null); return; }
        if (code != PICK || picker == null) return;
        Uri u = result == RESULT_OK && data != null ? data.getData() : null;
        picker.onReceiveValue(u == null ? null : new Uri[] { u });
        picker = null;
    }

    /** 고른 자리에 백업을 쓰고 화면에 결과를 알린다. 내용은 캐시 파일에 두어 고르는 동안 앱이 정리돼도 남는다. */
    private void writeBackup(final Uri to) {
        new Thread(new Runnable() { @Override public void run() {
            File f = new File(getCacheDir(), "backup.json");
            String state = "no";
            if (to != null) try {
                java.io.OutputStream out = getContentResolver().openOutputStream(to, "wt");
                InputStream in = new FileInputStream(f);
                try {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                } finally { in.close(); out.close(); }
                state = "ok";
            } catch (Exception e) { state = "fail"; }
            f.delete();
            tellSaved(state);
        } }).start();
    }

    private void tellSaved(String state) { tellPage("savedEvent('" + state + "')"); }

    private void tellPage(final String js) {
        runOnUiThread(new Runnable() { @Override public void run() {
            if (ready && !isDestroyed()) web.evaluateJavascript(js, null);
        } });
    }

    private void leaveFull() {
        if (full == null) return;
        root.removeView(full);
        full = null;
        web.setVisibility(View.VISIBLE);
        root.setSystemUiVisibility(0);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        fullCallback.onCustomViewHidden();
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); readShare(i); sendShared(); }

    private void readShare(Intent i) {
        if (i != null && Intent.ACTION_SEND.equals(i.getAction())) shared = i.getStringExtra(Intent.EXTRA_TEXT);
    }

    private void sendShared() {
        if (ready && updated) web.evaluateJavascript("updateReady()", null);
        if (!ready || shared == null) return;
        web.evaluateJavascript("fromShare(" + JSONObject.quote(shared) + ")", null);
        shared = null;
    }

    @Override public void onBackPressed() {
        if (full != null) { leaveFull(); return; }
        web.evaluateJavascript("goBack()", new ValueCallback<String>() {
            @Override public void onReceiveValue(String handled) { if (!"true".equals(handled)) finish(); }
        });
    }

    @Override protected void onPause() { super.onPause(); if (!cast.connected()) web.onPause(); cast.stopScan(); }
    @Override protected void onResume() { super.onResume(); web.onResume(); startCheck(false); }
    @Override protected void onDestroy() { if (current == this) current = null; cast.stopScan(); cast.close(); root.removeView(web); web.destroy(); super.onDestroy(); }

    static void installEvent(final String message) {
        final MainActivity a = current;
        if (a != null) a.runOnUiThread(new Runnable() { @Override public void run() {
            if (a.ready) a.web.evaluateJavascript("installEvent(" + JSONObject.quote(message) + ")", null);
        } });
    }

    /** GitHub의 새 APK를 받아 시스템 설치 창을 띄운다. 서명이 다르면 안드로이드가 설치를 거부한다. */
    private void installApp() {
        PackageInstaller.Session session = null;
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(fresh(APK_PATH)).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(20000);
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            PackageInstaller pi = getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            p.setAppPackageName(getPackageName());
            int id = pi.createSession(p);
            session = pi.openSession(id);
            InputStream in = c.getInputStream();
            java.io.OutputStream out = session.openWrite("app", 0, -1);
            try {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                session.fsync(out);
            } finally {
                in.close();
                out.close();
            }
            int mutable = android.os.Build.VERSION.SDK_INT >= 31 ? 0x02000000 : 0; // 시스템이 결과를 채워 넣어야 한다
            session.commit(PendingIntent.getBroadcast(this, id, new Intent(this, InstallReceiver.class),
                PendingIntent.FLAG_UPDATE_CURRENT | mutable).getIntentSender());
        } catch (Exception e) {
            if (session != null) session.abandon();
            installEvent("새 앱을 받지 못했어요. 인터넷을 확인해 주세요.");
        } finally {
            if (session != null) session.close();
        }
    }

    static boolean video(URL u) {
        String h = u.getHost();
        return "https".equals(u.getProtocol()) && (h.endsWith(".googlevideo.com") || h.equals("lh3.googleusercontent.com")
            || h.equals("video-downloads.googleusercontent.com") || h.equals("api.themoviedb.org") || h.equals("image.tmdb.org"));
    }

    /** 구글 영상 서버와 영화 정보(TMDB) 서버의 응답을 화면에 그대로 넘겨준다. 다른 서버 주소는 거부한다. */
    static WebResourceResponse relay(String link, String range) {
        int code = 502;
        try {
            URL u = new URL(link);
            for (int hop = 0; hop < 8; hop++) {
                if (!video(u)) { code = 403; break; }
                HttpURLConnection c = (HttpURLConnection) u.openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(10000);
                c.setReadTimeout(20000);
                c.setRequestProperty("Accept-Encoding", "identity");
                if (range != null) c.setRequestProperty("Range", range);
                code = c.getResponseCode();
                String next = c.getHeaderField("Location");
                if (code >= 300 && code < 400) {
                    try { text(c.getInputStream()); } catch (IOException ignored) { } // 다 읽어야 연결을 다시 쓸 수 있다
                    if (next == null) { code = 502; break; }
                    u = new URL(u, next);
                    continue;
                }
                if (code >= 400) { c.disconnect(); break; }
                Map<String, String> h = new HashMap<String, String>();
                for (String k : new String[] { "Content-Length", "Content-Range", "Accept-Ranges" })
                    if (c.getHeaderField(k) != null) h.put(k, c.getHeaderField(k));
                String name = fileName(c.getHeaderField("Content-Disposition"));
                if (name != null) h.put("X-File-Name", name);
                h.put("Cache-Control", "no-store");
                String type = c.getContentType();
                type = type == null ? "application/octet-stream" : type.split(";")[0].trim();
                return new WebResourceResponse(type, null, code, "OK", h, c.getInputStream());
            }
        } catch (Exception e) {
            code = 502;
        }
        if (code < 400) code = 502;
        return new WebResourceResponse("text/plain", "utf-8", code, "Error", new HashMap<String, String>(),
            new java.io.ByteArrayInputStream(new byte[0]));
    }

    /** Content-Disposition 의 파일 이름을 %인코딩으로. 머리말에는 한글을 그대로 실을 수 없다. 없으면 null */
    static String fileName(String d) {
        if (d == null) return null;
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("filename\\*=(?:UTF-8|utf-8)''([^;]+)").matcher(d);
            if (m.find()) return m.group(1).trim();
            m = java.util.regex.Pattern.compile("filename=\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(d);
            if (!m.find()) return null;
            String s = m.group(1).replaceAll("\\\\(.)", "$1");
            boolean raw = false; // UTF-8 바이트가 한 글자씩 풀려 온 경우 되돌린다
            for (int i = 0; i < s.length(); i++) { if (s.charAt(i) > 255) { raw = false; break; } if (s.charAt(i) > 127) raw = true; }
            if (raw) s = new String(s.getBytes("ISO-8859-1"), "UTF-8");
            return java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException e) {
            return null;
        }
    }

    static boolean allowed(URL u) {
        return "https".equals(u.getProtocol())
            && ("photos.app.goo.gl".equals(u.getHost()) || "photos.google.com".equals(u.getHost()));
    }

    static String text(InputStream in) throws java.io.IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } finally {
            in.close();
        }
    }

    class Bridge {
        /** "상태코드\n본문" 을 돌려준다. 구글포토 주소만 열 수 있다. */
        @JavascriptInterface public String fetch(String link) {
            try {
                URL u = new URL(link);
                for (int hop = 0; hop < 6; hop++) {
                    if (!allowed(u)) return "403\n";
                    HttpURLConnection c = (HttpURLConnection) u.openConnection();
                    c.setInstanceFollowRedirects(false);
                    c.setConnectTimeout(10000);
                    c.setReadTimeout(15000);
                    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36");
                    int code = c.getResponseCode();
                    String next = c.getHeaderField("Location");
                    if (code >= 300 && code < 400 && next != null) { u = new URL(u, next); c.disconnect(); continue; }
                    return code + "\n" + (code == 200 ? text(c.getInputStream()) : "");
                }
                return "508\n";
            } catch (Exception e) {
                return "0\n";
            }
        }

        /** 처음 설치했을 때 넣어 둘 영상 목록 */
        @JavascriptInterface public String seed() {
            try { return text(getAssets().open("seed.json")); } catch (IOException e) { return "[]"; }
        }

        @JavascriptInterface public void castScan() { cast.scan(); }
        @JavascriptInterface public void castStopScan() { cast.stopScan(); }
        @JavascriptInterface public void castConnect(String id) { cast.connect(id); }
        @JavascriptInterface public void castSend(String ns, String to, String json) { cast.send(ns, to, json); }
        @JavascriptInterface public void castClose() { cast.close(); }

        @JavascriptInterface public int appVersion() {
            try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode; } catch (Exception e) { return 0; }
        }

        @JavascriptInterface public void installApp() {
            new Thread(new Runnable() { @Override public void run() { MainActivity.this.installApp(); } }).start();
        }

        /** 새 화면이 있는지 지금 확인하고 updateEvent 로 알린다. */
        @JavascriptInterface public void checkNow() {
            runOnUiThread(new Runnable() { @Override public void run() { startCheck(true); } });
        }

        /** 저장할 곳을 고르는 창을 띄우고 text 를 파일로 저장한다. 끝나면 savedEvent 를 부른다. */
        @JavascriptInterface public void saveFile(final String name, String text) {
            try {
                FileOutputStream out = new FileOutputStream(new File(getCacheDir(), "backup.json"));
                try { out.write(text.getBytes("UTF-8")); } finally { out.close(); }
            } catch (IOException e) { tellSaved("fail"); return; }
            runOnUiThread(new Runnable() { @Override public void run() {
                try {
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/json").putExtra(Intent.EXTRA_TITLE, name), SAVE);
                } catch (android.content.ActivityNotFoundException e) { tellSaved("fail"); }
            } });
        }

        /** 이 앱이 /p?u= 중계를 지원한다는 표시 */
        @JavascriptInterface public boolean canProxy() { return true; }

        /** 화면이 끝까지 잘 열렸다고 알린다. */
        @JavascriptInterface public void ok() {
            int v = prefs.getInt("trying", 0);
            if (v > 0) prefs.edit().putInt("good", v).remove("trying").commit();
        }

        /** 받아 둔 새 버전으로 화면을 다시 연다. */
        @JavascriptInterface public void apply() {
            runOnUiThread(new Runnable() { @Override public void run() { updated = false; cast.close(); loadPage(); } });
        }
    }
}
