# Basira — بصيرة للعملات (native Android app)

A **true native Android app** (Kotlin + Jetpack Compose + CameraX) that
identifies banknotes for blind and low-vision users. Arabic RTL UI.
**No WebView, no TWA, no Chrome Custom Tabs, no Google account, no Google
link, no server, no network at all.** Everything runs offline on the device.

Ported from the original single-file PWA (`Basira_Phone.zip` / `index.html`).

## App identity

| Item | Value |
|---|---|
| App name | Basira |
| Package ID | `com.basira.app` |
| Version | 1.0.0 (versionCode 1) |
| minSdk / targetSdk / compileSdk | 24 / 34 / 34 |
| APK (this build) | `Basira.apk` — 7.9 MB, SHA-256 `6300ae1c1f2fe7dea52a6a43baa5b9c2c86477b5a292c9b822e7d73ac4df49da` |
| Signing | release keystore `app/basira-release.keystore` (see below) |

## Features

- **Local login only** — username + password (min 4 chars), SHA-256 hash,
  stored in SharedPreferences on the device. Sign-up / login toggle, logout,
  remembers the logged-in user. No server, no Google account.
- **Scan** — CameraX preview (1280×720, back camera preferred), 2:1 frame
  overlay, torch toggle (if supported), flip camera (if >1 camera), take a
  photo or pick an image from the gallery. Arabic status messages.
- **Recognition** — the PWA's ORB engine ported faithfully to Kotlin
  (`Orb.kt`): centre 2:1 crop, 400×200, grayscale + histogram equalisation,
  pyramid [1, 1/1.4, 1/1.96], KEEP [260, 160, 100], BORDER 18, FAST-9
  (threshold 18, non-max suppression), 256-bit BRIEF with the same seeded
  PAT pattern (seed 1234567), orientation from moments, Hamming matching
  with ratio test (≤72 and < 0.8×second), RANSAC similarity (200 iterations,
  scale 0.5–2, inlier threshold 10 px), MIN_KP 60 to teach, MIN_INL 12 to
  match, confidence = min(99, inliers/45×100). Teach a currency by choosing
  it from the list, denomination and (optional) year, and photographing it
  ~3 times from different angles/lighting. Samples are saved locally in the
  same packed format as the PWA (Base64, UInt32 n / UInt16 points /
  UInt32 descriptors). Sample counts per label, delete per label, clear-all
  with double-tap confirm. Scan result shows denomination + currency name,
  country, year, match %, and warns about a possible second match (≥70%).
- **Search** — Arabic normalisation (أإآ→ا, ة→ه, ى→ي, strip diacritics),
  filter by country / name / code, cards with a gradient note drawing,
  exchange rate vs USD, rarity note, TTS speak button.
- **Convert** — amount, from/to currency (only currencies with a USD rate),
  swap, result = amount / fromRate × toRate. Prices are approximate.
