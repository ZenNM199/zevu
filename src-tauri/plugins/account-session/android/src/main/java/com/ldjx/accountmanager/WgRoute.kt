package com.ldjx.accountmanager

import java.net.ServerSocket
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/**
 * File .conf WireGuard milik pengguna: dibaca dan diperiksa di sini
 * sebelum disimpan atau dipakai.
 *
 * Yang dikembalikan hanya keterangan yang aman ditampilkan (server,
 * port, DNS, keepalive). Private key tidak pernah masuk pesan galat,
 * log, atau status profil; isinya hanya hidup di blob terenkripsi
 * AES-GCM KeyStore yang sama dengan kredensial profil lain dan
 * diserahkan ke mesin saat tunnel dinyalakan.
 */
data class WgConfInfo(
    val confText: String,
    val endpointHost: String,
    val endpointPort: Int,
    val dns: String?,
    val persistentKeepalive: Int,
)

object WgConf {
    // Kunci WireGuard selalu 32 byte: 43 huruf base64 ditambah satu "=".
    private val KEY_RE = Regex("^[A-Za-z0-9+/]{43}=$")
    private val IPV4_RE = Regex(
        "^((25[0-5]|2[0-4][0-9]|1?[0-9]?[0-9])\\.){3}" +
            "(25[0-5]|2[0-4][0-9]|1?[0-9]?[0-9])(/[0-9]{1,2})?$"
    )
    private val SCRIPT_KEYS = setOf("preup", "postup", "predown", "postdown")

