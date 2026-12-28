package com.ldjx.accountmanager

import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.net.URL

/**
 * Keputusan kunci layar akun berjalur (0.4.2), murni tanpa Android
 * supaya seluruh tabel keadaannya bisa dites headless.
 *
 * Kejadian HP yang ditutup di sini: mode pesawat, penanda merah
 * "Akun Ditahan", tetapi halaman lama di bawahnya tetap bisa diketuk
 * dan diketik. Sesudah pesawat dimatikan tunnel menyambung lagi di
 * latar sebelum penanda sempat hijau, listener SOCKS-nya terbuka
 * sebelum verifikasi selesai, dan ketukan Lanjut benar-benar
 * mengirim kode lewat tunnel yang belum terbukti. Proxy WebView
 * memang tidak pernah dilepas (satu aturan, nol DIRECT), jadi itu
 * bukan bocor IP — tetapi "ditahan" yang masih bisa diketuk bukan
 * ditahan.
 *
 * Aturannya satu kalimat: sekali jalur terlihat putus, layar
 * terkunci sampai jalur itu TERBUKTI tembus lagi. Jalan saja tidak
 * cukup, jaringan kembali saja tidak cukup, dan tidak ada jendela
 * ketuk di antara merah dan terbukti.
 *
 * Yang sengaja TIDAK mengunci: tunnel yang jalan terus tetapi bukti
 * terakhirnya sudah lebih tua dari lima menit (kuning "Jalan, Belum
 * Dicek Lagi"). Itu keadaan normal akun yang dibuka lama; menguncinya
 * berarti mengunci akun sehat tiap lima menit. Begitu tunnel itu
 * putus sekali saja — terlihat poll, kabar manajer, jaringan hilang,
 * atau halaman gagal dimuat — kait [Keadaan.putusBelumTerbukti]
 * terpasang dan sesudahnya hanya bukti segar yang membuka.
 */
internal object RouteLockLogic {

    enum class Keputusan { KUNCI, BUKA, TETAP }

    /**
     * @param berjalur akun VPS/WireGuard/SSH/SOCKS/HTTP atau proxy
     *   akun. Akun Langsung WiFi/Data selalu false dan tidak pernah
     *   dikunci jalan mana pun.
     * @param terkunci kunci sedang terpasang untuk akun ini.
     * @param jaringanAda perangkat punya jaringan bawaan. Mode
     *   pesawat = false.
     * @param tunnelJalan profil tunnel: handle-nya jalan menurut
     *   manajer yang sama dengan penanda merah/hijau. Proxy biasa
     *   tidak punya tunnel di sini, jadi null.
     * @param terbukti jalur terbukti tembus SEJAK putus: profil
     *   tunnel dari verifikator bersama manajer (bukti segar yang
     *   sama dengan hijau), proxy biasa dari probe lewat proxy itu
     *   sendiri. Bukan sekadar listener terbuka.
     * @param putusBelumTerbukti kait kejadian putus yang belum
     *   ditebus bukti. Menutup lomba tunnel yang putus lalu jalan
     *   lagi di antara dua poll: eval yang datang belakangan melihat
     *   "jalan, belum terbukti" dan tetap wajib mengunci.
     * @param errorBelumPulih halaman utama gagal dimuat di bawah
     *   proxy biasa dan proxy-nya belum terbukti lagi.
     */
    data class Keadaan(
        val berjalur: Boolean,
        val terkunci: Boolean,
        val jaringanAda: Boolean,
        val tunnelJalan: Boolean?,
        val terbukti: Boolean,
        val putusBelumTerbukti: Boolean,
        val errorBelumPulih: Boolean,
    )

    fun putuskan(k: Keadaan): Keputusan {
        // Langsung WiFi/Data tidak pernah dikunci, dan kunci yang
        // entah bagaimana tertinggal di atasnya dibuka.
        if (!k.berjalur) return if (k.terkunci) Keputusan.BUKA else Keputusan.TETAP
        val mati = !k.jaringanAda ||
            k.tunnelJalan == false ||
            k.errorBelumPulih ||
            (k.putusBelumTerbukti && !k.terbukti)
        if (k.terkunci) {
            // Turun HANYA sesudah terbukti, dengan jaringan ada,
            // tunnel jalan, dan tidak ada error yang belum pulih.
            // Reconnect yang listener-nya sudah terbuka tetapi
            // verifikasinya belum selesai tetap terkunci di sini.
            val pulih = k.terbukti && k.jaringanAda &&
                k.tunnelJalan != false && !k.errorBelumPulih
            return if (pulih) Keputusan.BUKA else Keputusan.TETAP
        }
        return if (mati) Keputusan.KUNCI else Keputusan.TETAP
    }