- **List** — all 16 currencies; tap one to open it in Search.
- **Sound** — Android TextToSpeech Arabic (ar-EG if available), beeps on
  success/failure, vibration on scan result. Purple theme (#6a4cff / #3b2bb5).
- **Offline only** — the manifest declares no INTERNET permission, no ads,
  no analytics.

## How to install the APK

1. Copy `Basira.apk` to the Android phone.
2. Open it. If the phone blocks it, allow **"Install unknown apps"** for
   the app you open it from (Files / Chrome), then install again.
3. Open **Basira**, create a local account (any username + password of
   4+ characters — it lives only on the phone), then teach it your banknotes
   (3 photos each) before scanning.

## How to rebuild (normal machine)

Requirements: JDK 17, Android SDK (API 34 platform + build-tools 34.0.0),
Gradle 8.7 (via the wrapper).

```sh
./gradlew assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

The project uses AGP 8.5.2, Kotlin 1.9.24 and Compose Compiler 1.5.14
(the compiler version that matches Kotlin 1.9.24).

## Release signing (keep this safe!)

- Keystore: `app/basira-release.keystore` (in this project — back it up;
  without it you cannot publish updates under the same package).
- Alias: `basira`
- Store password: `basira123`
- Key password: `basira123`
- Certificate SHA-256: `63:9B:8C:33:A9:6A:31:75:0F:3F:B3:07:73:31:B0:DB:A0:F9:38:2E:45:69:5C:89:A1:71:3D:87:E7:A5:35:9E`
- The signing config in `app/build.gradle.kts` points at this keystore.
  **Use a different, private keystore and passwords for a Play Store release.**

## Differences from the PWA (documented, not silent)

- The PWA scanned up to 3 live video frames; the native app scans **one
  captured photo** (re-extracting the same still image 3 times would give
  the same result).
- The PWA's live-video crop was 4:3 then 84% width; a captured photo uses
  the image branch (centre crop to 2:1), same as the PWA's image path.
- The PWA had separate "camera intent" and "gallery" buttons; when the
  live camera is off, both go through the gallery picker here, and through
  CameraX capture when the camera is on.
- Compose Compiler is **1.5.14**, not 1.6.0: 1.6.0 does not exist for
  Kotlin 1.9.24 (1.5.15 requires Kotlin 1.9.25; 1.6.0 was never published
  under `androidx.compose.compiler:compiler`).
- Release lint is disabled (`checkReleaseBuilds = false`) because the
  lint-only dependency jars are not needed to build the APK.

## Notes from the build environment (this VM only)

The VM's sandbox blocks all Java networking (the Gradle daemon's loopback
TCP and every outbound Java connection are intercepted), so the build here
used these workarounds — **none of them are needed on a normal machine**:

- Gradle 8.7 was installed at `~/workspace/android/gradle-8.7` and the
  build was run in-process with `--no-daemon --offline`:
  `gradle-8.7/bin/gradle-inproc --no-daemon --offline assembleRelease`
  (the `gradle-inproc` launcher runs the build in the launcher JVM, so no
  daemon TCP is involved; `--offline` stops AGP's SDK RepoManager from
  trying to fetch the remote repository list).
- Dependencies were pre-fetched with `curl` into the local Maven repo
  `~/workspace/android/maven-local` (script:
  `~/workspace/android/maven_fetch.py`). `settings.gradle.kts` uses that
  repo first **only if the directory exists**, then Google Maven /
  Maven Central — on a normal machine it is simply ignored.
- `kotlin.compiler.execution.strategy=in-process` and
  `kotlin.incremental=false` in `gradle.properties`: the Kotlin compile
  daemon also talks over loopback TCP, so the compiler runs in-process.
  On a normal machine these two lines are harmless but unnecessary.
- The SDK platform was installed from `platform-34-ext12_r01.zip` and its
  `package.xml` path corrected to `platforms;android-34` (sdkmanager
  normally rewrites this on install; the manual unzip did not).
- The wrapper in this project is the stock Gradle 8.7 wrapper
  (`gradlew`, `gradle/wrapper/gradle-wrapper.jar`,
  `gradle-wrapper.properties` → `gradle-8.7-bin.zip`).

## Source layout

```
app/src/main/java/com/basira/app/
  MainActivity.kt   login gate, RTL, bottom navigation (Scan / Search / Convert / List)
  ScanScreen.kt     CameraX preview, capture, gallery, scan + teach flows
  Screens.kt        Search, Convert, List screens
  Orb.kt            ORB engine (port of the PWA's JavaScript)
  CurrencyData.kt   the 16 currencies, Arabic normalisation, colour parsing
  AuthStore.kt      local SHA-256 accounts (SharedPreferences)
  SampleStore.kt    taught samples (PWA-compatible packed format)
  SoundManager.kt   Arabic TTS, beeps, vibration
  Ui.kt             purple theme, note drawing, cards, buttons, dropdowns
app/src/main/AndroidManifest.xml   (CAMERA + VIBRATE only — no INTERNET)
app/src/main/res/                  themes, launcher icons (from the PWA)
```
