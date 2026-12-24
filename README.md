# ACE Music Studio — Aplikasi Android untuk ACE-Music V1 Flash (Backend Kaggle CLI)

Aplikasi Android native (Kotlin + Jetpack Compose + Material 3) lengkap dengan backend Python berbasis **[Kaggle CLI](https://github.com/Kaggle/kaggle-cli)** untuk membuat lagu menggunakan **[ACE-Music-V1-Flash](https://github.com/ACE-Music/ACE-Music-V1-Flash)** di **Kaggle GPU** (T4 x2 gratis, L4, atau A100).

---

## Mode Eksekusi GPU (`v1.1.0`)

1. **Mode Live Server Tanpa Tunnel (Direkomendasikan — 100% Resmi Kaggle API / CLI, Tanpa ngrok/cloudflared)**
   - Tekan **Hidupkan Server GPU** sekali → Kaggle menyalakan kernel `acemusic-live-server` dan memanaskan model `acemusic` 1x di VRAM.
   - Komunikasi 2 arah memakai **private Kaggle Datasets resmi** milik akun Anda (`<username>/acemusic-live-queue` untuk antrean lagu/shutdown dan `<username>/acemusic-live-outbox` untuk status & file audio) memanfaatkan token internal Kaggle `KAGGLE_API_V1_TOKEN`.
   - Setelah status **READY • GPU HANGAT**, setiap lagu baru selesai dalam **~30–60 detik** tanpa perlu cold start ulang!
   - Dilengkapi tombol **Matikan GPU (Stop)** dan **Auto-Stop saat idle** (default 30 menit, bisa diatur di Settings) agar kuota GPU gratis Kaggle tetap hemat.

2. **Mode Batch 1 Lagu (`Batch Kernel`)**
   - Setiap lagu dijalankan sebagai 1 kernel terpisah dan GPU otomatis mati begitu lagu selesai.

## Arsitektur Backend

Aplikasi ini mendukung **2 mode koneksi backend** yang dapat dipilih langsung dari tab **Settings**:

1. **Direct Kaggle API (Tanpa Server / Zero-Server)**
   - Aplikasi Android langsung berkomunikasi dengan endpoint RPC resmi Kaggle (`https://api.kaggle.com/v1/kernels.KernelsApiService/*` & `datasets.DatasetApiService/*`) menggunakan protokol yang sama dengan `kaggle-cli` / `kagglesdk`.
   - Mendukung autentikasi **API Token baru (`KGAT_...`)** maupun **Legacy `kaggle.json` (`username` + `key`)**.

2. **Kaggle CLI Bridge Server (`backend/`)**
   - Server FastAPI Python yang memanggil perintah resmi `kaggle` CLI (`kaggle kernels push/status/output` dan `kaggle datasets create/version/download`) dari repositori `https://github.com/Kaggle/kaggle-cli.git`.
   - Cocok dijalankan di laptop/PC, VPS, atau **Termux di Android**.

```
┌───────────────────────────┐         Mode A (Direct RPC)        ┌─────────────────────────────────┐
│  ACE Music Studio Android │ ─────────────────────────────────► │  Kaggle GPU Kernel (T4/L4/A100) │
│  (Compose + Media3 Player)│                                    │  • install ACE-Music-V1-Flash   │
└─────────────┬─────────────┘                                    │  • acemusic setup & download    │
              │ Mode B (HTTP)                                    │  • acemusic run ... -o song.mp3 │
              ▼                                                  └───────────────▲─────────────────┘
┌───────────────────────────┐      kaggle kernels push/status/                   │
│ Python FastAPI Backend    │ ───── output (Kaggle/kaggle-cli) ──────────────────┘
│ (backend/app/main.py)     │
└───────────────────────────┘
```

---

## Fitur Aplikasi Android (`android-app/`)

- **Tab Studio (`CreateScreen`)**:
  - Preset gaya cepat (*Lo-Fi Chill*, *Synthwave 80s*, *Indo Pop Ballad*, *Indie Folk*, *Jazz Piano Trio*, *Epic Orchestral*, *City Pop*).
  - Editor Deskripsi & Lirik dengan tombol sisip tag bagian (`[Intro]`, `[Verse 1]`, `[Chorus]`, `[Bridge]`, `[Outro]`, dll.) serta penghitung karakter **4.096** (sesuai batas resmi ACE-Music V1 Flash).
  - Pengaturan Pro: Durasi (Auto / 15–300 detik), Format Audio (`MP3`, `FLAC`, `WAV`), Partitur ABC (`--abc`), BPM, Key/Scale, Time Signature, Bahasa, Seed, Looped Transformer Depth (`1`/`2`/`3` pass), Mode Hemat VRAM (`--staged`), dan pilihan Accelerator Kaggle (`NvidiaTeslaT4`, `NvidiaL4`, `NvidiaTeslaA100`).
  - Pratinjau skrip Python Kaggle sebelum dikirim.
- **Tab Monitor (`JobsScreen`)**:
  - Auto-polling status kernel Kaggle (`QUEUED`, `RUNNING`, `COMPLETE`, `ERROR`).
  - Unduh audio output + metadata + partitur `.abc` + log eksekusi kernel langsung ke perangkat.
  - Pintasan buka halaman kernel di Kaggle Web.
- **Tab Library (`LibraryScreen`)**:
  - Pemutar audio bawaan (**Media3 ExoPlayer**) dengan kontrol Play/Pause, seek bar, dan loop.
  - Penampil partitur notasi **ABC**.
  - Bagikan/ekspor file audio (`.mp3`/`.flac`/`.wav`) via Android Share Sheet (`FileProvider`).
- **Tab Settings (`SettingsScreen`)**:
  - Switcher **Direct Kaggle API** vs **Kaggle CLI Server**.
  - Mendukung token `KGAT_...` atau tempel langsung isi file `kaggle.json`.
  - Opsi Kernel Private (`is_private = true`) dan **Kaggle Dataset cache bobot model** (opsional, agar run berikutnya lebih cepat tanpa unduh ulang model dari Hugging Face).
  - Tombol **Simpan & Tes** untuk memverifikasi koneksi.

---

## Cara Mendapatkan Kredensial Kaggle

1. Login ke [https://www.kaggle.com/settings/api](https://www.kaggle.com/settings/api).
2. Pilih salah satu:
   - **Cara Baru (Direkomendasikan)**: Klik **Generate New Token** untuk mendapatkan token `KGAT_...`.
   - **Cara Legacy**: Klik **Create Legacy API Key** untuk mengunduh `kaggle.json` (`{"username":"...","key":"..."}`).
3. Masukkan username Kaggle dan token/key tersebut di tab **Settings** pada aplikasi Android.

> **Tips:** Pastikan akun Kaggle Anda sudah terverifikasi nomor teleponnya agar kuota **GPU T4 x2** dan **Internet** pada Kaggle Kernel aktif.

---

## Cara Menjalankan Backend Python (`kaggle-cli`)

Jika Anda ingin menggunakan mode **Kaggle CLI Server**:

```bash
cd backend
python3 -m venv .venv
source .venv/bin/activate

# Install Kaggle CLI resmi langsung dari GitHub + dependensi server
pip install -r requirements.txt
pip install "git+https://github.com/Kaggle/kaggle-cli.git"

# Set kredensial (opsional jika sudah mengirim via header dari aplikasi Android)
export KAGGLE_API_TOKEN="KGAT_xxxxxxxx"
export KAGGLE_USERNAME="username_kaggle_anda"

# Jalankan server
uvicorn app.main:app --host 0.0.0.0 --port 8000
```

Di aplikasi Android -> **Settings**:
- Pilih **Kaggle CLI Server**
- Isi URL server:
  - Emulator Android ke PC lokal: `http://10.0.2.2:8000`
  - HP fisik dalam satu Wi-Fi: `http://<IP_PC_ANDA>:8000`
  - Termux di HP yang sama: `http://127.0.0.1:8000`

### Menjalankan Unit Test Backend

```bash
cd backend
pytest -v
```

---

## Cara Build APK Android

Prasyarat: JDK 17+ dan Android SDK (API 35).

```bash
cd android-app
./gradlew testDebugUnitTest assembleDebug
```

File APK hasil build akan berada di:
`android-app/app/build/outputs/apk/debug/app-debug.apk`

---

## Referensi

- [ACE-Music/ACE-Music-V1-Flash](https://github.com/ACE-Music/ACE-Music-V1-Flash)
- [Kaggle/kaggle-cli](https://github.com/Kaggle/kaggle-cli)
