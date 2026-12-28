package com.ldjx.accountmanager

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.jcraft.jsch.ChannelDirectTCPIP
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.Session
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import org.json.JSONObject
import java.io.File
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.security.KeyStore
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * VpsTunnel — SSH dynamic forwarding untuk Android.
 *
 * Bentuknya sama seperti `ssh -D 127.0.0.1:<port> user@vps`:
 * aplikasi membuka server SOCKS5 lokal di 127.0.0.1 dengan port dinamis
 * (dipilih OS), dan SETIAP koneksi SOCKS diteruskan sebagai channel
 * `direct-tcpip` JSch lewat sesi SSH ke VPS. DNS untuk nama domain
 * diselesaikan di sisi VPS (domain dikirim apa adanya ke server SSH),
 * jadi tidak ada kebocoran DNS lokal untuk koneksi yang lewat tunnel.
 *
 * Dependensi (build.gradle / build.gradle.kts):
 *     implementation("com.github.mwiede:jsch:0.2.21")
 * AndroidManifest.xml:
 *     <uses-permission android:name="android.permission.INTERNET" />
 * minSdk 23+ (AES-GCM di Android KeyStore). Tanpa dependensi lain:
 * tidak butuh coroutines — semua API blocking, panggil dari thread IO,
 * atau pakai varian *Async yang disediakan.
 *
 * Contoh pakai:
 *     val config = VpsTunnelConfig(
 *         host = "203.0.113.10", port = 22, username = "ubuntu",
 *         auth = VpsAuth.PrivateKey(pemString, passphrase = null),
 *         pinnedFingerprintSha256 = "SHA256:abc...=" // opsional
 *     )
 *     val tunnel = VpsTunnel(context, config, listener)
 *     val socksPort = tunnel.start()          // blocking, thread IO
 *     val ip = tunnel.checkEgressIp()         // IP keluar lewat VPS
 *     // arahkan traffic aplikasi ke SOCKS5 127.0.0.1:socksPort
 *     tunnel.stop()
 *
 * FAIL-CLOSED: kalau sesi SSH putus di tengah jalan, listener SOCKS dan
 * semua koneksi aktif langsung ditutup dan [VpsTunnelListener.onDisconnected]
 * dipanggil tepat sekali. Kelas ini TIDAK PERNAH fallback ke koneksi
 * langsung — pemanggil wajib menghentikan traffic / menampilkan error
 * saat callback itu datang, bukan diam-diam lanjut tanpa tunnel.
 */

// ---------------------------------------------------------------------------
// Konfigurasi & tipe publik
// ---------------------------------------------------------------------------

/** Cara autentikasi SSH. Mendukung password, private key, atau keduanya. */
sealed class VpsAuth {
    /** Login password saja. */
    data class Password(val password: String) : VpsAuth()

    /**
     * Login private key OpenSSH (format PEM `-----BEGIN OPENSSH PRIVATE KEY-----`
     * maupun PEM klasik RSA/EC/Ed25519), [passphrase] opsional (null/kosong
     * kalau key tidak terenkripsi).
     */
    data class PrivateKey(val privateKeyPem: String, val passphrase: String? = null) : VpsAuth()

    /** Key dicoba dulu, password sebagai fallback (mis. server mewajibkan dua-duanya). */
    data class KeyAndPassword(
        val privateKeyPem: String,
        val passphrase: String? = null,
        val password: String
    ) : VpsAuth()
}

/**
 * @property pinnedFingerprintSha256 fingerprint host key yang di-pin manual,
 *   format OpenSSH `SHA256:<base64>` (padding `=` boleh ada/tidak).
 *   Kalau diisi, ini yang dipakai dan TOFU diabaikan: mismatch = gagal total.
 * @property trustOnFirstUse kalau true dan belum ada pin/tersimpan, host key
 *   pertama yang dilihat disimpan (TOFU) lalu dicek di koneksi berikutnya.
 *   Kalau false dan belum ada yang tersimpan, koneksi ditolak dengan
 *   [VpsHostKeyUnknownException] yang membawa fingerprint untuk ditanyakan
 *   ke user; retry dengan [pinnedFingerprintSha256] terisi.
 */
data class VpsTunnelConfig(
    val host: String,
    val port: Int = 22,
    val username: String,
    val auth: VpsAuth,
    val pinnedFingerprintSha256: String? = null,
    val trustOnFirstUse: Boolean = true,
    val connectTimeoutMs: Int = 15_000,
    val channelConnectTimeoutMs: Int = 15_000,
    val keepAliveIntervalMs: Int = 15_000,
    val keepAliveCountMax: Int = 3,
    val socksHandshakeTimeoutMs: Int = 10_000,
    val socksBacklog: Int = 128,
    val preferredSocksPort: Int = 0
) {
    init {
        require(host.isNotBlank()) { "host kosong" }
        require(port in 1..65535) { "port SSH di luar rentang: $port" }
        require(username.isNotBlank()) { "username kosong" }
        require(connectTimeoutMs > 0 && channelConnectTimeoutMs > 0) { "timeout harus > 0" }
        require(keepAliveIntervalMs > 0 && keepAliveCountMax > 0) { "keepalive harus > 0" }
    }
}

enum class VpsTunnelState { STOPPED, CONNECTING, RUNNING, FAILED, STOPPING }

/** Callback tunnel. Semua dipanggil dari thread background, BUKAN main thread. */
interface VpsTunnelListener {
    fun onStateChanged(state: VpsTunnelState) {}
    /** Host key pertama kali dilihat & disimpan (TOFU). Tampilkan ke user bila perlu. */
    fun onHostKeyFirstSeen(host: String, port: Int, fingerprintSha256: String) {}
    /**
     * Sesi SSH putus tak terduga. Tunnel sudah ditutup total (fail-closed)
     * sebelum callback ini dipanggil. Pemanggil wajib memblokir traffic.
     */
    fun onDisconnected(reason: String, cause: Throwable?) {}
}

/**
 * Basis semua kegagalan tunnel. Pesan aman ditampilkan (tanpa kredensial,
 * tanpa pesan mentah Java/Go/JSch) dan [code] tetap supaya layar, log
 * diagnostik, dan laporan pengguna menyebut sebab yang sama.
 * @JvmOverloads wajib: ProxyRoute.java memanggil konstruktor dua argumen.
 */
open class VpsTunnelException @JvmOverloads constructor(
    message: String,
    cause: Throwable? = null,
    val code: String = "ZV-TUNNEL-GAGAL",
) : Exception(message, cause)

