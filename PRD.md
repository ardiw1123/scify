# Product Requirements Document: Scify

Saya telah menyusun `CONTEXT.md` untuk ringkasan arsitektur dan audit bug kode sumber Mutify, dan selanjutnya dokumen ini menetapkan kebutuhan produk serta spesifikasi teknis untuk membangun **Scify** sebagai fork modern dari `teekamsuthar/Mutify`.

## 1. Ringkasan eksekutif

### Pernyataan masalah
Pengguna akun gratis Spotify di ponsel Android sering mendengar minimal 4 iklan beruntun dengan volume keras saat bepergian. Aplikasi Mutify versi lama (`targetSdkVersion 30`, commit terakhir Agustus 2021) gagal membisukan iklan secara konsisten di Android modern karena menebak iklan memakai timer sisa lagu, menaruh logika di `MainActivity`, terhambat Doze Mode saat layar mati, dan gagal mengikuti batasan izin Android 12 sampai 16.

### Solusi yang diusulkan
Scify memodernisasi Mutify dengan memindahkan deteksi iklan ke `NotificationListenerService` dan `MediaSessionManager` di dalam `ForegroundService` khusus (dengan `Device Broadcast Status` sebagai sinyal cadangan), memisahkan logika deteksi dari UI, serta merombak antarmuka menjadi lebih bersih dengan Material 3 dan panduan izin langkah demi langkah.

### Kriteria keberhasilan
1. Latensi pembisuan iklan (`mute`) terjadi maksimal 500 ms setelah metadata `MediaSession` Spotify berpindah dari lagu ke iklan.
2. Akurasi deteksi iklan mencapai minimal 95% dalam pengujian 20 segmen iklan saat layar ponsel terkunci dan berada di dalam saku.
3. Nol kejadian salah bisu permanen (volume musik tidak boleh tetap bisu lebih dari 2 detik setelah iklan selesai dan lagu baru mulai diputar).
4. Layanan latar belakang bertahan minimal 2 jam pemutaran aktif dengan layar terkunci dan setelah pengguna menyapu bersih `MainActivity` dari layar Recents.
5. Proyek ter-build bersih di Android SDK terbaru (`targetSdk` 35 atau lebih tinggi) dengan 0 error lint dan seluruh unit test `AdDetector` lulus.

## 2. Pengalaman pengguna dan fungsionalitas

### Persona pengguna
Pendengar musik harian pengguna Spotify Free di Android yang sering bepergian dengan earphone atau audio Bluetooth, menginginkan pengalaman dengar yang tenang tanpa suara iklan keras dan tanpa harus membuka layar HP berulang kali.

### User stories dan kriteria penerimaan

#### US-1: Panduan setup dan izin terarah
Sebagai pengguna baru, saya ingin dipandu melewati izin Android yang diperlukan agar layanan bisa berjalan andal tanpa harus menebak pengaturan tersembunyi.

