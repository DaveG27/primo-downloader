# PRIMO Downloader

Downloader-style app for Fire TV, Android TV / Google TV and Android phones.
Type a short code (made at https://primo-downloader.vercel.app) or a web address to download and install APKs, or browse the web.

- `app/` – Android app (Java + bundled HTML UI in `app/src/main/assets`)
- `site/` – code website + API on Vercel (codes stored in Vercel Blob)

Secret needed (Settings → Secrets and variables → Actions):
- `SIGNING_PASSWORD` – the first build makes the signing key `primodl.jks.enc` locked with it; keep the password safe.

Latest APK: https://primo-downloader.vercel.app/app
