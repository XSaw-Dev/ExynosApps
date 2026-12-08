# ExynosGram Cloudflare Relay (Workers + Durable Objects)

Server relay *Store-and-Forward* super irit kuota menggunakan **Cloudflare Workers + SQLite Durable Objects (WebSocket Hibernation API)**.
- **Gratis hingga 100.000 request/hari**, dengan rasio **20 pesan WebSocket masuk = 1 request** dan **pesan keluar 0 kuota** (~2 juta pesan masuk/hari gratis).
- Pesan & foto WebP disimpan sementara di SQLite Durable Object **hanya jika penerima offline**, lalu otomatis **dihapus permanen** begitu penerima mengunduh (`ACK_PACKET`).

---

## Cara Deploy ke Cloudflare Workers (Langkah Lengkap)

### 1. Siapkan Akun & Node.js
1. Pastikan sudah terpasang **Node.js (v18+)** di laptop/PC kamu.
2. Buat akun gratis di [https://dash.cloudflare.com](https://dash.cloudflare.com) (aktifkan subdomain `*.workers.dev` di menu **Workers & Pages** kalau belum ada).

### 2. Ambil Folder `cloudflare-relay` & Install Dependency
Download/salin seluruh folder `cloudflare-relay/` ke komputer kamu, lalu buka terminal di dalam folder tersebut:

```bash
cd cloudflare-relay
npm install
```

### 3. Login ke Cloudflare via Wrangler
Jalankan:

```bash
npx wrangler login
```
Browser akan terbuka — klik **Allow** untuk menghubungkan terminal ke akun Cloudflare kamu.

### 4. Deploy ke Cloudflare Workers
Jalankan satu perintah ini:

```bash
npx wrangler deploy
```

Setelah sukses, terminal akan menampilkan URL Worker kamu, misalnya:
```text
https://exynosgram-relay.<nama-subdomain>.workers.dev
```

Cek apakah hidup dengan membuka di browser:
`https://exynosgram-relay.<nama-subdomain>.workers.dev/health`
Jika muncul `{"ok":true,"service":"exynosgram-cloudflare-relay",...}`, server relay kamu sudah online!

### 5. (Opsional) Simpan LiveKit Secrets di Cloudflare
Jika ingin Cloudflare juga bisa menerbitkan token LiveKit dari `/api/livekit-token`, jalankan:
```bash
npx wrangler secret put LIVEKIT_URL
npx wrangler secret put LIVEKIT_API_KEY
npx wrangler secret put LIVEKIT_API_SECRET
```
*(Bisa juga langsung diisi dari **Panel Admin** di aplikasi Android ExynosGram atau di `.env` / panel **Secrets** AI Studio).*

---

## Cara Menghubungkan ke Aplikasi ExynosGram

Ada **2 cara** (aplikasi otomatis membaca `.env` / `BuildConfig` dan bisa ditimpa langsung dari **Panel Admin** di aplikasi):

1. **Lewat Panel Secrets AI Studio / `.env`** (otomatis terpasang saat build APK):
   - `CLOUDFLARE_RELAY_URL=https://exynosgram-relay.<nama-subdomain>.workers.dev`
   - `LIVEKIT_URL=wss://<project>.livekit.cloud`
   - `LIVEKIT_API_KEY=API...`
   - `LIVEKIT_API_SECRET=...`
2. **Langsung dari Aplikasi (Panel Admin)**:
   - Buka tab **Profil** atau **Hemat Kuota** → tekan **Panel Admin Relay & LiveKit** → isi URL Cloudflare Workers & konfigurasi LiveKit → **Tes Koneksi** → **Simpan & Terapkan**.
