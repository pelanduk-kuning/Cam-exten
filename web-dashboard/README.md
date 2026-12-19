# CamExt Lab — Web Inspection Dashboard & WebSocket Relay (Railway)

Layanan Node.js ringan (HTTP + WebSocket `ws`) yang menyajikan:
- **Dashboard Web (`https://<domain-railway>/`)** untuk browser HP & laptop (tanpa login Gmail).
- **WebSocket Relay Android (`wss://<domain-railway>/ws/camera`)** & **Operator (`wss://<domain-railway>/ws/dashboard`)** dengan otorisasi **kode sesi sementara (Room ID) + token acak 256-bit** di RAM.
- **Healthcheck (`GET /health`)** & **Backend Proxy opsional (`GET /v1/geocode`)**.

## Langkah Deploy ke Railway
1. Push repositori proyek ke GitHub.
2. Buka **Railway** → **New Project** → **Deploy from GitHub repo** → pilih repositori Anda.
3. Masuk ke **Service Settings → Source → Root Directory** lalu isi:
   ```
   web-dashboard
   ```
4. Masuk ke tab **Variables** dan tambahkan:
   - Untuk pengujian (APK Debug):
     - `CAMEXT_ENV=staging`
     - `CAMEXT_PROJECT_ENV_ID=camext-staging`
   - Untuk rilis (APK Release):
     - `CAMEXT_ENV=production`
     - `CAMEXT_PROJECT_ENV_ID=camext-production`
   - *(Opsional)* `GEOCODE_UPSTREAM_API_KEY` jika ingin reverse-geocode alamat penuh lewat Google Maps API dari sisi server.
5. Masuk ke **Settings → Networking → Public Networking → Generate Domain**.
   - Railway otomatis menyediakan domain TLS publik, misalnya:
     - **URL Dashboard Web:** `https://camext-relay.up.railway.app`
     - **Endpoint WSS Android:** `wss://camext-relay.up.railway.app/ws/camera`
6. Buka URL Dashboard Web di browser → klik **Salin** pada kolom Endpoint WSS → tempel di aplikasi Android **CamExt Lab → Tab Remote → Simpan Endpoint**.
7. Di Android ketuk **Buat Sesi Acak** → **Salin Pairing**, lalu tempel di Dashboard Web dan hubungkan sesi.
