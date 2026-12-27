package kr.photoflix.app;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.security.cert.X509Certificate;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * 크롬캐스트 통신로. 기기 찾기(mDNS)와 메시지 주고받기만 하고,
 * 무엇을 재생할지는 화면(HTML)이 정하므로 그쪽은 자동 업데이트로 고칠 수 있다.
 */
class Cast {
    interface Listener { void onCast(JSONObject event); }

    private static final String BEAT = "urn:x-cast:com.google.cast.tp.heartbeat";
    private static final int MAX = 1 << 20;
    private final Listener listener;
    private final NsdManager nsd;
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private final Set<String> known = new HashSet<String>();
    private final ArrayDeque<NsdServiceInfo> waiting = new ArrayDeque<NsdServiceInfo>();
    private boolean resolving;
    private NsdManager.DiscoveryListener finder;
    private volatile SSLSocket socket;

    Cast(Context c, Listener l) {
        listener = l;
        nsd = (NsdManager) c.getSystemService(Context.NSD_SERVICE);
    }

    // ---- 기기 찾기 ----
    synchronized void scan() {
        stopScan();
        finder = new NsdManager.DiscoveryListener() {
            @Override public void onServiceFound(NsdServiceInfo s) { synchronized (Cast.this) { waiting.add(s); } resolveNext(); }
            @Override public void onServiceLost(NsdServiceInfo s) { }
            @Override public void onDiscoveryStarted(String t) { }
            @Override public void onDiscoveryStopped(String t) { }
            @Override public void onStartDiscoveryFailed(String t, int e) { emit("scanfail", null, null); }
            @Override public void onStopDiscoveryFailed(String t, int e) { }
        };
        try {
            nsd.discoverServices("_googlecast._tcp", NsdManager.PROTOCOL_DNS_SD, finder);
        } catch (RuntimeException e) { // 기기 찾기를 지원하지 않거나 막아 둔 휴대폰
            finder = null;
            emit("scanfail", null, null);
        }
    }

    synchronized void stopScan() {
        if (finder == null) return;
        try { nsd.stopServiceDiscovery(finder); } catch (IllegalArgumentException ignored) { }
        finder = null;
        waiting.clear();
    }

    /** 안드로이드는 주소 확인을 한 번에 하나만 받아 주므로 줄을 세운다. */
    private synchronized void resolveNext() {
        if (resolving || waiting.isEmpty()) return;
        resolving = true;
        nsd.resolveService(waiting.poll(), new NsdManager.ResolveListener() {
            @Override public void onResolveFailed(NsdServiceInfo s, int e) { done(); }
            @Override public void onServiceResolved(NsdServiceInfo s) { found(s); done(); }
            private void done() { synchronized (Cast.this) { resolving = false; } resolveNext(); }
        });
    }

    void found(NsdServiceInfo s) {
        if (s.getHost() == null) return;
        Map<String, byte[]> a = s.getAttributes();
        String name = attr(a, "fn"), ability = attr(a, "ca");
        try {
            if (ability != null && (Integer.parseInt(ability) & 1) == 0) return; // 화면이 없는 스피커
        } catch (NumberFormatException ignored) { }
        String id = s.getHost().getHostAddress() + "|" + s.getPort();
        synchronized (known) { known.add(id); }
        emit("found", id, name == null ? s.getServiceName() : name);
    }

    private static String attr(Map<String, byte[]> a, String key) {
        byte[] b = a == null ? null : a.get(key);
        return b == null ? null : new String(b, java.nio.charset.Charset.forName("UTF-8"));
    }

    // ---- 연결 ----
    /** scan 으로 찾은 기기에만 연결한다. */
    void connect(final String id) {
        synchronized (known) { if (!known.contains(id)) return; }
        close();
        new Thread(new Runnable() { @Override public void run() { read(id); } }).start();
    }

    boolean connected() { return socket != null; }

