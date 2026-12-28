package com.ldjx.accountmanager;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Jalur SOCKS5 dan HTTPS proxy (18 Des 2026), pasangan VpsTunnel (SSH).
 *
 * Aplikasi tetap membuka SOCKS5 lokal di 127.0.0.1 port tetap profil;
 * SETIAP koneksi diteruskan ke proxy hulu — SOCKS5 RFC 1928 + login
 * RFC 1929 bila ada, atau CONNECT HTTP/1.1 + Proxy-Authorization Basic
 * bila ada. Domain tujuan selalu dikirim apa adanya ke proxy, jadi DNS
 * diselesaikan di proxy, bukan di HP. Satu-satunya nama yang
 * diselesaikan lokal adalah host proxy-nya sendiri, karena memang
 * harus dihubungi.
 *
 * FAIL-CLOSED sama persis dengan SSH: proxy dibuktikan hidup (sambung
 * + login + tembus ke tujuan pemeriksaan) SEBELUM listener lokal
 * dibuka. Proxy tidak terjangkau, login ditolak, atau protokolnya
 * rusak di tengah jalan = listener dan semua koneksi ditutup saat itu
 * juga, lalu manajer menyambung ulang di latar. Tidak ada jalur
 * langsung di file ini: tujuan hanya pernah dihubungi lewat proxy.
 * Tujuan yang menolak lewat proxy yang sehat (situsnya yang mati)
 * hanya menggagalkan koneksi itu, bukan seluruh jalur.
 *
 * Password tidak pernah masuk pesan galat atau log.
 */
public final class ProxyRoute implements ZvRoute {
    public static final String SOCKS5 = "socks5";
    public static final String HTTPS = "https";

    private static final int CONNECT_TIMEOUT_MS = 12_000;
    private static final int HANDSHAKE_TIMEOUT_MS = 12_000;

    private final String kind;
    private final String host;
    private final int port;
    private final String username;
    private final String password;
    private final int localPort;
    private final VpsTunnelListener listener;
    private final String probeHost;
    private final int probePort;
    private final String localHost;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean intentionalStop = new AtomicBoolean(false);
    private final AtomicBoolean disconnectNotified = new AtomicBoolean(false);
    private final Set<Socket> active = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private volatile ServerSocket server;
    private volatile ExecutorService pool;
    private volatile int socksPort = -1;

    /** Hulu mati/ditolak: seluruh jalur ditutup. */
    static final class UpstreamDead extends IOException {
        UpstreamDead(String m) { super(m); }
        UpstreamDead(String m, Throwable c) { super(m, c); }
    }
    /** Proxy sehat, tujuannya yang tidak bisa dihubungi. */
    static final class DestFailed extends IOException {
        DestFailed(String m) { super(m); }
    }

    public ProxyRoute(String kind, String host, int port, String username,
                      String password, int localPort, VpsTunnelListener listener) {
        this(kind, host, port, username, password, localPort, listener, "api.ipify.org", 443, "127.0.0.1");
    }

    ProxyRoute(String kind, String host, int port, String username, String password,
               int localPort, VpsTunnelListener listener, String probeHost, int probePort,
               String localHost) {
        this.kind = HTTPS.equals(kind) ? HTTPS : SOCKS5;
        this.host = host == null ? "" : host.trim();
        this.port = port;
        this.username = username == null ? "" : username.trim();
        this.password = password == null ? "" : password;
        this.localPort = localPort;
        this.listener = listener;
        this.probeHost = probeHost;
        this.probePort = probePort;
        this.localHost = localHost;
    }

    private String label() { return HTTPS.equals(kind) ? "Proxy HTTP" : "Proxy SOCKS5"; }

    @Override public boolean running() { return running.get(); }
    @Override public String hostKeyFingerprint() { return null; }
    int socksPort() { return socksPort; }