Kriteria penerimaan:
1. Aplikasi menampilkan daftar periksa status izin secara langsung: Notification Access (`BIND_NOTIFICATION_LISTENER_SERVICE`), Notifikasi (`POST_NOTIFICATIONS` pada Android 13+), dan Pengecualian Optimasi Baterai (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` atau halaman pengaturan baterai).
2. Setiap item memiliki tombol yang langsung membuka halaman pengaturan sistem terkait dan memperbarui status menjadi tercentang otomatis saat pengguna kembali ke aplikasi.
3. Pengaturan `Device Broadcast Status` di aplikasi Spotify ditampilkan sebagai langkah opsional untuk jalur cadangan, bukan pemblokir utama.

#### US-2: Pembisuan iklan otomatis dan pemulihan volume
Sebagai pendengar di perjalanan, saya ingin volume musik otomatis dibisukan saat iklan Spotify mulai dan kembali ke level sebelumnya saat lagu berikutnya berjalan, meskipun layar HP mati atau terhubung ke Bluetooth.

Kriteria penerimaan:
1. Saat metadata `com.spotify.music` berubah menjadi iklan, Scify menyimpan status bisu sebelumnya lalu membisukan `AudioManager.STREAM_MUSIC` dalam waktu <= 500 ms.
2. Jika pengguna sudah membisukan volume secara manual sebelum iklan muncul, Scify tidak membuka mute secara otomatis saat lagu berikutnya dimulai.
3. Jeda singkat antar-iklan dalam satu blok iklan (misalnya antar 4 iklan beruntun) diredam memakai jeda pemulihan (debounce) terkonfigurasi agar volume tidak menyala sesaat di antara dua iklan.
4. Volume tidak pernah diubah saat aplikasi lain (misalnya YouTube atau WhatsApp Voice Note) sedang menjadi sumber audio aktif.

#### US-3: Dashboard modern dan kontrol cepat
Sebagai pengguna, saya ingin melihat status proteksi, metadata lagu atau iklan saat ini, dan mengontrol mute dengan satu sentuhan melalui antarmuka yang bersih.

Kriteria penerimaan:
1. Layar utama menampilkan indikator status yang jelas (Aktif Menjaga, Iklan Dibisukan, Jeda/Idle, atau Izin Belum Lengkap), kartu media Spotify aktif, sakelar utama layanan, serta tombol mute/unmute manual untuk kondisi darurat.
2. Tersedia Android Quick Settings Tile (`TileService`) agar pengguna bisa mengaktifkan atau menonaktifkan Scify langsung dari panel notifikasi tanpa membuka aplikasi.
3. Antarmuka mengikuti tema terang/gelap sistem (Material 3 / Material You) dengan opsi paksa mode gelap.

#### US-4: Layanan latar belakang persisten dan kontrol notifikasi
Sebagai pengguna yang membiarkan Spotify berjalan di saku, saya ingin layanan tetap hidup meski layar utama Scify saya tutup dari daftar aplikasi terbaru.

Kriteria penerimaan:
1. Mematikan atau menyapu `MainActivity` dari Recents tidak menghentikan deteksi iklan maupun mematikan receiver.
2. Notifikasi foreground menampilkan status terkini (misalnya "Memantau Spotify" atau "Iklan dibisukan") dengan tombol aksi `Jeda` dan `Berhenti` menggunakan `PendingIntent` dengan `FLAG_IMMUTABLE`.

#### US-5: Alat diagnostik dan penyetelan keandalan
Sebagai pengguna, saya ingin bisa menyesuaikan jeda unmute dan melihat log deteksi lokal jika Spotify mengubah format iklannya.

Kriteria penerimaan:
1. Layar pengaturan menyediakan slider atau pilihan jeda debounce unmute (rentang 200 ms sampai 1500 ms, default 400 ms).
2. Layar diagnostik menampilkan 50 transisi metadata Spotify terakhir secara lokal (judul, artis, durasi, hasil klasifikasi iklan/lagu, dan stempel waktu) dengan tombol salin atau hapus log.

### Non-goals
1. Tidak memblokir request iklan jaringan, tidak menyaring DNS/VPN, dan tidak menghilangkan iklan dari antrean putar Spotify.
2. Tidak memodifikasi APK Spotify, tidak membutuhkan akses root, dan tidak mengakali DRM Widevine maupun batas shuffle/skip akun gratis Spotify.
3. Tidak mendukung Spotify Lite kecuali `MediaSession` sistem mengekspos metadata yang sama lengkapnya.
4. Tidak memiliki server backend, akun pengguna, analitik jarak jauh, atau pengumpulan data ke internet.

## 3. Kebutuhan sistem AI

Tidak berlaku. Scify adalah utilitas Android deterministik berbasis aturan state machine dan event sistem tanpa model AI atau inferensi machine learning.

## 4. Spesifikasi teknis

### Gambaran arsitektur
Aliran data dipisahkan menjadi empat lapisan yang berjalan independen dari lifecycle Activity:

```text
[NotificationListenerService + MediaSessionManager] ---+
                                                       |--> [AdDetector (State Machine)] --> [VolumeController (AudioManager)]
[SpotifyBroadcastReceiver (Dynamic Fallback)] ---------+              |
                                                                      v
                                                        [ScifyForegroundService] <---> [StateFlow] ---> [MainActivity / TileService]
```

`ScifyNotificationListener` memantau sesi media aktif khusus paket `com.spotify.music`. Setiap perubahan `MediaMetadata` dan `PlaybackState` (atau broadcast fallback dari `Device Broadcast Status`) dikirim ke `AdDetector`. `AdDetector` memutuskan transisi status (`IDLE`, `PLAYING_TRACK`, `PLAYING_AD`, `UNMUTE_DEBOUNCE`) lalu memerintahkan `VolumeController` untuk membisukan atau memulihkan `STREAM_MUSIC`. Seluruh state dipancarkan melalui `StateFlow` agar `MainActivity`, notifikasi foreground, dan `TileService` selalu sinkron tanpa referensi statis ke Activity.

### Heuristik deteksi iklan dan kasus tepi
`AdDetector` mengklasifikasikan sesi `com.spotify.music` sebagai iklan jika memenuhi salah satu kondisi berikut:
1. `METADATA_KEY_TITLE` cocok dengan label iklan dikenal (misalnya `"Advertisement"`, `"Spotify"`, `"Iklan"`, tidak peka huruf besar/kecil) disertai `METADATA_KEY_ARTIST` dan `METADATA_KEY_ALBUM` kosong atau berisi `"Spotify"`.
2. `METADATA_KEY_MEDIA_ID` atau broadcast extra `id` diawali dengan `"spotify:ad:"`.
3. `METADATA_KEY_ARTIST` kosong dan durasi (`METADATA_KEY_DURATION`) berada di rentang > 0 ms dan <= 45.000 ms saat status pemutaran `STATE_PLAYING`.

Kasus tepi yang harus ditangani:
1. Jeda antar-iklan: saat transisi dari `PLAYING_AD` ke metadata lagu, mulai hitung mundur debounce (default 400 ms). Jika metadata berikutnya kembali terdeteksi sebagai iklan sebelum debounce selesai, batalkan unmute dan pertahankan status bisu.
2. Mute manual pengguna: catat flag `mutedByApp` hanya ketika Scify yang menurunkan volume dari kondisi tidak bisu. Saat transisi kembali ke lagu, pulihkan volume hanya jika `mutedByApp == true`.
3. Audio fokus lain: jika `PlaybackState` Spotify berubah menjadi `STATE_PAUSED` atau `STATE_STOPPED` saat iklan berlangsung dan sesi tidak lagi aktif, pulihkan volume yang sempat dibisukan oleh Scify agar aplikasi lain tidak ikut bisu.

### Titik integrasi dan izin Android
1. `BIND_NOTIFICATION_LISTENER_SERVICE` pada komponen `ScifyNotificationListener` untuk membaca `MediaController` milik `com.spotify.music`.
2. `FOREGROUND_SERVICE` dan `FOREGROUND_SERVICE_SPECIAL_USE` (Android 14+) untuk menjalankan `ScifyForegroundService` secara persisten.
3. `POST_NOTIFICATIONS` (Android 13+) untuk menampilkan status layanan dan tombol kontrol di panel notifikasi.
4. Blok `<queries>` untuk paket `com.spotify.music` guna memeriksa instalasi Spotify dan membuka pengaturan Spotify.
5. `AudioManager` (`STREAM_MUSIC` dengan `ADJUST_MUTE` dan `ADJUST_UNMUTE`, serta fallback simpan/pulihkan level volume integer jika perangkat Bluetooth mengabaikan `ADJUST_MUTE`).
6. `TileService` untuk Quick Settings Tile Android.

### Keputusan tech stack (perlu konfirmasi)
1. Bahasa dan UI: `[TBD: Rekomendasi Kotlin + Jetpack Compose + Material 3; alternatif tetap Java + XML Views dari basis Mutify lama]`
2. Versi SDK target: `[TBD: Rekomendasi minSdk 26 (Android 8.0) untuk API NotificationChannel/MediaSession yang seragam dan targetSdk 35 atau 36; alternatif mempertahankan minSdk 21]`
3. Jalur distribusi: `[TBD: Rekomendasi build APK pribadi / GitHub Releases tanpa ketergantungan Play Core; alternatif rilis ke Google Play Store dengan kepatuhan deklarasi FOREGROUND_SERVICE_SPECIAL_USE]`

### Keamanan, privasi, dan kepatuhan
Aplikasi berjalan 100% lokal di perangkat tanpa izin `INTERNET`. Listener notifikasi hanya memfilter `MediaController` milik `com.spotify.music` dan langsung mengabaikan isi notifikasi aplikasi perpesanan atau aplikasi lain. Lisensi MIT dan atribusi hak cipta asli Teekam Suthar tetap dipertahankan sesuai repositori hulu.

## 5. Risiko dan peta jalan

### Peta jalan bertahap
1. **MVP (v1.0)**: Fork repositori ke `D:\Project\scify`, pembaruan Gradle/AGP dan SDK tanpa `jcenter()`, implementasi `ScifyNotificationListener` + `AdDetector` + `VolumeController` + `ScifyForegroundService`, unit test state machine `AdDetector`, alur onboarding izin terpandu, serta layar utama Material 3.
2. **v1.1**: Penambahan Android Quick Settings Tile, penyetelan debounce unmute di pengaturan, tampilan 50 log diagnostik lokal, tautan khusus pengecualian baterai OEM (Xiaomi, Samsung, Oppo, Vivo), dan penanganan khusus volume absolut Bluetooth.
3. **v2.0**: Dukungan pola label iklan multi-bahasa yang bisa ditambah pengguna, statistik lokal jumlah iklan yang dibisukan per sesi atau minggu, dan evaluasi dukungan pemutar audio lain jika dibutuhkan.

### Risiko teknis dan mitigasi
1. Perubahan label metadata Spotify di pembaruan aplikasi masa depan. Mitigasi: sediakan layar diagnostik log metadata dan dukungan pola deteksi yang dapat disesuaikan di `AdDetector`.
2. Pembatasan latar belakang agresif oleh vendor HP (MIUI/HyperOS, ColorOS, OneUI, FuntouchOS). Mitigasi: pertahankan layanan di `NotificationListenerService` yang terikat oleh sistem OS dan arahkan pengguna ke pengaturan autostart/baterai tanpa batas saat onboarding.
3. Perilaku `ADJUST_MUTE` pada headset Bluetooth dengan Absolute Volume. Mitigasi: uji langsung di perangkat Bluetooth dan sediakan opsi mode mute berbasis simpan-dan-nolkan level `setStreamVolume` jika `ADJUST_MUTE` tidak membisukan output Bluetooth.
4. Batasan Google Play terhadap `FOREGROUND_SERVICE_SPECIAL_USE`. Mitigasi: jika distribusi hanya APK pribadi (`[TBD]`), tipe ini cukup dideklarasikan di manifest; jika menargetkan Play Store, siapkan penjelasan fungsionalitas atau evaluasi tipe layanan yang disetujui Play Console.
5. Ketidakcocokan JDK 25 lokal terhadap versi Gradle/AGP tertentu. Mitigasi: gunakan versi Gradle 8.x/9.x terbaru yang kompatibel atau arahkan `org.gradle.java.home` ke JDK 17/21 atau JBR bawaan Android Studio.