    private void read(String id) {
        SSLSocket s = null;
        try {
            int bar = id.lastIndexOf('|');
            // 크롬캐스트는 기기마다 자체 서명 인증서를 쓴다. 집 안 기기와의 이 연결에만 검사를 생략한다.
            SSLContext ssl = SSLContext.getInstance("TLS");
            ssl.init(null, new TrustManager[] { new X509TrustManager() {
                @Override public void checkClientTrusted(X509Certificate[] c, String t) { }
                @Override public void checkServerTrusted(X509Certificate[] c, String t) { }
                @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            } }, null);
            s = (SSLSocket) ssl.getSocketFactory().createSocket();
            s.connect(new InetSocketAddress(id.substring(0, bar), Integer.parseInt(id.substring(bar + 1))), 7000);
            s.setSoTimeout(15000);
            s.startHandshake();
            socket = s;
            emit("open", id, null);
            DataInputStream in = new DataInputStream(s.getInputStream());
            boolean quiet = false;
            while (socket == s) {
                int n;
                try {
                    s.setSoTimeout(6000);
                    n = in.readInt();
                } catch (java.net.SocketTimeoutException e) {
                    if (quiet) throw e;
                    quiet = true; // 조용하면 한 번 불러 보고, 그래도 답이 없으면 끊긴 것
                    send(BEAT, "receiver-0", "{\"type\":\"PING\"}");
                    continue;
                }
                quiet = false;
                if (n < 0 || n > MAX) throw new IOException("size");
                byte[] b = new byte[n];
                s.setSoTimeout(15000);
                in.readFully(b);
                String[] m = decode(b);
                if (BEAT.equals(m[4])) {
                    if (m[6] != null && m[6].contains("PING")) send(BEAT, m[2], "{\"type\":\"PONG\"}");
                } else if (m[6] != null) {
                    JSONObject e = new JSONObject();
                    e.put("k", "msg").put("src", m[2]).put("ns", m[4]).put("data", new JSONObject(m[6]));
                    if (socket == s) listener.onCast(e);
                }
            }
        } catch (Exception e) {
            if (socket == s || socket == null) { socket = null; emit("closed", id, null); }
        } finally {
            if (s != null) try { s.close(); } catch (IOException ignored) { }
        }
    }

    void send(final String ns, final String to, final String json) {
        final SSLSocket s = socket;
        if (s == null) return;
        writer.execute(new Runnable() { @Override public void run() {
            try {
                byte[] b = encode("sender-0", to, ns, json);
                OutputStream out = s.getOutputStream();
                out.write(new byte[] { (byte) (b.length >> 24), (byte) (b.length >> 16), (byte) (b.length >> 8), (byte) b.length });
                out.write(b);
                out.flush();
            } catch (IOException e) {
                try { s.close(); } catch (IOException ignored) { }
            }
        } });
    }

    /** 이미 보낸 메시지가 나간 뒤에 닫는다. */
    void close() {
        final SSLSocket s = socket;
        socket = null;
        if (s != null) writer.execute(new Runnable() { @Override public void run() {
            try { s.close(); } catch (IOException ignored) { }
        } });
    }

    private void emit(String kind, String id, String name) {
        try {
            listener.onCast(new JSONObject().put("k", kind).put("id", id).put("name", name));
        } catch (JSONException ignored) { }
    }

    // ---- CastMessage (protobuf) : 1 버전, 2 보낸이, 3 받는이, 4 네임스페이스, 5 형식, 6 내용 ----
    static byte[] encode(String from, String to, String ns, String json) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(8); o.write(0);
        str(o, 2, from); str(o, 3, to); str(o, 4, ns);
        o.write(40); o.write(0);
        str(o, 6, json);
        return o.toByteArray();
    }

    private static void str(ByteArrayOutputStream o, int field, String s) throws IOException {
        byte[] b = s.getBytes("UTF-8");
        o.write(field << 3 | 2);
        int n = b.length;
        while (n > 127) { o.write(n & 127 | 128); n >>>= 7; }
        o.write(n);
        o.write(b);
    }

    static String[] decode(byte[] b) throws IOException {
        String[] m = new String[8];
        int[] at = { 0 };
        while (at[0] < b.length) {
            int tag = varint(b, at), field = tag >>> 3, type = tag & 7;
            if (type == 0) { varint(b, at); continue; }
            if (type != 2) throw new IOException("type");
            int n = varint(b, at);
            if (n < 0 || n > b.length - at[0]) throw new IOException("length");
            if (field < 7) m[field] = new String(b, at[0], n, "UTF-8");
            at[0] += n;
        }
        return m;
    }

    private static int varint(byte[] b, int[] at) throws IOException {
        int v = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            if (at[0] >= b.length) throw new IOException("end");
            int x = b[at[0]++];
            if (shift < 32) v |= (x & 127) << shift;
            if (x >= 0) return v;
        }
        throw new IOException("varint");
    }
}
