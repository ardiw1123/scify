<div align="center">

<a href="https://scify-download.my.id"><img src=".github/assets/scify-logo.svg" width="160" alt="Logo Scify"></a>

# Scify

**Bisukan iklan Spotify secara otomatis di Android.**<br>
Gratis dan open source. Tanpa pelacakan. Tanpa analisis data. Semua tetap di ponsel Anda.

[📦 Unduh](#-unduh) • [⚡ Sorotan](#-sorotan) • [📋 Fitur](#-fitur) • [🔒 Privasi](#-privasi) • [❓ FAQ](#-faq) • [🌐 Website](https://scify-download.my.id) • [🐛 Issues](https://github.com/ardiw1123/scify/issues)

<a href="https://github.com/ardiw1123/scify/releases/latest"><img src="https://img.shields.io/github/v/release/ardiw1123/scify?label=release&color=1DB954" alt="rilis"></a> <a href="https://github.com/ardiw1123/scify/releases"><img src="https://img.shields.io/github/downloads/ardiw1123/scify/total?label=downloads&color=2EA44F" alt="unduhan"></a> <a href="https://github.com/ardiw1123/scify/stargazers"><img src="https://img.shields.io/github/stars/ardiw1123/scify?label=stars&style=flat&color=E3B341&logo=github&logoColor=white" alt="bintang"></a> <a href="https://github.com/ardiw1123/scify/releases/latest"><img src="https://img.shields.io/badge/platform-Android_8.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 8.0+"></a> <a href="https://kotlinlang.org"><img src="https://img.shields.io/badge/kotlin-Jetpack_Compose-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin dan Jetpack Compose"></a> <a href="LICENSE"><img src="https://img.shields.io/github/license/ardiw1123/scify?label=license&color=D73A49" alt="lisensi"></a> <a href="https://github.com/ardiw1123/scify/actions/workflows/gradle.yml"><img src="https://img.shields.io/github/actions/workflow/status/ardiw1123/scify/gradle.yml?branch=master&label=build" alt="build"></a> <a href="https://github.com/ardiw1123/scify/commits/master"><img src="https://img.shields.io/github/last-commit/ardiw1123/scify?label=updated&color=0E8A9A" alt="pembaruan terakhir"></a>

<a href="https://github.com/ardiw1123/scify/releases/latest"><img src=".github/assets/download-apk.svg" width="300" alt="Download APK"></a>&nbsp;&nbsp;<a href="https://scify-download.my.id"><img src=".github/assets/visit-website.svg" width="300" alt="Kunjungi website Scify"></a>

[English](README.md) • Bahasa Indonesia

</div>

## ⚡ Sorotan

- 🔇 **Iklan dibisukan otomatis.** Scify menurunkan volume media saat iklan Spotify mulai dan mengembalikannya saat lagu berikutnya diputar.
- 🔒 **Tidak ada data yang keluar dari ponsel.** Tanpa pelacakan, tanpa analitik, dan tanpa server Scify yang mencatat riwayat pemutaran Anda.
- 🎵 **Mode Player opsional.** Masuk ke pemutar Spotify bawaan untuk memakai Shuffle dan Repeat terhitung pada akun Free.
- 🚨 **Tombol bisu darurat.** Senyapkan media seketika dari aplikasi atau tile Quick Settings jika ada iklan baru yang lolos.

## 📦 Unduh

| Platform | File | Kebutuhan |
|---|---|---|
| 🤖 Android | [`.apk`](https://github.com/ardiw1123/scify/releases/latest) | Android 8.0 atau lebih baru, aplikasi Spotify standar |

1. Pasang APK lalu buka Scify.
2. Buka Pengaturan Spotify, aktifkan **Device broadcast status**, lalu mulai ulang Spotify.
3. Kembali ke Scify dan tekan **Activate** di tab **Home**.

**Ada masalah?** [Buat issue](https://github.com/ardiw1123/scify/issues) dengan informasi tipe ponsel dan versi Android Anda.

## 📋 Fitur

| | |
|---|---|
| 🔇 **Bisukan iklan** | Membisukan iklan Spotify secara otomatis dan mengembalikan volume sebelumnya saat musik lanjut |
| 🎧 **Semua output audio** | Bekerja di speaker, headset kabel, dan Bluetooth (termasuk Bluetooth Compatibility Mode) |
| 🚨 **Bisu darurat** | Tekan **Mute Media Now** di aplikasi atau gunakan tile Quick Settings **Scify Protection** |
| 🎵 **Mode Player** | Pemutar Spotify bawaan opsional dengan Shuffle, Repeat (2 hingga 99 kali), kontrol layar kunci, dan Auto-Mute opsional |
| 📊 **Statistik & log** | Ringkasan iklan terbisu 7 hari terakhir dan log diagnostik yang bisa disalin saat melapor bug |
| 🎨 **Tampilan & bahasa** | Tema Light, Dark, dan System, serta pilihan bahasa Inggris dan Indonesia |
| ✍️ **Pola kustom** | Tambahkan pola iklan sendiri secara aman untuk menangkap iklan baru atau regional |

**Belum tersedia:** Spotify Lite, iOS, dan rilis di Play Store.

## 🔒 Privasi

Scify tidak memiliki server backend, analitik, maupun telemetri. Mode **Home** bekerja sepenuhnya offline saat memantau status pemutaran dari aplikasi Spotify. Pada mode **Player** opsional, akses internet hanya dipakai untuk memuat pemutar web Spotify, dan skrip bantu Scify tidak pernah berjalan di halaman login Spotify.

Untuk cara verifikasi APK, checksum, dan audit izin lengkap, lihat [SECURITY.md](SECURITY.md).

## 🧵 Cara kerja

Pada mode **Home**, Spotify membagikan info lagu yang sedang diputar ke Android saat **Device broadcast status** aktif. Scify memeriksa info itu di ponsel Anda, mengenali segmen iklan, menurunkan volume media ke nol, lalu mengembalikannya saat musik kembali berjalan (sambil tetap menghormati perubahan volume manual dari Anda). Pada mode **Player** opsional, Scify membuka pemutar web Spotify di dalam aplikasi agar Shuffle, Repeat, dan Auto-Mute bisa diatur terpisah dari mode Home.

## ❓ FAQ

<details>
<summary><b>Apakah benar-benar gratis?</b></summary>

<br>

Ya. Scify gratis dan open source di bawah lisensi MIT, tanpa iklan atau paket berbayar.

</details>

<details>
<summary><b>Apakah Scify mengumpulkan data saya?</b></summary>

<br>

Tidak. Scify tidak melacak aktivitas Anda, tidak menganalisis data Anda, dan tidak mengirim apa pun ke server. Statistik bisu dan log diagnostik tersimpan di ponsel Anda saja.

</details>

<details>
<summary><b>Izin apa saja yang dipakai Scify?</b></summary>

<br>

Scify menghindari izin pembaca notifikasi, aksesibilitas, jalan saat boot, dan SMS.

| Izin | Alasan Scify memintanya |
|---|---|
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE` | Menjaga Scify tetap memantau perubahan pemutaran Spotify di latar belakang |
| `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | Menjaga mode Player tetap memutar musik dengan kontrol layar kunci dan Bluetooth |
| `INTERNET` / `ACCESS_NETWORK_STATE` | Memuat pemutar web Spotify pada mode Player opsional |
| `POST_NOTIFICATIONS` | Menampilkan notifikasi status "Scify is running" pada Android 13 ke atas |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Memungkinkan Anda mencegah Android menghentikan Scify di latar belakang |
| `WAKE_LOCK` / `MODIFY_AUDIO_SETTINGS` | Mendukung pemutaran media di latar belakang dan pengaturan volume |

</details>

<details>
<summary><b>Kenapa Android menampilkan peringatan saat memasang APK?</b></summary>

<br>

Android menampilkan peringatan standar setiap kali aplikasi dipasang dari luar Play Store. Unduh Scify hanya dari [GitHub Releases](https://github.com/ardiw1123/scify/releases) atau [scify-download.my.id](https://scify-download.my.id). Anda bisa memverifikasi file unduhan dengan checksum yang tercantum di [SECURITY.md](SECURITY.md).

</details>

<details>
<summary><b>Kenapa Spotify Lite tidak didukung?</b></summary>

<br>

Spotify Lite tidak membagikan info apa yang sedang diputar ke aplikasi lain, sehingga Scify tidak bisa mengetahui kapan iklan dimulai.

</details>

<details>
<summary><b>Apakah login Spotify saya aman di mode Player?</b></summary>

<br>

Saat memakai mode Player opsional, Anda login langsung di halaman resmi Spotify (Android Autofill juga didukung). Skrip bantu Scify hanya berjalan di halaman pemutar web Spotify dan tidak pernah di halaman login. Sesi login tersimpan di ponsel Anda, dan tombol **Log Out / Clear Session** menghapusnya seketika.

</details>

<details>
<summary><b>Apakah Scify berafiliasi dengan Spotify?</b></summary>

<br>

Tidak. Scify adalah proyek independen dan tidak berafiliasi dengan atau didukung oleh Spotify.

</details>

<details>
<summary><b>Iklan kadang masih terdengar, atau volume Bluetooth bermasalah?</b></summary>

<br>

Coba langkah berikut:

1. Pastikan **Device broadcast status** aktif di Pengaturan Spotify, lalu mulai ulang Spotify.
2. Aktifkan **Unrestricted Battery** untuk Scify agar Android tidak menjeda pemantauan saat layar mati.
3. Aktifkan **Bluetooth Compatibility Mode** di Pengaturan Scify jika headset Anda mengabaikan perintah bisu standar.
4. Tambahkan pola iklan kustom di Pengaturan jika ada iklan tertentu yang terus lolos.
5. Jika masalah masih terjadi, salin log diagnostik dari Scify lalu lampirkan di [GitHub Issues](https://github.com/ardiw1123/scify/issues).

</details>

## 🛠️ Build dari kode sumber

Clone repositori lalu buka di Android Studio, atau jalankan perintah ini dari folder proyek:

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest
```

## 💬 Komunitas

Laporkan bug dan usulkan fitur di [GitHub Issues](https://github.com/ardiw1123/scify/issues). Pull request selalu diterima.

## 🙏 Kredit & Lisensi

Scify dibangun di atas [Mutify](https://github.com/teekamsuthar/Mutify) karya Teekam Suthar. Dirilis di bawah lisensi MIT, lihat [LICENSE](LICENSE).
