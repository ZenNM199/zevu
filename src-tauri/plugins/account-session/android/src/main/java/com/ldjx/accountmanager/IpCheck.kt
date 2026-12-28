package com.ldjx.accountmanager

import java.io.ByteArrayOutputStream
import java.net.ConnectException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Cek IP keluar SAAT ITU JUGA (0.1.6), permintaan Owner sesudah login
 * pertama terbukti: "gimana mastiin IP VPS beneran?"
 *
 * Aturan kerasnya satu: akun/profil VPS dicek HANYA lewat SOCKS lokal
 * tunnel profil itu. Tidak ada jalur cadangan direct di fungsi itu —
 * tunnel mati, port SOCKS tertutup, cek GAGAL dan ditahan. IP WiFi/data
 * HP tidak akan pernah tampil seolah-olah IP tunnel. Cek direct adalah
 * fungsi terpisah dan hasilnya selalu dilabeli IP WiFi/data HP.
 *
 * Domain layanan IP dikirim belum ter-resolve ke SOCKS, jadi DNS-nya pun
 * diselesaikan di VPS, bukan di HP. HTTPS dengan verifikasi hostname
 * (endpointIdentificationAlgorithm HTTPS + SNI), layanan gratis tanpa
 * key, beberapa cadangan. Lokasi (kota/negara) bonus: gagal diambil,
 * IP-nya tetap tampil.
 *
 * Murni java.net tanpa Android supaya bisa dites headless dengan SOCKS
 * dummy lokal (bukti request benar-benar lewat tunnel, dan tunnel mati
 * berarti gagal, bukan direct).
 */
data class IpCheckResult(
    val ip: String,
    val city: String?,
    val region: String?,
    val country: String?,
    val countryCode: String? = null,
    val timezone: String? = null,
    val source: String,
    val checkedAtMs: Long,
)

/**
 * Kegagalan pemeriksaan IP dengan kode tetap. Pesannya bahasa manusia
 * dan TIDAK PERNAH memuat pesan mentah Java/socket (mis. "SOCKS: Host
 * unreachable" atau "failed to connect to ..."): sebab teknisnya
 * dipetakan ke [code] di sini, rincian mentah hanya layak masuk log
 * diagnostik lokal sebagai nama kelas, bukan ke layar.
 */
class IpCheckException(
    message: String,
    val code: String = "ZV-IP-GAGAL",
) : Exception(message)

object IpCheck {

    internal data class Endpoint(val host: String, val port: Int, val path: String, val tls: Boolean)

    private val IP_ENDPOINTS = listOf(
        Endpoint("api.ipify.org", 443, "/?format=text", true),
        Endpoint("icanhazip.com", 443, "/", true),
        Endpoint("checkip.amazonaws.com", 443, "/", true),
    )

    // {ip} diganti IP hasil cek. ipapi.co gratis tanpa key (ada rate limit
    // per IP); ip-api.com gratisnya hanya HTTP. Dua-duanya lewat jalur
    // yang sama dengan cek IP-nya, jadi tidak ada trafik yang menyimpang.
    private val LOCATION_ENDPOINTS = listOf(
        Endpoint("ipapi.co", 443, "/{ip}/json/", true),
        Endpoint("ip-api.com", 80, "/json/{ip}?fields=status,country,countryCode,regionName,city,timezone", false),
    )

    private const val TOTAL_BUDGET_MS = 32_000L
    private const val ATTEMPT_MS = 8_000

    // Verifikasi tunnel: cukup lama untuk jaringan HP yang lambat
    // (tiga layanan x 7 detik), cukup singkat supaya tunnel yang
    // jalan-tapi-mati cepat ditutup dan disambung ulang, bukan
    // menggantung layar setengah menit per layanan.
    private const val VERIFY_BUDGET_MS = 24_000L
    private const val VERIFY_ATTEMPT_MS = 7_000
    private const val MAX_BODY_BYTES = 64 * 1024

    /**
     * Cek lewat SOCKS lokal tunnel di [socksPort]. FAIL-CLOSED: satu-
     * satunya socket yang dibuat di sini adalah Socket(proxy SOCKS);
     * kalau tunnel mati, connect ke 127.0.0.1:socksPort ditolak dan
     * fungsi ini melempar, tidak pernah mencoba direct.
     */
    fun checkViaSocks(socksPort: Int): IpCheckResult {
        require(socksPort in 1..65535) { "Port tunnel tidak valid" }
        return check(socksOpener(socksPort), IP_ENDPOINTS, LOCATION_ENDPOINTS)
    }