class VpsAuthException(message: String, cause: Throwable? = null) :
    VpsTunnelException(message, cause, "ZV-AUTH-DITOLAK")

/**
 * Log diagnostik tunnel lokal (0.4.1). Sebelumnya semua sebab dibuang,
 * jadi tunnel yang jalan-tapi-mati di HP tidak meninggalkan jejak apa
 * pun untuk dibedah. Isinya hanya waktu, kejadian, jenis jalur, delapan
 * huruf pertama id profil, port lokal, nomor percobaan, dan kode sebab.
 * TIDAK PERNAH: kunci, password, isi .conf, host server, IP keluar,
 * atau pesan exception mentah. Berkas di filesDir aplikasi, diputar
 * pada 256 KB (satu berkas lama), dan kegagalan menulis log tidak
 * pernah menggagalkan tunnel.
 */
object TunnelLog {
    private const val MAX_BYTES = 256L * 1024
    @Volatile private var file: File? = null

    fun init(context: Context) {
        if (file == null) {
            file = File(context.applicationContext.filesDir, "zevu-tunnel.log")
        }
    }

    fun path(): String? = file?.absolutePath

    @Synchronized
    fun log(event: String) {
        val f = file ?: return
        try {
            if (f.length() > MAX_BYTES) {
                val old = File(f.parentFile, "zevu-tunnel.log.1")
                old.delete()
                f.renameTo(old)
            }
            // Jaring terakhir: bentuk kunci WireGuard tidak boleh lolos
            // walau pemanggil keliru menyusun kalimatnya.
            val bersih = event.replace(Regex("[A-Za-z0-9+/]{43}="), "[kunci]")
                .replace(Regex("[\\r\\n]+"), " ").take(300)
            val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            f.appendText("$ts $bersih\n")
        } catch (_: Exception) {
            // Log bukan jalur kritis.
        }
    }
}

class VpsHostKeyMismatchException(val expected: String, val actual: String) :
    VpsTunnelException(
        "Host key VPS telah berubah. Tersimpan $expected, server menyajikan $actual; " +
            "koneksi ditolak karena server mungkin diganti atau koneksi tidak aman.",
        code = "ZV-HOSTKEY-BERUBAH",
    )

class VpsHostKeyUnknownException(val fingerprintSha256: String) :
    VpsTunnelException(
        "Host key VPS belum dikenal: $fingerprintSha256. " +
            "Koneksi ditahan hingga host key tersebut dikonfirmasi.",
        code = "ZV-HOSTKEY-ASING",
    )

/** Hasil [VpsTunnel.testConnection]. */
data class VpsTestResult(
    val socksPort: Int,
    val egressIp: String,
    val hostKeyFingerprintSha256: String?,
    val hostKeyFirstSeen: Boolean,
    val connectLatencyMs: Long
)

// ---------------------------------------------------------------------------
// Penyimpanan host key (TOFU)
// ---------------------------------------------------------------------------

/** Tempat menyimpan fingerprint host key hasil TOFU, per `host:port`. */
interface VpsHostKeyStore {
    fun getFingerprint(host: String, port: Int): String?
    fun putFingerprint(host: String, port: Int, fingerprintSha256: String)
    fun removeFingerprint(host: String, port: Int)
}

/** Implementasi default: SharedPreferences biasa (fingerprint bukan rahasia). */
class SharedPrefsHostKeyStore(context: Context) : VpsHostKeyStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun getFingerprint(host: String, port: Int): String? =
        prefs.getString(key(host, port), null)

    override fun putFingerprint(host: String, port: Int, fingerprintSha256: String) {
        prefs.edit().putString(key(host, port), fingerprintSha256).apply()
    }

    override fun removeFingerprint(host: String, port: Int) {
        prefs.edit().remove(key(host, port)).apply()
    }

    private fun key(host: String, port: Int) =
        "hostkey_${host.lowercase(Locale.US)}:$port"

    companion object { private const val PREFS = "vps_tunnel_hostkeys" }
}

/** Untuk unit test / pemakaian sekali jalan tanpa persistensi. */
class InMemoryHostKeyStore : VpsHostKeyStore {
    private val map = ConcurrentHashMap<String, String>()
    override fun getFingerprint(host: String, port: Int) = map["$host:$port"]
    override fun putFingerprint(host: String, port: Int, fingerprintSha256: String) {
        map["$host:$port"] = fingerprintSha256
    }
    override fun removeFingerprint(host: String, port: Int) { map.remove("$host:$port") }
}

// ---------------------------------------------------------------------------
// Enkripsi kredensial: AES-256-GCM, kunci di Android KeyStore
// ---------------------------------------------------------------------------

/**
 * Enkripsi/dekripsi string rahasia (password, private key, passphrase).
 * Kunci AES-256 dibuat & disimpan di Android KeyStore (tidak pernah keluar
 * dari keystore, tidak ikut ter-backup). Setiap enkripsi memakai IV acak
 * baru dari Cipher (randomized encryption wajib), tag GCM 128-bit.
 *
 * Format simpan: `v1.<base64url(iv)>.<base64url(ciphertext+tag)>` —
 * aman disimpan di SharedPreferences / file / database.
 *
 * Catatan: kunci sengaja TIDAK mewajibkan autentikasi user (biometrik/PIN)
 * supaya tunnel bisa reconnect di background; perlindungannya adalah
 * keystore perangkat + sandbox aplikasi. Kalau kunci terhapus/invalid
 * (mis. data aplikasi dibersihkan), [decrypt] melempar exception dan
 * kredensial harus diminta ulang ke user.
 */
object VpsCredentialVault {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val DEFAULT_ALIAS = "vps_tunnel_credentials_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val B64_FLAGS = Base64.URL_SAFE or Base64.NO_WRAP

    @Synchronized
    fun encrypt(plaintext: String, alias: String = DEFAULT_ALIAS): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey(alias))
        val iv = cipher.iv ?: throw VpsTunnelException("Cipher tidak menghasilkan IV")
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return "v1." + Base64.encodeToString(iv, B64_FLAGS) +
            "." + Base64.encodeToString(ct, B64_FLAGS)
    }

    @Synchronized
    fun decrypt(stored: String, alias: String = DEFAULT_ALIAS): String {
        val parts = stored.split(".")
        require(parts.size == 3 && parts[0] == "v1") { "Format kredensial tersimpan tidak dikenal" }
        val iv = Base64.decode(parts[1], B64_FLAGS)
        val ct = Base64.decode(parts[2], B64_FLAGS)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(alias), GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(ct), Charsets.UTF_8)
    }

    /** Hapus kunci (semua kredensial terenkripsi jadi tidak bisa dibuka lagi). */
    @Synchronized
    fun destroyKey(alias: String = DEFAULT_ALIAS) {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        if (ks.containsAlias(alias)) ks.deleteEntry(alias)
    }

    private fun getOrCreateKey(alias: String): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}

