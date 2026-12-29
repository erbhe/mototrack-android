# MotoTrack `v1.3.0-eco-hr` — Android + Samsung Galaxy Watch 8

Aplikasi tracking perjalanan motor berbasis **Kotlin + Jetpack Compose** dengan fokus peta maksimal (**Opsi 2 — Perimeter Bersih**), **100% gratis tanpa API Key** (OpenStreetMap + OSRM + OpenFreeMap Liberty + Satelit Esri), estimasi BBM akurat (**Opsi B — Kartu Analisis Eco Riding**), profil ketinggian/azimuth, reverse geocoding alamat lengkap, dan pemantauan detak jantung (**BPM**) hemat baterai dari **Samsung Galaxy Watch 8**.

## File APK Siap Instal

| Perangkat | File APK | Ukuran | Package / Versi |
| :--- | :--- | :---: | :--- |
| **HP Android (min Android 8.0)** | `MotoTrack-Phone-v1.3.0-debug.apk` | 20 MB | `id.mototrack.app` • `v1.3.0-eco-hr` (`versionCode=4`) |
| **Samsung Galaxy Watch 8 (Wear OS 3–6)** | `MotoTrack-GalaxyWatch-v1.3.0-debug.apk` | 53 MB | `id.mototrack.app` • `v1.3.0-eco-hr` (`versionCode=4`) |

> Kedua APK memakai `applicationId` dan signing key yang sama agar komunikasi Bluetooth **Wearable Data Layer** berjalan otomatis.

## Fitur Utama `v1.3.0-eco-hr`

1. **Tata Letak Replay Opsi 2 — Perimeter Bersih (~80% Peta)**
   - Peta *full-bleed* dengan tengah layar 100% terbuka dan kontrol transparan mengambang di tepi.
   - **Basemap Gratis (Default: OSM Gelap)**:
     - **OSM Gelap** ★ (default malam)
     - **OpenFreeMap Liberty** (`https://tiles.openfreemap.org/styles/liberty` via MapLibre GL JS v4.7.1)
     - **Satelit** (Esri World Imagery)
     - **OSM Terang**
     - **Kanvas Offline**
   - **Kanan atas**: Kompas **Azimuth** (derajat + arah mata angin Indonesia `U/TL/T/TG/S/BD/B/BL`) + Ketinggian (`mdpl`).
   - **Kiri bawah**: **1 Hero Speedometer Dial** (jarum animasi + busur warna zona) + pill **Jarak**, **Waktu**, dan **❤ BPM** (jika tersedia).
   - **Kanan bawah**: **Sparkline Elevasi mini** (ketuk untuk membuka grafik penuh).
   - **Time Slider bawah**: Penanda titik event (**Transit** oranye, **Top Speed** ungu), **Jam asli (`WIB`)**, **Koordinat (ketuk untuk salin)**, kecepatan replay **`0.5x–100x`**, dan tombol **Skip Transit**.
   - **Alamat lengkap di bawah slider**: **`Nama Jalan · Kelurahan/Desa · Kecamatan · Kota/Kabupaten · Provinsi`** via OSM Nominatim (diambil *hanya* saat replay dengan *debounce* + cache Room `address_cache` → **0% konsumsi baterai tambahan saat berkendara**).
   - **5 Drawer 1-ketuk**: `Eco BBM`, `Elevasi`, `Zona`, `Transit`, dan `BPM`.

2. **Estimasi BBM Akurat — Opsi B (Kartu Analisis Eco Riding)**
   - Pengaturan lengkap di **Pengaturan → Profil Motor & Estimasi BBM**:
     - **Jenis Motor**: Matic (CVT), Bebek, Sport/Naked, Trail/Adventure, Touring/Cruiser
     - **CC Motor**: Preset `110 / 125 / 150 / 160 / 250 / 500 cc` atau input custom (`50–1500 cc`)
     - **Kondisi Motor**: Prima (Baru Servis), Normal (Harian), Kurang Prima / Agak Boros
     - **Override manual `km/L`** (opsional)
   - Perhitungan per segmen berdasarkan tier kecepatan (`<20 km/j` macet hingga `≥80 km/j`) dan penalti tanjakan (`mdpl`).
   - **Cek Harga BBM Bulanan (`YYYY-MM`)**:
     - Default terverifikasi Desember 2026: Pertamax **Rp 15.950/L**, Pertalite **Rp 10.000/L**, Pertamax Green 95 **Rp 19.150/L**, Pertamax Turbo **Rp 19.600/L**.
     - Pengecekan otomatis non-blocking setiap awal bulan baru, banner pengingat jika bulan berganti, input manual, dan tombol tautan ke situs resmi Pertamina Patra Niaga.

