# Basira Android app

Basira is the native Android client for the offline-first bilingual currency assistant. It uses Kotlin, Jetpack Compose, CameraX, on-device OCR and recognition; the app does not request network access.

## App details

- Application ID: `com.basira.app`
- Version: `1.0.0` (version code `13`)
- Android support: API 24 and later; compiled and targeted against API 36
- Languages: Arabic (RTL) and English (LTR)

## Features

- Scan Egyptian and international banknotes from the camera or gallery, with automatic crop, rotation handling, OCR and visual classification.
- Convert across the 168-currency offline catalog using editable approximate USD reference rates.
- Browse banknote, coin and polymer denominations by currency.
- Count mixed-currency scans, save taught notes in the local vault, and use Arabic or English voice feedback.

The optional Egyptian YOLO model is loaded from `app/src/main/assets/models/egp_yolov8_int8.onnx`. If it is not supplied, the other on-device recognition paths remain available.

## Build and verify

Requirements: JDK 17 and Android SDK platform/build tools 36. From this directory run:

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

To build a release APK:

```powershell
.\gradlew.bat :app:assembleRelease
```

Without signing variables this produces an unsigned release APK. For a signed release, set `BASIRA_KEYSTORE_PATH`, `BASIRA_STORE_PASSWORD`, `BASIRA_KEY_ALIAS` and `BASIRA_KEY_PASSWORD` in the build environment. Keep the keystore and credentials private; they are not stored in this repository.

## Source layout

```text
app/src/main/java/com/basira/app/
  catalog/       currency models, 168 note lists, coin and polymer values
  recognition/   OCR, colour, coin, YOLO, vault and fusion logic
  camera/        CameraX/gallery frame input
  ui/screens/    Scan, Convert, Currency Directory and Vault
app/src/main/res/ raw voice prompts and Android resources
```
