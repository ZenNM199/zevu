# Zevu

Zevu adalah aplikasi pengelola multi-akun AI untuk Android: banyak akun
Muse, Gemini, ChatGPT, dan Claude dalam satu aplikasi, lengkap dengan
Room Chat, Mode Ringan, Dashboard Kuota, serta jalur per akun
(VPS/Proxy/WireGuard) yang fail-closed agar IP akun tidak berubah diam-diam.

Dibuat dan diarahkan oleh **Nosrath**.

## Unduh

APK rilis terbaru ada di halaman
[Releases](https://github.com/ZenNM199/zevu/releases). Paket
`id.zevu.app`, update langsung menimpa versi sebelumnya, akun dan data tetap.

## Build

Build APK resmi berjalan di GitHub Actions
(`.github/workflows/android-release.yml`): Gradle resmi, tanda tangan
rilis dari GitHub Actions secrets terenkripsi. Push tag `v*` atau jalankan
workflow manual untuk membuat APK + GitHub Release.

## Lisensi

Apache-2.0, lihat [LICENSE](LICENSE).