    @Override public synchronized int start() throws Exception {
        if (running.get()) return socksPort;
        if (host.isEmpty()) throw new VpsTunnelException("Host proxy belum diisi.", null);
        if (port < 1 || port > 65535) throw new VpsTunnelException("Port proxy di luar rentang: " + port, null);
        intentionalStop.set(false);
        disconnectNotified.set(false);
        // Hulu dulu, listener belakangan: port lokal tidak pernah terbuka
        // untuk proxy yang mati atau loginnya salah.
        // 0.4.1: bukan satu tembakan api.ipify:80 lagi. Tujuan yang sama
        // dengan verifikator bersama IpCheck (3 layanan HTTPS); proxy
        // mati/login ditolak berhenti saat itu juga, satu tujuan yang
        // ditolak dicoba tujuan berikutnya. Verifikasi penuh sesudah
        // listener terbuka tetap IpCheck.verifyViaSocks di manajer.
        String[][] tujuan = probeHost == null || probeHost.isEmpty()
            ? new String[][]{{"api.ipify.org", "443"}, {"icanhazip.com", "443"},
                             {"checkip.amazonaws.com", "443"}}
            : new String[][]{{probeHost, String.valueOf(probePort)},
                             {"icanhazip.com", "443"}, {"checkip.amazonaws.com", "443"}};
        DestFailed gagalTerakhir = null;
        boolean tembus = false;
        for (String[] t : tujuan) {
            try (Socket probe = openUpstream(
                    Dest.ofDomain(t[0], Integer.parseInt(t[1])))) {
                tembus = true; // tembus + login terbukti
                break;
            } catch (UpstreamDead e) {
                throw new VpsTunnelException(e.getMessage(), e);
            } catch (DestFailed e) {
                gagalTerakhir = e;
            }
        }
        if (!tembus) {
            throw new VpsTunnelException(
                label() + " terhubung, tetapi semua tujuan pemeriksaan tidak tembus. " +
                "Periksa proxy tersebut, lalu coba lagi.", gagalTerakhir);
        }
        ServerSocket bound = null;
        IOException bindError = null;
        for (int i = 0; i < 20 && bound == null; i++) {
            try {
                bound = new ServerSocket();
                bound.setReuseAddress(true);
                bound.bind(new InetSocketAddress(InetAddress.getByName(localHost), localPort), 128);
            } catch (IOException e) {
                bindError = e;
                if (bound != null) { try { bound.close(); } catch (Exception ignored) {} bound = null; }
                if (localPort == 0) break;
                Thread.sleep(250);
            }
        }
        if (bound == null) throw new VpsTunnelException("Gagal membuka SOCKS5 lokal: " +
            (bindError == null ? "bind gagal" : bindError.getMessage()), bindError);
        if (intentionalStop.get()) {
            try { bound.close(); } catch (Exception ignored) {}
            throw new VpsTunnelException("Start dibatalkan oleh stop()", null);
        }
        server = bound;
        socksPort = bound.getLocalPort();
        AtomicInteger n = new AtomicInteger();
        pool = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "proxy-route-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
        running.set(true);
        ServerSocket siap = bound;
        Thread accept = new Thread(() -> acceptLoop(siap), "proxy-route-accept");
        accept.setDaemon(true);
        accept.start();
        return socksPort;
    }

    @Override public void stop() {
        intentionalStop.set(true);
        closeEverything();
    }

    private void closeEverything() {
        running.set(false);
        ServerSocket s = server; server = null;
        if (s != null) { try { s.close(); } catch (Exception ignored) {} }
        for (Socket c : active) { try { c.close(); } catch (Exception ignored) {} }
        active.clear();
        ExecutorService p = pool; pool = null;
        if (p != null) p.shutdownNow();
        socksPort = -1;
    }

    private void failClosed(String reason, Throwable cause) {
        if (intentionalStop.get()) return;
        closeEverything();
        if (listener != null && disconnectNotified.compareAndSet(false, true)) {
            listener.onDisconnected(reason, cause);
        }
    }