    /**
     * SATU-SATUNYA verifikator tunnel (0.4.1): dipakai tambah akun,
     * buka akun, tes profil, sambung, sambung ulang, dan watchdog.
     * Sebelumnya jalur-jalur itu memakai satu tembakan HTTP polos ke
     * api.ipify.org:80 lewat klien SOCKS Java tanpa cadangan, jadi
     * Cek IP bisa lolos sedangkan Tambah Akun tujuh menit kemudian
     * gagal "Host unreachable" pada tunnel yang sama. Di sini tiga
     * layanan HTTPS yang sama dengan Cek IP dicoba bergiliran, nama
     * domainnya dikirim apa adanya ke SOCKS (DNS di dalam tunnel),
     * dan lokasi tidak dicari supaya verifikasi tidak lambat.
     * FAIL-CLOSED sama persis: tidak ada socket direct di jalur ini.
     */
    @JvmOverloads
    fun verifyViaSocks(socksPort: Int, budgetMs: Long = VERIFY_BUDGET_MS): IpCheckResult {
        require(socksPort in 1..65535) { "Port tunnel tidak valid" }
        return check(
            socksOpener(socksPort), IP_ENDPOINTS, emptyList(),
            budgetMs = budgetMs.coerceAtLeast(1_500L),
            attemptMs = minOf(VERIFY_ATTEMPT_MS, budgetMs.coerceAtLeast(1_500L).toInt()),
        )
    }

    /** Sebab teknis -> kode tetap + kalimat manusia. Pesan mentah
     *  exception tidak pernah diteruskan. */
    internal fun classify(e: Exception): Pair<String, String> = when (e) {
        is IpCheckException -> e.code to (e.message ?: "jalur tunnel tidak tembus")
        is SocketTimeoutException ->
            "ZV-TUNNEL-WAKTU-HABIS" to "tunnel tidak menjawab dalam batas waktu"
        is ConnectException ->
            "ZV-TUNNEL-TERTUTUP" to "pintu lokal tunnel tertutup atau koneksi ditolak"
        is UnknownHostException ->
            "ZV-DNS-GAGAL" to "nama layanan pemeriksaan tidak dapat diselesaikan"
        is SSLException ->
            "ZV-TLS-GAGAL" to "koneksi aman ke layanan pemeriksaan gagal"
        else -> "ZV-TUNNEL-TIDAK-TEMBUS" to "jalur tunnel tidak tembus ke internet"
    }

    /** Cek IP WiFi/data HP ini sendiri. Hasilnya WAJIB dilabeli begitu. */
    fun checkDirect(): IpCheckResult = check(::directSocket, IP_ENDPOINTS, LOCATION_ENDPOINTS)

    internal fun socksOpener(socksPort: Int): (String, Int, Int) -> Socket = { host, port, timeoutMs ->
        // Klien SOCKS5 manual, bukan Socket(Proxy): klien SOCKS bawaan Java
        // mencoba me-resolve domain secara LOKAL dulu (terbukti di tes
        // headless: UnknownHostException untuk domain yang hanya bisa
        // di-resolve di seberang tunnel). Di sini domain dikirim apa adanya
        // (ATYP domain), jadi DNS benar-benar diselesaikan di VPS.
        val socket = Socket()
        try {
            socket.soTimeout = timeoutMs
            socket.connect(InetSocketAddress(InetAddress.getByName("127.0.0.1"), socksPort), timeoutMs)
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            output.write(byteArrayOf(5, 1, 0)) // VER, 1 metode, no-auth
            output.flush()
            val greeting = readExactly(input, 2)
            if (greeting[0].toInt() != 5 || greeting[1].toInt() != 0) {
                throw IpCheckException("pintu lokal tunnel menjawab tidak dikenal", "ZV-TUNNEL-TIDAK-TEMBUS")
            }
            val domain = host.toByteArray(Charsets.US_ASCII)
            require(domain.size in 1..255) { "Domain tidak valid" }
            output.write(
                byteArrayOf(5, 1, 0, 3, domain.size.toByte()) + domain +
                    byteArrayOf((port ushr 8).toByte(), port.toByte())
            )
            output.flush()
            val reply = readExactly(input, 4)
            if (reply[0].toInt() != 5) throw IpCheckException("balasan tunnel tidak dikenal", "ZV-TUNNEL-TIDAK-TEMBUS")
            // Baca habis BND.ADDR+PORT apa pun tipenya sebelum menilai REP.
            when (reply[3].toInt() and 0xFF) {
                1 -> readExactly(input, 4)
                3 -> readExactly(input, input.read().also { if (it < 0) throw IpCheckException("tunnel menutup koneksi") })
                4 -> readExactly(input, 16)
                else -> throw IpCheckException("balasan tunnel tidak dikenal", "ZV-TUNNEL-TIDAK-TEMBUS")
            }
            readExactly(input, 2)
            val rep = reply[1].toInt() and 0xFF
            // Kode balasan SOCKS mentah tidak ditampilkan; artinya satu:
            // tunnel hidup di pintu lokal tetapi tidak tembus keluar.
            if (rep != 0) throw IpCheckException(
                "tunnel tidak bisa mencapai internet", "ZV-TUNNEL-TIDAK-TEMBUS"
            )
            socket
        } catch (e: Exception) {
            try { socket.close() } catch (_: Exception) {}
            throw e
        }
    }

