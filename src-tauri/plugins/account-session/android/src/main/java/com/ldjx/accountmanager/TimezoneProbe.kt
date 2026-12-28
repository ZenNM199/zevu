package com.ldjx.accountmanager

import org.json.JSONObject
import java.util.TimeZone

/**
 * Cek Zona Waktu di dalam akun (Hermes 23 Des 2026): probe 100% lokal
 * di JS WebView akun itu sendiri, nol request jaringan, tidak membuka
 * situs luar. Status jujur: hijau hanya kalau Intl + offset Date +
 * iframe semuanya cocok zona jalur; kuning bocor sebagian; merah
 * tidak cocok/bocor ke perangkat. Tidak pernah hijau palsu.
 */
object TimezoneProbe {
    /** Script kunci zona ringkas untuk halaman yang spec-nya belum
     *  membawa timezoneInitScript (zona baru diketahui dari profil
     *  jalur). Tanpa membaca getter prototipe DateTimeFormat yang
     *  melempar TypeError di WebView modern. */
    fun tzScript(tz: String): String {
        val aman = tz.replace("\\", "").replace("'", "")
        return """
        (() => {
          const TZ = '$aman';
          if (!TZ || window.__maamTimezoneOverride === TZ) return;
          const NativeDate = window.Date;
          const NativeDTF = window.Intl && window.Intl.DateTimeFormat;
          if (!NativeDate || !NativeDTF) return;
          try { new NativeDTF('en-US', { timeZone: TZ }); } catch (_) { return; }
          window.__maamTimezoneOverride = TZ;
          const partsFmt = new NativeDTF('en-US', { timeZone: TZ, year: 'numeric',
            month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit',
            second: '2-digit', hourCycle: 'h23' });
          const offsetMin = (ms) => {
            const parts = partsFmt.formatToParts(new NativeDate(ms));
            let y=1970,mo=1,d=1,h=0,mi=0,sec=0;
            for (const p of parts) {
              if (p.type==='year') y=Number(p.value);
              else if (p.type==='month') mo=Number(p.value);
              else if (p.type==='day') d=Number(p.value);
              else if (p.type==='hour') h=Number(p.value)%24;
              else if (p.type==='minute') mi=Number(p.value);
              else if (p.type==='second') sec=Number(p.value);
            }
            return Math.round((Math.floor(ms/1000)*1000 - NativeDate.UTC(y,mo-1,d,h,mi,sec))/60000);
          };
          const inject = (o) => (!o || typeof o !== 'object')
            ? { timeZone: TZ }
            : (o.timeZone === undefined ? Object.assign({}, o, { timeZone: TZ }) : o);
          const Wrapped = function DateTimeFormat(locales, options) {
            return new.target ? new NativeDTF(locales, inject(options))
              : NativeDTF(locales, inject(options));
          };
          Wrapped.prototype = NativeDTF.prototype;
          Wrapped.supportedLocalesOf = NativeDTF.supportedLocalesOf.bind(NativeDTF);
          try { Object.defineProperty(window.Intl, 'DateTimeFormat',
            { configurable: true, writable: true, value: Wrapped }); } catch (_) {}
          const dp = NativeDate.prototype;
          const nativeValueOf = dp.valueOf;
          dp.getTimezoneOffset = function () {
            const ms = nativeValueOf.call(this);
            return Number.isFinite(ms) ? offsetMin(ms) : NaN;
          };
          const patchFrame = (w) => {
            try {
              if (!w || w.__maamTimezoneOverride === TZ) return;
              w.__maamTimezoneOverride = TZ;
              try { Object.defineProperty(w.Intl, 'DateTimeFormat',
                { configurable: true, writable: true, value: Wrapped }); } catch (_) {}
              if (w.Date && w.Date.prototype) {
                w.Date.prototype.getTimezoneOffset = dp.getTimezoneOffset;
              }
            } catch (_) {}
          };
          const scan = () => { try {
            document.querySelectorAll('iframe').forEach((f) => patchFrame(f.contentWindow));
          } catch (_) {} };
          // QC 0.4.6 poin 4+8: tambal realm iframe sinkron di getter
          // contentWindow/contentDocument, MutationObserver async
          // kalah dari pembacaan sinkron (Bocor Sebagian).
          try {
            const hookFrameGetter = (proto, prop) => {
              if (!proto) return;
              const desc = Object.getOwnPropertyDescriptor(proto, prop);
              if (!desc || !desc.get || desc.configurable === false) return;
              const nativeGet = desc.get;
              Object.defineProperty(proto, prop, {
                configurable: true,
                enumerable: desc.enumerable,
                get() {
                  const val = nativeGet.call(this);
                  try { patchFrame(prop === 'contentWindow' ? val : (val && val.defaultView)); } catch (_) {}
                  return val;
                }
              });
            };
            if (window.HTMLIFrameElement) {
              hookFrameGetter(window.HTMLIFrameElement.prototype, 'contentWindow');
              hookFrameGetter(window.HTMLIFrameElement.prototype, 'contentDocument');
            }
            if (window.HTMLFrameElement) {
              hookFrameGetter(window.HTMLFrameElement.prototype, 'contentWindow');
              hookFrameGetter(window.HTMLFrameElement.prototype, 'contentDocument');
            }
          } catch (_) {}
          scan();
          // QC 0.4.9 performa: observer lama memindai SEMUA iframe di
          // tiap mutasi DOM (menu/streaming situs = mutasi terus,
          // terasa berat). Sekarang hanya node baru yang berisi
          // iframe/frame yang ditambal; getter contentWindow tetap
          // penjaga sinkronnya, interval jadi jaring 5 detik.
          try { new MutationObserver((muts) => {
            for (const m of muts) for (const n of m.addedNodes) {
              if (!n || n.nodeType !== 1) continue;
              if (n.tagName === 'IFRAME' || n.tagName === 'FRAME')
                patchFrame(n.contentWindow);
              else if (n.querySelectorAll)
                n.querySelectorAll('iframe,frame').forEach((f) => patchFrame(f.contentWindow));
            }
          }).observe(document.documentElement,
            { childList: true, subtree: true }); } catch (_) {}
          window.setInterval(scan, 5000);
        })();
        """.trimIndent()
    }

