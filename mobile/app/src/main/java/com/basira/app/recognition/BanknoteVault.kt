package com.basira.app.recognition

import android.graphics.Bitmap
import android.graphics.Matrix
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
    val croppedPreview: Bitmap? = null,
    val quality: FrameQuality? = null
)

/**
 * Basira v3.2.0 Blind-First Multi-Model AI Ensemble BanknoteVault:
 * 1. FrameQualityAnalyzer: real-time Laplacian blur & luma lighting check for blind users
 * 2. User-taught ORB Keypoint Vault (rotation & scale invariant)
 * 3. Orientation-Invariant YOLOv8 INT8 ONNX Neural Detector with 4-way Test-Time Augmentation
 *    (0°, 180°, 90°, 270° — automatically handles sideways, upside-down, and tilted notes)
 * 4. SmartFrameCropper + 4-angle Bundled Offline ML Kit Latin OCR (0°, 90°, 180°, 270°)
 * 5. Arabic-Indic Front Structural Detector + Egyptian Metal Coin Annulus Detector
 * 6. EnsembleBanknoteFusion: weighted consensus voting with strict blind-safety confidence floor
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

    private fun rotateBitmap(src: Bitmap, degrees: Float): Bitmap {
        if (degrees == 0f) return src
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    }

    private suspend fun detectYoloOrientationInvariant(
        bitmap: Bitmap,
        isPortraitSubject: Boolean,
        fullTta: Boolean
    ): Pair<NeuralDetection, SubjectRoi>? {
        val detector = egyptianNeuralDetector ?: return null
        val angles = if (isPortraitSubject) {
            if (fullTta) floatArrayOf(90f, 270f, 0f, 180f) else floatArrayOf(90f, 0f, 270f)
        } else {
            if (fullTta) floatArrayOf(0f, 180f, 90f, 270f) else floatArrayOf(0f, 180f, 90f)
        }

        var bestDet: NeuralDetection? = null
        for (angle in angles) {
            val candidateBmp = try {
                if (angle == 0f) bitmap else rotateBitmap(bitmap, angle)
            } catch (_: Throwable) {
                continue
            }
            try {
                val det = try { detector.detect(candidateBmp) } catch (_: Throwable) { null }
                if (det != null && (bestDet == null || det.confidence > bestDet.confidence)) {
                    bestDet = det
                }
                if (bestDet != null && bestDet.confidence >= 0.86f) {
                    break
                }
            } finally {
                if (candidateBmp !== bitmap) {
                    try { candidateBmp.recycle() } catch (_: Exception) {}
                }
            }
        }
        return bestDet?.let { it to it.roi }
    }

    suspend fun analyzeFrame(bitmap: Bitmap, tryMultiRotation: Boolean): FrameAnalysis {
        // Auto-deskew tilted/diagonal banknotes using PCA image moments (any angle 0..360°)
        val deskewed = try { BanknoteDeskewer.deskewIfNeeded(bitmap) } catch (_: Throwable) { DeskewResult(bitmap, 0f, false) }
        val alignedBitmap = deskewed.bitmap
        try {
            val aligned = analyzeAlignedFrame(alignedBitmap, bitmap, tryMultiRotation)
            if (aligned.result != null || alignedBitmap === bitmap) return aligned
            return analyzeAlignedFrame(bitmap, bitmap, tryMultiRotation)
        } finally {
            if (alignedBitmap !== bitmap) {
                try { alignedBitmap.recycle() } catch (_: Exception) {}
            }
        }
    }

    private suspend fun analyzeAlignedFrame(
        bitmap: Bitmap,
        originalBitmap: Bitmap,
        tryMultiRotation: Boolean
    ): FrameAnalysis {
        val roi = try { SmartFrameCropper.detectRoi(bitmap) } catch (_: Exception) { null }
        val quality = try { FrameQualityAnalyzer.analyze(bitmap, roi) } catch (_: Exception) { null }
        val votes = mutableListOf<ModelVote>()
        var bestRoi: SubjectRoi? = roi

        // Model 1: User-taught ORB Keypoint Vault (rotation & scale invariant)
        if (samples.isNotEmpty()) {
            try {
                val gray = Orb.grabGray(bitmap)
                val extracted = Orb.extract(gray)
                if (extracted.n >= 20) {
                    val ranked = Orb.rank(extracted, samples)
                    if (ranked.isNotEmpty() && ranked[0].second >= Orb.MIN_INL) {
                        val orbRes = parseOrbMatch(ranked)
                        votes.add(ModelVote("ORB_VAULT", 0.38f, orbRes))
                        if (orbRes.confidence >= 88) {
                            val preview = try { SmartFrameCropper.createPreviewThumbnail(bitmap, roi) } catch (_: Exception) { null }
                            return FrameAnalysis(
                                result = orbRes,
                                hasBanknoteLikeColor = true,
                                detectedRoi = roi,
                                wasAutoCropped = false,
                                croppedPreview = preview,
                                quality = quality
                            )
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        // Model 2: Orientation-Invariant YOLOv8 INT8 ONNX Neural Detector (4-way TTA: 0/90/180/270)
        if (egyptianNeuralDetector != null) {
            val neuralPair = detectYoloOrientationInvariant(
                bitmap = bitmap,
                isPortraitSubject = quality?.isPortraitSubject == true,
                fullTta = tryMultiRotation
            )
            if (neuralPair != null) {
                val (neural, neuralRoi) = neuralPair
                bestRoi = neuralRoi
                val egp = catalog.byCode("EGP")
                val denomInt = neural.denomination.toLong().toString()
                val yoloRes = RecognitionResult(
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
                votes.add(ModelVote("YOLOV8_TTA", 0.44f, yoloRes))
                // Fast-path if neural detector is very confident (>= 88%) or agrees with ORB
                if (yoloRes.confidence >= 88 || votes.size >= 2) {
                    val fusedFast = EnsembleBanknoteFusion.fuse(votes) ?: yoloRes
                    val preview = try { SmartFrameCropper.createPreviewThumbnail(bitmap, neuralRoi) } catch (_: Exception) { null }
                    return FrameAnalysis(
                        result = fusedFast,
                        hasBanknoteLikeColor = true,
                        detectedRoi = neuralRoi,
                        wasAutoCropped = neuralRoi.shouldAutoCrop,
                        croppedPreview = preview,
                        quality = quality
                    )
                }
            }
        }

        // Models 3, 4, 5: SmartFrameCropper + 4-angle ML Kit OCR + ArabicFrontDetector + MetalCoinDetector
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
            val primary = runOcrAndCoinPipeline(workingBitmap, roi, votes)
            var hasColor = primary.hasBanknoteLikeColor

            if (workingBitmap !== bitmap && (primary.result == null || primary.result.confidence < 78)) {
                val full = runOcrAndCoinPipeline(bitmap, roi, votes)
                hasColor = hasColor || full.hasBanknoteLikeColor
            }

            val fused = EnsembleBanknoteFusion.fuse(votes)
            val preview = if (fused != null) {
                try { SmartFrameCropper.createPreviewThumbnail(bitmap, bestRoi) } catch (_: Exception) { null }
            } else null

            return FrameAnalysis(
                result = fused,
                hasBanknoteLikeColor = hasColor,
                detectedRoi = bestRoi,
                wasAutoCropped = shouldCrop && fused != null,
                croppedPreview = preview,
                quality = quality
            )
        } finally {
            if (workingBitmap !== bitmap) {
                try { workingBitmap.recycle() } catch (_: Exception) {}
            }
        }
    }

    private suspend fun runOcrAndCoinPipeline(
        bitmap: Bitmap,
        roi: SubjectRoi?,
        votes: MutableList<ModelVote>
    ): FrameAnalysis {
        val colorProfile = ColorSignatureAnalyzer.analyzeBitmap(bitmap)
        val hasBanknoteColor = ColorSignatureAnalyzer.looksLikeBanknoteColor(colorProfile)

        // Model 3: 4-angle Bundled Offline ML Kit Latin OCR (0°, 90°, 180°, 270°)
        val rotations = intArrayOf(0, 90, 180, 270)
        var bestOcr: RecognitionResult? = null
        val accumulatedOcr = StringBuilder()

        for (rot in rotations) {
            val ocrOut = ocrEngine.recognize(bitmap, rot)
            if (ocrOut.fullText.isBlank()) continue
            if (accumulatedOcr.isNotEmpty()) accumulatedOcr.append(' ')
            accumulatedOcr.append(ocrOut.fullText)

            val candidate = classifier.classifyFrame(ocrOut, colorProfile)
            if (candidate != null) {
                if (bestOcr == null || candidate.confidence > bestOcr.confidence) {
                    bestOcr = candidate
                }
                if (candidate.denomination != null && candidate.confidence >= 84) {
                    break
                }
            }
        }
        if (bestOcr != null) {
            votes.add(ModelVote("MLKIT_OCR_4WAY", 0.42f, bestOcr))
        }

        // Model 4: Arabic-Indic Front Structural Detector
        if (bestOcr == null || bestOcr.denomination == null || bestOcr.confidence < 82) {
            val frontResult = ArabicFrontDetector.detectFromBitmap(bitmap, colorProfile, catalog, roi)
            if (frontResult != null) {
                votes.add(ModelVote("ARABIC_FRONT", 0.20f, frontResult))
            }
        }

        // Model 5: Egyptian Metal Coin Annulus Detector (never runs on rectangular banknotes)
        val isRectangularBanknote = roi != null && roi.areaFraction < 0.78f && roi.isBanknoteShaped
        val mightBeMetalCoin = !isRectangularBanknote && (
            bestOcr == null ||
                bestOcr.denomination == null ||
                (bestOcr.currencyCode == "EGP" && bestOcr.denomination in listOf(0.25, 0.50, 1.0, 2.0))
            )
        if (mightBeMetalCoin) {
            val coinResult = MetalCoinDetector.detectFromBitmap(bitmap, accumulatedOcr.toString(), catalog)
            if (coinResult != null) {
                votes.add(ModelVote("METAL_COIN", 0.24f, coinResult))
            }
        }

        return FrameAnalysis(bestOcr, hasBanknoteColor)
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
