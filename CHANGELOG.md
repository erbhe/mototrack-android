# Changelog — MotoTrack

Seluruh riwayat perubahan dan evolusi fitur **MotoTrack** (Android + Samsung Galaxy Watch 8).

## [v1.3.0-eco-hr] — 2026-12-29

### Ditambahkan
- **Tata Letak Replay Opsi 2 — Perimeter Bersih (~80% Peta)** di `RideDetailScreen`:
  - Peta *full-bleed* dengan tengah layar terbuka dan kontrol transparan mengambang di tepi.
  - **1 Hero Speedometer Dial** beranimasi (jarum rotasi + busur warna zona) + pill **Jarak**, **Waktu**, dan **❤ BPM**.
  - **Kompas Azimuth** (derajat + arah mata angin Indonesia `U/TL/T/TG/S/BD/B/BL`) dan elevasi (`mdpl`) di sudut kanan atas.
  - **Sparkline Elevasi mini** di sudut kanan bawah (ketuk untuk membuka drawer Elevasi penuh).
  - **Time Slider** dengan penanda event (**Transit** oranye, **Top Speed** ungu), **Jam WIB**, **Koordinat (ketuk untuk salin)**, kecepatan replay **`0.5x–100x`**, dan tombol **Skip Transit**.
- **Pilihan Basemap Gratis Baru (Default: `OSM Gelap`)**:
  - `OSM Gelap` ★ (default malam)
  - `OpenFreeMap Liberty` (`https://tiles.openfreemap.org/styles/liberty` via MapLibre GL JS v4.7.1)
  - `Satelit` (Esri World Imagery)
  - `OSM Terang`
  - `Kanvas Offline`
- **Lokasi Lengkap di Bawah Time Slider** (`NominatimGeocoder`):
  - Format: **`Nama Jalan · Kelurahan/Desa · Kecamatan · Kota/Kabupaten · Provinsi`**.
  - Hanya diambil saat *replay* dengan *debounce* + cache SQLite (`address_cache`) sehingga **0% konsumsi baterai tambahan saat berkendara**.
- **Estimasi BBM Akurat — Opsi B (Kartu Analisis Eco Riding)** (`FuelEstimator` & `SettingsScreen`):
  - Konfigurasi **Jenis Motor** (*Matic, Bebek, Sport/Naked, Trail/Adventure, Touring/Cruiser*), **CC Motor** (`50–1500 cc`), **Kondisi Motor** (*Prima, Normal, Kurang Prima*), dan opsi *override* `km/L` manual.
  - Perhitungan per segmen berdasarkan tier kecepatan (*macet / irit / cepat*) dan penalti tanjakan (`mdpl`).
  - **Pengecekan Harga BBM Bulanan (`YYYY-MM`)** (`FuelPriceUpdater`), default acuan Pertamina Des 2026 (Pertamax Rp 15.950/L, Pertalite Rp 10.000/L, Green 95 Rp 19.150/L, Turbo Rp 19.600/L), banner pengingat saat bulan berganti, input manual, dan tautan ke situs resmi Pertamina Patra Niaga.
- **Pemantauan & Riwayat Detak Jantung (BPM) dari Samsung Galaxy Watch 8**:
  - `HeartRateMonitorService` (`foregroundServiceType="health"`) memakai `SensorManager` (`TYPE_HEART_RATE`) dengan **hardware batching 10 detik**, dikirim ke HP per batch tiap 15 detik melalui Bluetooth (`/mototrack/hr`).
  - Tetap **0 izin GPS/lokasi** di jam; tombol **Sensor BPM: ON/OFF** tersedia langsung di layar jam.
  - Drawer **❤ BPM** di layar Replay menampilkan ringkasan *Kini / Rata-rata / Maks / Min*, **bar zona detak jantung** (*Santai <95*, *Normal 95–115*, *Tinggi >115 BPM*), **grafik area BPM tersinkronisasi slider**, serta **daftar riwayat berstempel waktu** (ketuk untuk lompat ke momen tersebut).
  - **Auto-hide saat Galaxy Watch tidak terkoneksi**: badge live `❤ BPM`, pill sudut `❤ BPM`, tombol drawer `❤ BPM`, dan drawer riwayat detak jantung otomatis disembunyikan ketika jam terputus (data tersimpan di database tetap aman dan tampil kembali saat jam terhubung).
- **Profil Elevasi & Ekspor GPX 1.1**:
  - Perekaman elevasi gratis dari `location.altitude` (*EMA smoothing*) + tombol enrich online via OpenTopoData (`SRTM90m`) dengan fallback Open-Elevation.
  - Ekspor GPX 1.1 kini menyertakan `<ele>` dan `<gpxtpx:TrackPointExtension><gpxtpx:hr>`.
- **Room Database v2** dengan migrasi non-destruktif `MIGRATION_1_2` dan tabel `address_cache`.
- **Unit Test**: `V13FeaturesTest` (7 test) — total **22/22 unit test lulus**.

## [v1.2.0-wear] — 2026-12-27

### Ditambahkan
- **Mode Baterai GPS Adaptif (`BALANCED_TOURING`)**:
  - Polling 3 dtk / jarak 6 m / batching 4,5 dtk saat berkendara, otomatis turun ke 20 dtk / 15 m *low-power* saat diam/transit.
  - Bulk DB write setiap 15 titik / 20 dtk dan update notifikasi kronometer setiap 10 dtk.
- **Modul Pendamping Wear OS (`:wear`) untuk Samsung Galaxy Watch 8**:
  - Metode **Remote Companion** (0 GPS di jam, tampilan AMOLED hitam pekat) terhubung ke HP melalui Bluetooth **Wearable Data Layer**.
  - Kontrol jarak jauh: Mulai Motor, Simulasi, Jeda/Lanjut, Tandai Transit, Selesai & Simpan.
- **Unit Test**: `BatteryAndWearTest`.

## [v1.1.0-osm] — 2026-12-26

### Diubah
- Menjadikan **OpenStreetMap (`osmdroid`) + OSRM Map Matching (`match/v1/driving`)** sebagai penyedia peta & *snap-to-road* default **100% gratis tanpa API Key**.
- Google Maps & Google Roads API tetap dipertahankan sebagai opsi tambahan di Pengaturan.
- **Unit Test**: `OsrmRoadSnapperTest`.

## [v1.0.0] — 2026-12-26

### Ditambahkan
- Aplikasi Android tracking motor dasar (**Kotlin + Jetpack Compose + Room DB**).
- Perekaman `ForegroundService` GPS dengan filter Kalman, deteksi berhenti/transit otomatis (`>= 2 menit`) & manual.
- Analisis **Zona Kecepatan** dan **Zona Waktu** (`5 / 10 / 15 menit`) dengan polyline berwarna.
- Pemutaran animasi rute (Replay), ekspor **GPX 1.1 & JSON**, Google Maps + Google Roads API (`snapToRoads`), 2 rute contoh (Bandung–Lembang & Jakarta), dan simulator indoor.
- **Unit Test**: `GoogleRoadsSnapperTest`, `ReplayEngineTest`, `RideExporterTest`, `StopDetectorTest`, `ZoneAnalyzerTest`.