    /** Melempar [VpsTunnelException] dengan pesan manusia apabila file
     *  bukan konfigurasi WireGuard yang utuh dan aman dipakai. */
    fun parse(raw: String): WgConfInfo {
        val text = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').trim()
        if (text.isEmpty()) {
            throw VpsTunnelException(
                "File tersebut kosong. Pilih file .conf WireGuard yang diunduh " +
                    "dari akun VPN Anda."
            )
        }
        if (text.length > 64 * 1024) {
            throw VpsTunnelException(
                "File tersebut terlalu besar untuk konfigurasi WireGuard. " +
                    "Pilih file .conf yang diunduh dari akun VPN Anda, yang " +
                    "ukurannya biasanya kurang dari 2 KB."
            )
        }
        var section = ""
        var peers = 0
        val iface = LinkedHashMap<String, String>()
        val peer = LinkedHashMap<String, String>()
        for (line in text.lineSequence()) {
            val s = line.trim()
            if (s.isEmpty() || s.startsWith("#") || s.startsWith(";")) continue
            if (s.startsWith("[") && s.endsWith("]")) {
                section = s.substring(1, s.length - 1).trim().lowercase()
                // Sejalan mesin Go (0.4.1): bagian asing ditolak di sini
                // saat impor, bukan baru gagal misterius saat menyambung.
                if (section != "interface" && section != "peer") {
                    throw VpsTunnelException(
                        "File .conf tersebut berisi bagian yang tidak dikenal. " +
                            "Unduh ulang konfigurasi WireGuard biasa dari akun " +
                            "VPN Anda.",
                        code = "ZV-WG-CONF",
                    )
                }
                if (section == "peer") peers++
                continue
            }
            val cut = s.indexOf('=')
            if (cut <= 0 || section.isEmpty()) {
                throw VpsTunnelException(
                    "File .conf tersebut rusak atau bukan konfigurasi " +
                        "WireGuard utuh. Unduh ulang konfigurasinya dari akun " +
                        "VPN Anda, lalu impor file yang baru.",
                    code = "ZV-WG-CONF",
                )
            }
            val key = s.substring(0, cut).trim().lowercase()
            // Komentar di ujung baris dibuang, sama seperti mesin Go.
            val value = s.substring(cut + 1).trim().substringBefore(" #").trim()
            if (key in SCRIPT_KEYS) {
                throw VpsTunnelException(
                    "File .conf tersebut berisi perintah skrip, sehingga tidak " +
                        "diterima demi keamanan. Unduh ulang konfigurasi " +
                        "WireGuard biasa dari akun VPN Anda."
                )
            }
            when (section) {
                "interface" -> iface[key] = value
                "peer" -> if (peers == 1) peer[key] = value
            }
        }
        if (iface.isEmpty() && peers == 0) {
            throw VpsTunnelException(
                "File tersebut bukan konfigurasi WireGuard. Pilih file .conf " +
                    "yang diunduh dari halaman WireGuard configuration akun " +
                    "VPN Anda."
            )
        }
        if (peers > 1) {
            throw VpsTunnelException(
                "File .conf tersebut berisi lebih dari satu server. Buat satu " +
                    "konfigurasi untuk satu server, lalu impor file tersebut."
            )
        }
        val privateKey = iface["privatekey"].orEmpty()
        if (!KEY_RE.matches(privateKey)) {
            throw VpsTunnelException(
                "Private key pada file .conf tersebut tidak utuh. Unduh ulang " +
                    "konfigurasinya dari akun VPN Anda, lalu impor file yang baru."
            )
        }
        val addresses = iface["address"].orEmpty().split(',').map { it.trim() }
            .filter { it.isNotEmpty() }
        if (addresses.none { IPV4_RE.matches(it) }) {
            throw VpsTunnelException(
                "File .conf tersebut hanya berisi alamat IPv6, sedangkan " +
                    "Zevu memakai jalur IPv4 di dalam tunnel. Pilih server " +
                    "lain di akun VPN Anda, lalu impor file yang baru. Server " +
                    "berlabel IPv6 yang juga memiliki IPv4 tetap bisa dipakai."
            )
        }
        if (!KEY_RE.matches(peer["publickey"].orEmpty())) {
            throw VpsTunnelException(
                "Kunci server pada file .conf tersebut tidak utuh. Unduh ulang " +
                    "konfigurasinya dari akun VPN Anda, lalu impor file yang baru."
            )
        }
        peer["presharedkey"]?.let {
            // Kosong pun ditolak mesin Go; tolak di sini juga.
            if (!KEY_RE.matches(it)) {
                throw VpsTunnelException(
                    "Preshared key pada file .conf tersebut tidak utuh. Unduh " +
                        "ulang konfigurasinya dari akun VPN Anda."
                )
            }
        }
        val allowed = peer["allowedips"].orEmpty().split(',').map { it.trim() }
        if ("0.0.0.0/0" !in allowed) {
            throw VpsTunnelException(
                "File .conf tersebut hanya meneruskan sebagian lalu lintas, " +
                    "sehingga IP akun tidak dapat dijaga sepenuhnya. Gunakan " +
                    "konfigurasi WireGuard biasa dari akun VPN Anda."
            )
        }
        // Semua butir alamat harus sah, bukan hanya satu yang bagus:
        // mesin Go menolak seluruh file karena satu butir rusak
        // (termasuk awalan seperti /99), jadi impor menolaknya juga.
        if (addresses.any { !validAddress(it) } || allowed.any { it.isNotEmpty() && !validAddress(it) }) {
            throw VpsTunnelException(
                "Alamat di dalam file .conf tersebut ada yang tidak sah. " +
                    "Unduh ulang konfigurasinya dari akun VPN Anda, lalu " +
                    "impor file yang baru.",
                code = "ZV-WG-CONF",
            )
        }
        // DNS IPv4 di dalam tunnel wajib: tanpa itu mesin menolak file
        // dan nama situs hanya bisa dibuka dengan DNS perangkat, yang
        // tidak akan pernah dilakukan Zevu.
        val dnsList = iface["dns"]?.split(',')?.map { it.trim() }
            ?.filter { it.isNotEmpty() }.orEmpty()
        if (dnsList.none { isIpv4(it) }) {
            throw VpsTunnelException(
                "File .conf tersebut tidak berisi DNS IPv4 di dalam tunnel, " +
                    "sehingga nama situs tidak dapat dibuka dengan aman tanpa " +
                    "DNS perangkat Anda. Unduh konfigurasi WireGuard biasa " +
                    "dari akun VPN Anda, lalu impor file yang baru.",
                code = "ZV-WG-CONF",
            )
        }
        iface["mtu"]?.let {
            val mtu = it.toIntOrNull()
            if (mtu == null || mtu !in 576..9000) {
                throw VpsTunnelException(
                    "Nilai MTU pada file .conf tersebut tidak sah. Unduh ulang " +
                        "konfigurasinya dari akun VPN Anda.",
                    code = "ZV-WG-CONF",
                )
            }
        }
        val keepaliveRaw = peer["persistentkeepalive"]
        val keepalive = if (keepaliveRaw == null) 0 else keepaliveRaw.toIntOrNull()
        if (keepalive == null || keepalive !in 0..65535) {
            throw VpsTunnelException(
                "Nilai PersistentKeepalive pada file .conf tersebut tidak sah. " +
                    "Unduh ulang konfigurasinya dari akun VPN Anda.",
                code = "ZV-WG-CONF",
            )
        }
        val endpoint = peer["endpoint"].orEmpty()
        val cut = endpoint.lastIndexOf(':')
        val port = if (cut > 0) endpoint.substring(cut + 1).trim().toIntOrNull() else null
        val host = if (cut > 0) {
            endpoint.substring(0, cut).trim().removePrefix("[").removeSuffix("]")
        } else ""
        if (host.contains(':')) {
            // Server IPv6 saja: mesin memakai jalur IPv4 dan menolaknya;
            // katakan sejak impor, bukan saat menyambung.
            throw VpsTunnelException(
                "Server pada file .conf tersebut hanya beralamat IPv6, " +
                    "sedangkan Zevu memakai jalur IPv4. Pilih server lain di " +
                    "akun VPN Anda, lalu impor file yang baru.",
                code = "ZV-WG-CONF",
            )
        }
        if (host.isEmpty() || host.any { it.isWhitespace() } || port == null || port !in 1..65535) {
            throw VpsTunnelException(
                "Alamat server pada file .conf tersebut tidak terbaca. Unduh " +
                    "ulang konfigurasinya dari akun VPN Anda, lalu impor file " +
                    "yang baru."
            )
        }
        return WgConfInfo(
            confText = text,
            endpointHost = host,
            endpointPort = port,
            // Dual-stack (mis. Kanada Proton yang semua berlabel IPv6)
            // diterima apa adanya: mesin memakai jalur IPv4 di dalam
            // tunnel, IPv6 diabaikan dan tidak bocor. DNS yang tampil
            // yang IPv4 bila ada.
            dns = dnsList.firstOrNull { isIpv4(it) },
            persistentKeepalive = keepalive,
        )
    }

