# Bola AI — Android (Chat Head)

Bola AI mengambang di atas SEMUA aplikasi di HP kamu, persis seperti chat heads Messenger.
Bisa di-drag ke mana saja di layar, ketuk buat buka/tutup panel chat, ditenagai Groq.

## Kenapa harus di-build sendiri?

Project ini **harus dibuka & di-build lewat Android Studio** di komputer kamu — nggak bisa langsung dikirim sebagai file `.apk` jadi, karena:
1. Perlu Android SDK + toolchain yang cuma ada di Android Studio
2. `GROQ_API_KEY` kamu perlu dimasukkan dulu sebelum build, biar ke-bundle ke dalam APK

## Cara build TANPA Android Studio (pakai GitHub Actions)

Ini cara paling gampang kalau kamu nggak mau install Android Studio — GitHub yang compile-in APK-nya buat kamu di cloud, gratis.

### 1. Buat repo GitHub baru
Di [github.com/new](https://github.com/new), buat repo baru (boleh **Private** biar nggak ada orang lain yang lihat kode kamu), misal namanya `bola-ai-android`.

### 2. Push project ini ke repo itu
Extract folder `BolaAI-Android` ini, buka Git Bash di dalamnya, lalu:
```bash
git init
git add .
git commit -m "Bola AI Android"
git branch -M main
git remote add origin https://github.com/arzikii31/bola-ai-android.git
git push -u origin main
```
(ganti URL dengan URL repo kamu sendiri)

### 3. Tambahkan Groq API key sebagai Secret (BUKAN ditulis langsung di kode)
Di halaman repo GitHub kamu → **Settings** → **Secrets and variables** → **Actions** → **New repository secret**:
- Name: `GROQ_API_KEY`
- Value: API key Groq asli kamu

Cara ini lebih aman daripada nulis key langsung di `gradle.properties` yang ikut ke-push ke GitHub.

### 4. Jalankan build
Buka tab **Actions** di repo kamu → pilih workflow **"Build APK"** di sidebar kiri → klik **"Run workflow"** → **Run workflow** (tombol hijau).

Tunggu sekitar 3-6 menit (ada tanda 🟡 kuning lagi jalan, 🟢 hijau kalau sukses).

### 5. Download APK-nya
Klik run yang sudah selesai (🟢) → scroll ke bawah ke bagian **Artifacts** → download **`BolaAI-debug-apk`** (isinya file `.zip` berisi `app-debug.apk`).

### 6. Install ke HP
- Pindahkan file `app-debug.apk` ke HP kamu (lewat WhatsApp ke diri sendiri, Google Drive, atau kabel USB)
- Di HP, buka file `.apk` itu → kalau muncul peringatan "sumber tidak dikenal", ikuti instruksinya buat mengizinkan (Settings → izinkan install dari sumber ini)
- Install seperti biasa

Setelah itu tinggal ikuti langkah **"Cara pakai di HP"** di bawah — buka app, kasih izin overlay, mulai bola-nya.

---

## Cara build PAKAI Android Studio (kalau kamu berubah pikiran)

### 1. Install Android Studio
Download dari [developer.android.com/studio](https://developer.android.com/studio) kalau belum punya.

### 2. Buka project ini
Buka Android Studio → **Open** → pilih folder `BolaAI-Android` (folder yang berisi `build.gradle`, `settings.gradle`, dll).

Tunggu proses **Gradle Sync** selesai (pertama kali agak lama, download dependency).

### 3. Isi Groq API key
Copy `gradle.properties.example` jadi `gradle.properties` (file ini sengaja di-`.gitignore`, nggak ikut ke-push ke GitHub), lalu ganti baris ini dengan key asli kamu:
```
GROQ_API_KEY=gsk_ganti_dengan_api_key_groq_kamu
```

### 4. Jalankan ke HP
- Aktifkan **USB Debugging** di HP kamu (Settings → About Phone → ketuk "Nomor Build" 7x → muncul menu Developer Options → aktifkan USB Debugging)
- Sambungkan HP ke komputer lewat kabel USB
- Di Android Studio, klik tombol ▶️ **Run** (pilih device HP kamu di dropdown)
- Tunggu APK ter-install & terbuka otomatis di HP

### 5. Build APK untuk dibagikan/install manual (opsional)
Kalau mau file `.apk` yang bisa di-install tanpa kabel USB:

Di Android Studio: **Build → Build Bundle(s)/APK(s) → Build APK(s)**

Hasilnya ada di:
```
app/build/outputs/apk/debug/app-debug.apk
```
Copy file ini ke HP kamu (lewat WhatsApp/Google Drive/kabel), lalu install manual (perlu aktifkan "Izinkan dari sumber tidak dikenal" di HP).

## Cara pakai di HP

1. Buka app **Bola AI**, tekan **"Berikan Izin"** → diarahkan ke pengaturan Android → aktifkan **"Izinkan tampil di atas aplikasi lain"** untuk Bola AI
2. Kembali ke app, tekan **"Mulai Bola AI"**
3. Bola muncul mengambang di layar (bisa nutupin aplikasi lain, termasuk pas kamu buka Instagram/game/dll)
4. **Drag bola** ke mana saja → snap ke tepi kiri/kanan terdekat saat dilepas
5. **Ketuk bola** (tanpa geser) → panel chat terbuka
6. **Ketuk lagi** (tombol ✕ di panel) → panel tertutup
7. Buat keluar total dari Bola AI: tarik notifikasi "Bola AI aktif" ke bawah → tekan tombol **Keluar**, atau tekan ikon ✕ khusus quit di panel

## Catatan teknis

- Overlay window dibuat pakai `WindowManager` dengan tipe `TYPE_APPLICATION_OVERLAY` — inilah mekanisme resmi Android buat bikin elemen mengambang di atas app lain (butuh izin `SYSTEM_ALERT_WINDOW`)
- Karena ini **foreground service**, Android mewajibkan notifikasi permanen selama Bola AI aktif (nggak bisa disembunyikan, ini pembatasan sistem Android, bukan bug)
- `GROQ_API_KEY` ter-bundle ke dalam APK lewat `BuildConfig` — **jangan bagikan APK hasil build ke orang lain** selama key asli kamu masih di dalamnya
- Panel chat mem-fokus keyboard dengan cara melepas flag `FLAG_NOT_FOCUSABLE` sementara panel terbuka (supaya bisa mengetik), lalu mengembalikannya saat panel ditutup (supaya bola nggak "mencuri" fokus/tombol back dari aplikasi lain)

## Yang belum ada (bisa ditambah kalau perlu)

- Auto-start setelah HP reboot

Kasih tahu saya kalau mau saya tambahkan.

## Catatan fitur lampiran gambar (baru ditambahkan)

- **Tombol +** di panel chat sekarang bisa **Ambil Screenshot** atau **Pilih dari Galeri**
- Screenshot butuh izin tambahan dari Android (**"Mulai merekam atau melakukan cast"**) — ini muncul **setiap kali** kamu pakai fitur screenshot (pembatasan keamanan dari Android sendiri, bukan bug, berlaku untuk semua app termasuk aplikasi resmi Google)
- Bola/panel otomatis disembunyikan sesaat pas screenshot diambil, biar nggak ikut kefoto
- Riwayat percakapan sekarang **tersimpan permanen** di HP (pakai SharedPreferences), tetap ada meskipun app di-restart — beda dari sebelumnya yang cuma di memori
- Tombol **☰** di header panel buka sidebar riwayat, tombol **+ Baru** mulai percakapan baru, 🗑️ di tiap item buat hapus