    @Override public String checkEgressIp() throws Exception {
        if (!running.get()) throw new VpsTunnelException("Jalur proxy tidak berjalan", null);
        // 0.4.1: verifikator bersama yang sama dengan semua jalur lain
        // (3 layanan HTTPS lewat SOCKS lokal ini, fail-closed), bukan
        // satu tembakan HTTP api.ipify lagi.
        return IpCheck.INSTANCE.verifyViaSocks(socksPort).getIp();
    }

    // -- tujuan -----------------------------------------------------------
    static final class Dest {
        final int atyp; final byte[] addr; final String host; final int port;
        Dest(int atyp, byte[] addr, String host, int port) {
            this.atyp = atyp; this.addr = addr; this.host = host; this.port = port;
        }
        static Dest ofDomain(String h, int p) {
            return new Dest(0x03, h.getBytes(StandardCharsets.UTF_8), h, p);
        }
        String authority() { return (atyp == 0x04 ? "[" + host + "]" : host) + ":" + port; }
    }

    // -- hulu -------------------------------------------------------------
    private Socket openUpstream(Dest d) throws IOException {
        Socket s = new Socket();
        try {
            s.setTcpNoDelay(true);
            s.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            s.setSoTimeout(HANDSHAKE_TIMEOUT_MS);
            if (HTTPS.equals(kind)) handshakeConnect(s, d); else handshakeSocks(s, d);
            s.setSoTimeout(0);
            return s;
        } catch (UpstreamDead | DestFailed e) {
            try { s.close(); } catch (Exception ignored) {}
            throw e;
        } catch (IOException e) {
            try { s.close(); } catch (Exception ignored) {}
            throw new UpstreamDead(label() + " " + host + ":" + port +
                " tidak dapat dihubungi (" + ringkas(e) + ").", e);
        }
    }

    private static String ringkas(Throwable e) {
        String m = e.getMessage();
        return m == null || m.trim().isEmpty() ? e.getClass().getSimpleName() : m;
    }

    private void handshakeSocks(Socket s, Dest d) throws IOException {
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();
        boolean login = !username.isEmpty();
        out.write(login ? new byte[]{5, 2, 0, 2} : new byte[]{5, 1, 0});
        out.flush();
        byte[] pick = readExactly(in, 2);
        if (pick[0] != 5) throw new UpstreamDead(label() + " menjawab bukan SOCKS5.");
        int method = pick[1] & 0xFF;
        if (method == 2) {
            if (!login) throw new UpstreamDead(label() + " meminta login, tetapi username belum diisi.");
            byte[] u = username.getBytes(StandardCharsets.UTF_8);
            byte[] p = password.getBytes(StandardCharsets.UTF_8);
            if (u.length > 255 || p.length > 255) {
                throw new UpstreamDead("Username atau password proxy terlalu panjang.");
            }
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            b.write(1); b.write(u.length); b.write(u); b.write(p.length); b.write(p);
            out.write(b.toByteArray()); out.flush();
            byte[] ans = readExactly(in, 2);
            if (ans[1] != 0) {
                throw new UpstreamDead("Login " + label() +
                    " ditolak. Periksa username dan password proxy, lalu coba lagi.");
            }
        } else if (method != 0) {
            throw new UpstreamDead(label() + " tidak menerima cara login yang didukung.");
        }
        ByteArrayOutputStream req = new ByteArrayOutputStream();
        req.write(new byte[]{5, 1, 0, (byte) d.atyp});
        if (d.atyp == 0x03) req.write(d.addr.length);
        req.write(d.addr);
        req.write((d.port >>> 8) & 0xFF); req.write(d.port & 0xFF);
        out.write(req.toByteArray()); out.flush();
        byte[] head = readExactly(in, 4);
        if (head[0] != 5) throw new UpstreamDead(label() + " menjawab bukan SOCKS5.");
        int rep = head[1] & 0xFF;
        int atyp = head[3] & 0xFF;
        if (atyp == 0x01) readExactly(in, 4);
        else if (atyp == 0x03) readExactly(in, in.read() & 0xFF);
        else if (atyp == 0x04) readExactly(in, 16);
        else throw new UpstreamDead(label() + " menjawab alamat yang tidak dikenal.");
        readExactly(in, 2);
        if (rep != 0) {
            throw new DestFailed("proxy menolak tujuan (kode SOCKS5 " + rep + ")");
        }
    }