    val PROBE_JS: String = """
        (() => {
          try {
            const now = new Date();
            const intlTz = Intl.DateTimeFormat().resolvedOptions().timeZone || '';
            const offsetMin = now.getTimezoneOffset();
            const dateStr = now.toString();
            const localeTime = now.toLocaleString('en-GB', { hour12: false });
            let iframeTz = '';
            let iframeOffset = null;
            try {
              const f = document.createElement('iframe');
              f.style.display = 'none';
              (document.body || document.documentElement).appendChild(f);
              if (f.contentWindow) {
                iframeTz = f.contentWindow.Intl.DateTimeFormat().resolvedOptions().timeZone || '';
                iframeOffset = new f.contentWindow.Date().getTimezoneOffset();
              }
              f.remove();
            } catch (_) {}
            return JSON.stringify({
              ok: true,
              host: location.hostname || '',
              intlTz,
              offsetMin,
              dateStr,
              localeTime,
              iframeTz,
              iframeOffset,
            });
          } catch (e) {
            return JSON.stringify({ ok: false, error: String(e) });
          }
        })()
    """.trimIndent()

    data class Result(
        val ok: Boolean,
        val host: String,
        val intlTz: String,
        val offsetMin: Int?,
        val dateStr: String,
        val localeTime: String,
        val iframeTz: String,
        val iframeOffset: Int?,
        val deviceTz: String,
        val deviceOffsetMin: Int,
        val expectedTz: String,
        val expectedOffsetMin: Int?,
        /** hijau | kuning | merah */
        val status: String,
        val error: String,
    )