/**
 * Simpan/muat [VpsTunnelConfig] utuh (termasuk rahasia auth) sebagai satu
 * blob JSON terenkripsi [VpsCredentialVault] di SharedPreferences.
 * Yang tersimpan di disk hanya ciphertext; plaintext hanya di memori.
 */
class VpsConfigStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun save(config: VpsTunnelConfig) {
        val json = JSONObject().apply {
            put("host", config.host)
            put("port", config.port)
            put("username", config.username)
            put("pinnedFingerprintSha256", config.pinnedFingerprintSha256 ?: JSONObject.NULL)
            put("trustOnFirstUse", config.trustOnFirstUse)
            when (val a = config.auth) {
                is VpsAuth.Password -> {
                    put("authType", "password"); put("password", a.password)
                }
                is VpsAuth.PrivateKey -> {
                    put("authType", "privateKey")
                    put("privateKeyPem", a.privateKeyPem)
                    put("passphrase", a.passphrase ?: JSONObject.NULL)
                }
                is VpsAuth.KeyAndPassword -> {
                    put("authType", "keyAndPassword")
                    put("privateKeyPem", a.privateKeyPem)
                    put("passphrase", a.passphrase ?: JSONObject.NULL)
                    put("password", a.password)
                }
            }
        }
        prefs.edit().putString(KEY_CONFIG, VpsCredentialVault.encrypt(json.toString())).apply()
    }

    /** Null kalau belum ada config tersimpan. Melempar kalau blob rusak/kunci hilang. */
    fun load(): VpsTunnelConfig? {
        val stored = prefs.getString(KEY_CONFIG, null) ?: return null
        val json = JSONObject(VpsCredentialVault.decrypt(stored))
        val auth: VpsAuth = when (json.getString("authType")) {
            "password" -> VpsAuth.Password(json.getString("password"))
            "privateKey" -> VpsAuth.PrivateKey(
                json.getString("privateKeyPem"),
                if (json.isNull("passphrase")) null else json.getString("passphrase")
            )
            "keyAndPassword" -> VpsAuth.KeyAndPassword(
                json.getString("privateKeyPem"),
                if (json.isNull("passphrase")) null else json.getString("passphrase"),
                json.getString("password")
            )
            else -> throw VpsTunnelException("authType tersimpan tidak dikenal")
        }
        return VpsTunnelConfig(
            host = json.getString("host"),
            port = json.getInt("port"),
            username = json.getString("username"),
            auth = auth,
            pinnedFingerprintSha256 =
                if (json.isNull("pinnedFingerprintSha256")) null
                else json.getString("pinnedFingerprintSha256"),
            trustOnFirstUse = json.optBoolean("trustOnFirstUse", true)
        )
    }

    fun clear() { prefs.edit().remove(KEY_CONFIG).apply() }

    companion object {
        private const val PREFS = "vps_tunnel_config"
        private const val KEY_CONFIG = "config_encrypted_v1"
    }
}

// ---------------------------------------------------------------------------
// Tunnel utama
// ---------------------------------------------------------------------------

/**
 * Satu instance = satu sesi SSH + satu server SOCKS5 lokal.
 * Thread-safe untuk start/stop/checkEgressIp dari thread mana pun.
 * Setelah [stop] atau kegagalan, instance boleh di-[start] lagi.
 *
 * @param hostKeyStore penyimpanan TOFU; default SharedPreferences.
 *   Abaikan kalau [VpsTunnelConfig.pinnedFingerprintSha256] selalu diisi.
 */