    private void handshakeConnect(Socket s, Dest d) throws IOException {
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();
        StringBuilder q = new StringBuilder();
        q.append("CONNECT ").append(d.authority()).append(" HTTP/1.1\r\n");
        q.append("Host: ").append(d.authority()).append("\r\n");
        if (!username.isEmpty()) {
            String token = base64((username + ":" + password).getBytes(StandardCharsets.UTF_8));
            q.append("Proxy-Authorization: Basic ").append(token).append("\r\n");
        }
        q.append("Proxy-Connection: keep-alive\r\nConnection: keep-alive\r\n\r\n");
        out.write(q.toString().getBytes(StandardCharsets.US_ASCII));
        out.flush();
        // Baca kepala byte demi byte supaya byte terowongan tidak ikut tertelan.
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int matched = 0;
        byte[] end = {'\r', '\n', '\r', '\n'};
        while (matched < 4) {
            int c = in.read();
            if (c < 0) throw new UpstreamDead(label() + " menutup koneksi saat CONNECT.");
            head.write(c);
            if (head.size() > 16384) throw new UpstreamDead(label() + " menjawab terlalu panjang.");
            matched = c == end[matched] ? matched + 1 : (c == '\r' ? 1 : 0);
        }
        String status = firstLine(head.toString(StandardCharsets.US_ASCII.name()));
        String[] parts = status.split(" ", 3);
        int code = 0;
        if (parts.length >= 2) { try { code = Integer.parseInt(parts[1]); } catch (Exception ignored) {} }
        if (code >= 200 && code < 300) return;
        if (code == 407) {
            throw new UpstreamDead(username.isEmpty()
                ? label() + " meminta login, tetapi username belum diisi."
                : "Login " + label() + " ditolak. Periksa username dan password proxy, lalu coba lagi.");
        }
        if (code == 0) throw new UpstreamDead(label() + " menjawab bukan proxy HTTP.");
        throw new DestFailed("proxy menolak tujuan (HTTP " + code + ")");
    }

    // -- SOCKS5 lokal -------------------------------------------------------
    private void acceptLoop(ServerSocket srv) {
        while (!srv.isClosed() && !intentionalStop.get()) {
            Socket client;
            try { client = srv.accept(); }
            catch (IOException e) { break; }
            ExecutorService p = pool;
            if (p == null) { try { client.close(); } catch (Exception ignored) {} break; }
            try {
                client.setTcpNoDelay(true);
                // Tanpa SO_LINGER 0: RST saat tutup bisa membuang byte
                // terakhir yang belum dibaca klien (ketemu di tes lokal).
                p.execute(() -> handleClient(client));
            } catch (Exception e) {
                try { client.close(); } catch (Exception ignored) {}
            }
        }
        if (!intentionalStop.get() && running.get()) {
            failClosed("Server SOCKS5 lokal berhenti tak terduga", null);
        }
    }