    private fun offsetMinOf(tzId: String): Int? {
        if (tzId.isBlank()) return null
        val tz = TimeZone.getTimeZone(tzId)
        // getTimeZone diam-diam jatuh ke GMT untuk id tidak dikenal.
        if (tz.id != tzId && tzId != "UTC") return null
        return -(tz.getOffset(System.currentTimeMillis()) / 60_000)
    }

    /** raw = hasil evaluateJavascript (JSON string ter-quote dua kali). */
    fun parse(raw: String?, expectedTz: String): Result {
        val deviceTz = TimeZone.getDefault().id ?: ""
        val deviceOffset = offsetMinOf(deviceTz) ?: 0
        val expected = expectedTz.trim()
        val expectedOffset = offsetMinOf(expected)
        var ok = false
        var host = ""
        var intlTz = ""
        var offsetMin: Int? = null
        var dateStr = ""
        var localeTime = ""
        var iframeTz = ""
        var iframeOffset: Int? = null
        var error = ""
        try {
            val inner = if (raw == null || raw == "null") "" else {
                val t = raw.trim()
                if (t.startsWith("\"")) JSONObject("{\"v\":$t}").optString("v") else t
            }
            val o = JSONObject(inner)
            ok = o.optBoolean("ok", false)
            host = o.optString("host")
            intlTz = o.optString("intlTz")
            offsetMin = if (o.isNull("offsetMin")) null else o.optInt("offsetMin")
            dateStr = o.optString("dateStr")
            localeTime = o.optString("localeTime")
            iframeTz = o.optString("iframeTz")
            iframeOffset = if (o.isNull("iframeOffset")) null else o.optInt("iframeOffset")
            error = o.optString("error")
        } catch (e: Exception) {
            error = e.message ?: "probe gagal dibaca"
        }
        val status = when {
            !ok || expected.isBlank() || expectedOffset == null -> "merah"
            intlTz != expected -> "merah"
            offsetMin != expectedOffset -> "kuning"
            iframeTz.isNotEmpty() && (iframeTz != expected || iframeOffset != expectedOffset) -> "kuning"
            else -> "hijau"
        }
        return Result(
            ok, host, intlTz, offsetMin, dateStr, localeTime, iframeTz, iframeOffset,
            deviceTz, deviceOffset, expected, expectedOffset, status, error,
        )
    }

    fun offsetLabel(offsetMin: Int?): String {
        if (offsetMin == null) return "-"
        val utc = -offsetMin
        val sign = if (utc >= 0) "+" else "-"
        val a = kotlin.math.abs(utc)
        return "UTC$sign${(a / 60).toString().padStart(2, '0')}:${(a % 60).toString().padStart(2, '0')}"
    }

    fun toJson(r: Result): JSONObject = JSONObject().apply {
        put("ok", r.ok)
        put("host", r.host)
        put("intlTz", r.intlTz)
        put("offsetMin", r.offsetMin ?: JSONObject.NULL)
        put("offsetLabel", offsetLabel(r.offsetMin))
        put("dateStr", r.dateStr)
        put("localeTime", r.localeTime)
        put("iframeTz", r.iframeTz)
        put("iframeOffset", r.iframeOffset ?: JSONObject.NULL)
        put("iframeOffsetLabel", offsetLabel(r.iframeOffset))
        put("deviceTz", r.deviceTz)
        put("deviceOffsetMin", r.deviceOffsetMin)
        put("deviceOffsetLabel", offsetLabel(r.deviceOffsetMin))
        put("expectedTz", r.expectedTz)
        put("expectedOffsetMin", r.expectedOffsetMin ?: JSONObject.NULL)
        put("expectedOffsetLabel", offsetLabel(r.expectedOffsetMin))
        put("status", r.status)
        put("error", r.error)
    }
}
