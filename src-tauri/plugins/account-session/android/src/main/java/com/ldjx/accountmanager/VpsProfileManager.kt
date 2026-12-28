package com.ldjx.accountmanager

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Profil VPS Zevu: banyak profil, tunnel per profil, port SOCKS
 * lokal tetap per profil supaya proxyUrl akun stabil.
 * Seluruh daftar profil (termasuk password/private key) disimpan sebagai
 * satu blob terenkripsi AES-GCM Android KeyStore (VpsCredentialVault).
 */
data class VpsProfile(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val username: String,
    val authType: String, // password | privateKey
    val password: String?,
    val privateKeyPem: String?,
    val passphrase: String?,
    val localPort: Int,
    val fingerprint: String?,
    val egressIp: String?,
    // ssh | socks5 | https | wireguard. Profil lama tidak punya kolom
    // ini dan selalu dibaca ssh, jadi profil Owner jalan apa adanya.
    val kind: String = "ssh",
    // WireGuard (21 Des 2026): isi file .conf milik pengguna, hanya
    // di blob terenkripsi yang sama dan tidak pernah keluar lewat
    // status profil. Host dan port profil adalah server dari file
    // tersebut; nama file dan DNS hanya keterangan yang aman tampil.
    val wgConf: String? = null,
    val wgFileName: String? = null,
    val wgDns: String? = null,
    // Lokasi keluar terakhir dari Cek IP (Hermes 23 Des 2026): zona
    // waktu otomatis mengikuti negara/kota IP ini, bukan ditebak.
    val egressCountry: String? = null,
    val egressCountryCode: String? = null,
    val egressCity: String? = null,
    val egressTimezone: String? = null,
)

object VpsProfileManager {
    private const val PREFS = "zevu_vps_profiles"
    private const val KEY = "profiles_encrypted_v1"
    private const val BASE_PORT = 18101

    // Batas atas sama dengan yang dikenali Rust sebagai akun VPS
    // (vps_socks_port_of: 18101..=18500). Port di luar itu akan
    // dianggap bukan VPS, jadi alokasi tidak boleh melewatinya.
    private const val MAX_PORT = 18500
    private const val PORTS_KEY = "port_allocations_v1"

    /** Bukti tembus semuda ini boleh dipakai lagi tanpa probe baru
     *  saat akun dibuka/ditambah; lebih tua dari itu DIBUKTIKAN lagi. */
    private const val VERIFY_SKIP_MS = 75_000L

    /** Hijau hanya untuk bukti semuda ini; sesudahnya status jujurnya
     *  "jalan, belum dicek lagi", bukan hijau basi. */
    private const val VERIFIED_FRESH_MS = 5 * 60_000L

    private val tunnels = ConcurrentHashMap<String, ZvRoute>()
    private val lastError = ConcurrentHashMap<String, String>()
    private val lastErrorCode = ConcurrentHashMap<String, String>()

    /** Kapan tunnel profil terakhir TERBUKTI tembus oleh verifikator
     *  bersama, dan IP keluar saat bukti itu diambil. Handle hidup
     *  bukan bukti; dua peta ini yang membedakannya di status. */
    private val verifiedAt = ConcurrentHashMap<String, Long>()
    private val lastHealthCheck = ConcurrentHashMap<String, Long>()
    private val healthChecking: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val verifiedIp = ConcurrentHashMap<String, String>()

    /** Sambung ulang yang tidak menyerah diam-diam: nomor percobaan
     *  dan waktu percobaan berikutnya tampil di status. */
    private val reconnectAttempt = ConcurrentHashMap<String, Int>()
    private val nextAttemptAt = ConcurrentHashMap<String, Long>()

    /** Naik tiap putus sengaja/hapus, supaya lingkaran sambung ulang
     *  lama yang sedang tidur tahu dirinya sudah tidak berlaku. */
    private val generations = ConcurrentHashMap<String, Int>()

    /** Pendengar putus tunnel buat kunci halaman (0.4.2). Penanda
     *  merah/hijau boleh digambar ulang empat detik sekali, tetapi
     *  layar yang masih bisa diketuk sesudah tunnel ditutup adalah
     *  jendela ketuk yang nyata di HP Owner: pesawat dimatikan,
     *  tunnel menyambung lagi di latar, kode terkirim sebelum
     *  penanda sempat hijau. Pendengar dikabari sesudah tunnel
     *  benar-benar dilepas, dari thread mana pun dan kadang di bawah
     *  kunci sambung profil, jadi pendengar wajib hanya menitip
     *  pekerjaannya ke layar. */
    private val tunnelDownListeners = java.util.concurrent.CopyOnWriteArrayList<(String) -> Unit>()

    fun addTunnelDownListener(listener: (String) -> Unit) {
        if (listener !in tunnelDownListeners) tunnelDownListeners.add(listener)
    }

    fun removeTunnelDownListener(listener: (String) -> Unit) {
        tunnelDownListeners.remove(listener)
    }

    private fun kabariTunnelPutus(id: String) {
        for (listener in tunnelDownListeners) {
            try { listener(id) } catch (_: Exception) {}
        }
    }

    /** Port SOCKS profil tidak pernah diwarisi profil lain (port
     *  profil yang dihapus pensiun selamanya), jadi pasangan port ke
     *  id ini tidak bisa basi. Tanpa ingatan ini status rapat kunci
     *  halaman harus membuka dan mendekripsi seluruh daftar profil
     *  tiap poll. */
    private val idByPort = ConcurrentHashMap<Int, String>()

    /** Verifikasi tunnel yang baru dinyalakan gagal; pemanggil boleh
     *  menyalakan ulang sekali, bukan menyerah pada tembakan pertama. */
    private class VerifyFailed(val error: VpsTunnelException) : Exception()

    private fun tag(id: String, kind: String) = "profil=${id.take(8)} jenis=$kind"

    /** Pesan dari jalur lama yang masih menyelipkan sebab mentah Java
     *  di dalam kurung dibersihkan di pintu terakhir ini, supaya tidak
     *  ada "failed to connect to ..." yang sampai ke layar. */
    private fun bersihPesan(raw: String): String {
        if (raw.startsWith("Start dibatalkan")) {
            return "Sambungan dibatalkan karena tunnel dimatikan."
        }
        val tanda = listOf(
            "econn", "enet", "ehost", "etimedout", "failed to connect",
            "connection refused", "read timed out", "socket",
            "unable to resolve", "no route to host", "unreachable",
            "exception", "127.0.0.1:9",
        )
        return Regex(""" \(([^)]*)\)""").replace(raw) { m ->
            if (tanda.any { it in m.groupValues[1].lowercase() }) "" else m.value
        }.replace(" .", ".").trim()
    }

    /** Semua kegagalan keluar dari manajer sebagai pesan manusia berkode. */
    private fun manusia(e: Exception): VpsTunnelException = when (e) {
        is VpsTunnelException -> {
            val bersih = bersihPesan(e.message ?: "Sambungan tunnel gagal.")
            if (bersih == e.message) e else VpsTunnelException(bersih, e, e.code)
        }
        is IpCheckException -> VpsTunnelException(
            "Tunnel terhubung tetapi tidak terbukti tembus ke internet: " +
                (e.message ?: "pemeriksaan gagal") + ". Akun ditahan dan tidak " +
                "dialihkan ke IP WiFi/Data Anda.",
            e, e.code,
        )
        else -> VpsTunnelException(
            "Sambungan tunnel gagal. Periksa koneksi perangkat dan profil " +
                "ini, lalu coba lagi. Akun ditahan dan tidak dialihkan ke IP " +
                "WiFi/Data Anda.",
            e, "ZV-TUNNEL-GAGAL",
        )
    }

    private fun catatGagal(id: String, e: VpsTunnelException) {
        lastError[id] = e.message ?: "Gagal terhubung"
        lastErrorCode[id] = e.code
    }

    private fun verifiedAtOf(id: String): Long = maxOf(
        verifiedAt[id] ?: 0L,
        (tunnels[id] as? WgRoute)?.lastVerifiedAtMs ?: 0L,
    )

