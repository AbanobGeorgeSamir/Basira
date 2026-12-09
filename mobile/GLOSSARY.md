# Domain Glossary — Basira (بصيرة للعملات)

Canonical domain and architectural terms used across the codebase.

## Domain Concepts

- **Currency (`Currency`)**: An official national or regional monetary unit (covering Egypt `EGP` and 160+ ISO 4217 world currencies), carrying Arabic and English display names, country, ISO code, symbol, region, valid banknote denominations, chromatic palette, default USD exchange rate, and historical/collectible metadata.
- **Currency Catalog (`CurrencyCatalog`)**: Deep in-process module owning the complete world currency dataset, normalized Arabic/English/ISO search index, regional filtering, user-editable offline exchange rate overrides (persisted over a `KeyValueStore` seam), and safe cross-rate conversion math.
- **Banknote Profile (`BanknoteSignature`)**: Built-in recognition fingerprint for Egyptian banknotes (paper and polymer: 0.25, 0.5, 1, 5, 10, 20, 50, 100, 200 EGP) and world currencies — combining central-bank inscription keywords, currency names/symbols/ISO codes, valid denomination sets, and HSV chromatic hue/saturation ranges.
- **Image Frame (`ImageFrame`)**: Pure, Android-free pixel representation (`width`, `height`, `argb: IntArray`) paired with extracted on-device OCR text lines/blocks (`ocrText`), allowing deterministic JVM recognition tests without `android.graphics.Bitmap`.
- **Banknote Label (`BanknoteLabel`)**: Typed identity of a recognized or taught banknote (`currencyId`, `denomination`, `currencyNameAr`, `currencyNameEn`, `countryAr`, `countryEn`, `isoCode`, `issueYear`), replacing fragile pipe-delimited strings while maintaining backward-compatible serialization with legacy `"orb2"` records.
- **Banknote Vault (`BanknoteVault`)**: Deep `local-substitutable` recognition and persistence module combining:
  1. **Custom ORB Vault Priority**: FAST-9 + 256-bit oriented BRIEF + seeded RANSAC geometric verification over user-taught banknotes persisted via a `BlobStore` seam.
  2. **Zero-Training Hybrid Recognition**: Default out-of-the-box banknote classification fusing on-device OCR inscriptions, Eastern/Western Arabic numeral denomination extraction, and HSV chromatic signature scoring so any Egyptian or international banknote is recognized on first launch.
- **Cash Counter (`CashCounter`)**: Running wallet tally on the Scan screen that sums recognized banknotes across single or mixed currencies and announces the total in the user's base currency (default `EGP`).
- **Camera Frame Source (`CameraFrameSource`)**: Deep `ports & adapters` seam abstracting live CameraX `ImageAnalysis` auto-scanning, manual high-resolution capture, torch/lens controls, and gallery URI decoding with deterministic lifecycle cleanup (`CameraXFrameSource` in production, `FakeFrameSource` in tests).
- **Accessibility Feedback (`AccessibilityFeedback`)**: Deep `ports & adapters` seam translating semantic recognition and navigation outcomes (`announce`, `confirmBanknote`, `warnUncertain`, `reportError`) into bilingual Arabic/English Text-to-Speech (buffering early pre-init utterances), distinct tone cues, and denomination-tiered tactile haptic pulse patterns (`AndroidAccessibilityFeedback` in production, `RecordingAccessibilityFeedback` in tests and Compose previews).
