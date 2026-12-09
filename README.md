# Basira — بصيرة (v1.0.0, Basira Vision)

**One engine for all recognition.** Android and web use the same trained YOLOv8 model for Egyptian banknotes and fuse their models in `Basira Vision`. YOLO recognizes six Egyptian note values on either face; other catalog currencies require currency-specific OCR. A standalone YOLO reading must be at least 92% confident and have a banknote-shaped detection box. The web also uses a layout embedding model and has a 68% single-model confidence floor (Android: 60%). The shared engine spec lives in [`shared/vision-spec.json`](shared/vision-spec.json).

**Basira** is an offline-first currency recognition and conversion assistant for blind and low-vision users. It runs on **Android (Kotlin + Jetpack Compose)** and as a **single-file web app**. It identifies banknotes and coins, converts between all world currencies, counts cash, and keeps a personal recognition vault — with Arabic (RTL) and English (LTR) voice guidance. Android recognition is on-device; the web loads ONNX Runtime Web from a CDN and its optional OCR needs an internet connection.

- **Web app:** `web/index.html` (deployed path `/`)
- **Android app:** `mobile/` (Gradle project, package `com.basira.app`)

## Product scope

| Part | What it does |
|---|---|
| **Scan** | Live camera or photo input. Automatic 360° deskew (PCA moments), auto-crop of the note or coin, the seven-model **Basira Vision** engine, spoken result, crop preview, and evidence-based confidence gates. |
| **Convert** | Offline conversion across **168 currencies**. Editable USD reference rates saved on the device. Quick-compare matrix. |
| **Currency directory** | All **168 currencies** with country, code, symbol, first-issue year and **every denomination type — paper, polymer and metal**. The catalogue holds **964 coin values, 962 paper notes and 71 polymer notes**. Each value carries a type dot (coin, paper, polymer), and values that exist in two materials show both. Search in Arabic or English, filter by region, speak any entry. |
| **My Vault** | Optional teaching of rare or vintage notes (3 samples per label), export and import of the vault as JSON, plus voice, haptic and theme settings. |
| **Cash counter** | Sum recognised notes and coins in one tap, in any currency, with an EGP total when you mix currencies. |

## Recognition in detail

Every capture passes the same pipeline before any model runs:

1. **Quality gate** — Laplacian sharpness and brightness check. The app gives spoken guidance when the frame is blurred or too dark.
2. **360° auto-deskew** — PCA image moments measure the tilt from −90° to +90° and straighten the note.
3. **Auto-crop** — the banknote outline is detected and the frame is cropped, padded and contrast-stretched. The same crop is used for recognition and shown to the user.
4. **Seven models in one engine** — Basira Vision combines these sources and returns one decision:

| Model | Kind | Weight |
|---|---|---|
| Basira YOLO | Bundled YOLOv8 INT8 ONNX, same file on Android and web (416×416, 12 Egyptian front/back classes) | 0.50 |
| ORB Vault | ORB feature matching against notes you taught | 0.40 |
| Layout Embedding | few-shot nearest neighbour (32×16 grid) against taught notes | 0.30 |
| Metal Coin AI | colour-ring analysis for 25 pt, 50 pt and 1 pound coins | 0.28 |
| Colour Signature | HSV profile match, with paper and polymer variants | 0.34 |
| Spatial Texture | 360° texture and hue-band classifier | 0.28 |
| Text OCR | Tesseract LSTM, value words in Arabic and English | 0.42 |

   Text OCR can identify all catalog currencies. A high-confidence, banknote-shaped YOLO detection can identify Egyptian notes without OCR; visual color/texture matches alone cannot identify currency. Matching models add confidence only after a valid currency reading exists.

   Votes fuse with consensus boosting. A single model must reach its platform's confidence floor to answer alone; two models that agree get a 10-point boost.

5. **Blind-safe output** — the result is spoken in Arabic or English, with denomination, currency, country, material (paper, polymer or coin) and confidence. A result below the 68% web floor (60% Android floor) is rejected instead of guessed. A colour match that is too close to a second value is marked ambiguous, capped at 66%, and is not spoken on its own.
6. **Text reading** — four-way OCR reads currency text and denominations from rotated captures. It knows Egyptian piastres and note values and matches the printed keywords of all 168 currencies.

## Accessibility