    private fun terbuktiSegar(id: String): Boolean {
        val bukti = verifiedAtOf(id)
        return bukti > 0 &&
            System.currentTimeMillis() - bukti in 0..VERIFIED_FRESH_MS
    }

    private fun tutupTunnel(id: String, tunnel: ZvRoute) {
        tunnels.remove(id, tunnel)
        verifiedAt.remove(id)
        verifiedIp.remove(id)
        try { tunnel.stop() } catch (_: Exception) {}
        kabariTunnelPutus(id)
    }

    /** Bukti tembus dicatat satu tempat: status, IP profil, host key. */
    private fun catatTerbukti(
        context: Context, p: VpsProfile, ip: String, atMs: Long, tunnel: ZvRoute,
    ) {
        verifiedAt[p.id] = atMs
        verifiedIp[p.id] = ip
        (tunnel as? WgRoute)?.markVerified(atMs)
        lastError.remove(p.id)
        lastErrorCode.remove(p.id)
        reconnectAttempt.remove(p.id)
        nextAttemptAt.remove(p.id)
        val fp = tunnel.hostKeyFingerprint()
        if (p.egressIp != ip || (fp != null && fp != p.fingerprint)) {
            synchronized(this) {
                persist(context, list(context).map {
                    if (it.id == p.id) it.copy(
                        fingerprint = fp ?: it.fingerprint, egressIp = ip,
                    ) else it
                })
            }
        }
    }

    /** Profil yang SEHARUSNYA nyala: pernah dihubungkan/dipakai dan tidak
     *  diputus sengaja. Hanya ini yang disambung ulang otomatis. */
    private val desired: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val reconnecting: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Diputus sengaja di sesi ini. Statusnya MERAH putus, bukan abu
     *  "belum dicek" (video HP Owner: sesudah Putus statusnya abu). */
    private val stopped: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Tes fail-closed per profil: id -> kedaluwarsa (ms). HANYA di memori.
     *  Selama jalan, sambungan SSH diarahkan ke 127.0.0.1:9 (port tertutup
     *  di HP ini sendiri), jadi tunnel beneran gagal nyala lewat jalur
     *  jaringan yang sama, tanpa mematikan server, tanpa mengubah profil
     *  tersimpan, dan tanpa satu byte pun ke server asli. Mati sendiri
     *  sesudah 15 menit, atau saat tes diselesaikan. */
    private val failClosedUntil = ConcurrentHashMap<String, Long>()

    fun failClosedTestOn(id: String): Boolean {
        val until = failClosedUntil[id] ?: return false
        if (System.currentTimeMillis() > until) {
            // Kedaluwarsa sendiri pun mengakhiri tes bersih (QC cf):
            // bendera dicabut DAN jalur yang sama disambung kembali,
            // bukan dibiarkan mati merah sampai akun kebetulan dibuka.
            if (failClosedUntil.remove(id, until)) {
                lastError.remove(id)
                scheduleReconnect(id)
            }
            return false
        }
        return true
    }

    fun setFailClosedTest(context: Context, id: String, enabled: Boolean) {
        appContext = context.applicationContext
        if (enabled) {
            failClosedUntil[id] = System.currentTimeMillis() + 15 * 60_000L
            // Tunnel yang sedang jalan ditutup bersih (SOCKS tertutup =
            // fail-closed), dan profil tetap "seharusnya nyala" supaya
            // statusnya merah dan akunnya beneran ditahan saat dibuka.
            desired.add(id)
            stopped.remove(id)
            tunnels[id]?.let { tutupTunnel(id, it) }
            verifiedAt.remove(id)
            verifiedIp.remove(id)
            lastError[id] = "Tes fail-closed sedang berlangsung"
            lastErrorCode[id] = "ZV-TES-FAIL-CLOSED"
        } else {
            failClosedUntil.remove(id)
            lastError.remove(id)
            // QC cf (video HP Owner): Selesai Tes dulu cuma mencabut
            // bendera; tunnel tetap mati dan status merah padahal
            // membuka akun menyambungnya sendiri. Layar menyambung
            // sekarang juga supaya hasilnya kelihatan, dan jaring ini
            // menjaga jalur yang sama tetap diusahakan ulang dengan
            // backoff kalau percobaan itu gagal atau layar sudah pergi.
            // Fail-closed utuh: selama belum nyala SOCKS tertutup dan
            // tidak ada fallback WiFi/Data di mana pun.
            scheduleReconnect(id)
        }
    }
    private val connectLocks = ConcurrentHashMap<String, Any>()
    @Volatile private var appContext: Context? = null
    @Volatile private var networkWatchOn = false
    @Volatile private var lastNetwork: Network? = null
    @Volatile private var networkSeen = false