    private fun readExactly(input: java.io.InputStream, n: Int): ByteArray {
        val buf = ByteArray(n)
        var got = 0
        while (got < n) {
            val r = input.read(buf, got, n - got)
            if (r < 0) throw IpCheckException("tunnel menutup koneksi di tengah handshake")
            got += r
        }
        return buf
    }

    internal fun directSocket(host: String, port: Int, timeoutMs: Int): Socket =
        Socket().apply {
            soTimeout = timeoutMs
            connect(InetSocketAddress(host, port), timeoutMs)
        }

    internal fun check(
        open: (String, Int, Int) -> Socket,
        ipEndpoints: List<Endpoint>,
        locationEndpoints: List<Endpoint>,
        budgetMs: Long = TOTAL_BUDGET_MS,
        attemptMs: Int = ATTEMPT_MS,
    ): IpCheckResult {
        val deadline = System.currentTimeMillis() + budgetMs
        var ip: String? = null
        var source = ""
        var lastError: Exception? = null
        for (e in ipEndpoints) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining < 1_500) break
            try {
                val body = httpGet(open, e, minOf(attemptMs, remaining.toInt())).trim()
                if (!isIpLiteral(body)) throw IpCheckException("layanan pemeriksaan menjawab bukan alamat IP", "ZV-IP-TIDAK-VALID")
                ip = body
                source = e.host
                break
            } catch (ex: Exception) {
                lastError = ex
            }
        }
        val found = ip ?: run {
            // Sebab terakhir dipetakan ke kode + kalimat manusia;
            // pesan mentah socket/Java tidak pernah sampai ke layar.
            val (kode, sebab) = lastError?.let { classify(it) }
                ?: ("ZV-IP-GAGAL" to "tidak ada layanan yang menjawab")
            throw IpCheckException(
                "tiga layanan pemeriksaan IP gagal dihubungi lewat jalur ini: $sebab",
                kode,
            )
        }
        var city: String? = null
        var region: String? = null
        var country: String? = null
        var countryCode: String? = null
        var timezone: String? = null
        for (e in locationEndpoints) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining < 1_500) break
            try {
                val json = httpGet(
                    open,
                    e.copy(path = e.path.replace("{ip}", found)),
                    minOf(6_000, remaining.toInt()),
                )
                city = jsonString(json, "city")
                region = jsonString(json, "region") ?: jsonString(json, "regionName")
                country = jsonString(json, "country_name") ?: jsonString(json, "country")
                countryCode = (jsonString(json, "country_code") ?: jsonString(json, "countryCode"))
                    ?.uppercase()?.takeIf { it.length == 2 }
                timezone = jsonString(json, "timezone")?.takeIf {
                    it == "UTC" || Regex("^[A-Za-z_]+/[A-Za-z0-9_+-]+(/[A-Za-z0-9_+-]+)?$").matches(it)
                }
                if (city != null || country != null) break
            } catch (_: Exception) {
                // Lokasi bonus saja; IP tetap tampil tanpa kota/negara.
            }
        }
        return IpCheckResult(found, city, region, country, countryCode, timezone, source, System.currentTimeMillis())
    }

    private fun httpGet(open: (String, Int, Int) -> Socket, e: Endpoint, timeoutMs: Int): String {
        val plain = open(e.host, e.port, timeoutMs)
        val socket: Socket = if (!e.tls) plain else {
            val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                .createSocket(plain, e.host, e.port, true) as SSLSocket
            ssl.soTimeout = timeoutMs
            // Raw SSLSocket tidak memverifikasi hostname sendiri; tanpa ini
            // sertifikat host mana pun yang sah akan diterima.
            ssl.sslParameters = ssl.sslParameters.apply {
                endpointIdentificationAlgorithm = "HTTPS"
                serverNames = listOf(SNIHostName(e.host))
            }
            ssl.startHandshake()
            ssl
        }
        socket.use { s ->
            val out = s.getOutputStream()
            out.write(
                ("GET ${e.path} HTTP/1.1\r\n" +
                    "Host: ${e.host}\r\n" +
                    "User-Agent: Mozilla/5.0\r\n" +
                    "Accept: text/plain, application/json\r\n" +
                    "Accept-Encoding: identity\r\n" +
                    "Connection: close\r\n\r\n").toByteArray(Charsets.US_ASCII)
            )
            out.flush()
            val raw = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            val input = s.getInputStream()
            while (raw.size() < MAX_BODY_BYTES) {
                val n = input.read(buf)
                if (n < 0) break
                raw.write(buf, 0, n)
            }
            val bytes = raw.toByteArray()
            val headEnd = indexOfHeaderEnd(bytes)
            if (headEnd < 0) throw IpCheckException("layanan pemeriksaan menjawab tidak lengkap", "ZV-IP-TIDAK-VALID")
            val head = String(bytes, 0, headEnd, Charsets.US_ASCII)
            val statusLine = head.lineSequence().firstOrNull() ?: ""
            if (!statusLine.contains(" 200")) {
                // Baris status mentah dari server tidak diteruskan.
                throw IpCheckException(
                    "layanan pemeriksaan menolak permintaan", "ZV-IP-DITOLAK"
                )
            }
            var body = bytes.copyOfRange(headEnd + 4, bytes.size)
            if (head.contains("transfer-encoding: chunked", ignoreCase = true)) {
                body = dechunk(body)
            }
            return String(body, Charsets.UTF_8)
        }
    }

    private fun indexOfHeaderEnd(b: ByteArray): Int {
        for (i in 0..b.size - 4) {
            if (b[i] == '\r'.code.toByte() && b[i + 1] == '\n'.code.toByte() &&
                b[i + 2] == '\r'.code.toByte() && b[i + 3] == '\n'.code.toByte()
            ) return i
        }
        return -1
    }

    private fun dechunk(b: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < b.size) {
            var j = i
            while (j < b.size - 1 && !(b[j] == '\r'.code.toByte() && b[j + 1] == '\n'.code.toByte())) j++
            if (j >= b.size - 1) break
            val size = String(b, i, j - i, Charsets.US_ASCII).substringBefore(';').trim()
                .toIntOrNull(16) ?: break
            if (size == 0) break
            val start = j + 2
            val end = minOf(start + size, b.size)
            out.write(b, start, end - start)
            i = end + 2 // CRLF penutup chunk
        }
        return out.toByteArray()
    }

    private fun jsonString(json: String, field: String): String? {
        val m = Regex("\"" + Regex.escape(field) + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
            .find(json) ?: return null
        val v = m.groupValues[1]
            .replace("\\/", "/").replace("\\\"", "\"").replace("\\\\", "\\")
            .replace(Regex("\\\\u([0-9a-fA-F]{4})")) { it.groupValues[1].toInt(16).toChar().toString() }
            .trim()
        return v.takeIf { it.isNotEmpty() && !it.equals("null", true) }
    }

    internal fun isIpLiteral(value: String): Boolean {
        if (value.isEmpty() || value.length > 45) return false
        if (!value.all {
                it.isDigit() || it == '.' || it == ':' ||
                    it in 'a'..'f' || it in 'A'..'F'
            }) return false
        return try {
            val addr = InetAddress.getByName(value)
            addr is Inet4Address || addr is Inet6Address
        } catch (_: Exception) {
            false
        }
    }
}