    private void handleClient(Socket client) {
        Socket upstream = null;
        active.add(client);
        try {
            client.setSoTimeout(HANDSHAKE_TIMEOUT_MS);
            InputStream in = client.getInputStream();
            OutputStream out = client.getOutputStream();
            byte[] greeting = readExactly(in, 2);
            if (greeting[0] != 5) return;
            byte[] methods = readExactly(in, greeting[1] & 0xFF);
            boolean noAuth = false;
            for (byte m : methods) if (m == 0) noAuth = true;
            out.write(new byte[]{5, (byte) (noAuth ? 0 : 0xFF)}); out.flush();
            if (!noAuth) return;
            byte[] header = readExactly(in, 4);
            if (header[0] != 5) return;
            int cmd = header[1] & 0xFF, atyp = header[3] & 0xFF;
            byte[] addr; String destHost;
            if (atyp == 0x01) { addr = readExactly(in, 4); destHost = InetAddress.getByAddress(addr).getHostAddress(); }
            else if (atyp == 0x03) {
                int len = in.read();
                if (len <= 0) { writeReply(out, 4); return; }
                addr = readExactly(in, len);
                destHost = new String(addr, StandardCharsets.UTF_8);
            } else if (atyp == 0x04) {
                addr = readExactly(in, 16);
                destHost = InetAddress.getByAddress(addr).getHostAddress().split("%")[0];
            } else { writeReply(out, 8); return; }
            byte[] pb = readExactly(in, 2);
            int destPort = ((pb[0] & 0xFF) << 8) | (pb[1] & 0xFF);
            if (cmd != 1) { writeReply(out, 7); return; }
            if (destPort == 0 || destHost.trim().isEmpty() || destHost.indexOf('\0') >= 0) {
                writeReply(out, 4); return;
            }
            try {
                upstream = openUpstream(new Dest(atyp, addr, destHost, destPort));
            } catch (DestFailed e) {
                writeReply(out, 5); return;
            } catch (UpstreamDead e) {
                writeReply(out, 1);
                // Hulu mati di tengah sesi: jalur ditutup total, akun
                // ditahan, manajer menyambung ulang. Nol jendela langsung.
                failClosed(e.getMessage(), e);
                return;
            }
            active.add(upstream);
            writeReply(out, 0);
            client.setSoTimeout(0);
            Socket up = upstream;
            Thread back = new Thread(() -> pumpQuiet(up, client), "proxy-route-balik");
            back.setDaemon(true); back.start();
            pump(client.getInputStream(), up.getOutputStream());
        } catch (Exception ignored) {
            // Satu koneksi buruk tidak menjatuhkan jalur.
        } finally {
            active.remove(client);
            if (upstream != null) { active.remove(upstream); try { upstream.close(); } catch (Exception ignored) {} }
            try { client.close(); } catch (Exception ignored) {}
        }
    }

    private static void pumpQuiet(Socket from, Socket to) {
        try { pump(from.getInputStream(), to.getOutputStream()); } catch (Exception ignored) {}
        try { to.close(); } catch (Exception ignored) {}
        try { from.close(); } catch (Exception ignored) {}
    }

    private static void pump(InputStream from, OutputStream to) throws IOException {
        byte[] buf = new byte[16384];
        int n;
        while ((n = from.read(buf)) >= 0) {
            if (n > 0) { to.write(buf, 0, n); to.flush(); }
        }
    }

    private static void writeReply(OutputStream out, int rep) throws IOException {
        out.write(new byte[]{5, (byte) rep, 0, 1, 0, 0, 0, 0, 0, 0});
        out.flush();
    }

    // minSdk 24: String.lines/isBlank dan java.util.Base64 belum ada
    // di semua HP yang didukung, jadi cara lamanya saja.
    private static String firstLine(String text) {
        int cut = text.indexOf('\n');
        return (cut >= 0 ? text.substring(0, cut) : text).trim();
    }

    private static String base64(byte[] data) {
        final char[] abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
            .toCharArray();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < data.length; i += 3) {
            int n = Math.min(3, data.length - i);
            int v = 0;
            for (int j = 0; j < 3; j++) v = (v << 8) | (j < n ? data[i + j] & 0xFF : 0);
            b.append(abc[(v >>> 18) & 63]).append(abc[(v >>> 12) & 63]);
            b.append(n > 1 ? abc[(v >>> 6) & 63] : '=');
            b.append(n > 2 ? abc[v & 63] : '=');
        }
        return b.toString();
    }

    private static byte[] readExactly(InputStream in, int count) throws IOException {
        byte[] b = new byte[count];
        int done = 0;
        while (done < count) {
            int n = in.read(b, done, count - done);
            if (n < 0) throw new EOFException("koneksi tertutup di tengah jabat tangan");
            done += n;
        }
        return b;
    }
}
