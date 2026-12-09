# Basira — بصيرة للعملات (v3.3.0 Blind-First 360° Auto-Deskew + Multi-Model AI Ensemble)

Offline-first, bilingual (Arabic RTL / English LTR) banknote & coin recognition app, 168-currency converter, cash counter, and personal ORB vault for **Android (Kotlin + Jetpack Compose)** and **Web (Responsive Single-File App)** — engineered specifically for blind and low-vision users.

## What's New in v3.3.0
- **True Continuous-Angle Auto-Deskew (`BanknoteDeskewer` — PCA Image Moments) on Both Mobile & Web**:
  - Automatically measures the exact tilt angle (`-90°` to `+90°`) of a diagonal, sideways, or upside-down banknote and straightens it horizontally before cropping and running `0° / 90° / 180° / 270°` multi-orientation recognition — zero manual aiming required.
- **Multi-Model Weighted AI Ensemble (`EnsembleBanknoteFusion` / `EnsembleFusion`)**:
  - **Android (5 Offline Models)**: User-taught ORB Keypoint Vault (`0.38`), Orientation-Invariant YOLOv8 INT8 ONNX TTA (`0.44`), 4-way Bundled ML Kit On-Device OCR (`0.30`), Arabic-Indic Front Structural Detector (`0.20`), and Metal Coin Annulus Detector (`0.24`), with `+10%` consensus boosting when 2+ models agree and a strict `68%` blind-safety confidence floor.
  - **Web (5 Models)**: User-taught ORB Vault (`0.40`), Live Lazy-Loaded Tesseract.js Neural LSTM OCR (`0.42`, with 100% offline fallback), Multi-Angle HSV Color Signature AI (`0.34`), 360° Spatial Texture & Hue-Band AI (`0.28`), and Metal Coin Annulus AI (`0.28`).
- **Blind-First Real-Time Quality Gate (`FrameQualityAnalyzer`)**:
  - Laplacian sharpness blur detection + brightness analysis, automatic camera flash on Android in low light, spoken bilingual Arabic/English guidance, and Blind-First Jumbo Mode (`B` key) on Web.
- **Zero-Error Android GitHub Actions Build**:
  - Verified API 36 (`compileSdk = 36`, `targetSdk = 36`, `minSdk = 24`), Gradle `9.6.0`, AGP `9.5.3`, Compose BOM `2026.05.00`, vector adaptive launcher icon (`@drawable/ic_launcher_foreground`), and zero Kotlin deprecation warnings across all 26 Kotlin files.
