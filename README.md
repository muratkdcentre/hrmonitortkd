# MTC Multi-HR Monitor BLE (Android Phone & Tablet)

Aplikasi pemantau detak jantung (*Heart Rate Monitor*) **multi-wearable via Bluetooth Low Energy (BLE)** untuk smartphone & tablet Android (tested layout untuk Google Pixel 7a & Honor Pad 10).

## Fitur Utama
- **Multi-Wearable Paralel:** Menghubungkan banyak smartwatch (Garmin *Broadcast HR*, Polar, Coros, Suunto, Amazfit) maupun *chest strap* BLE sekaligus.
- **Kotak Atlet Kustom & Tersimpan Otomatis:** Tap bagian atas kotak tiap wearable untuk memberi nama atlet dan mengatur **Max HR** masing-masing (tersimpan permanen berdasarkan MAC address jam).
- **Sambung Ulang Cepat:** Menyimpan daftar wearable dari sesi terakhir sehingga cukup 1 kali tap untuk menghubungkan ulang semua jam.
- **Perekaman Waktu Zona Z1–Z5 Real-Time & Edwards TRIMP:**
  - **Z1:** 50–59% Max HR
  - **Z2:** 60–69% Max HR
  - **Z3:** 70–79% Max HR
  - **Z4:** 80–89% Max HR
  - **Z5:** 90–100% Max HR
- **Export CSV:** Ekspor laporan sesi (Avg HR, Peak HR, durasi REST & Z1–Z5, dan Edwards TRIMP) ke file `.csv`.

## Cara Build APK Otomatis di GitHub
1. Buat repository baru di GitHub (misalnya `multihr-monitor-ble`).
2. Upload seluruh isi folder proyek ini (termasuk folder `.github/workflows/build-apk.yml`).
3. Buka tab **Actions** di repository GitHub tersebut dan tunggu workflow **Build Multi-HR Monitor APK** selesai (ikon centang hijau).
4. Unduh file **`MultiHRMonitor-BLE-debug-apk`** di bagian **Artifacts** pada halaman workflow run tersebut, ekstrak, lalu install `app-debug.apk`.