    private fun isIpv4(item: String): Boolean {
        if (!IPV4_RE.matches(item)) return false
        val bits = item.substringAfter('/', "").takeIf { it.isNotEmpty() }
        return bits == null || bits.toIntOrNull() in 0..32
    }

    /** Butir Address/AllowedIPs: IPv4 sah, atau IPv6 berbentuk sah
     *  (diabaikan mesin dengan jujur, tidak menggagalkan dual-stack). */
    private fun validAddress(item: String): Boolean {
        if (isIpv4(item)) return true
        val addr = item.substringBefore('/')
        val bits = item.substringAfter('/', "").takeIf { it.isNotEmpty() }
        if (bits != null && bits.toIntOrNull() !in 0..128) return false
        return ':' in addr && addr.all {
            it == ':' || it == '.' || it.isDigit() ||
                it in 'a'..'f' || it in 'A'..'F'
        } && addr.count { it == ':' } >= 2
    }

    private fun confValue(confText: String, wanted: String): String =
        confText.lineSequence().map { it.trim() }.firstOrNull {
            it.substringBefore('=').trim().lowercase() == wanted && '=' in it
        }?.substringAfter('=')?.trim()?.substringBefore(" #")?.trim().orEmpty()

    private fun hashOf(vararg parts: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(parts.joinToString("|").toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /** Sidik jari private key saja, untuk mengenali dua profil berkunci
     *  sama tanpa pernah menampilkan atau mencatat kuncinya. */
    fun keyHash(confText: String): String? =
        confValue(confText, "privatekey").takeIf { it.isNotEmpty() }?.let { hashOf(it) }

    /** Sidik jari tunnel utuh (kunci + server + kunci server): sama
     *  berarti tunnel yang sedang jalan adalah tunnel yang sama. */
    fun tunnelHash(confText: String): String? {
        val priv = confValue(confText, "privatekey")
        if (priv.isEmpty()) return null
        return hashOf(
            priv, confValue(confText, "publickey"),
            confValue(confText, "endpoint").lowercase(),
            confValue(confText, "presharedkey"),
        )
    }

    /** Pesan dari mesin tidak boleh membawa kunci ke layar atau log,
     *  apa pun isi pesannya. */
    fun redact(message: String): String =
        message.replace(Regex("[A-Za-z0-9+/]{43}="), "[kunci disembunyikan]")
}

/**
 * Jalur WireGuard (21 Des 2026), pasangan VpsTunnel (SSH) dan
 * ProxyRoute (SOCKS5/HTTP). Mesin Go membuka tunnel dan menyajikan
 * SOCKS5 lokal yang sama di 127.0.0.1 port tetap profil, jadi aturan
 * proxy WebView per akun, Cek IP, sync, dan fail-closed tidak perlu
 * tahu jenis jalurnya. Satu profil dapat dipakai banyak akun, dan
 * beberapa profil WireGuard dapat aktif bersamaan karena port lokal
 * serta handle mesinnya masing-masing.
 *
 * FAIL-CLOSED sama persis dengan jalur lain: mesin hanya membuka
 * SOCKS lokal sesudah jabat tangan terbukti, dan di sini IP keluar
 * dibuktikan lagi oleh manajer sebelum profil dianggap terhubung.
 * Tunnel mati di tengah jalan ditutup total lalu manajer menyambung
 * ulang; tidak ada jalur langsung di file ini.
 */
class WgRoute(
    private val info: WgConfInfo,
    private val localPort: Int,
    private val listener: VpsTunnelListener?,
    /** Tes fail-closed: tunnel ditahan sebelum mesin disentuh, jadi
     *  server asli tidak dihubungi sama sekali dan SOCKS lokal tidak
     *  pernah terbuka. */
    private val heldForTest: Boolean = false,
) : ZvRoute {
    private val intentionalStop = AtomicBoolean(false)
    private val disconnectNotified = AtomicBoolean(false)
    @Volatile private var handle: Long = 0L
    @Volatile private var socksPort: Int = -1
    @Volatile private var watchdog: Thread? = null

    companion object {
        /** Port server yang terbukti menjawab per sidik jari tunnel,
         *  selama aplikasi hidup: sambung ulang tidak mengulang 90 detik. */
        private val portJalan = java.util.concurrent.ConcurrentHashMap<String, Int>()
    }

    /** Kapan tunnel ini terakhir TERBUKTI tembus (verifikator bersama
     *  lewat SOCKS-nya), bukan kapan handle-nya dibuat. Manajer
     *  menggabungkannya ke status supaya hijau berarti terbukti. */
    @Volatile var lastVerifiedAtMs: Long = 0L
        private set

    fun markVerified(atMs: Long) { if (atMs > lastVerifiedAtMs) lastVerifiedAtMs = atMs }

    val keepaliveSeconds: Int get() = info.persistentKeepalive

    fun handshakeAgeSeconds(): Long {
        val h = handle
        if (h == 0L) return -1L
        return try { WgNative.handshakeAgeSeconds(h) } catch (_: Throwable) { -1L }
    }

    override fun running(): Boolean {
        val h = handle
        if (h == 0L) return false
        return try { WgNative.isRunning(h) } catch (_: Throwable) { false }
    }

    override fun hostKeyFingerprint(): String? = null

    @Synchronized
    override fun start(): Int {
        if (running()) return socksPort
        if (heldForTest) {
            throw VpsTunnelException(
                "Tes fail-closed sedang berlangsung, sehingga tunnel " +
                    "WireGuard ditahan dan server asli tidak dihubungi."
            )
        }
        if (!WgNative.ensureLoaded()) {
            throw VpsTunnelException(
                "Mesin WireGuard belum tersedia pada versi aplikasi ini, " +
                    "sehingga akun ditahan dan tidak dialihkan ke IP " +
                    "WiFi/Data Anda. Perbarui aplikasi, lalu coba lagi."
            )
        }
        intentionalStop.set(false)
        disconnectNotified.set(false)
        // Tes profil belum punya port tetap: port kosong dipilih dulu,
        // karena kontrak mesin menerima port SOCKS yang pasti.
        val port = if (localPort > 0) localPort else freePort()
        /* 0.4.1 QC HP per server: US jalan, Singapura jabat tangan tidak
           tembus sama sekali. Mesin dasar terbukti, jadi ini per server/
           port. Port alternatif BUKAN karangan: kode klien resmi
           ProtonVPN/android-app (AppConfigResponseTests, "deserialize
           real config" + legacy storage, commit c27fe28) mencatat
           WireGuard UDP [443, 88, 1224, 51820, 500, 4500] dari config
           API Proton; 53 dan 49976 TIDAK ada di sana, jadi tidak dipakai.
           Hanya dicoba bila port .conf termasuk himpunan resmi itu dan
           sebabnya jabat tangan tidak menjawab (bukan DNS/conf/port
           lokal), host yang sama persis, port .conf selalu pertama
           kecuali port yang terbukti jalan di sesi ini. MTU mesin sudah
           1280 bawaan (konservatif), IPv6 dual-stack diabaikan di dalam
           tunnel, DNS endpoint hanya sekali sebelum tunnel. */
        val resmi = listOf(443, 88, 1224, 51820, 500, 4500)
        val sidik = WgConf.tunnelHash(info.confText).orEmpty()
        val urutan = if (info.endpointPort in resmi) {
            (listOfNotNull(portJalan[sidik], info.endpointPort) + resmi).distinct()
        } else listOf(info.endpointPort)
        var h = 0L
        var sebabTerakhir = ""
        var kodeTerakhir = "ZV-WG-GAGAL"
        val dicoba = mutableListOf<Int>()
        for (portServer in urutan) {
            if (intentionalStop.get()) break
            dicoba += portServer
            val teks = if (portServer == info.endpointPort) info.confText else
                info.confText.replace(
                    Regex("(?im)^\\s*Endpoint\\s*=.*$"),
                    "Endpoint = ${info.endpointHost}:$portServer",
                )
            h = try {
                WgNative.start(teks, port)
            } catch (t: Throwable) {
                throw VpsTunnelException(
                    "Mesin WireGuard berhenti saat dinyalakan. Akun ditahan dan " +
                        "tidak dialihkan ke IP WiFi/Data Anda; coba lagi, dan " +
                        "perbarui aplikasi apabila terus berulang.",
                    t, "ZV-WG-MESIN",
                )
            }
            if (h != 0L) {
                if (sidik.isNotEmpty()) portJalan[sidik] = portServer
                TunnelLog.log(
                    "wg-jabat-tangan-berhasil port-server=$portServer " +
                        "percobaan=${dicoba.size} port-lokal=$port")
                break
            }
            sebabTerakhir = try {
                WgConf.redact(WgNative.lastError().trim())
            } catch (_: Throwable) { "" }
            val rendah = sebabTerakhir.lowercase()
            kodeTerakhir = when {
                "port lokal" in rendah -> "ZV-PORT-LOKAL-DIPAKAI"
                "diresolusi" in rendah -> "ZV-DNS-GAGAL"
                "tidak menjawab" in rendah -> "ZV-WG-TIDAK-MENJAWAB"
                "file" in rendah || "konfigurasi" in rendah -> "ZV-WG-CONF"
                else -> "ZV-WG-GAGAL"
            }
            // Sebab per profil di log diagnostik: jabat tangan vs DNS vs
            // conf vs port lokal, tanpa host/kunci/IP.
            TunnelLog.log(
                "wg-gagal port-server=$portServer kode=$kodeTerakhir port-lokal=$port")
            if (kodeTerakhir != "ZV-WG-TIDAK-MENJAWAB") break
        }
        if (h == 0L && !intentionalStop.get()) {
            val inti = when (kodeTerakhir) {
                "ZV-WG-TIDAK-MENJAWAB" ->
                    "Server WireGuard tidak menjawab jabat tangan" +
                        if (dicoba.size > 1)
                            " di semua port resmi yang dicoba (${dicoba.joinToString(", ")})"
                        else " di port ${dicoba.firstOrNull() ?: info.endpointPort}"
                "ZV-DNS-GAGAL" -> "Nama server WireGuard tidak dapat diselesaikan (DNS)"
                else -> sebabTerakhir.takeIf { it.isNotEmpty() }
                    ?.replaceFirstChar { it.uppercase() }
                    ?: "Server WireGuard tidak menjawab jabat tangan"
            }
            val jalan = if (kodeTerakhir == "ZV-WG-TIDAK-MENJAWAB")
                " Kemungkinan servernya penuh atau mati, UDP diblokir operator, " +
                    "file .conf kedaluwarsa, atau kunci yang sama sedang dipakai " +
                    "tunnel lain. Coba server lain atau unduh .conf baru berkunci berbeda."
            else " Periksa koneksi perangkat dan masa berlaku file .conf di akun VPN Anda."
            throw VpsTunnelException(
                inti.trimEnd('.') + "." + jalan +
                    " Akun ditahan dan tidak dialihkan ke IP WiFi/Data Anda.",
                code = kodeTerakhir,
            )
        }
        if (intentionalStop.get()) {
            try { WgNative.stop(h) } catch (_: Throwable) {}
            throw VpsTunnelException(
                "Sambungan WireGuard dibatalkan karena tunnel dimatikan.",
                code = "ZV-TUNNEL-DIBATALKAN",
            )
        }
        handle = h
        socksPort = port
        startWatchdog(h)
        return port
    }

    override fun stop() {
        intentionalStop.set(true)
        closeEverything()
    }

    private fun closeEverything() {
        val h = handle
        handle = 0L
        socksPort = -1
        watchdog?.interrupt()
        watchdog = null
        if (h != 0L) try { WgNative.stop(h) } catch (_: Throwable) {}
    }

    private fun failClosed(reason: String) {
        if (intentionalStop.get()) return
        closeEverything()
        if (listener != null && disconnectNotified.compareAndSet(false, true)) {
            listener.onDisconnected(reason, null)
        }
    }

    /**
     * UDP dapat mati diam-diam, dan di HP Owner memang begitu: Cek IP
     * lolos, tujuh menit kemudian tunnel jalan-tapi-mati, status masih
     * hijau karena watchdog lama baru bertindak sesudah jabat tangan
     * berumur 240 detik lebih.
     *
     * Sekarang dua bukti digabung supaya cepat tanpa berkedip:
     * WireGuard memperbarui jabat tangan sekitar tiap 120 detik selama
     * keepalive di bawah itu menyala, jadi umur melewati 190 detik
     * berarti server sudah tidak menjawab pembaruan. Itu belum cukup
     * untuk membunuh tunnel (HP baru bangun dari tidur terlihat sama),
     * jadi tunnel DIBUKTIKAN dulu dengan verifikator bersama: tembus =
     * dicatat terbukti dan dibiarkan, tidak tembus = ditutup total saat
     * itu juga dan manajer menyambung ulang. Tunnel ber-keepalive juga
     * dibuktikan ulang tiap empat menit, jadi hijau tidak pernah basi
     * dan kematian diam-diam ketahuan dalam hitungan menit, bukan saat
     * pengguna kebetulan menambah akun. Tanpa keepalive tunnel diam
     * memang sah; pemakaian berikutnya yang memverifikasinya.
     */
    private fun startWatchdog(h: Long) {
        val ka = info.persistentKeepalive
        val batas = when {
            ka <= 0 -> 0L
            ka < 120 -> 190L
            else -> ka.toLong() + 130L
        }
        watchdog = Thread({
            var probeTerakhirMs = 0L
            try {
                while (!intentionalStop.get() && handle == h) {
                    Thread.sleep(5_000)
                    if (intentionalStop.get() || handle != h) break
                    val hidup = try { WgNative.isRunning(h) } catch (_: Throwable) { false }
                    if (!hidup) {
                        TunnelLog.log("wg watchdog mesin-berhenti port=$socksPort")
                        failClosed("Tunnel WireGuard berhenti, menyambung ulang…")
                        break
                    }
                    if (batas <= 0) continue
                    val umur = try { WgNative.handshakeAgeSeconds(h) } catch (_: Throwable) { -1L }
                    val sekarang = System.currentTimeMillis()
                    val basi = umur > batas
                    val buktiTua = sekarang - lastVerifiedAtMs > 4 * 60_000L
                    if ((!basi && !buktiTua) || sekarang - probeTerakhirMs < 60_000) continue
                    probeTerakhirMs = sekarang
                    val port = socksPort
                    if (port <= 0) continue
                    TunnelLog.log(
                        "wg watchdog memeriksa sebab=${if (basi) "jabat-tangan-basi" else "bukti-tua"} " +
                            "umur=${umur}s batas=${batas}s port=$port"
                    )
                    try {
                        val r = IpCheck.verifyViaSocks(port)
                        markVerified(r.checkedAtMs)
                        TunnelLog.log("wg watchdog terbukti-tembus port=$port")
                    } catch (e: Exception) {
                        if (intentionalStop.get() || handle != h) break
                        val kode = (e as? IpCheckException)?.code ?: "ZV-TUNNEL-TIDAK-TEMBUS"
                        TunnelLog.log("wg watchdog tidak-tembus kode=$kode port=$port")
                        failClosed(
                            "Server WireGuard tidak lagi menjawab, " +
                                "menyambung ulang…"
                        )
                        break
                    }
                }
            } catch (_: InterruptedException) {
            }
        }, "wireguard-watchdog").apply { isDaemon = true; start() }
    }

    override fun checkEgressIp(): String {
        val port = socksPort
        if (port <= 0 || !running()) {
            throw VpsTunnelException("Jalur WireGuard tidak berjalan")
        }
        // Satu verifikator untuk semua jalur; keberhasilannya dicatat
        // sebagai bukti, bukan sekadar handle yang hidup.
        val r = try {
            IpCheck.verifyViaSocks(port)
        } catch (e: IpCheckException) {
            throw VpsTunnelException(
                "Tunnel WireGuard terhubung tetapi tidak terbukti tembus ke " +
                    "internet: " + (e.message ?: "pemeriksaan gagal") + ".",
                e, e.code,
            )
        }
        markVerified(r.checkedAtMs)
        return r.ip
    }

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }
}
