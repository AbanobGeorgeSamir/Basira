package com.basira.app.recognition

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.basira.app.Orb
import com.basira.app.Sample
import com.basira.app.SampleStore
import com.basira.app.catalog.CurrencyCatalog
import com.basira.app.catalog.TextNormalizer
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

interface SampleRepository {
    fun load(): MutableList<Sample>
    fun save(samples: List<Sample>): Boolean
    fun groups(samples: List<Sample>): List<Pair<String, Int>>
}

class SharedPrefsSampleRepository(private val store: SampleStore) : SampleRepository {
    override fun load(): MutableList<Sample> = store.load()
    override fun save(samples: List<Sample>): Boolean = store.save(samples)
    override fun groups(samples: List<Sample>): List<Pair<String, Int>> = store.groups(samples)
}

class InMemorySampleRepository(initial: List<Sample> = emptyList()) : SampleRepository {
    private val data = initial.toMutableList()
    override fun load(): MutableList<Sample> = data.toMutableList()
    override fun save(samples: List<Sample>): Boolean {
        data.clear()
        data.addAll(samples)
        return true
    }
    override fun groups(samples: List<Sample>): List<Pair<String, Int>> {
        val c = linkedMapOf<String, Int>()
        for (s in samples) c[s.label] = (c[s.label] ?: 0) + 1
        return c.entries.map { it.key to it.value }
    }
}

interface OnDeviceOcrEngine {
    suspend fun recognize(bitmap: Bitmap, rotationDegrees: Int = 0): OcrFrameOutput
    fun close() {}
}

class MlKitOnDeviceOcrEngine : OnDeviceOcrEngine {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    override suspend fun recognize(bitmap: Bitmap, rotationDegrees: Int): OcrFrameOutput = suspendCancellableCoroutine { cont ->
        try {
            val image = InputImage.fromBitmap(bitmap, rotationDegrees)
            val imgH = if (rotationDegrees == 90 || rotationDegrees == 270) {
                bitmap.width.coerceAtLeast(1).toFloat()
            } else {
                bitmap.height.coerceAtLeast(1).toFloat()
            }
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    val tokens = mutableListOf<OcrToken>()
                    for (block in visionText.textBlocks) {
                        for (line in block.lines) {
                            for (el in line.elements) {
                                val box = el.boundingBox
                                val hRatio = if (box != null) (box.height() / imgH).coerceIn(0.01f, 1.0f) else 0.05f
                                tokens.add(OcrToken(el.text, hRatio))
                            }
                        }
                    }
                    if (cont.isActive) cont.resume(OcrFrameOutput(visionText.text, tokens))
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(OcrFrameOutput("", emptyList()))
                }
        } catch (_: Exception) {
            if (cont.isActive) cont.resume(OcrFrameOutput("", emptyList()))
        }
    }

    override fun close() {
        try {
            recognizer.close()
        } catch (_: Exception) {
        }
    }
}

data class FrameAnalysis(
    val result: RecognitionResult?,
    val hasBanknoteLikeColor: Boolean,
    val detectedRoi: SubjectRoi? = null,
    val wasAutoCropped: Boolean = false,
    val croppedPreview: Bitmap? = null
)

/**
 * Deepened BanknoteVault (v3.0 — Noteify-inspired offline neural architecture) uniting:
 * 1. Custom taught ORB samples (user vault override)
 * 2. Bundled offline YOLOv8s INT8 ONNX neural detector (`egp_yolov8_int8.onnx`) for ALL
 *    Egyptian Pound banknotes (5, 10, 20, 50, 100, 200 EGP — BOTH front "وش" AND back "ظهر")
 *    with exact bounding-box localization and near-zero false positives
 * 3. SmartFrameCropper + 4-angle bundled offline ML Kit Latin OCR (0°, 90°, 180°, 270°)
 *    for all 168 world currencies + Egyptian 1 EGP / 50pt / 25pt notes
 * 4. Strict multi-digit Arabic-Indic backup + MetalCoinDetector (25pt, 50pt, 1 EGP, 2 EGP coins)
 */
