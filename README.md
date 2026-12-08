# Basira — بصيرة للعملات

Accessible, bilingual (Arabic RTL / English LTR) banknote & coin recognition, offline currency converter, 168-currency directory, and personal banknote vault — designed with the **Tactile Sovereign** Emerald & Gold Light/Dark design system.

## Repository Structure

- `web/index.html` — Single-file, zero-dependency web application (ready for Vercel, Netlify, or GitHub Pages).
- `mobile/` — Native Android Kotlin + Jetpack Compose project refactored to package `com.basira.app` (`Basira — بصيرة`).

## Quick Start

### Web (Vercel / Local)
Open `web/index.html` directly in any modern browser, or deploy the `web/` folder to Vercel:
```bash
cd web
npx vercel --prod
```

### Android (Kotlin + Jetpack Compose)
1. Open `mobile/` in Android Studio.
2. Copy the binary model (`assets/models/egp_yolov8_int8.onnx`), voice clips (`res/raw/*.m4a`), and launcher icons (`res/mipmap-*`) from your original asset backup into `mobile/app/src/main/` if needed for full offline ONNX inference and bundled voice playback.
3. Sync Gradle and run on an Android device (API 24+).
"# Basira" 