    @Synchronized
    fun list(context: Context): List<VpsProfile> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stored = prefs.getString(KEY, null) ?: return emptyList()
        val arr = JSONArray(VpsCredentialVault.decrypt(stored))
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            VpsProfile(
                id = o.getString("id"),
                name = o.getString("name"),
                host = o.getString("host"),
                port = o.optInt("port", 22),
                username = o.getString("username"),
                authType = o.optString("authType", "password"),
                password = if (o.isNull("password")) null else o.optString("password"),
                privateKeyPem = if (o.isNull("privateKeyPem")) null else o.optString("privateKeyPem"),
                passphrase = if (o.isNull("passphrase")) null else o.optString("passphrase"),
                localPort = o.getInt("localPort"),
                fingerprint = if (o.isNull("fingerprint")) null else o.optString("fingerprint"),
                egressIp = if (o.isNull("egressIp")) null else o.optString("egressIp"),
                kind = o.optString("kind", "ssh")
                    .takeIf { it == "socks5" || it == "https" || it == "wireguard" } ?: "ssh",
                wgConf = if (o.isNull("wgConf")) null else o.optString("wgConf").takeIf { it.isNotBlank() },
                wgFileName = if (o.isNull("wgFileName")) null else o.optString("wgFileName").takeIf { it.isNotBlank() },
                wgDns = if (o.isNull("wgDns")) null else o.optString("wgDns").takeIf { it.isNotBlank() },
                egressCountry = if (o.isNull("egressCountry")) null else o.optString("egressCountry").takeIf { it.isNotBlank() },
                egressCountryCode = if (o.isNull("egressCountryCode")) null else o.optString("egressCountryCode").takeIf { it.isNotBlank() },
                egressCity = if (o.isNull("egressCity")) null else o.optString("egressCity").takeIf { it.isNotBlank() },
                egressTimezone = if (o.isNull("egressTimezone")) null else o.optString("egressTimezone").takeIf { it.isNotBlank() },
            )
        }
    }

    @Synchronized
    private fun persist(context: Context, profiles: List<VpsProfile>) {
        val arr = JSONArray()
        for (p in profiles) {
            arr.put(JSONObject().apply {
                put("id", p.id); put("name", p.name); put("host", p.host)
                put("port", p.port); put("username", p.username)
                put("authType", p.authType)
                put("password", p.password ?: JSONObject.NULL)
                put("privateKeyPem", p.privateKeyPem ?: JSONObject.NULL)
                put("passphrase", p.passphrase ?: JSONObject.NULL)
                put("localPort", p.localPort)
                put("fingerprint", p.fingerprint ?: JSONObject.NULL)
                put("egressIp", p.egressIp ?: JSONObject.NULL)
                put("kind", p.kind)
                put("wgConf", p.wgConf ?: JSONObject.NULL)
                put("wgFileName", p.wgFileName ?: JSONObject.NULL)
                put("wgDns", p.wgDns ?: JSONObject.NULL)
                put("egressCountry", p.egressCountry ?: JSONObject.NULL)
                put("egressCountryCode", p.egressCountryCode ?: JSONObject.NULL)
                put("egressCity", p.egressCity ?: JSONObject.NULL)
                put("egressTimezone", p.egressTimezone ?: JSONObject.NULL)
                put("egressCountry", p.egressCountry ?: JSONObject.NULL)
                put("egressCountryCode", p.egressCountryCode ?: JSONObject.NULL)
                put("egressCity", p.egressCity ?: JSONObject.NULL)
                put("egressTimezone", p.egressTimezone ?: JSONObject.NULL)
            })
        }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, VpsCredentialVault.encrypt(arr.toString())).apply()
    }

    /** Profil WireGuard dirapikan dari file .conf-nya sendiri, bukan
     *  dari kolom layar: server, port, dan DNS dibaca ulang di sini,
     *  file rusak ditolak dengan pesan manusia, dan kredensial jenis
     *  lain tidak ditinggalkan di penyimpanan. Edit tanpa file baru
     *  mempertahankan file tersimpan; kuncinya tidak pernah tampil.
     *  Jenis lain selalu membuang file .conf lama. */
    private fun normalized(input: VpsProfile, old: VpsProfile?): VpsProfile {
        if (input.kind != "wireguard") {
            return input.copy(wgConf = null, wgFileName = null, wgDns = null)
        }
        val baru = input.wgConf?.takeIf { it.isNotBlank() }
        val conf = baru ?: old?.takeIf { it.kind == "wireguard" }?.wgConf
            ?: throw VpsTunnelException(
                "File .conf WireGuard belum dipilih. Ketuk Pilih File .conf, " +
                    "lalu pilih file yang diunduh dari akun VPN Anda."
            )
        val info = WgConf.parse(conf)
        return input.copy(
            host = info.endpointHost, port = info.endpointPort,
            username = "", authType = "wireguard",
            password = null, privateKeyPem = null, passphrase = null,
            fingerprint = null,
            wgConf = info.confText,
            wgFileName = (if (baru != null) input.wgFileName else old?.wgFileName)
                ?.trim()?.takeIf { it.isNotEmpty() },
            wgDns = info.dns,
            // File baru dapat menunjuk server lain: IP keluar lama tidak
            // boleh tampil seolah masih terbukti.
            egressIp = if (baru != null && baru.trim() != old?.wgConf?.trim()) null
                else input.egressIp ?: old?.egressIp,
        )
    }

    /**
     * Identitas profil bukan portnya (0.4.1). Dulu port profil yang
     * dihapus dipakai ulang profil berikutnya, jadi akun lama yang
     * proxy-nya menunjuk port itu diam-diam pindah negara ke server
     * profil baru. Sekarang alokasi id -> port disimpan persisten dan
     * port profil yang dihapus PENSIUN selamanya: akun lama ditahan
     * dengan pesan "profil telah dihapus", tidak pernah keluar lewat
     * negara lain. Profil yang sudah ada dicatat apa adanya.
     */
    private fun alokasi(context: Context): MutableMap<String, Int> {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(PORTS_KEY, null) ?: return mutableMapOf()
        val out = mutableMapOf<String, Int>()
        try {
            val o = JSONObject(raw)
            for (k in o.keys()) out[k] = o.getInt(k)
        } catch (_: Exception) {
            // Rusak = mulai dari profil yang ada; alokasi di bawah
            // mencatat ulang semuanya sebelum memberi port baru.
        }
        return out
    }

    private fun simpanAlokasi(context: Context, a: Map<String, Int>) {
        val o = JSONObject()
        for ((k, v) in a) o.put(k, v)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(PORTS_KEY, o.toString()).apply()
    }

    /** Catat profil yang ada, kembalikan port tetap [id] (lama atau baru). */
    private fun portUntuk(context: Context, profiles: List<VpsProfile>, id: String): Int {
        val a = alokasi(context)
        var berubah = false
        for (p in profiles) if (p.id !in a) { a[p.id] = p.localPort; berubah = true }
        a[id]?.let {
            if (berubah) simpanAlokasi(context, a)
            return it
        }
        val terpakai = a.values.toSet() + profiles.map { it.localPort }.toSet()
        val port = (BASE_PORT..MAX_PORT).firstOrNull { it !in terpakai }
            ?: throw VpsTunnelException(
                "Port lokal profil sudah habis karena port profil yang dihapus " +
                    "sengaja tidak dipakai ulang agar akun lama tidak pindah " +
                    "negara. Profil baru belum dapat dibuat pada versi ini.",
                code = "ZV-PORT-HABIS",
            )
        a[id] = port
        simpanAlokasi(context, a)
        return port
    }

    /** Apa pun yang menentukan ke mana dan dengan kunci apa tunnel
     *  menyambung. Nama, nama berkas, dan DNS tampilan tidak termasuk. */
    private fun sambunganBerubah(a: VpsProfile, b: VpsProfile): Boolean =
        a.kind != b.kind || a.host != b.host || a.port != b.port ||
            a.username != b.username || a.authType != b.authType ||
            a.password != b.password || a.privateKeyPem != b.privateKeyPem ||
            a.passphrase != b.passphrase || a.fingerprint != b.fingerprint ||
            a.wgConf != b.wgConf

    /** Simpan profil baru/edit. Kredensial kosong saat edit = pertahankan lama. */
    @Synchronized
    fun save(context: Context, input: VpsProfile): VpsProfile {
        val profiles = list(context).toMutableList()
        val idx = profiles.indexOfFirst { it.id == input.id }
        val sebelum = profiles.getOrNull(idx)
        val input = normalized(input, sebelum)
        var saved = if (idx >= 0) {
            val old = profiles[idx]
            input.copy(
                localPort = old.localPort,
                // Proxy tanpa username memang tanpa login: password lama
                // tidak ditinggalkan di penyimpanan.
                password = if (input.kind == "wireguard" ||
                        (input.kind != "ssh" && input.username.isBlank())) null
                    else input.password?.takeIf { it.isNotEmpty() } ?: old.password,
                privateKeyPem = if (input.kind == "wireguard") null
                    else input.privateKeyPem?.takeIf { it.isNotBlank() } ?: old.privateKeyPem,
                passphrase = if (input.kind == "wireguard") null
                    else input.passphrase?.takeIf { it.isNotEmpty() } ?: old.passphrase,
                fingerprint = if (input.kind == "wireguard") null
                    else input.fingerprint ?: old.fingerprint,
                egressIp = if (input.kind != old.kind) null
                    else if (input.kind == "wireguard") input.egressIp
                    else input.egressIp ?: old.egressIp,
            ).also { profiles[idx] = it }
        } else {
            val idBaru = if (input.id.isBlank()) UUID.randomUUID().toString() else input.id
            input.copy(
                id = idBaru,
                // Port persisten per id; port pensiunan tidak dipakai ulang.
                localPort = portUntuk(context, profiles, idBaru),
            ).also { profiles.add(it) }
        }
        // Host, server, port, user, atau kunci berganti = IP keluar lama
        // tidak lagi terbukti untuk sambungan yang baru.
        val berubah = sebelum != null && sambunganBerubah(sebelum, saved)
        if (berubah) {
            saved = saved.copy(egressIp = null)
            profiles[idx] = saved
        }
        persist(context, profiles)
        if (berubah) {
            // Tunnel lama ditutup saat itu juga, apa pun jenisnya: dulu
            // hanya ganti jenis/.conf yang menutup, jadi edit host atau
            // kunci SSH/proxy membiarkan akun terus keluar lewat server
            // lama. SOCKS tertutup berarti akun ditahan, lalu jalur baru
            // disambung ulang apabila profil memang seharusnya aktif.
            TunnelLog.init(context)
            TunnelLog.log("edit-sambungan tunnel-lama-ditutup ${tag(saved.id, saved.kind)}")
            tunnels[saved.id]?.let { tutupTunnel(saved.id, it) }
            verifiedAt.remove(saved.id)
            verifiedIp.remove(saved.id)
            lastError.remove(saved.id)
            lastErrorCode.remove(saved.id)
            if (saved.id in desired) {
                appContext = context.applicationContext
                scheduleReconnect(saved.id)
            }
        }
        return saved
    }

    @Synchronized
    fun delete(context: Context, id: String) {
        // Portnya dicatat pensiun DULU, baru profilnya hilang, supaya
        // profil berikutnya tidak pernah mewarisi port dan akun lama
        // tidak pindah negara diam-diam.
        val profiles = list(context)
        if (profiles.any { it.id == id }) portUntuk(context, profiles, id)
        disconnect(id)
        stopped.remove(id)
        failClosedUntil.remove(id)
        lastError.remove(id)
        lastErrorCode.remove(id)
        TunnelLog.init(context)
        TunnelLog.log("profil-dihapus port-pensiun profil=${id.take(8)}")
        persist(context, profiles.filter { it.id != id })
    }

    fun profile(context: Context, id: String): VpsProfile? = list(context).firstOrNull { it.id == id }

    fun profileByLocalPort(context: Context, localPort: Int): VpsProfile? =
        list(context).firstOrNull { it.localPort == localPort }

    /** Zona jalur profil ini untuk SEMUA negara VPS/WireGuard
     *  (QC HP 23 Des: Los Angeles kosong, Jepang terisi): egress
     *  Cek IP dulu, lalu kota, kode negara, terakhir nama/negara
     *  profil. Cermin zvProfileTimezone di frontend. */
    fun zonaJalur(context: Context, localPort: Int): String {
        val p = profileByLocalPort(context, localPort) ?: return ""
        return zonaDariProfil(p)
    }

    fun zonaDariProfil(p: VpsProfile): String {
        val valid = Regex("^[A-Za-z_]+/[A-Za-z0-9_+-]+(/[A-Za-z0-9_+-]+)?$")
        p.egressTimezone?.takeIf { valid.matches(it) || it == "UTC" }?.let { return it }
        val sumber = listOfNotNull(p.egressCountry, p.egressCity,
            p.egressCountryCode, p.name, p.wgFileName)
            .joinToString(" ").lowercase()
        val kota = listOf(
            Regex("new ?york|virginia|ashburn|miami|atlanta|boston") to "America/New_York",
            Regex("chicago|dallas|texas|houston") to "America/Chicago",
            Regex("denver|phoenix|utah|salt ?lake") to "America/Denver",
            Regex("los ?angeles|california|san ?jose|san ?francisco|seattle|oregon") to "America/Los_Angeles",
            Regex("vancouver|british ?columbia") to "America/Vancouver",
            Regex("montreal|toronto|ottawa") to "America/Toronto",
            Regex("perth") to "Australia/Perth",
        )
        for ((re, tz) in kota) if (re.containsMatchIn(sumber)) return tz
        val kode = (p.egressCountryCode ?: "").trim().uppercase()
        val perKode = mapOf("JP" to "Asia/Tokyo", "SG" to "Asia/Singapore", "ID" to "Asia/Jakarta",
            "KR" to "Asia/Seoul", "HK" to "Asia/Hong_Kong", "IN" to "Asia/Kolkata",
            "AE" to "Asia/Dubai", "AU" to "Australia/Sydney", "NL" to "Europe/Amsterdam",
            "DE" to "Europe/Berlin", "FR" to "Europe/Paris", "GB" to "Europe/London",
            "CH" to "Europe/Zurich", "CA" to "America/Toronto", "BR" to "America/Sao_Paulo",
            "US" to "America/New_York")
        perKode[kode]?.let { return it }
        val negara = listOf(
            Regex("\\b(jp|japan|jepang|tokyo|osaka)\\b") to "Asia/Tokyo",
            Regex("\\b(sg|singapore|singapura)\\b") to "Asia/Singapore",
            Regex("\\b(id|indonesia|jakarta)\\b") to "Asia/Jakarta",
            Regex("\\b(kr|korea|seoul)\\b") to "Asia/Seoul",
            Regex("\\b(hk|hong ?kong)\\b") to "Asia/Hong_Kong",
            Regex("\\b(in|india|mumbai|delhi)\\b") to "Asia/Kolkata",
            Regex("\\b(ae|dubai)\\b") to "Asia/Dubai",
            Regex("\\b(au|australia|sydney|melbourne)\\b") to "Australia/Sydney",
            Regex("\\b(nl|netherlands|belanda|amsterdam)\\b") to "Europe/Amsterdam",
            Regex("\\b(de|germany|jerman|frankfurt|berlin)\\b") to "Europe/Berlin",
            Regex("\\b(fr|france|prancis|paris)\\b") to "Europe/Paris",
            Regex("\\b(gb|uk|united kingdom|inggris|london)\\b") to "Europe/London",
            Regex("\\b(ch|switzerland|swiss|zurich)\\b") to "Europe/Zurich",
            Regex("\\b(ca|canada|kanada)\\b") to "America/Toronto",
            Regex("\\b(br|brazil|brasil|sao ?paulo)\\b") to "America/Sao_Paulo",
            Regex("\\b(us|usa|united states|amerika)\\b") to "America/New_York",
        )
        for ((re, tz) in negara) if (re.containsMatchIn(sumber)) return tz
        return ""
    }

    private fun configOf(p: VpsProfile) = VpsTunnelConfig(
        host = p.host,
        port = p.port,
        username = p.username,
        auth = if (p.authType == "privateKey") {
            VpsAuth.PrivateKey(p.privateKeyPem.orEmpty(), p.passphrase)
        } else {
            VpsAuth.Password(p.password.orEmpty())
        },
        pinnedFingerprintSha256 = p.fingerprint,
        trustOnFirstUse = p.fingerprint.isNullOrBlank(),
        preferredSocksPort = p.localPort,
    )

    fun isConnected(id: String): Boolean = tunnels[id]?.running() == true

    fun isConnectedByPort(context: Context, localPort: Int): Boolean =
        profileByLocalPort(context, localPort)?.let { isConnected(it.id) } == true

    /** 0.4.1: dasar HIJAU penanda native. Jalan saja tidak cukup —
     *  tunnel jalan-tapi-mati hijau persis begitu di HP 21 Des. Hijau
     *  hanya bukti tembus <=5 menit (verified/tunnelState yang sama
     *  dengan statusJson). */
    fun isVerifiedByPort(context: Context, localPort: Int): Boolean =
        profileByLocalPort(context, localPort)?.let {
            isConnected(it.id) && terbuktiSegar(it.id)
        } == true

    /** Keadaan tunnel satu port untuk kunci halaman: id profilnya,
     *  jalan atau tidak, dan terbukti segar atau tidak, dari peta
     *  yang sama persis dengan penanda merah/kuning/hijau. Tunnel
     *  baru hanya masuk peta sesudah verifikasinya lolos, jadi
     *  sambung ulang yang listener SOCKS-nya sudah terbuka tetapi
     *  belum terbukti terbaca tidak jalan dan tidak terbukti di
     *  sini. Profil sudah dihapus = tidak jalan, tidak terbukti. */
    data class RouteStatus(val id: String?, val jalan: Boolean, val terbukti: Boolean)

    fun statusByPort(context: Context, localPort: Int): RouteStatus {
        val id = idByPort[localPort]
            ?: profileByLocalPort(context, localPort)?.id?.also { idByPort[localPort] = it }
            ?: return RouteStatus(null, jalan = false, terbukti = false)
        val jalan = isConnected(id)
        val segar = jalan && terbuktiSegar(id)
        // Health check tunnel berkala (23 Des): halaman terbuka
        // memoll status ini 400ms. Bukti basi >5 menit pada tunnel
        // yang jalan memicu verifikasi ulang di latar walau jaringan
        // perangkat sehat; tunnel mati diam-diam ditutup verifikator
        // (fail-closed) dan kunci halaman naik dari kabar putusnya.
        if (jalan && !segar && desired.contains(id) && !failClosedTestOn(id)) {
            val kini = System.currentTimeMillis()
            val terakhir = lastHealthCheck[id] ?: 0L
            if (kini - terakhir > 60_000L && healthChecking.add(id)) {
                lastHealthCheck[id] = kini
                val ctx = context.applicationContext
                Thread {
                    try { connect(ctx, id) } catch (_: Exception) {}
                    healthChecking.remove(id)
                }.start()
            }
        }
        return RouteStatus(id, jalan, segar)
    }

    /**
     * Blocking, panggil dari thread IO. Mengembalikan IP keluar yang
     * TERBUKTI, bukan sekadar tunnel yang handle-nya hidup.
     *
     * Kejadian HP 21 Des 2026 yang diperbaiki di sini: Cek IP lolos,
     * tujuh menit kemudian Tambah Akun gagal pada tunnel yang sama
     * karena tunnel jalan-tapi-mati hanya melempar exception, tidak
     * pernah ditutup, tidak pernah dinyalakan ulang, dan statusnya
     * tetap hijau. Sekarang setiap jalur (sambung, tambah akun, buka
     * akun, Room Chat, Cek IP, tes) melewati verifikator yang sama,
     * dan verifikasi yang gagal pada tunnel yang sedang jalan menutup
     * tunnel itu lalu menyalakannya ulang sekali saat itu juga.
     */
    /** QC 0.4.7: Hubungkan/Sambung Lagi dari ketukan Owner adalah
     *  SATU percobaan berbatas 15 detik untuk semua negara/jalur.
     *  Habis waktu atau dibatalkan = berhenti jujur + akun ditahan,
     *  bukan lingkaran menyambung selamanya. Sambung ulang otomatis
     *  hanya untuk tunnel yang tadinya nyala lalu putus sendiri. */
    fun connectManual(context: Context, id: String): String =
        connect(context, id, manual = true,
            deadlineMs = System.currentTimeMillis() + 15_000L)

    fun connect(
        context: Context, id: String,
        manual: Boolean = false, deadlineMs: Long = Long.MAX_VALUE,
    ): String {
        TunnelLog.init(context)
        desired.add(id)
        stopped.remove(id)
        watchNetwork(context)
        val generasi = generations[id] ?: 0
        try {
            return synchronized(connectLocks.getOrPut(id) { Any() }) {
                connectLocked(context, id, deadlineMs, generasi)
            }
        } catch (e: Exception) {
            val dibatalkan = (generations[id] ?: 0) != generasi
            if (manual || dibatalkan) {
                // Berhenti total: tidak ada percobaan latar sesudah
                // batas waktu/batal. Akun tetap ditahan fail-closed
                // sampai Owner mengetuk Sambung Lagi/Hubungkan.
                desired.remove(id)
                reconnecting.remove(id)
                nextAttemptAt.remove(id)
            } else if (!failClosedTestOn(id)) {
                scheduleReconnect(id)
            }
            throw e
        }
    }

    private fun cekBatalAtauWaktu(id: String, deadlineMs: Long, generasi: Int) {
        if ((generations[id] ?: 0) != generasi) throw VpsTunnelException(
            "Penyambungan jalur dibatalkan. Akun ditahan dan tidak " +
                "dialihkan ke IP WiFi/Data Anda.",
            code = "ZV-SAMBUNG-BATAL",
        )
        if (System.currentTimeMillis() >= deadlineMs) throw VpsTunnelException(
            "Jalur tidak tersambung dalam 15 detik, sehingga " +
                "penyambungan dihentikan. Akun ditahan dan tidak " +
                "dialihkan ke IP WiFi/Data Anda.",
            code = "ZV-TUNNEL-WAKTU-HABIS",
        )
    }

    private fun sisaBudget(deadlineMs: Long): Long =
        if (deadlineMs == Long.MAX_VALUE) 24_000L
        else (deadlineMs - System.currentTimeMillis()).coerceAtLeast(1_500L)

    private fun connectLocked(
        context: Context, id: String,
        deadlineMs: Long = Long.MAX_VALUE, generasi: Int = generations[id] ?: 0,
    ): String {
        val p = profile(context, id) ?: throw VpsTunnelException(
            "Profil VPS tidak ditemukan.", code = "ZV-PROFIL-HILANG"
        )
        try {
            var restartDipakai = false
            val jalan = tunnels[id]
            if (jalan != null && jalan.running()) {
                val bukti = verifiedAtOf(id)
                val umur = System.currentTimeMillis() - bukti
                val ipBukti = verifiedIp[id] ?: p.egressIp
                if (bukti > 0 && umur in 0..VERIFY_SKIP_MS && ipBukti != null) {
                    return ipBukti
                }
                cekBatalAtauWaktu(id, deadlineMs, generasi)
                try {
                    return verifyTunnel(context, p, jalan, sisaBudget(deadlineMs))
                } catch (e: Exception) {
                    // Jalan-tapi-mati: ditutup total (fail-closed) lalu
                    // dinyalakan ulang di bawah, sekali, sekarang juga.
                    TunnelLog.log(
                        "verifikasi-gagal tunnel-ditutup ${tag(id, p.kind)} " +
                            "kode=${manusia(e).code}"
                    )
                    restartDipakai = true
                    tutupTunnel(id, jalan)
                }
            } else if (jalan != null) {
                tutupTunnel(id, jalan)
            }
            while (true) {
                cekBatalAtauWaktu(id, deadlineMs, generasi)
                try {
                    return startAndVerifyLocked(context, p, deadlineMs, generasi)
                } catch (g: VerifyFailed) {
                    if (restartDipakai) throw g.error
                    restartDipakai = true
                    TunnelLog.log(
                        "tunnel-baru-tidak-tembus restart-sekali ${tag(id, p.kind)} " +
                            "kode=${g.error.code}"
                    )
                }
            }
        } catch (e: Exception) {
            val h = manusia(e)
            catatGagal(id, h)
            TunnelLog.log("sambung-gagal ${tag(id, p.kind)} kode=${h.code}")
            throw h
        }
    }

    /** Buktikan tunnel yang sedang jalan tembus, hanya lewat SOCKS-nya. */
    private fun verifyTunnel(
        context: Context, p: VpsProfile, tunnel: ZvRoute,
        budgetMs: Long = 24_000L,
    ): String {
        val r = IpCheck.verifyViaSocks(p.localPort, budgetMs)
        if (!tunnel.running()) {
            throw VpsTunnelException(
                "Tunnel terputus selama pemeriksaan, sehingga hasilnya " +
                    "dibatalkan dan akun ditahan.",
                code = "ZV-TUNNEL-TERPUTUS",
            )
        }
        catatTerbukti(context, p, r.ip, r.checkedAtMs, tunnel)
        TunnelLog.log("terbukti-tembus ${tag(p.id, p.kind)} port=${p.localPort}")
        return r.ip
    }

    /** Nyalakan tunnel baru lalu BUKTIKAN; belum terbukti = belum terpasang. */
    private fun startAndVerifyLocked(
        context: Context, p: VpsProfile,
        deadlineMs: Long = Long.MAX_VALUE, generasi: Int = generations[p.id] ?: 0,
    ): String {
        val id = p.id
        val underTest = failClosedTestOn(id)
        var tunnelRef: ZvRoute? = null
        val listener = object : VpsTunnelListener {
            override fun onDisconnected(reason: String, cause: Throwable?) {
                // Callback tunnel lama tidak boleh menimpa tunnel baru.
                val kini = tunnels[id]
                if (kini != null && kini !== tunnelRef) return
                lastError[id] = reason
                lastErrorCode[id] = "ZV-TUNNEL-TERPUTUS"
                verifiedAt.remove(id)
                verifiedIp.remove(id)
                TunnelLog.log("tunnel-terputus ${tag(id, p.kind)}")
                // SOCKS sudah tertutup jalur (fail-closed) sebelum callback
                // ini; sambung ulang di latar kalau memang seharusnya nyala.
                kabariTunnelPutus(id)
                scheduleReconnect(id)
            }
        }
        // Tes fail-closed sama untuk semua jenis: SSH dan proxy
        // diarahkan ke port tertutup di HP ini sendiri, WireGuard
        // ditahan sebelum mesin disentuh. Server asli tidak dihubungi.
        val tunnel: ZvRoute = if (p.kind == "wireguard") {
            val conf = p.wgConf ?: throw VpsTunnelException(
                "File .conf profil ini tidak tersedia, sehingga akun " +
                    "ditahan. Ubah profil tersebut di menu VPS, lalu pilih " +
                    "file .conf kembali.",
                code = "ZV-WG-CONF",
            )
            WgRoute(WgConf.parse(conf), p.localPort, listener, heldForTest = underTest)
        } else if (p.kind == "ssh") {
            val config = if (underTest) configOf(p).copy(host = "127.0.0.1", port = 9)
                else configOf(p)
            VpsTunnel(context.applicationContext, config, listener)
        } else {
            ProxyRoute(
                p.kind, if (underTest) "127.0.0.1" else p.host,
                if (underTest) 9 else p.port, p.username, p.password,
                p.localPort, listener,
            )
        }
        tunnelRef = tunnel
        try {
            TunnelLog.log("menyalakan ${tag(id, p.kind)} port=${p.localPort}")
            val port = tunnel.start()
            // 0.2.2 race: tes fail-closed bisa diaktifkan SELAGI connect ini
            // jalan. Cek ulang flag sesudah start — tunnel asli tidak pernah
            // terpasang di bawah tes.
            if (!underTest && failClosedTestOn(id)) {
                try { tunnel.stop() } catch (_: Exception) {}
                throw VpsTunnelException(
                    "Tes fail-closed sedang berlangsung, sehingga tunnel ditahan.",
                    code = "ZV-TES-FAIL-CLOSED",
                )
            }
            cekBatalAtauWaktu(id, deadlineMs, generasi)
            val r = try {
                IpCheck.verifyViaSocks(port, sisaBudget(deadlineMs))
            } catch (e: Exception) {
                try { tunnel.stop() } catch (_: Exception) {}
                throw VerifyFailed(manusia(e))
            }
            // Batal/batas waktu selama verifikasi: tunnel yang baru
            // terbukti pun tidak dipasang, keadaan berhenti bersih.
            try {
                cekBatalAtauWaktu(id, deadlineMs, generasi)
            } catch (e: Exception) {
                try { tunnel.stop() } catch (_: Exception) {}
                throw e
            }
            tunnels[id] = tunnel
            catatTerbukti(context, p, r.ip, r.checkedAtMs, tunnel)
            TunnelLog.log("nyala-dan-terbukti ${tag(id, p.kind)} port=$port")
            return r.ip
        } catch (g: VerifyFailed) {
            throw g
        } catch (e: Exception) {
            try { tunnel.stop() } catch (_: Exception) {}
            if (underTest) {
                throw VpsTunnelException(
                    "Tes fail-closed sedang berlangsung, sehingga tunnel " +
                        "ditahan dan server asli tidak dihubungi.",
                    code = "ZV-TES-FAIL-CLOSED",
                )
            }
            throw e
        }
    }

    fun disconnect(id: String) {
        // Diputus sengaja: keluar dari desired, tidak akan disambung ulang
        // otomatis oleh perubahan jaringan atau watchdog. Status tetap
        // merah putus, dan error lama dibersihkan supaya tidak basi.
        desired.remove(id)
        stopped.add(id)
        generations[id] = (generations[id] ?: 0) + 1
        lastError.remove(id)
        lastErrorCode.remove(id)
        verifiedAt.remove(id)
        verifiedIp.remove(id)
        reconnectAttempt.remove(id)
        nextAttemptAt.remove(id)
        reconnecting.remove(id)
        tunnels.remove(id)?.let { try { it.stop() } catch (_: Exception) {} }
        TunnelLog.log("diputus-sengaja profil=${id.take(8)}")
        kabariTunnelPutus(id)
    }

    /**
     * Pastikan tunnel profil nyala DAN terbukti. Dulu fungsi ini pulang
     * begitu handle terlihat hidup, jadi akun dibuka di atas tunnel
     * mati. Sekarang [connect] yang memutuskan: bukti berumur di bawah
     * 75 detik dipakai lagi, selain itu tunnel dibuktikan, dan yang
     * tidak tembus ditutup lalu dinyalakan ulang sekali.
     * Blocking, thread IO. Melempar pesan manusia berkode kalau gagal.
     */
    fun ensureConnected(context: Context, id: String) {
        connect(context, id)
    }

    /** Jalur akun dikenal dari port SOCKS lokalnya (proxyUrl akun). Profil
     *  sudah dihapus = ditahan, bukan dialihkan direct, dan portnya tidak
     *  pernah diwarisi profil lain. */
    fun ensureByPort(context: Context, localPort: Int): VpsProfile {
        val p = profileByLocalPort(context, localPort)
            ?: throw VpsTunnelException(
                "Profil VPS akun ini telah dihapus, sehingga akun ditahan agar tidak " +
                    "terhubung melalui IP WiFi/Data Anda. Buat profil baru di menu VPS, " +
                    "lalu pilih kembali jalur tersebut pada pengaturan akun.",
                code = "ZV-PROFIL-HILANG",
            )
        try {
            ensureConnected(context, p.id)
        } catch (e: Exception) {
            val h = manusia(e)
            throw VpsTunnelException(
                "${if (p.name.startsWith("vps", ignoreCase = true)) p.name else "VPS ${p.name}"} tidak dapat dihubungi, sehingga akun ini ditahan dan tidak " +
                    "dibuka melalui IP WiFi/Data Anda. " +
                    (h.message ?: "Koneksi tunnel gagal."),
                h, h.code,
            )
        }
        // IP keluar dapat berubah saat penyembuhan; kembalikan yang kini.
        return profile(context, p.id) ?: p
    }

    // -- Sambung ulang otomatis -------------------------------------------
    // Selama tunnel putus, listener SOCKS tertutup dan aturan proxy tetap
    // tunggal tanpa fallback: tidak ada jendela direct, trafik akun VPS
    // gagal sampai tunnel nyala lagi.

    /**
     * Sambung ulang TIDAK menyerah diam-diam (0.4.1). Dulu enam percobaan
     * lalu berhenti tanpa kata, dan layar tinggal merah "Menyambung
     * Ulang" padahal tidak ada yang mencoba. Sekarang selama profil
     * memang diinginkan aktif, percobaan jalan terus dengan backoff
     * 2-5-10-20-40-60-90 lalu tetap 120 detik; nomor percobaan dan waktu
     * percobaan berikutnya ada di status. Berhenti hanya karena berhasil,
     * diputus sengaja, profil dihapus, atau generasi lama. Di bawah tes
     * fail-closed lingkaran menunggu tanpa menyentuh server.
     */
    private fun scheduleReconnect(id: String) {
        val ctx = appContext ?: return
        if (id !in desired || !reconnecting.add(id)) return
        val generasi = generations[id] ?: 0
        Thread({
            val jeda = longArrayOf(2, 5, 10, 20, 40, 60, 90, 120)
            var percobaan = 0
            try {
                while (id in desired && (generations[id] ?: 0) == generasi) {
                    if (isConnected(id) && terbuktiSegar(id)) return@Thread
                    if (failClosedTestOn(id)) {
                        nextAttemptAt.remove(id)
                        Thread.sleep(10_000)
                        continue
                    }
                    val tunggu = jeda[minOf(percobaan, jeda.size - 1)]
                    nextAttemptAt[id] = System.currentTimeMillis() + tunggu * 1000
                    // Tidur sepotong-sepotong supaya putus sengaja dan
                    // keberhasilan jalur lain terlihat dalam sedetik.
                    var sisa = tunggu
                    while (sisa > 0 && id in desired &&
                        (generations[id] ?: 0) == generasi && !isConnected(id)
                    ) {
                        Thread.sleep(1_000)
                        sisa--
                    }
                    if (id !in desired || (generations[id] ?: 0) != generasi) return@Thread
                    if (isConnected(id) && terbuktiSegar(id)) return@Thread
                    if (failClosedTestOn(id)) continue
                    percobaan++
                    reconnectAttempt[id] = percobaan
                    TunnelLog.log("sambung-ulang profil=${id.take(8)} percobaan=$percobaan")
                    try {
                        connect(ctx, id)
                        TunnelLog.log(
                            "sambung-ulang-berhasil profil=${id.take(8)} percobaan=$percobaan"
                        )
                        return@Thread
                    } catch (_: Exception) {
                        // Sebab berkode sudah dicatat connect(); backoff lanjut.
                        if (profile(ctx, id) == null) return@Thread
                    }
                }
            } catch (_: InterruptedException) {
            } finally {
                reconnecting.remove(id)
                nextAttemptAt.remove(id)
            }
        }, "vps-reconnect").apply { isDaemon = true; start() }
    }

    private fun watchNetwork(context: Context) {
        appContext = context.applicationContext
        if (networkWatchOn) return
        networkWatchOn = true
        val cm = context.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val previous = lastNetwork
                    val first = !networkSeen
                    networkSeen = true
                    lastNetwork = network
                    // Pertama kali callback terdaftar tunnel baru saja
                    // disambung di jaringan ini; sesudah itu jaringan apa pun
                    // yang datang (termasuk sesudah onLost) = sambung ulang.
                    if (first || previous == network) return
                    // WiFi <-> data: socket SSH lama terikat jaringan lama dan
                    // bisa terlihat hidup padahal mati. Tutup bersih (fail-
                    // closed) lalu sambung ulang yang seharusnya nyala.
                    TunnelLog.log("jaringan-berubah profil-aktif=${desired.size}")
                    for (id in desired.toList()) {
                        tunnels[id]?.let { tutupTunnel(id, it) }
                        verifiedAt.remove(id)
                        verifiedIp.remove(id)
                        lastError[id] = "Jaringan berubah, menyambung ulang…"
                        lastErrorCode[id] = "ZV-JARINGAN-BERUBAH"
                        scheduleReconnect(id)
                    }
                }

                override fun onLost(network: Network) {
                    if (lastNetwork != network) return
                    lastNetwork = null
                    TunnelLog.log("jaringan-putus profil-aktif=${desired.size}")
                    for (id in desired.toList()) {
                        tunnels[id]?.let { tutupTunnel(id, it) }
                        verifiedAt.remove(id)
                        verifiedIp.remove(id)
                        lastError[id] = "Jaringan putus, menunggu jaringan baru…"
                        lastErrorCode[id] = "ZV-JARINGAN-PUTUS"
                    }
                }
            })
        }.onFailure { networkWatchOn = false }
    }

    /** Tes profil (tersimpan atau draft) tanpa mengaktifkan tunnel tetap. */
    fun test(context: Context, draft: VpsProfile): Pair<String, String?> {
        // 0.2.2: selagi tes fail-closed profil ini jalan, "Tes Dulu" TIDAK
        // menyentuh server asli sama sekali (klaim tanpa satu byte dijaga).
        if (draft.id.isNotBlank() && failClosedTestOn(draft.id)) {
            throw VpsTunnelException(
                "Tes fail-closed sedang berlangsung, sehingga tes koneksi ditahan dan " +
                    "server asli tidak dihubungi. Selesaikan tes tersebut, lalu coba lagi."
            )
        }
        val base = if (draft.id.isNotBlank()) profile(context, draft.id) else null
        val draft = normalized(draft, base)
        if (draft.kind == "wireguard") {
            TunnelLog.init(context)
            // Tes tidak boleh membunuh tunnel asli (0.4.1). Tunnel kedua
            // dengan private key yang sama membuat server memindahkan
            // sesi ke tunnel tes, lalu tunnel akun mati diam-diam
            // sesudah tes ditutup. Tunnel yang sama persis dibuktikan
            // lewat tunnel aktifnya (dan disembuhkan kalau mati);
            // kunci sama ke server lain ditahan dengan jalan keluar.
            val conf = draft.wgConf.orEmpty()
            val sidikTunnel = WgConf.tunnelHash(conf)
            val sidikKunci = WgConf.keyHash(conf)
            for (lain in list(context)) {
                val confLain = lain.wgConf ?: continue
                if (lain.kind != "wireguard" || !isConnected(lain.id)) continue
                if (sidikTunnel != null && WgConf.tunnelHash(confLain) == sidikTunnel) {
                    TunnelLog.log("tes memakai-tunnel-aktif ${tag(lain.id, lain.kind)}")
                    return connect(context, lain.id) to null
                }
                if (sidikKunci != null && WgConf.keyHash(confLain) == sidikKunci) {
                    throw VpsTunnelException(
                        "Kunci WireGuard yang sama sedang dipakai tunnel aktif " +
                            "profil ${lain.name} ke server lain, sehingga tes ini " +
                            "ditahan agar tunnel akun tidak terputus. Putus profil " +
                            "tersebut dulu, atau buat konfigurasi berkunci berbeda " +
                            "di akun VPN Anda untuk tiap profil.",
                        code = "ZV-WG-KUNCI-SAMA",
                    )
                }
            }
            // Mesin yang sama, port sementara: jabat tangan dan IP
            // keluar dibuktikan verifikator bersama, lalu ditutup.
            val route = WgRoute(WgConf.parse(conf), 0, null)
            try {
                val port = route.start()
                return IpCheck.verifyViaSocks(port).ip to null
            } catch (e: Exception) {
                throw manusia(e)
            } finally {
                route.stop()
            }
        }
        val merged = draft.copy(
            password = draft.password?.takeIf { it.isNotEmpty() } ?: base?.password,
            privateKeyPem = draft.privateKeyPem?.takeIf { it.isNotBlank() } ?: base?.privateKeyPem,
            passphrase = draft.passphrase?.takeIf { it.isNotEmpty() } ?: base?.passphrase,
            fingerprint = draft.fingerprint ?: base?.fingerprint,
            localPort = 0,
        )
        if (merged.kind != "ssh") {
            val route = ProxyRoute(
                merged.kind, merged.host, merged.port, merged.username,
                merged.password, 0, null,
            )
            try {
                // Bukan pemeriksa bawaan ProxyRoute: satu verifikator
                // bersama untuk semua jenis jalur.
                val port = route.start()
                return IpCheck.verifyViaSocks(port).ip to null
            } catch (e: Exception) {
                throw manusia(e)
            } finally {
                route.stop()
            }
        }
        val result = try {
            VpsTunnel.testConnection(
                context.applicationContext,
                configOf(merged).copy(preferredSocksPort = 0),
            )
        } catch (e: Exception) {
            throw manusia(e)
        }
        return result.egressIp to result.hostKeyFingerprintSha256
    }

    /**
     * Cek IP keluar tunnel profil SAAT ITU JUGA, hanya lewat SOCKS lokal
     * profil itu (0.1.6). Tidak ada cadangan direct: tunnel tidak nyala
     * = cek ditahan dengan pesan jelas, dan IP WiFi/data tidak pernah
     * tampil seolah IP VPS. Sejak 0.4.1 tunnel yang JALAN tetapi tidak
     * tembus tidak lagi sekadar dilaporkan gagal: tunnel itu ditutup,
     * dinyalakan ulang sekali, lalu dicek lagi, sama seperti tambah
     * dan buka akun. Blocking, thread IO.
     */
    fun checkIp(context: Context, id: String): Pair<VpsProfile, IpCheckResult> {
        TunnelLog.init(context)
        val p = profile(context, id) ?: throw VpsTunnelException(
            "Profil VPS tidak ditemukan.", code = "ZV-PROFIL-HILANG"
        )
        val display = if (p.name.startsWith("vps", ignoreCase = true)) p.name else "VPS ${p.name}"
        val lama = tunnels[p.id]
        if (lama == null || !lama.running()) {
            throw VpsTunnelException(
                "Tunnel $display belum terhubung, sehingga pemeriksaan IP ditahan dan " +
                    "tidak dilakukan melalui IP WiFi/Data Anda. Ketuk Hubungkan atau " +
                    "buka akun tersebut, lalu periksa kembali.",
                code = "ZV-TUNNEL-DITAHAN",
            )
        }
        fun cekSekarang(profil: VpsProfile): IpCheckResult {
            val r = IpCheck.checkViaSocks(profil.localPort)
            val kini = tunnels[profil.id]
            if (kini == null || !kini.running()) {
                throw VpsTunnelException(
                    "Tunnel $display terputus selama pemeriksaan, sehingga hasilnya " +
                        "dibatalkan. Akun ditahan; coba lagi setelah tunnel terhubung.",
                    code = "ZV-TUNNEL-TERPUTUS",
                )
            }
            catatTerbukti(context, profil, r.ip, r.checkedAtMs, kini)
            if (r.country != null || r.countryCode != null || r.city != null || r.timezone != null) {
                synchronized(this) {
                    persist(context, list(context).map {
                        if (it.id == profil.id) it.copy(
                            egressCountry = r.country ?: it.egressCountry,
                            egressCountryCode = r.countryCode ?: it.egressCountryCode,
                            egressCity = r.city ?: it.egressCity,
                            egressTimezone = r.timezone ?: it.egressTimezone,
                        ) else it
                    })
                }
            }
            return r
        }
        try {
            return p to cekSekarang(p)
        } catch (e: Exception) {
            if (failClosedTestOn(p.id)) throw manusia(e)
            TunnelLog.log(
                "cek-ip-gagal menyembuhkan ${tag(p.id, p.kind)} kode=${manusia(e).code}"
            )
            // Penyembuhan sekali di bawah kunci sambung profil ini,
            // supaya tidak bertabrakan dengan sambung ulang latar.
            val segar = try {
                synchronized(connectLocks.getOrPut(p.id) { Any() }) {
                    val kiniProfil = profile(context, p.id) ?: p
                    val kini = tunnels[p.id]
                    if (kini != null && kini !== lama && kini.running() && terbuktiSegar(p.id)) {
                        kiniProfil // jalur lain sudah menyembuhkannya
                    } else {
                        if (kini != null) tutupTunnel(p.id, kini)
                        try {
                            startAndVerifyLocked(context, kiniProfil)
                        } catch (g: VerifyFailed) {
                            throw g.error
                        }
                        profile(context, p.id) ?: kiniProfil
                    }
                }
            } catch (g: Exception) {
                val h = manusia(g)
                catatGagal(p.id, h)
                if (p.id in desired) scheduleReconnect(p.id)
                throw VpsTunnelException(
                    "Pemeriksaan IP melalui tunnel $display gagal dan tunnel " +
                        "belum berhasil disambung ulang. " +
                        (h.message ?: "Koneksi tunnel gagal.") +
                        " Pemeriksaan tidak dialihkan ke IP WiFi/Data Anda.",
                    h, h.code,
                )
            }
            return segar to try {
                cekSekarang(segar)
            } catch (g: Exception) {
                throw manusia(g)
            }
        }
    }

    /** Sama, dari port SOCKS akun yang sedang terbuka (penanda native). */
    fun checkIpByPort(context: Context, localPort: Int): Pair<VpsProfile, IpCheckResult> {
        val p = profileByLocalPort(context, localPort)
            ?: throw VpsTunnelException(
                "Profil VPS akun ini telah dihapus, sehingga pemeriksaan IP ditahan " +
                    "dan tidak dilakukan melalui IP WiFi/Data Anda.",
                code = "ZV-PROFIL-HILANG",
            )
        return checkIp(context, p.id)
    }

    /** Jalan berkas log diagnostik lokal, untuk ditampilkan/dibagikan
     *  pengguna. Isinya kode dan kejadian saja, tanpa kunci atau IP. */
    fun diagnosticLogPath(context: Context): String? {
        TunnelLog.init(context)
        return TunnelLog.path()
    }

    fun statusJson(context: Context): JSONArray {
        TunnelLog.init(context)
        val profiles = list(context)
        val sekarang = System.currentTimeMillis()
        // Kunci WireGuard yang dipakai lebih dari satu profil: bukan
        // dilarang (penyedia lain sah-sah saja, dan satu tunnel global
        // akan merusak multi-penyedia), tetapi disebut jujur karena
        // penyedia seperti Proton memindahkan sesi ke tunnel terakhir
        // dengan kunci itu.
        val kunciDipakai = profiles
            .filter { it.kind == "wireguard" && it.wgConf != null }
            .groupBy { WgConf.keyHash(it.wgConf.orEmpty()) }
        val arr = JSONArray()
        for (p in profiles) {
            val jalan = isConnected(p.id)
            val bukti = if (jalan) verifiedAtOf(p.id) else 0L
            val segar = jalan && bukti > 0 && sekarang - bukti in 0..VERIFIED_FRESH_MS
            val tes = failClosedTestOn(p.id)
            val wg = tunnels[p.id] as? WgRoute
            val sidik = if (p.kind == "wireguard") WgConf.keyHash(p.wgConf.orEmpty()) else null
            val kembar = if (sidik == null) emptyList()
                else kunciDipakai[sidik]?.filter { it.id != p.id }.orEmpty()
            arr.put(JSONObject().apply {
                put("id", p.id); put("name", p.name); put("host", p.host)
                put("port", p.port); put("username", p.username)
                put("authType", p.authType); put("localPort", p.localPort)
                put("kind", p.kind)
                put("fingerprint", p.fingerprint ?: JSONObject.NULL)
                put("egressIp", p.egressIp ?: JSONObject.NULL)
                // Kompatibilitas: connected = tunnel sedang jalan (tombol
                // Putus membutuhkannya) dan state lama tidak berubah arti.
                // HIJAU BUKAN dari dua field ini lagi; hijau hanya
                // verified=true / tunnelState="verified" di bawah.
                put("connected", jalan)
                put("state", when {
                    jalan -> "on"
                    p.id in desired || p.id in stopped -> "down"
                    else -> "neutral"
                })
                // verified | running-unverified | reconnecting | held |
                // stopped | unchecked
                put("tunnelState", when {
                    tes -> "held"
                    segar -> "verified"
                    jalan -> "running-unverified"
                    p.id in reconnecting -> "reconnecting"
                    p.id in desired -> "held"
                    p.id in stopped -> "stopped"
                    else -> "unchecked"
                })
                put("verified", segar)
                put("verifiedAt", if (bukti > 0) bukti else JSONObject.NULL)
                put("verifiedAtMs", if (bukti > 0) bukti else JSONObject.NULL)
                put(
                    "verifiedAgeSeconds",
                    if (bukti > 0) maxOf(0L, (sekarang - bukti) / 1000) else JSONObject.NULL,
                )
                put("failClosedTest", tes)
                put("reconnecting", p.id in reconnecting)
                put("reconnectAttempt", reconnectAttempt[p.id] ?: 0)
                put("nextAttemptAtMs", nextAttemptAt[p.id] ?: JSONObject.NULL)
                put("lastError", lastError[p.id] ?: JSONObject.NULL)
                put("lastErrorCode", lastErrorCode[p.id] ?: JSONObject.NULL)
                put(
                    "warning",
                    if (kembar.isEmpty()) JSONObject.NULL else
                        "Kunci WireGuard yang sama juga dipakai profil " +
                            kembar.joinToString(", ") { it.name } +
                            ". Penyedia seperti Proton hanya menjaga satu sesi " +
                            "per kunci, jadi tunnel yang dinyalakan terakhir " +
                            "dapat memutus yang lain. Buat konfigurasi berkunci " +
                            "berbeda untuk tiap profil agar semuanya stabil.",
                )
                put("sharedKey", kembar.isNotEmpty())
                put(
                    "handshakeAgeSeconds",
                    wg?.handshakeAgeSeconds()?.takeIf { it >= 0 } ?: JSONObject.NULL,
                )
                put("keepaliveSeconds", wg?.keepaliveSeconds ?: JSONObject.NULL)
                put("diagnosticLog", TunnelLog.path() ?: JSONObject.NULL)
                put("hasPassword", !p.password.isNullOrEmpty())
                put("hasPrivateKey", !p.privateKeyPem.isNullOrBlank())
                // Isi file .conf tidak pernah keluar dari sini.
                put("hasWireGuardConf", !p.wgConf.isNullOrBlank())
                put("wgFileName", p.wgFileName ?: JSONObject.NULL)
                put("wgDns", p.wgDns ?: JSONObject.NULL)
            })
        }
        return arr
    }
}