- Full Arabic RTL and English LTR interfaces with matching speech.
- Large result type, distinct haptic pulses per denomination, and a Blind-First mode with jumbo controls.
- Keyboard shortcuts: `Space` scan, `T` theme, `L` language, `B` blind mode.
- No ads, no analytics, no account. Android includes its YOLO model and on-device OCR for offline use. The web app bundles the same model weights, but loads ONNX Runtime Web from a CDN; its optional Arabic/English OCR also needs an internet connection.

## What is new in v4.1

- **Every value of every currency** — each of the 168 entries now lists all circulating coins as well as all paper and polymer notes: 964 coin values, 962 paper notes, 71 polymer notes. Two entries have no coins and say so: ZWL (collector series) and SLS (Somaliland).
- **Type marks in the directory** — every value shows a coin, paper or polymer dot, sorted into a coin group and a paper/polymer group, with counts per material.
- **Correct Egyptian facts** — the 25 and 50 piastre and 1 pound values show as coin and paper, 10 and 20 pound as paper and polymer, 5, 50, 100 and 200 pound as paper. The non-existent 2 pound value was removed.
- **Colour anchors from real notes** — the Egyptian colour profiles were rebuilt from real photos of the 25 piastre, 5, 10, 20, 50 and 100 pound notes and the 10 pound polymer note. A green-area ratio separates the 20 pound paper note from the 100 pound note, which look alike in a pale scan.
- **Safer rejection** — a match that is within 4 points of a second value is marked ambiguous and drops below the 68% floor instead of naming a wrong value.
- **Wider text reading** — OCR now identifies the currency from the printed keywords of all 168 entries (code matches use word boundaries), and reads value words such as `TWENTY FIVE PIASTRES`, `ONE HUNDRED POUNDS` and `TWENTY POUNDS` in English and Arabic.

## What is new in v4.0

- **Auto-crop in every part** — the teach flow now deskews and crops before storing a sample, and the scan preview always shows the exact cropped frame that was read, not a stale or full image.
- **All denomination types** — the Egyptian pound now lists piastre coins (25 and 50) and the 1, 2, 5, 10, 20, 50, 100 and 200 pound values, with correct Arabic and English labels. Every directory entry states its material.
- **Correct reading** — recognition always shows a material badge (paper, polymer, coin) for the identified Egyptian value and reports a USD reference line in the converter, so the number is easy to verify.
- **UI/UX refresh** — a coverage strip on the scan screen, larger crop preview, defined surface tokens (the theme had three undefined color variables), clearer directory copy and consistent card styling in both themes.

## Data check

The denomination lists were checked on 9 December 2026 against Wikipedia currency articles and national central bank pages. 43 entries were corrected, for example Kuwait (quarter and half dinar notes, 1 fils coin), Bahrain (half dinar note, 500 fils coin), Oman (100 baisa and half rial notes), Russia (5 and 10 ruble notes), China (1 and 5 jiao notes), Vietnam (100, 200 and 500 dong notes), Kiribati and Tuvalu (they use Australian notes, not their own), and Romania, Ukraine, Singapore, Malaysia, the Philippines, Sierra Leone and the Gambia (coin sets).

Resolved against central bank pages:

- **SAR** — there is no regular 20-riyal note. Only commemorative 20-riyal notes exist (1999 centenary and 2020 G20), so the list stays at 5, 10, 50, 100, 200 and 500 riyals.
- **QAR** — no 1-riyal coin. Coins are 1, 5, 10, 25 and 50 dirhams (Qatar Central Bank).
- **OMR** — coins are 5, 10, 25 and 50 baisa only (Central Bank of Oman). The 100 baisa value is a note, and the quarter and half rial coins were withdrawn in 2020.
- **IQD** — coins are 25, 50 and 100 dinars. No 250 or 500 dinar coins.
- **YER** — coins are 1, 5, 10 and 20 rials. No 50-rial coin.
- **PKR** — the 75-rupee note is a commemorative one-off, so it was removed from the standard series.
- **IRR** — notes now run to 10,000,000 rials (500,000, 1,000,000, 2,000,000, 5,000,000 and 10,000,000 added); coins are 1,000, 2,000 and 5,000 rials.
- **BGN** — marked historical. The euro is the only legal tender in Bulgaria from 1 February 2026; lev cash is still exchanged at the central bank.
- **ANG** — marked historical. The Caribbean guilder (XCG) replaced it on 31 March 2025; ANG stopped being legal tender on 30 June 2025. XCG coins are 1, 5, 10, 25 and 50 cents, 1 and 5 guilders.