class VpsTunnel(
    context: Context,
    private val config: VpsTunnelConfig,
    private val listener: VpsTunnelListener? = null,
    private val hostKeyStore: VpsHostKeyStore = SharedPrefsHostKeyStore(context)
) : ZvRoute {
    @Volatile var state: VpsTunnelState = VpsTunnelState.STOPPED
        private set

    /** Port SOCKS5 lokal saat RUNNING; -1 kalau tidak jalan. */
    @Volatile var socksPort: Int = -1
        private set

    /** Fingerprint host key yang benar-benar disajikan server pada koneksi terakhir. */
    @Volatile var lastHostKeyFingerprint: String? = null
        private set

    private val lock = Any()
    private val intentionalStop = AtomicBoolean(false)
    private val disconnectNotified = AtomicBoolean(false)
    private val activeConnections: MutableSet<ProxiedConnection> =
        Collections.newSetFromMap(ConcurrentHashMap<ProxiedConnection, Boolean>())

    // Pool sesi SSH (0.1.5, ERR_TUNNEL tengah login di HP): OpenSSH
    // bawaan hanya mengizinkan 10 channel per sesi (MaxSessions), sedang
    // WebView membuka belasan koneksi keep-alive ke banyak host. Satu
    // sesi = channel ke-11 ditolak server = ERR_TUNNEL_CONNECTION_FAILED
    // padahal tunnel terlihat nyala. Empat sesi, maks 8 channel per sesi,
    // koneksi berikutnya ANTRE sebentar, bukan gagal.
    private class SshSlot(val session: Session) {
        val channels = java.util.concurrent.atomic.AtomicInteger(0)
    }
    @Volatile private var slots: List<SshSlot> = emptyList()
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var executor: ExecutorService? = null
    @Volatile private var watchdogThread: Thread? = null

    val isRunning: Boolean get() = state == VpsTunnelState.RUNNING
    override fun running(): Boolean = isRunning
    override fun hostKeyFingerprint(): String? = lastHostKeyFingerprint

    /**
     * Sambungkan SSH, verifikasi host key, lalu buka SOCKS5 di 127.0.0.1
     * port dinamis. Urutan sengaja SSH dulu: port SOCKS hanya terbuka
     * kalau tunnel benar-benar hidup (fail-closed sejak awal).
     * Blocking — panggil dari thread IO. Mengembalikan port SOCKS.
     * Melempar [VpsAuthException] / [VpsHostKeyMismatchException] /
     * [VpsHostKeyUnknownException] / [VpsTunnelException] saat gagal;
     * state kembali STOPPED dan tidak ada yang tertinggal terbuka.
     */
    override fun start(): Int {
        synchronized(lock) {
            check(state == VpsTunnelState.STOPPED || state == VpsTunnelState.FAILED) {
                "Tunnel sudah berjalan / sedang proses (state=$state)"
            }
            intentionalStop.set(false)
            disconnectNotified.set(false)
            setState(VpsTunnelState.CONNECTING)
        }
        val hostKeyRepo = FingerprintHostKeyRepository(config, hostKeyStore, listener)
        try {
            val ssh = openSshSession(hostKeyRepo)
            val opened = mutableListOf(SshSlot(ssh))
            // Sesi tambahan paralel; yang gagal dilewati, minimal satu jalan.
            val extra = (1 until SSH_SESSIONS).map {
                Thread {
                    runCatching { openSshSession(hostKeyRepo) }
                        .onSuccess { s2 -> synchronized(opened) { opened.add(SshSlot(s2)) } }
                }.apply { isDaemon = true; start() }
            }
            extra.forEach { it.join(config.connectTimeoutMs.toLong() + 5_000) }
            // Sambung ulang memakai port tetap yang sama: socket lama bisa
            // masih TIME_WAIT beberapa detik, jadi reuseAddress + coba lagi
            // sebentar, bukan langsung gagal (terbukti di tes dummy P3).
            var bound: ServerSocket? = null
            var bindError: IOException? = null
            for (attempt in 0 until 20) {
                try {
                    bound = ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), config.preferredSocksPort), config.socksBacklog)
                    }
                    break
                } catch (e: IOException) {
                    bindError = e
                    if (config.preferredSocksPort == 0) break
                    Thread.sleep(250)
                }
            }
            val server = try {
                bound ?: throw bindError ?: IOException("bind gagal")
            } catch (e: IOException) {
                opened.forEach { try { it.session.disconnect() } catch (_: Exception) {} }
                throw VpsTunnelException(
                    "Pintu lokal tunnel tidak dapat dibuka karena portnya sedang " +
                        "dipakai. Tutup aplikasi yang memakainya, lalu coba lagi.",
                    e, "ZV-PORT-LOKAL-DIPAKAI",
                )
            }
            if (intentionalStop.get()) { // stop() dipanggil selagi CONNECTING
                try { server.close() } catch (_: Exception) {}
                opened.forEach { try { it.session.disconnect() } catch (_: Exception) {} }
                throw VpsTunnelException("Start dibatalkan oleh stop()")
            }
            val pool = Executors.newCachedThreadPool(daemonFactory("vps-socks"))
            synchronized(lock) {
                slots = opened.toList()
                serverSocket = server
                executor = pool
                socksPort = server.localPort
                lastHostKeyFingerprint = hostKeyRepo.lastSeenFingerprint
            }
            // RUNNING dulu, baru thread: watchdog langsung keluar kalau
            // melihat state bukan RUNNING.
            setState(VpsTunnelState.RUNNING)
            Thread({ acceptLoop(server, pool) }, "vps-socks-accept").apply {
                isDaemon = true; start()
            }
            watchdogThread = Thread({ watchdogLoop() }, "vps-tunnel-watchdog").apply {
                isDaemon = true; start()
            }
            return server.localPort
        } catch (e: Exception) {
            lastHostKeyFingerprint = hostKeyRepo.lastSeenFingerprint
            cleanupAfterFailure()
            setState(VpsTunnelState.STOPPED)
            throw mapStartException(e, hostKeyRepo)
        }
    }

    /** Varian async dari [start]; callback di thread background. */
    fun startAsync(onSuccess: (socksPort: Int) -> Unit, onFailure: (Throwable) -> Unit) {
        Thread({
            try { onSuccess(start()) } catch (t: Throwable) { onFailure(t) }
        }, "vps-tunnel-start").apply { isDaemon = true; start() }
    }

    /**
     * Tutup bersih: listener SOCKS, semua koneksi aktif, channel, sesi SSH.
     * Idempoten. TIDAK memicu [VpsTunnelListener.onDisconnected] (ini stop
     * yang disengaja). Blocking singkat; aman dari thread mana pun.
     */
    override fun stop() {
        intentionalStop.set(true)
        synchronized(lock) {
            if (state == VpsTunnelState.STOPPED) return
            setState(VpsTunnelState.STOPPING)
        }
        closeEverything()
        setState(VpsTunnelState.STOPPED)
    }

    /**
     * Cek IP keluar lewat SOCKS tunnel ini dengan verifikator bersama
     * [IpCheck.verifyViaSocks] (tiga layanan HTTPS, DNS di tunnel).
     * Blocking — panggil dari thread IO. Mengembalikan IP publik VPS.
     */
    override fun checkEgressIp(): String = checkEgressIp(15_000)

    fun checkEgressIp(timeoutMs: Int): String {
        check(isRunning) { "Tunnel tidak berjalan (state=$state)" }
        return queryEgressIp(socksPort, timeoutMs)
    }

    // -- SSH ---------------------------------------------------------------

    private fun openSshSession(hostKeyRepo: FingerprintHostKeyRepository): Session {
        val jsch = JSch()
        jsch.hostKeyRepository = hostKeyRepo

        var password: String? = null
        var passphrase: String? = null
        when (val a = config.auth) {
            is VpsAuth.Password -> password = a.password
            is VpsAuth.PrivateKey -> {
                passphrase = a.passphrase
                addIdentity(jsch, a.privateKeyPem, a.passphrase)
            }
            is VpsAuth.KeyAndPassword -> {
                passphrase = a.passphrase
                password = a.password
                addIdentity(jsch, a.privateKeyPem, a.passphrase)
            }
        }

        val ssh = jsch.getSession(config.username, config.host, config.port)
        ssh.setUserInfo(TunnelUserInfo(password, passphrase))
        if (password != null) ssh.setPassword(password)
        // Host key dicek manual oleh FingerprintHostKeyRepository (pin/TOFU);
        // "yes" membuat JSch menolak apa pun yang repository tidak setujui.
        ssh.setConfig("StrictHostKeyChecking", "yes")
        ssh.setConfig(
            "PreferredAuthentications",
            when (config.auth) {
                is VpsAuth.Password -> "password,keyboard-interactive"
                is VpsAuth.PrivateKey -> "publickey"
                is VpsAuth.KeyAndPassword -> "publickey,password,keyboard-interactive"
            }
        )
        // Keepalive level SSH: server tidak menjawab sekian kali -> sesi mati,
        // watchdog menangkapnya dan menutup tunnel (fail-closed).
        ssh.setServerAliveInterval(config.keepAliveIntervalMs)
        ssh.setServerAliveCountMax(config.keepAliveCountMax)
        ssh.timeout = config.connectTimeoutMs
        ssh.connect(config.connectTimeoutMs)
        return ssh
    }

    private fun addIdentity(jsch: JSch, privateKeyPem: String, passphrase: String?) {
        val keyBytes = privateKeyPem.trim().plus("\n").toByteArray(Charsets.UTF_8)
        val passBytes = passphrase?.takeIf { it.isNotEmpty() }?.toByteArray(Charsets.UTF_8)
        try {
            // mwiede JSch membaca OpenSSH PEM (termasuk format openssh-key-v1
            // Ed25519/RSA/ECDSA) langsung dari byte; public key diturunkan sendiri.
            jsch.addIdentity("vps-tunnel", keyBytes, null, passBytes)
        } catch (e: JSchException) {
            throw VpsAuthException(
                "Private key SSH tidak dapat dibaca. Periksa format kuncinya dan " +
                    "passphrase, lalu coba lagi.", e
            )
        } finally {
            keyBytes.fill(0)
            passBytes?.fill(0)
        }
    }

    private fun mapStartException(
        e: Exception,
        repo: FingerprintHostKeyRepository
    ): Throwable {
        if (e is VpsTunnelException) return e
        when (repo.decision) {
            HostKeyDecision.MISMATCH -> return VpsHostKeyMismatchException(
                expected = repo.expectedFingerprint ?: "(tidak diketahui)",
                actual = repo.lastSeenFingerprint ?: "(tidak diketahui)"
            )
            HostKeyDecision.UNKNOWN_REJECTED -> return VpsHostKeyUnknownException(
                repo.lastSeenFingerprint ?: "(tidak diketahui)"
            )
            else -> Unit
        }
        // Pesan JSch/socket mentah tidak pernah ke layar (0.4.1):
        // sebabnya dikenali di sini lalu disebut dengan kode tetap.
        val msg = (e.message ?: "").lowercase(Locale.US)
        val sebab = generateSequence(e as Throwable) { it.cause }.take(8)
            .joinToString(" ") { (it.message ?: "").lowercase(Locale.US) }
        fun ada(vararg tanda: String) = tanda.any { it in msg || it in sebab }
        return when {
            ada("auth fail", "auth cancel", "authentication") -> VpsAuthException(
                "Login SSH ditolak server. Periksa username, password, atau " +
                    "private key profil ini, lalu coba lagi.", e
            )
            ada("unknownhost", "unknown host", "unable to resolve", "no address") ->
                VpsTunnelException(
                    "Nama server SSH tidak dapat ditemukan. Periksa host profil " +
                        "dan koneksi perangkat, lalu coba lagi.",
                    e, "ZV-DNS-GAGAL",
                )
            ada("connection refused", "econnrefused") -> VpsTunnelException(
                "Server SSH menolak koneksi pada port profil ini. Periksa port " +
                    "dan apakah layanan SSH server berjalan, lalu coba lagi.",
                e, "ZV-SERVER-MENOLAK",
            )
            ada("timeout", "timed out", "etimedout") -> VpsTunnelException(
                "Server SSH tidak menjawab dalam batas waktu. Periksa koneksi " +
                    "perangkat dan servernya, lalu coba lagi.",
                e, "ZV-TUNNEL-WAKTU-HABIS",
            )
            ada("network is unreachable", "no route", "enetunreach", "ehostunreach") ->
                VpsTunnelException(
                    "Jaringan perangkat tidak dapat mencapai server SSH. Periksa " +
                        "WiFi/Data, lalu coba lagi.",
                    e, "ZV-JARINGAN-PUTUS",
                )
            else -> VpsTunnelException(
                "Koneksi SSH ke server profil ini gagal. Periksa server, port, " +
                    "dan aksesnya, lalu coba lagi.",
                e, "ZV-SSH-GAGAL",
            )
        }
    }

    // -- Watchdog / fail-closed ---------------------------------------------

    private fun watchdogLoop() {
        while (!intentionalStop.get() && state == VpsTunnelState.RUNNING) {
            try {
                Thread.sleep(WATCHDOG_POLL_MS)
            } catch (_: InterruptedException) {
                return
            }
            if (intentionalStop.get() || state != VpsTunnelState.RUNNING) return
            val server = serverSocket
            val dead = slots.isEmpty() || slots.none { it.session.isConnected } ||
                server == null || server.isClosed
            if (dead) {
                failClosed("Sesi SSH ke ${config.host}:${config.port} terputus", null)
                return
            }
        }
    }

    /**
     * Putus tak terduga: tutup listener + semua koneksi SEKARANG (traffic
     * tidak boleh bocor ke jalur langsung), baru kabari pemanggil, sekali saja.
     */
    private fun failClosed(reason: String, cause: Throwable?) {
        if (intentionalStop.get()) return
        if (!disconnectNotified.compareAndSet(false, true)) return
        closeEverything()
        setState(VpsTunnelState.FAILED)
        try {
            listener?.onDisconnected(reason, cause)
        } catch (_: Throwable) { /* callback pemanggil tidak boleh menjatuhkan tunnel */ }
    }

    private fun cleanupAfterFailure() {
        closeEverything()
    }

    private fun closeEverything() {
        val server = serverSocket; serverSocket = null
        val closing = slots; slots = emptyList()
        val pool = executor; executor = null
        socksPort = -1
        try { server?.close() } catch (_: Exception) {}
        // Salin dulu: close() tiap koneksi menghapus dirinya dari set.
        for (conn in activeConnections.toList()) conn.close()
        activeConnections.clear()
        closing.forEach { try { it.session.disconnect() } catch (_: Exception) {} }
        pool?.shutdownNow()
        watchdogThread?.interrupt()
        watchdogThread = null
    }

    private fun setState(newState: VpsTunnelState) {
        state = newState
        try {
            listener?.onStateChanged(newState)
        } catch (_: Throwable) { /* abaikan */ }
    }

    // -- SOCKS5 server -------------------------------------------------------

    private fun acceptLoop(server: ServerSocket, pool: ExecutorService) {
        while (!server.isClosed && !intentionalStop.get()) {
            val client = try {
                server.accept()
            } catch (e: SocketException) {
                break // listener ditutup (stop/fail-closed) — selesai
            } catch (e: IOException) {
                if (server.isClosed || intentionalStop.get()) break
                continue
            }
            try {
                client.tcpNoDelay = true
                // Tanpa TIME_WAIT: port tetap harus bisa dipakai lagi seketika saat sambung ulang.
                try { client.setSoLinger(true, 0) } catch (_: Exception) {}
                pool.execute { handleSocksClient(client) }
            } catch (e: Exception) {
                try { client.close() } catch (_: Exception) {}
            }
        }
        // Listener mati bukan karena stop() = kegagalan -> fail-closed.
        if (!intentionalStop.get() && state == VpsTunnelState.RUNNING) {
            failClosed("Server SOCKS5 lokal berhenti tak terduga", null)
        }
    }

    /**
     * Satu koneksi SOCKS5 (RFC 1928), no-auth, hanya CONNECT.
     * Handshake dibatasi timeout; sesudah tersambung, dua arah dipompa
     * paralel (satu di thread ini, satu di pool) sampai salah satu tutup,
     * lalu keduanya ditutup bersih.
     */
    private fun handleSocksClient(client: Socket) {
        var channel: ChannelDirectTCPIP? = null
        var proxied: ProxiedConnection? = null
        var slot: SshSlot? = null
        try {
            client.soTimeout = config.socksHandshakeTimeoutMs
            val input = client.getInputStream()
            val output = client.getOutputStream()

            // Greeting: VER(5) NMETHODS METHODS...
            val greeting = readExactly(input, 2)
            if (greeting[0] != SOCKS_VERSION) return
            val methods = readExactly(input, greeting[1].toInt() and 0xFF)
            if (methods.none { it == SOCKS_NO_AUTH }) {
                output.write(byteArrayOf(SOCKS_VERSION, SOCKS_NO_ACCEPTABLE_METHOD))
                output.flush()
                return
            }
            output.write(byteArrayOf(SOCKS_VERSION, SOCKS_NO_AUTH))
            output.flush()

            // Request: VER CMD RSV ATYP DST.ADDR DST.PORT
            val header = readExactly(input, 4)
            if (header[0] != SOCKS_VERSION) return
            val cmd = header[1]
            val atyp = header[3]
            val destHost: String = when (atyp) {
                ATYP_IPV4 -> InetAddress.getByAddress(readExactly(input, 4)).hostAddress
                ATYP_DOMAIN -> {
                    val len = input.read()
                    if (len <= 0) { // EOF atau domain kosong
                        writeReply(output, REP_HOST_UNREACHABLE); return
                    }
                    // Domain dikirim apa adanya ke VPS: DNS diselesaikan remote.
                    String(readExactly(input, len), Charsets.UTF_8)
                }
                ATYP_IPV6 -> {
                    val addr = InetAddress.getByAddress(readExactly(input, 16))
                    // Buang zone-id ("%eth0") bila ada; server SSH tidak memahaminya.
                    addr.hostAddress.substringBefore('%')
                }
                else -> {
                    writeReply(output, REP_ADDRESS_TYPE_NOT_SUPPORTED); return
                }
            }
            val portBytes = readExactly(input, 2)
            val destPort = ((portBytes[0].toInt() and 0xFF) shl 8) or
                (portBytes[1].toInt() and 0xFF)

            if (cmd != CMD_CONNECT) {
                writeReply(output, REP_COMMAND_NOT_SUPPORTED); return
            }
            if (destPort == 0 || destHost.isBlank() || destHost.contains('\u0000')) {
                writeReply(output, REP_HOST_UNREACHABLE); return
            }

            slot = acquireSlot()
            val ssh = slot?.session
            if (ssh == null || !ssh.isConnected) {
                writeReply(output, REP_GENERAL_FAILURE)
                if (slots.none { it.session.isConnected }) {
                    failClosed("Sesi SSH tidak tersedia saat koneksi SOCKS masuk", null)
                }
                return
            }

            channel = try {
                openDirectTcpIp(ssh, destHost, destPort, client.port)
            } catch (e: Exception) {
                writeReply(output, replyCodeFor(e))
                if (slots.none { it.session.isConnected }) {
                    failClosed("Sesi SSH terputus saat membuka channel", e)
                }
                return
            }

            writeReply(output, REP_SUCCESS)
            client.soTimeout = 0 // handshake selesai; koneksi boleh idle lama
            val conn = ProxiedConnection(client, channel)
            proxied = conn
            activeConnections.add(conn)
            pumpBothWays(conn)
        } catch (_: SocketTimeoutException) {
            // Handshake kelamaan — tutup diam-diam.
        } catch (_: EOFException) {
            // Klien pergi di tengah handshake.
        } catch (_: IOException) {
            // Klien putus / socket ditutup saat stop — normal.
        } catch (_: Exception) {
            // Jangan sampai satu koneksi buruk menjatuhkan server SOCKS.
        } finally {
            slot?.channels?.decrementAndGet()
            proxied?.let { activeConnections.remove(it); it.close() }
                ?: run {
                    try { channel?.disconnect() } catch (_: Exception) {}
                    try { client.close() } catch (_: Exception) {}
                }
        }
    }

    /** Sesi paling sepi yang masih di bawah batas channel; penuh semua =
     *  antre sampai 20 detik, bukan menolak koneksi halaman. */
    private fun acquireSlot(): SshSlot? {
        val deadline = System.currentTimeMillis() + 20_000
        while (true) {
            val live = slots.filter { it.session.isConnected }
            if (live.isEmpty()) return null
            val best = live.minByOrNull { it.channels.get() }!!
            if (best.channels.get() < MAX_CHANNELS_PER_SESSION) {
                best.channels.incrementAndGet()
                return best
            }
            if (System.currentTimeMillis() > deadline || intentionalStop.get()) return null
            Thread.sleep(50)
        }
    }

    private fun openDirectTcpIp(
        ssh: Session,
        destHost: String,
        destPort: Int,
        originPort: Int
    ): ChannelDirectTCPIP {
        val channel = ssh.openChannel("direct-tcpip") as ChannelDirectTCPIP
        channel.setHost(destHost)
        channel.setPort(destPort)
        channel.setOrgIPAddress("127.0.0.1")
        channel.setOrgPort(originPort)
        // Stream WAJIB diambil sebelum connect() (kontrak JSch).
        channel.inputStream
        channel.outputStream
        channel.connect(config.channelConnectTimeoutMs)
        return channel
    }

    private fun pumpBothWays(conn: ProxiedConnection) {
        val pool = executor
        if (pool == null) { conn.close(); return }
        // Arah VPS -> klien di thread pool; klien -> VPS di thread ini.
        // Salah satu selesai/error menutup keduanya (half-close penuh).
        try {
            pool.execute {
                pump(conn.channelInput, conn.clientOutput)
                conn.close()
            }
        } catch (e: Exception) {
            conn.close(); return
        }
        pump(conn.clientInput, conn.channelOutput)
        conn.close()
    }

    private fun pump(from: InputStream, to: OutputStream) {
        val buffer = ByteArray(PUMP_BUFFER_BYTES)
        try {
            while (true) {
                val n = from.read(buffer)
                if (n < 0) break
                if (n > 0) {
                    to.write(buffer, 0, n)
                    to.flush()
                }
            }
        } catch (_: IOException) {
            // Tutup di sisi mana pun mengakhiri pompa; penutupan di ProxiedConnection.
        }
    }

    private fun writeReply(output: OutputStream, rep: Byte) {
        // VER REP RSV ATYP BND.ADDR(0.0.0.0) BND.PORT(0)
        output.write(
            byteArrayOf(
                SOCKS_VERSION, rep, 0, ATYP_IPV4,
                0, 0, 0, 0, 0, 0
            )
        )
        output.flush()
    }

    /** Petakan kegagalan buka channel ke kode reply SOCKS5 yang masuk akal. */
    private fun replyCodeFor(e: Exception): Byte {
        val msg = (e.message ?: "").lowercase(Locale.US)
        return when {
            "connection refused" in msg || "refused" in msg -> REP_CONNECTION_REFUSED
            "unknownhost" in msg || "unknown host" in msg ||
                "name or service" in msg || "nodename" in msg ||
                "no such host" in msg || "resolve" in msg -> REP_HOST_UNREACHABLE
            "network is unreachable" in msg || "no route" in msg -> REP_NETWORK_UNREACHABLE
            "not allowed" in msg || "administratively" in msg -> REP_NOT_ALLOWED
            "timeout" in msg || "timed out" in msg -> REP_HOST_UNREACHABLE
            else -> REP_GENERAL_FAILURE
        }
    }

    private fun readExactly(input: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val n = input.read(buf, offset, count - offset)
            if (n < 0) throw EOFException("SOCKS handshake EOF")
            offset += n
        }
        return buf
    }

    /** Pasangan socket klien + channel SSH; close() idempoten & thread-safe. */
    private class ProxiedConnection(
        private val client: Socket,
        private val channel: ChannelDirectTCPIP
    ) {
        val clientInput: InputStream = client.getInputStream()
        val clientOutput: OutputStream = client.getOutputStream()
        val channelInput: InputStream = channel.inputStream
        val channelOutput: OutputStream = channel.outputStream
        private val closed = AtomicBoolean(false)

        fun close() {
            if (!closed.compareAndSet(false, true)) return
            try { client.shutdownInput() } catch (_: Exception) {}
            try { client.shutdownOutput() } catch (_: Exception) {}
            try { client.close() } catch (_: Exception) {}
            try { channel.disconnect() } catch (_: Exception) {}
        }
    }

    companion object {
        private const val WATCHDOG_POLL_MS = 1_000L
        private const val SSH_SESSIONS = 4
        private const val MAX_CHANNELS_PER_SESSION = 8
        private const val PUMP_BUFFER_BYTES = 16 * 1024

        private val SOCKS_VERSION: Byte = 0x05
        private val SOCKS_NO_AUTH: Byte = 0x00
        private val SOCKS_NO_ACCEPTABLE_METHOD: Byte = 0xFF.toByte()
        private val CMD_CONNECT: Byte = 0x01
        private val ATYP_IPV4: Byte = 0x01
        private val ATYP_DOMAIN: Byte = 0x03
        private val ATYP_IPV6: Byte = 0x04

        private val REP_SUCCESS: Byte = 0x00
        private val REP_GENERAL_FAILURE: Byte = 0x01
        private val REP_NOT_ALLOWED: Byte = 0x02
        private val REP_NETWORK_UNREACHABLE: Byte = 0x03
        private val REP_HOST_UNREACHABLE: Byte = 0x04
        private val REP_CONNECTION_REFUSED: Byte = 0x05
        private val REP_COMMAND_NOT_SUPPORTED: Byte = 0x07
        private val REP_ADDRESS_TYPE_NOT_SUPPORTED: Byte = 0x08

        /**
         * Tes koneksi sekali jalan: sambung SSH (termasuk cek host key/TOFU),
         * buka SOCKS, ambil IP keluar dari api.ipify.org lewat tunnel, lalu
         * tutup semuanya. Blocking — panggil dari thread IO.
         * Perhatian: dengan TOFU aktif, tes ini juga menyimpan host key
         * pertama (sama seperti start biasa).
         */
        fun testConnection(
            context: Context,
            config: VpsTunnelConfig,
            egressTimeoutMs: Int = 15_000,
            hostKeyStore: VpsHostKeyStore = SharedPrefsHostKeyStore(context)
        ): VpsTestResult {
            var firstSeen = false
            val listener = object : VpsTunnelListener {
                override fun onHostKeyFirstSeen(host: String, port: Int, fingerprintSha256: String) {
                    firstSeen = true
                }
            }
            val tunnel = VpsTunnel(context, config, listener, hostKeyStore)
            val startedAt = System.currentTimeMillis()
            try {
                val port = tunnel.start()
                val ip = tunnel.checkEgressIp(egressTimeoutMs)
                return VpsTestResult(
                    socksPort = port,
                    egressIp = ip,
                    hostKeyFingerprintSha256 = tunnel.lastHostKeyFingerprint,
                    hostKeyFirstSeen = firstSeen,
                    connectLatencyMs = System.currentTimeMillis() - startedAt
                )
            } finally {
                tunnel.stop()
            }
        }

        /** Varian async dari [testConnection]; callback di thread background. */
        fun testConnectionAsync(
            context: Context,
            config: VpsTunnelConfig,
            onSuccess: (VpsTestResult) -> Unit,
            onFailure: (Throwable) -> Unit
        ) {
            Thread({
                try {
                    onSuccess(testConnection(context, config))
                } catch (t: Throwable) {
                    onFailure(t)
                }
            }, "vps-tunnel-test").apply { isDaemon = true; start() }
        }

        /**
         * IP keluar lewat SOCKS5 lokal di [socksPort]. Sejak 0.4.1 ini
         * BUKAN pemeriksa sendiri lagi: satu-satunya verifikator adalah
         * [IpCheck.verifyViaSocks] (tiga layanan HTTPS, DNS di dalam
         * tunnel), sama persis dengan Cek IP, tambah akun, buka akun,
         * dan tes profil. Pemeriksa lama satu tembakan HTTP ke
         * api.ipify.org:80 lewat klien SOCKS Java dihapus; itulah yang
         * gagal "Host unreachable" pada tunnel yang baru saja lolos
         * Cek IP. [timeoutMs] dipertahankan demi pemanggil lama, batas
         * waktunya kini milik verifikator bersama.
         */
        internal fun queryEgressIp(socksPort: Int, timeoutMs: Int): String =
            try {
                IpCheck.verifyViaSocks(socksPort).ip
            } catch (e: IpCheckException) {
                throw VpsTunnelException(
                    "Tunnel terhubung tetapi tidak terbukti tembus ke internet: " +
                        (e.message ?: "pemeriksaan gagal") + ".",
                    e, e.code,
                )
            }

        /** Fingerprint OpenSSH `SHA256:<base64 tanpa padding>` dari blob host key. */
        fun fingerprintSha256(hostKeyBlob: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(hostKeyBlob)
            val b64 = Base64.encodeToString(digest, Base64.NO_WRAP).trimEnd('=')
            return "SHA256:$b64"
        }

        /** Samakan format fingerprint untuk perbandingan (prefix & padding bebas). */
        internal fun normalizeFingerprint(value: String): String =
            value.trim().removePrefix("SHA256:").trimEnd('=')

        private fun daemonFactory(prefix: String): ThreadFactory {
            val counter = AtomicInteger(0)
            return ThreadFactory { runnable ->
                Thread(runnable, "$prefix-${counter.incrementAndGet()}").apply { isDaemon = true }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Verifikasi host key: pin manual atau TOFU
// ---------------------------------------------------------------------------

internal enum class HostKeyDecision { PENDING, OK_PINNED, OK_TOFU_STORED, OK_TOFU_MATCH, MISMATCH, UNKNOWN_REJECTED }

/**
 * Repository host key JSch yang menegakkan kebijakan fingerprint SHA256:
 * 1. Ada pin di config -> harus sama persis, selain itu CHANGED (ditolak).
 * 2. Tidak ada pin, ada simpanan TOFU -> harus sama, selain itu ditolak.
 * 3. Belum ada apa-apa + TOFU aktif -> simpan & terima (first seen).
 * 4. Belum ada apa-apa + TOFU mati -> NOT_INCLUDED, dengan
 *    StrictHostKeyChecking=yes JSch menolak koneksi; fingerprint tetap
 *    tercatat supaya UI bisa minta konfirmasi user.
 */
internal class FingerprintHostKeyRepository(
    private val config: VpsTunnelConfig,
    private val store: VpsHostKeyStore,
    private val listener: VpsTunnelListener?
) : HostKeyRepository {

    @Volatile var lastSeenFingerprint: String? = null
        private set
    @Volatile var expectedFingerprint: String? = null
        private set
    @Volatile var decision: HostKeyDecision = HostKeyDecision.PENDING
        private set

    override fun check(host: String, key: ByteArray): Int {
        val actual = VpsTunnel.fingerprintSha256(key)
        lastSeenFingerprint = actual

        val pinned = config.pinnedFingerprintSha256?.takeIf { it.isNotBlank() }
        if (pinned != null) {
            expectedFingerprint = pinned
            return if (sameFingerprint(pinned, actual)) {
                decision = HostKeyDecision.OK_PINNED
                HostKeyRepository.OK
            } else {
                decision = HostKeyDecision.MISMATCH
                HostKeyRepository.CHANGED
            }
        }

        val stored = store.getFingerprint(config.host, config.port)
        if (stored != null) {
            expectedFingerprint = stored
            return if (sameFingerprint(stored, actual)) {
                decision = HostKeyDecision.OK_TOFU_MATCH
                HostKeyRepository.OK
            } else {
                decision = HostKeyDecision.MISMATCH
                HostKeyRepository.CHANGED
            }
        }

        if (config.trustOnFirstUse) {
            store.putFingerprint(config.host, config.port, actual)
            decision = HostKeyDecision.OK_TOFU_STORED
            try {
                listener?.onHostKeyFirstSeen(config.host, config.port, actual)
            } catch (_: Throwable) { /* abaikan */ }
            return HostKeyRepository.OK
        }

        decision = HostKeyDecision.UNKNOWN_REJECTED
        return HostKeyRepository.NOT_INCLUDED
    }

    private fun sameFingerprint(a: String, b: String): Boolean {
        // Perbandingan constant-time untuk kebiasaan baik, walau fingerprint publik.
        return MessageDigest.isEqual(
            VpsTunnel.normalizeFingerprint(a).toByteArray(Charsets.US_ASCII),
            VpsTunnel.normalizeFingerprint(b).toByteArray(Charsets.US_ASCII)
        )
    }

    // JSch tidak boleh menulis known_hosts sendiri; semua lewat check() di atas.
    override fun add(hostkey: HostKey, ui: UserInfo?) { /* no-op */ }
    override fun remove(host: String?, type: String?) { /* no-op */ }
    override fun remove(host: String?, type: String?, key: ByteArray?) { /* no-op */ }
    override fun getHostKey(): Array<HostKey> = emptyArray()
    override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
    override fun getKnownHostsRepositoryID(): String = "vps-tunnel-fingerprint"
}

/**
 * UserInfo non-interaktif: menjawab prompt password/passphrase dari config,
 * TIDAK PERNAH menyetujui prompt yes/no (host key urusan repository di atas,
 * bukan prompt). Juga menangani keyboard-interactive (sebagian server hanya
 * menawarkan itu untuk login password).
 */
internal class TunnelUserInfo(
    private val password: String?,
    private val passphrase: String?
) : UserInfo, UIKeyboardInteractive {

    override fun getPassword(): String? = password
    override fun getPassphrase(): String? = passphrase
    private var passwordPrompted = false
    override fun promptPassword(message: String?): Boolean {
        if (password == null || passwordPrompted) return false
        passwordPrompted = true; return true
    }
    override fun promptPassphrase(message: String?): Boolean = passphrase != null
    override fun promptYesNo(message: String?): Boolean = false
    override fun showMessage(message: String?) { /* jangan log apa pun dari server */ }

    override fun promptKeyboardInteractive(
        destination: String?,
        name: String?,
        instruction: String?,
        prompt: Array<String>?,
        echo: BooleanArray?
    ): Array<String>? {
        val pw = password ?: return null
        val count = prompt?.size ?: return null
        // Jawab tiap prompt tersembunyi (echo=false) dengan password;
        // prompt yang terlihat (echo=true, mis. OTP) tidak kita tebak.
        return Array(count) { i -> if (echo != null && i < echo.size && echo[i]) "" else pw }
    }
}