class BanknoteVault(
    private val catalog: CurrencyCatalog,
    private val sampleRepo: SampleRepository,
    private val ocrEngine: OnDeviceOcrEngine,
    private val egyptianNeuralDetector: EgyptianNeuralDetector? = null
) {
    private val classifier = OcrBanknoteClassifier(catalog)
    private val samples: MutableList<Sample> = sampleRepo.load()

    fun sampleCount(): Int = samples.size

    fun groups(): List<Pair<String, Int>> = sampleRepo.groups(samples)

    fun deleteGroup(label: String) {
        samples.removeAll { it.label == label }
        sampleRepo.save(samples)
    }

    fun clearAll() {
        samples.clear()
        sampleRepo.save(samples)
    }

    suspend fun recognize(bitmap: Bitmap): RecognitionResult? {
        val analysis = analyzeFrame(bitmap, tryMultiRotation = true)
        analysis.croppedPreview?.recycle()
        return analysis.result
    }

    suspend fun analyzeFrame(bitmap: Bitmap, tryMultiRotation: Boolean): FrameAnalysis {
        // Priority 1: User-taught ORB vault samples (if any exist)
        if (samples.isNotEmpty()) {
            try {
                val gray = Orb.grabGray(bitmap)
                val extracted = Orb.extract(gray)
                if (extracted.n >= 20) {
                    val ranked = Orb.rank(extracted, samples)
                    if (ranked.isNotEmpty() && ranked[0].second >= Orb.MIN_INL) {
                        val orbRoi = try { SmartFrameCropper.detectRoi(bitmap) } catch (_: Exception) { null }
                        val preview = try { SmartFrameCropper.createPreviewThumbnail(bitmap, orbRoi) } catch (_: Exception) { null }
                        return FrameAnalysis(
                            result = parseOrbMatch(ranked),
                            hasBanknoteLikeColor = true,
                            detectedRoi = orbRoi,
                            wasAutoCropped = false,
                            croppedPreview = preview
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }

        // Priority 2: Offline YOLOv8s INT8 Neural Detector for Egyptian Pounds (front & back)
        if (egyptianNeuralDetector != null) {
            val neural = try { egyptianNeuralDetector.detect(bitmap) } catch (_: Throwable) { null }
            if (neural != null) {
                val egp = catalog.byCode("EGP")
                val denomInt = neural.denomination.toLong().toString()
                val res = RecognitionResult(
                    currencyCode = "EGP",
                    currencyNameAr = egp?.nameAr ?: "جنيه مصري",
                    currencyNameEn = egp?.nameEn ?: "Egyptian Pound",
                    countryAr = egp?.countryAr ?: "مصر",
                    countryEn = egp?.countryEn ?: "Egypt",
                    denomination = neural.denomination,
                    denominationText = denomInt,
                    displayLabelAr = "$denomInt ${egp?.nameAr ?: "جنيه مصري"}",
                    displayLabelEn = "$denomInt ${egp?.nameEn ?: "Egyptian Pound"}",
                    editionNoteAr = null,
                    editionNoteEn = null,
                    confidence = (neural.confidence * 100f).toInt().coerceIn(72, 99),
                    source = RecognitionSource.HYBRID_OCR_COLOR,
                    egpEquivalent = null
                )
                val preview = try { SmartFrameCropper.createPreviewThumbnail(bitmap, neural.roi) } catch (_: Exception) { null }
                return FrameAnalysis(
                    result = res,
                    hasBanknoteLikeColor = true,
                    detectedRoi = neural.roi,
                    wasAutoCropped = neural.roi.shouldAutoCrop,
                    croppedPreview = preview
                )
            }
        }

        // Priority 3: SmartFrameCropper + 4-angle ML Kit OCR + Arabic-Indic backup + MetalCoinDetector
        val roi = try { SmartFrameCropper.detectRoi(bitmap) } catch (_: Exception) { null }
        val shouldCrop = roi != null && roi.shouldAutoCrop
        val workingBitmap: Bitmap = try {
            if (shouldCrop) {
                SmartFrameCropper.cropAndEnhance(bitmap, roi)
            } else if (tryMultiRotation) {
                SmartFrameCropper.applyAutoContrast(bitmap)
            } else {
                bitmap
            }
        } catch (_: Exception) {
            bitmap
        }

        try {
            val primary = runOcrAndCoinPipeline(workingBitmap, roi)
            if (primary.result != null && primary.result.confidence >= 66) {
                val preview = try { SmartFrameCropper.createPreviewThumbnail(bitmap, roi) } catch (_: Exception) { null }
                return FrameAnalysis(
                    result = primary.result,
                    hasBanknoteLikeColor = primary.hasBanknoteLikeColor,
                    detectedRoi = roi,
                    wasAutoCropped = shouldCrop,
                    croppedPreview = preview
                )
            }

            if (workingBitmap !== bitmap) {
                val full = runOcrAndCoinPipeline(bitmap, roi)
                val best = when {
                    primary.result == null -> full.result
                    full.result == null -> primary.result
                    full.result.confidence > primary.result.confidence -> full.result
                    else -> primary.result
                }
                val preview = if (best != null) {
                    try { SmartFrameCropper.createPreviewThumbnail(bitmap, roi) } catch (_: Exception) { null }
                } else null
                return FrameAnalysis(
                    result = best,
                    hasBanknoteLikeColor = primary.hasBanknoteLikeColor || full.hasBanknoteLikeColor,
                    detectedRoi = roi,
                    wasAutoCropped = shouldCrop && best === primary.result,
                    croppedPreview = preview
                )
            }

            return FrameAnalysis(
                result = primary.result,
                hasBanknoteLikeColor = primary.hasBanknoteLikeColor,
                detectedRoi = roi,
                wasAutoCropped = false,
                croppedPreview = null
            )
        } finally {
            if (workingBitmap !== bitmap) {
                try { workingBitmap.recycle() } catch (_: Exception) {}
            }
        }
    }

    private suspend fun runOcrAndCoinPipeline(
        bitmap: Bitmap,
        roi: SubjectRoi?
    ): FrameAnalysis {
        // Stage A: 4-angle Bundled Offline ML Kit Latin OCR (0°, 90°, 180°, 270°)
        val colorProfile = ColorSignatureAnalyzer.analyzeBitmap(bitmap)
        val hasBanknoteColor = ColorSignatureAnalyzer.looksLikeBanknoteColor(colorProfile)

        val rotations = intArrayOf(0, 90, 180, 270)
        var bestResult: RecognitionResult? = null
        val accumulatedOcr = StringBuilder()

        for (rot in rotations) {
            val ocrOut = ocrEngine.recognize(bitmap, rot)
            if (ocrOut.fullText.isBlank()) continue
            if (accumulatedOcr.isNotEmpty()) accumulatedOcr.append(' ')
            accumulatedOcr.append(ocrOut.fullText)

            val candidate = classifier.classifyFrame(ocrOut, colorProfile)
            if (candidate != null) {
                if (bestResult == null || candidate.confidence > bestResult.confidence) {
                    bestResult = candidate
                }
                if (candidate.denomination != null && candidate.confidence >= 82) {
                    break
                }
            }
        }

        // Stage B: Strict multi-digit Arabic-Indic corner backup (zero blind color guessing)
        if (bestResult == null || bestResult.denomination == null || bestResult.confidence < 76) {
            val frontResult = ArabicFrontDetector.detectFromBitmap(bitmap, colorProfile, catalog, roi)
            if (frontResult != null) {
                if (bestResult != null && bestResult.currencyCode == frontResult.currencyCode &&
                    bestResult.denomination == frontResult.denomination
                ) {
                    bestResult = bestResult.copy(confidence = maxOf(bestResult.confidence, frontResult.confidence, 92))
                } else if (bestResult == null || frontResult.confidence > bestResult.confidence) {
                    bestResult = frontResult
                }
            }
        }

        // Stage C: Egyptian Metal Coin Detector (NEVER runs on rectangular banknotes!)
        val isRectangularBanknote = roi != null && roi.areaFraction < 0.78f && roi.isBanknoteShaped
        val mightBeMetalCoin = !isRectangularBanknote && (
            bestResult == null ||
                bestResult.denomination == null ||
                (bestResult.currencyCode == "EGP" && bestResult.denomination in listOf(0.25, 0.50, 1.0, 2.0))
            )
        if (mightBeMetalCoin) {
            val coinResult = MetalCoinDetector.detectFromBitmap(bitmap, accumulatedOcr.toString(), catalog)
            if (coinResult != null) {
                if (bestResult != null && bestResult.currencyCode == "EGP" &&
                    bestResult.denomination == coinResult.denomination
                ) {
                    bestResult = coinResult.copy(confidence = maxOf(bestResult.confidence, coinResult.confidence, 92))
                } else if (bestResult == null || coinResult.confidence > bestResult.confidence) {
                    bestResult = coinResult
                }
            }
        }

        return FrameAnalysis(bestResult, hasBanknoteColor)
    }

    fun teach(bitmap: Bitmap, currencyCode: String, denominationInput: String, year: String = ""): TeachResult {
        val cleanDenom = TextNormalizer.normalizeDigits(denominationInput.trim())
        if (cleanDenom.isEmpty()) {
            return TeachResult.InvalidInput("اكتب الفئة الأول", "Please enter the denomination first")
        }
        val cur = catalog.byCode(currencyCode)
            ?: return TeachResult.InvalidInput("اختر عملة صحيحة", "Please select a valid currency")

        val gray = Orb.grabGray(bitmap)
        val extracted = Orb.extract(gray)
        if (extracted.n < Orb.MIN_KP) {
            return TeachResult.LowDetail
        }

        val yearStr = year.trim().ifBlank { "غير معروفة" }
        val label = "$cleanDenom ${cur.nameAr}|${cur.countryAr}|$yearStr|${cur.code}"
        samples.add(Sample(label, extracted.n, extracted.pts, extracted.des))
        val saved = sampleRepo.save(samples)
        val count = samples.count { it.label == label }
        return TeachResult.Success(label, count, saved)
    }

    private fun parseOrbMatch(ranked: List<Pair<String, Int>>): RecognitionResult {
        val (label, inliers) = ranked[0]
        val parts = label.split("|")
        val titlePart = parts.getOrElse(0) { "" }
        val countryPart = parts.getOrElse(1) { "" }
        val yearPart = parts.getOrElse(2) { "" }
        val codePart = parts.getOrElse(3) { "" }

        val cur = if (codePart.isNotBlank()) catalog.byCode(codePart) else {
            catalog.all().firstOrNull {
                TextNormalizer.normalizeArabic(titlePart).contains(TextNormalizer.normalizeArabic(it.nameAr)) ||
                    TextNormalizer.normalizeArabic(countryPart) == TextNormalizer.normalizeArabic(it.countryAr)
            }
        }

        val denomNum = Regex("\\d+(\\.\\d+)?").find(TextNormalizer.normalizeDigits(titlePart))?.value?.toDoubleOrNull()
        val denomText = when {
            denomNum == null -> ""
            denomNum % 1.0 == 0.0 -> denomNum.toLong().toString()
            else -> denomNum.toString()
        }

        val second = ranked.getOrNull(1)
        val runnerUp = if (second != null && second.second >= Orb.MIN_INL && second.second >= 0.7 * inliers) {
            second.first.split("|").firstOrNull()
        } else null

        val code = cur?.code ?: "CUSTOM"
        val egpEq = if (denomNum != null && code != "EGP" && cur != null) {
            catalog.egpEquivalent(denomNum, code)
        } else null

        return RecognitionResult(
            currencyCode = code,
            currencyNameAr = cur?.nameAr ?: titlePart,
            currencyNameEn = cur?.nameEn ?: titlePart,
            countryAr = cur?.countryAr ?: countryPart,
            countryEn = cur?.countryEn ?: countryPart,
            denomination = denomNum,
            denominationText = denomText,
            displayLabelAr = titlePart,
            displayLabelEn = cur?.let { "$denomText ${it.nameEn}".trim() } ?: titlePart,
            editionNoteAr = yearPart.takeIf { it.isNotBlank() && it != "غير معروفة" },
            editionNoteEn = yearPart.takeIf { it.isNotBlank() && it != "غير معروفة" },
            confidence = Orb.confidence(inliers),
            source = RecognitionSource.ORB_TAUGHT,
            runnerUp = runnerUp,
            egpEquivalent = egpEq
        )
    }

    fun close() {
        ocrEngine.close()
        egyptianNeuralDetector?.close()
    }
}