Not verified, so left as they were: AOA, MZN, ZMW, BWP, NAD, MUR, SCR, MGA, CHF, CUC, SVC, HRK, VED, KPW, ZWG, and the Pakistani 20-rupee coin.

## What is new in v1.0.0 — Basira Vision

- **The eight reference photos all read correctly** — 10 paper, 5 paper, 50 paper, 100 paper, 100 polymer, 20 paper, 20 polymer and the 1 pound coin. Two fixes made this work: a separate colour profile for the orange 100 pound polymer note, which looked like the 10 pound polymer note, and a green-area rule that separates the teal 20 pound polymer note from the 25 piastre note. The spatial model can no longer overrule the colour model, which caused a 100 paper note to be read as 200.

- **A 50 note is no longer read as 5** — the text reader now uses one normal form for Arabic and English, repairs the usual OCR mistakes (`5O`, `SO`, `S0`, `5 0`, `S O` all give 50), reads a number even when no currency word is next to it, handles piastres (`25 PIASTRES`, `٢٥ قرشاً`), and ignores the printed year. The image is also enlarged and the contrast is raised before reading. OCR can now only confirm a visual result, never overrule it, so a dropped zero cannot change a note the camera already read.

- **One engine, one name** — every model is part of `Basira Vision`. The web scan path calls one fusion entry point, `BasiraVision.fuse`, and the model weights match the Android fusion code. The shared spec is `shared/vision-spec.json`.
- **The same neural model on the web** — the web loads `web/models/egp_yolov8_int8.onnx`, the model the Android app expects at `assets/models/egp_yolov8_int8.onnx`. The letterbox (416×416, grey 114), the 0.48 class threshold and the 12-class map match the Kotlin detector line for line. If the file is absent, the model switches off and the app still works.
- **New layout embedding model** — a 32×16 standardised descriptor is stored with every note you teach and compared by cosine similarity. This is the few-shot idea from Microsoft BankNote-Net, and it works offline with one sample per label.
- **Ready to deploy** — `vercel.json` sets the output folder, clean URLs, revalidation for the page and long caching for model files. `web/models/` holds the model instructions, and nothing else is needed to publish.

## Credits

Ideas and code patterns from these open projects:

- [microsoft/banknote-net](https://github.com/microsoft/banknote-net) — few-shot embeddings for assistive currency recognition (MIT).
- [Soroushcro/banknote-detector](https://github.com/Soroushcro/banknote-detector) — ORB feature matching for banknotes (MIT).
- [rizanw/uang-matching](https://github.com/rizanw/uang-matching) — multi-scale edge template matching.
- [omgits0mar/Egyptian_currency_detection](https://github.com/omgits0mar/Egyptian_currency_detection) — YOLOv8 for Egyptian banknotes (Apache-2.0).

## Run the web app

```sh
cd web
python -m http.server 8080
# open http://127.0.0.1:8080
```

Open the page over `localhost` or HTTPS: the camera and speech APIs require a secure context. All processing is local.

## Deploy

The web app is a static folder. The repo is ready for Vercel:

1. Push the repo (already connected: `AbanobGeorgeSamir/Basira`).
2. Vercel reads `vercel.json`: output folder `web`, clean URLs, cache headers.
3. Deploy `web/models/egp_yolov8_int8.onnx` alongside the page so the Egyptian front/back model is available (see `web/models/README.md`).
4. Open the site over HTTPS. The camera and speech APIs need a secure context.

CLI deploy:

```sh
cd basira
npx vercel --prod
```

Android: the same recognition weights are in `shared/vision-spec.json`. The APK build is in `.github/workflows`.

## Build the Android app

```sh
cd mobile
./gradlew assembleRelease
# APK: app/build/outputs/apk/release/app-release.apk
```

Requirements: JDK 17, Android SDK (API 36), Gradle wrapper included in the project.

## Repository layout

```
web/index.html          single-file web app (HTML, CSS, JS, 168-currency dataset)
web/models/             optional ONNX model for the web (same file as Android)
shared/vision-spec.json the one engine spec: models, weights, floor, credits
mobile/                 Android app (Kotlin + Jetpack Compose + CameraX)
  app/src/main/java/com/basira/app/
    recognition/        deskew, auto-crop, color, spatial, coin, ORB, YOLO, OCR, fusion
    ui/screens/         Scan, Convert, Directory and Vault screens
    catalog/            currency models and the 168-currency catalog
.github/workflows/      APK build pipeline
vercel.json             static deploy settings for the web app
```
"# Basira" 
