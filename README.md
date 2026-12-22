# AutoFisher (Android Real-Time Auto-Fishing)

Project Kotlin Android lengkap yang siap di-build menjadi `app-debug.apk` via **GitHub Actions**.

## Cara Build APK di GitHub Actions
1. Ekstrak seluruh isi file ZIP ini dan upload ke repository GitHub (pastikan folder `.github/workflows/build.yml` ikut masuk ke root repository).
2. Buka tab **Actions** di repository GitHub → pilih workflow **Build APK** (otomatis jalan saat push ke branch `main`/`master`, atau bisa dijalankan manual lewat **Run workflow**).
3. Setelah selesai (centang hijau), buka run tersebut → unduh artifact **AutoFisher-debug-apk** → ekstrak `app-debug.apk` → instal di HP Android.

## Cara Pakai di HP
1. Aktifkan izin **Aksesibilitas (AutoFisher)** dan **Tampil di Atas Aplikasi**. (Di Android 13–15, buka *Info Aplikasi → titik tiga → Izinkan Pengaturan Terbatas* bila opsi Aksesibilitas terkunci.)
2. Tekan **Mulai Auto-Fisher (Overlay)** → izinkan rekam layar → buka game.
3. Tekan tombol **⚙** pada overlay untuk kalibrasi lingkaran **Tombol** (tengah tombol `Mancing`) dan kotak **Kolom** (hanya kolom air gelap minigame) → tekan **Simpan**.
4. Geser panel overlay ke area kosong (misalnya pojok kiri atas), lalu tekan **▶**.
