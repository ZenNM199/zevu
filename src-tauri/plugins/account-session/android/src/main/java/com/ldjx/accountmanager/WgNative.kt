package com.ldjx.accountmanager

/**
 * Jembatan JNI ke mesin WireGuard (libzevu_wg.so, Go + wireguard-go +
 * netstack + SOCKS5 lokal). Kontraknya tetap dan kecil dengan sengaja:
 * aplikasi hanya menyerahkan isi file .conf milik pengguna dan port
 * SOCKS lokal profil, mesin yang membuka tunnel-nya.
 *
 * Pustaka dimuat sekali dan dengan aman. Apabila file .so belum ada di
 * paket aplikasi atau tidak cocok dengan perangkat, profil WireGuard
 * gagal dengan pesan yang jelas dan akun tetap ditahan; aplikasi tidak
 * pernah jatuh dan tidak pernah dialihkan ke IP WiFi/Data.
 */
object WgNative {
    @Volatile private var loadTried = false
    @Volatile private var loaded = false

    @Synchronized
    fun ensureLoaded(): Boolean {
        if (!loadTried) {
            loadTried = true
            loaded = try {
                System.loadLibrary("zevu_wg")
                true
            } catch (_: Throwable) {
                false
            }
        }
        return loaded
    }

    /** Blocking sampai jabat tangan berhasil atau batas waktu mesin
     *  habis (sekitar 15 detik). 0 berarti gagal; sebabnya di
     *  [lastError]. SOCKS lokal hanya terbuka apabila tunnel terbukti
     *  aktif, jadi tidak ada jendela koneksi langsung. */
    external fun start(confText: String, socksPort: Int): Long

    external fun lastError(): String

    external fun stop(handle: Long)

    external fun isRunning(handle: Long): Boolean

    /** Umur jabat tangan terakhir dalam detik; negatif apabila belum
     *  pernah ada jabat tangan. */
    external fun handshakeAgeSeconds(handle: Long): Long
}
