package com.ldjx.accountmanager;

/**
 * Satu jalur keluar per profil (18 Des 2026): SSH, SOCKS5, atau HTTPS.
 * Ketiganya menyajikan SOCKS5 lokal yang sama di 127.0.0.1 port tetap
 * profil, jadi aturan proxy WebView per akun, cek IP, sync, dan
 * fail-closed tidak perlu tahu jenis jalurnya. Listener lokal hanya
 * terbuka kalau hulunya terbukti hidup; hulu mati = listener ditutup,
 * tidak pernah ada cadangan WiFi/Data.
 */
public interface ZvRoute {
    boolean running();
    int start() throws Exception;
    void stop();
    String checkEgressIp() throws Exception;
    String hostKeyFingerprint();
}