3. **Detak Jantung (BPM) dari Samsung Galaxy Watch 8 (Hemat Baterai)**
   - **Zero GPS di Jam**: GPS tetap direkam di HP agar baterai Galaxy Watch tetap sangat awet.
   - Menggunakan `SensorManager` (`TYPE_HEART_RATE`) dengan **hardware batching 10 detik** di `HeartRateMonitorService` (`foregroundServiceType="health"`).
   - Data dikirim ke HP per batch setiap 15 detik melalui Bluetooth (`/mototrack/hr`), bisa dihidupkan/dimatikan kapan saja lewat tombol **`Sensor BPM`** di jam.
   - Pada **Galaxy Watch 8 (Wear OS 6)**, izin `BODY_SENSORS` otomatis meminta akses detak jantung (`READ_HEART_RATE`).

4. **Elevasi & Ekspor GPX 1.1 / JSON**
   - Elevasi direkam gratis dari sinyal GPS (`location.altitude` + *EMA smoothing*).
   - Tersedia tombol **"Ambil Profil Elevasi Online (Gratis)"** di drawer Elevasi menggunakan OpenTopoData (`SRTM90m`) dengan fallback Open-Elevation.
   - Ekspor **GPX 1.1** kini menyertakan `<ele>` dan `<gpxtpx:TrackPointExtension><gpxtpx:hr>` (kompatibel dengan aplikasi analisis rute pihak ketiga).

5. **Database Room `v2` & Migrasi Aman**
   - Upgrade non-destruktif `MIGRATION_1_2` mempertahankan riwayat perjalanan lama dan menambahkan kolom elevasi, BPM, serta tabel `address_cache`.

## Pengujian Otomatis

Seluruh **22 unit test** (`:app:testDebugUnitTest`) lulus 100%:
- `V13FeaturesTest` (7 test): profil motor/CC/kondisi & tanjakan BBM, validasi regex harga Pertamax, deadband elevasi, arah Azimuth Indonesia, parsing alamat lengkap Nominatim (`Jalan · Kelurahan · Kecamatan · Kota · Provinsi`), serialisasi batch HR Watch, dan ekspor GPX `<ele>` + `<gpxtpx:hr>`.
- `BatteryAndWearTest` (2), `GoogleRoadsSnapperTest` (2), `OsrmRoadSnapperTest` (3), `ReplayEngineTest` (2), `RideExporterTest` (1), `StopDetectorTest` (3), `ZoneAnalyzerTest` (2).

> *Catatan*: Verifikasi dilakukan melalui kompilasi Gradle, unit test JVM, dan inspeksi `aapt2 dump badging`. Pengujian UI interaktif dan koneksi Bluetooth langsung perlu dicoba pada HP Android & Galaxy Watch 8 fisik.

## Riwayat Perubahan & Preview Desain

- Lihat riwayat lengkap dari `v1.0.0` hingga `v1.3.0-eco-hr` di [CHANGELOG.md](CHANGELOG.md).
- Prototype & preview interaktif tersimpan di folder `docs/previews/`:
  - `docs/previews/mototrack_v13_live_preview.html` (preview interaktif HP + Galaxy Watch 8 + riwayat BPM & toggle koneksi jam)
  - `docs/previews/mototrack_mapfirst_layouts.html` (opsi layout *map-first*)
  - `docs/previews/fuel_visual_options.html` (opsi visual BBM)
  - `docs/previews/mototrack_v13_full_design.html` & `docs/previews/speedometer_design.html`

## Instalasi & Pembaruan

- **HP Android**: Instal `MotoTrack-Phone-v1.3.0-debug.apk` (bisa langsung menimpa v1.2.0 — data riwayat tetap aman berkat migrasi Room `v1→v2`).
- **Galaxy Watch 8**: Aktifkan *ADB Debugging* & *Wireless Debugging* di jam, lalu instal:
  ```bash
  adb install -r MotoTrack-GalaxyWatch-v1.3.0-debug.apk
  ```
- Saat pertama kali memulai perjalanan dengan **Sensor BPM: ON**, ketuk **Izinkan** pada prompt akses sensor detak jantung di jam.