    /** Jeda sebelum percobaan sambung ulang berikutnya. Percobaan
     *  pertama seketika; sesudah itu membesar dan berhenti di satu
     *  menit, jadi layar yang ditinggal tidak membakar baterai dan
     *  server tidak digedor. Sambung ulang latar manajer tetap jalan
     *  dengan backoff-nya sendiri; kunci ini yang menahan layar dan
     *  melaporkan percobaannya, bukan satu-satunya yang berusaha. */
    fun jedaDetik(percobaanGagal: Int): Long {
        val jeda = longArrayOf(5, 10, 20, 30, 45, 60)
        return jeda[(percobaanGagal - 1).coerceIn(0, jeda.size - 1)]
    }
}

/**
 * Bukti tembus proxy biasa (bukan profil tunnel), HANYA lewat proxy
 * akun itu sendiri. Profil VPS/WireGuard/SSH/SOCKS/HTTPS tidak lewat
 * sini: mereka dibuktikan verifikator bersama manajer, yang sama
 * dengan hijau penanda.
 *
 * Fail-closed sama seperti [IpCheck]: satu-satunya jalan keluar
 * adalah koneksi berproxy yang diberikan; proxy mati, bentuk rusak,
 * atau layanan pemeriksaan tidak menjawab alamat IP = belum
 * terbukti, dan tidak ada percobaan langsung sebagai cadangan.
 * Layanan pemeriksaannya tiga yang sama dengan Cek IP. Yang
 * dibuktikan di sini cuma "jalur ini tembus ke internet lagi";
 * alamat IP hasilnya tidak ditampilkan dan tidak disimpan.
 */
internal object RouteLockProbe {

    private val LAYANAN = listOf(
        "https://api.ipify.org/?format=text",
        "https://icanhazip.com/",
        "https://checkip.amazonaws.com/",
    )

    private const val BATAS_MS = 7_000

    /** Blocking, panggil dari thread IO. True hanya kalau satu
     *  layanan menjawab alamat IP lewat proxy tersebut. */
    fun terbuktiLewatProxy(proxyUrl: String?, layanan: List<String> = LAYANAN): Boolean {
        val proxy = proxyDari(proxyUrl) ?: return false
        for (alamat in layanan) {
            var sambungan: HttpURLConnection? = null
            try {
                sambungan = (URL(alamat).openConnection(proxy) as HttpURLConnection).apply {
                    connectTimeout = BATAS_MS
                    readTimeout = BATAS_MS
                    instanceFollowRedirects = false
                    setRequestProperty("Accept", "text/plain")
                    setRequestProperty("Cache-Control", "no-store")
                }
                if (sambungan.responseCode !in 200..299) continue
                val isi = sambungan.inputStream.use { it.readBytes() }
                    .toString(Charsets.US_ASCII).trim()
                if (alamatIp(isi)) return true
            } catch (_: Exception) {
                // Layanan ini tidak tembus; coba berikutnya, tetap
                // lewat proxy yang sama.
            } finally {
                try { sambungan?.disconnect() } catch (_: Exception) {}
            }
        }
        return false
    }

    /** Bentuk yang sampai ke sini sudah lolos gerbang rute
     *  (skema://host:port, tanpa kredensial di URL). Bentuk lain =
     *  null = belum terbukti, bukan ditebak. */
    internal fun proxyDari(proxyUrl: String?): Proxy? {
        val bersih = proxyUrl?.trim()?.trimEnd('/').orEmpty()
        if (bersih.isEmpty()) return null
        val uri = try { URI(bersih) } catch (_: Exception) { return null }
        val host = uri.host?.takeIf { it.isNotBlank() } ?: return null
        if (uri.port !in 1..65535) return null
        val jenis = when (uri.scheme?.lowercase()) {
            "http", "https" -> Proxy.Type.HTTP
            "socks", "socks4", "socks5" -> Proxy.Type.SOCKS
            else -> return null
        }
        // Host proxy-nya sendiri memang harus dijangkau perangkat
        // (bridge lokal atau server proxy); nama layanan pemeriksaan
        // diserahkan ke proxy lewat CONNECT, bukan diselesaikan di
        // sini untuk jalur HTTP.
        return Proxy(jenis, InetSocketAddress(host, uri.port))
    }

    internal fun alamatIp(nilai: String): Boolean {
        if (nilai.isEmpty() || nilai.length > 45) return false
        if (':' in nilai) {
            // IPv6: heksadesimal dan titik dua saja, sekurang-kurangnya
            // dua titik dua. Bentuk campur IPv4 di ekor diterima.
            return nilai.count { it == ':' } >= 2 &&
                nilai.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }
        }
        val bagian = nilai.split('.')
        return bagian.size == 4 && bagian.all { b ->
            b.isNotEmpty() && b.length <= 3 && b.all { it.isDigit() } &&
                (b.toIntOrNull() ?: -1) in 0..255
        }
    }
}
