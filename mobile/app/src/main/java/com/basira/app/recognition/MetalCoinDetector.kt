package com.basira.app.recognition

import android.graphics.Bitmap
import com.basira.app.catalog.CurrencyCatalog
import com.basira.app.catalog.TextNormalizer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure-Kotlin on-device Egyptian Metal Coin Detector (v2.3).
 * Recognizes BOTH sides (obverse & reverse / وش وظهر) of circulating Egyptian metal coins:
 * - 1 EGP Metal Coin (جنيه مصري معدني): distinctive bi-metallic brass-gold inner core + silver-nickel outer ring
 * - 50 Piastres Metal Coin (نصف جنيه معدني): uniform brass-gold circular metallic coin
 * - 25 Piastres Metal Coin (ربع جنيه معدني): uniform silver-nickel circular metallic coin
 * - 2 EGP Metal Coin (2 جنيه مصري معدني): circular metallic coin verified with OCR ("2", "TWO POUNDS", "٢ جنيه")
 */
object MetalCoinDetector {

    private data class RegionStats(
        val avgHue: Float,
        val avgSat: Float,
        val avgVal: Float,
        val valStd: Float,
        val goldRatio: Float,
        val silverRatio: Float
    )

    fun detectFromBitmap(
        bitmap: Bitmap,
        ocrText: String,
        catalog: CurrencyCatalog
    ): RecognitionResult? {
        val size = 128
        val iw = bitmap.width
        val ih = bitmap.height
        val side = min(iw, ih)
        val x0 = (iw - side) / 2
        val y0 = (ih - side) / 2
        val cropped = Bitmap.createBitmap(bitmap, x0, y0, side, side)
        val scaled = Bitmap.createScaledBitmap(cropped, size, size, true)
        if (cropped !== bitmap) cropped.recycle()
        val px = IntArray(size * size)
        scaled.getPixels(px, 0, size, 0, 0, size, size)
        if (scaled !== bitmap) scaled.recycle()
        return detectFromPixels(px, size, size, ocrText, catalog)
    }

    /**
     * Pure-JVM testable entry point on a square ARGB pixel array.
     */
    fun detectFromPixels(
        argb: IntArray,
        width: Int,
        height: Int,
        ocrText: String,
        catalog: CurrencyCatalog
    ): RecognitionResult? {
        if (width < 32 || height < 32 || argb.size < width * height) return null
        val egp = catalog.byCode("EGP") ?: return null

        val cx = width * 0.5f
        val cy = height * 0.5f
        val maxR = min(width, height) * 0.46f

        // Test 3 candidate coin radii (close, medium, slightly smaller inside cropped ROI)
        val candidateRadii = floatArrayOf(maxR * 0.92f, maxR * 0.74f, maxR * 0.58f)
        var bestR = candidateRadii[0]
        var bestEdgeScore = 0f

        for (r in candidateRadii) {
            val score = measureCircularRimContrast(argb, width, height, cx, cy, r)
            if (score > bestEdgeScore) {
                bestEdgeScore = score
                bestR = r
            }
        }

        // Must have a genuine circular rim boundary against background
        if (bestEdgeScore < 16f) return null

        val core = sampleAnnulus(argb, width, height, cx, cy, 0f, bestR * 0.54f)
        val ring = sampleAnnulus(argb, width, height, cx, cy, bestR * 0.62f, bestR * 0.90f)
        val bg = sampleAnnulus(argb, width, height, cx, cy, bestR * 1.06f, min(cx, cy) * 0.98f)

        // Ensure coin surface differs cleanly from background
        val contrastVsBg = abs(ring.avgVal - bg.avgVal) + abs(ring.avgSat - bg.avgSat) * 0.8f +
            abs(core.avgVal - bg.avgVal) * 0.5f
        if (contrastVsBg < 0.12f && bestEdgeScore < 26f) return null

        val cleanOcr = TextNormalizer.normalizeDigits(ocrText).uppercase()
        val normAr = TextNormalizer.normalizeArabic(ocrText)

        // Banknote-only cues (Central Bank of Egypt / larger banknote denominations) MUST NEVER be classified as metal coins
        val hasBanknoteOnlyCue = Regex(
            "CENTRAL\\s+BANK|\\b(FIVE|TEN|TWENTY|HUNDRED|5|10|20|100|200)\\b|\\bFIFTY\\s+POUNDS?\\b"
        ).containsMatchIn(cleanOcr) ||
            normAr.contains("البنك المركزي") ||
            normAr.contains("المركزي المصري") ||
            normAr.contains("خمسه جنيه") ||
            normAr.contains("عشره جنيه") ||
            normAr.contains("عشرون") ||
            normAr.contains("خمسون") ||
            normAr.contains("مائه") ||
            normAr.contains("مائتا")
        if (hasBanknoteOnlyCue) return null

        val hasTwoCue = Regex("\\b(2|TWO\\s+POUNDS?)\\b").containsMatchIn(cleanOcr) ||
            normAr.contains("جنيهان") || normAr.contains("جنيهين") || normAr.contains("2 جنيه")
        val hasOneCue = Regex("\\b(1|ONE\\s+POUND)\\b").containsMatchIn(cleanOcr) ||
            normAr.contains("جنيه واحد") || normAr.contains("1 جنيه")
        val hasFiftyCue = Regex("\\b(50|FIFTY\\s+PIASTRES?)\\b").containsMatchIn(cleanOcr) ||
            normAr.contains("نصف جنيه") || normAr.contains("50 قرش")
        val hasTwentyFiveCue = Regex("\\b(25|TWENTY[\\s-]*FIVE\\s+PIASTRES?)\\b").containsMatchIn(cleanOcr) ||
            normAr.contains("ربع جنيه") || normAr.contains("25 قرش")

        // 1. Check 2 EGP Metal Coin (requires OCR confirmation + circular metallic rim)
        val isMetallicSurface = (ring.silverRatio >= 0.45f || ring.goldRatio >= 0.45f) &&
            (core.goldRatio >= 0.40f || core.silverRatio >= 0.40f)
        if (hasTwoCue && isMetallicSurface && bestEdgeScore >= 18f) {
            return buildCoinResult(egp, 2.0, confidence = (78 + (bestEdgeScore / 3).toInt()).coerceIn(78, 94))
        }

        // 2. Check 1 EGP Bi-Metallic Coin: Brass-Gold inner core + Silver-Nickel outer ring!
        val isBiMetallicGoldCoreSilverRing = core.goldRatio >= 0.52f &&
            ring.silverRatio >= 0.52f &&
            (core.avgSat - ring.avgSat) >= 0.12f
        if (isBiMetallicGoldCoreSilverRing) {
            val conf = (74 + (bestEdgeScore / 3).toInt() + (if (hasOneCue) 12 else 0)).coerceIn(74, 96)
            return buildCoinResult(egp, 1.0, confidence = conf)
        }

        // 3. Check 50 Piastres Coin: Uniform Brass-Gold circular metallic coin
        val isUniformGoldCoin = core.goldRatio >= 0.58f &&
            ring.goldRatio >= 0.55f &&
            abs(core.avgSat - ring.avgSat) <= 0.16f
        if (isUniformGoldCoin && (bestEdgeScore >= 22f || hasFiftyCue)) {
            val conf = (70 + (bestEdgeScore / 3).toInt() + (if (hasFiftyCue) 14 else 0)).coerceIn(70, 94)
            return buildCoinResult(egp, 0.50, confidence = conf)
        }

        // 4. Check 25 Piastres Coin: Uniform Silver-Nickel circular metallic coin
        val isUniformSilverCoin = core.silverRatio >= 0.62f &&
            ring.silverRatio >= 0.62f &&
            core.avgVal in 0.42f..0.94f &&
            ring.avgVal in 0.40f..0.94f
        if (isUniformSilverCoin && (hasTwentyFiveCue || (bestEdgeScore >= 28f && contrastVsBg >= 0.22f && !hasOneCue && !hasFiftyCue))) {
            val conf = (68 + (bestEdgeScore / 3).toInt() + (if (hasTwentyFiveCue) 16 else 0)).coerceIn(68, 92)
            return buildCoinResult(egp, 0.25, confidence = conf)
        }

        // 5. Fallback: Circular metallic coin + unambiguous OCR denomination
        if (isMetallicSurface && bestEdgeScore >= 20f) {
            when {
                hasOneCue -> return buildCoinResult(egp, 1.0, confidence = 80)
                hasFiftyCue -> return buildCoinResult(egp, 0.50, confidence = 80)
                hasTwentyFiveCue -> return buildCoinResult(egp, 0.25, confidence = 80)
            }
        }

        return null
    }

    private fun measureCircularRimContrast(
        argb: IntArray,
        w: Int,
        h: Int,
        cx: Float,
        cy: Float,
        r: Float
    ): Float {
        val samples = 48
        var sumDiff = 0f
        var strongAngles = 0
        for (i in 0 until samples) {
            val angle = (2.0 * Math.PI * i / samples)
            val cosA = kotlin.math.cos(angle).toFloat()
            val sinA = kotlin.math.sin(angle).toFloat()

            val ix = (cx + (r * 0.90f) * cosA).toInt().coerceIn(0, w - 1)
            val iy = (cy + (r * 0.90f) * sinA).toInt().coerceIn(0, h - 1)
            val ox = (cx + (r * 1.10f) * cosA).toInt().coerceIn(0, w - 1)
            val oy = (cy + (r * 1.10f) * sinA).toInt().coerceIn(0, h - 1)

            val lumIn = luma(argb[iy * w + ix])
            val lumOut = luma(argb[oy * w + ox])
            val diff = abs(lumIn - lumOut)
            sumDiff += diff
            if (diff >= 18f) strongAngles++
        }
        val circularCoverage = strongAngles.toFloat() / samples
        return (sumDiff / samples) * circularCoverage
    }

    private fun sampleAnnulus(
        argb: IntArray,
        w: Int,
        h: Int,
        cx: Float,
        cy: Float,
        rMin: Float,
        rMax: Float
    ): RegionStats {
        val rMinSq = rMin * rMin
        val rMaxSq = rMax * rMax
        val hsv = FloatArray(3)
        var count = 0
        var sumH = 0f
        var sumS = 0f
        var sumV = 0f
        var sumVSq = 0f
        var goldCount = 0
        var silverCount = 0

        val yStart = max(0, (cy - rMax).toInt())
        val yEnd = min(h - 1, (cy + rMax).toInt())
        val xStart = max(0, (cx - rMax).toInt())
        val xEnd = min(w - 1, (cx + rMax).toInt())

        var y = yStart
        while (y <= yEnd) {
            val dy = y - cy
            val dySq = dy * dy
            var x = xStart
            while (x <= xEnd) {
                val dx = x - cx
                val dSq = dx * dx + dySq
                if (dSq in rMinSq..rMaxSq) {
                    val c = argb[y * w + x]
                    ColorSignatureAnalyzer.rgbToHsv((c shr 16) and 0xFF, (c shr 8) and 0xFF, c and 0xFF, hsv)
                    sumH += hsv[0]
                    sumS += hsv[1]
                    sumV += hsv[2]
                    sumVSq += hsv[2] * hsv[2]
                    count++
                    // Brass-gold metallic tone (Egyptian 1 EGP core & 50pt coin)
                    if (hsv[0] in 26f..66f && hsv[1] in 0.20f..0.82f && hsv[2] in 0.28f..0.96f) {
                        goldCount++
                    }
                    // Silver-nickel metallic tone (Egyptian 1 EGP outer ring & 25pt coin)
                    if (hsv[1] <= 0.17f && hsv[2] in 0.34f..0.95f) {
                        silverCount++
                    }
                }
                x += 2
            }
            y += 2
        }

        if (count == 0) return RegionStats(0f, 0f, 0f, 0f, 0f, 0f)
        val avgV = sumV / count
        val variance = (sumVSq / count - avgV * avgV).coerceAtLeast(0f)
        return RegionStats(
            avgHue = sumH / count,
            avgSat = sumS / count,
            avgVal = avgV,
            valStd = sqrt(variance),
            goldRatio = goldCount.toFloat() / count,
            silverRatio = silverCount.toFloat() / count
        )
    }

    private fun luma(argb: Int): Float {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return (r * 299 + g * 587 + b * 114) / 1000f
    }

    private fun buildCoinResult(
        egp: com.basira.app.catalog.Currency,
        denom: Double,
        confidence: Int
    ): RecognitionResult {
        val (labelAr, labelEn) = when {
            abs(denom - 0.25) < 0.001 -> "25 قرش (ربع جنيه مصري)" to "25 Piastres (0.25 EGP)"
            abs(denom - 0.50) < 0.001 -> "50 قرش (نصف جنيه مصري)" to "50 Piastres (0.50 EGP)"
            abs(denom - 1.0) < 0.001 -> "1 جنيه مصري" to "1 Egyptian Pound"
            abs(denom - 2.0) < 0.001 -> "2 جنيه مصري" to "2 Egyptian Pounds"
            else -> "${denom.toLong()} جنيه مصري" to "${denom.toLong()} Egyptian Pounds"
        }
        val denomText = when {
            abs(denom - 0.25) < 0.001 -> "25 قرش"
            abs(denom - 0.50) < 0.001 -> "50 قرش"
            else -> denom.toLong().toString()
        }
        return RecognitionResult(
            currencyCode = egp.code,
            currencyNameAr = egp.nameAr,
            currencyNameEn = egp.nameEn,
            countryAr = egp.countryAr,
            countryEn = egp.countryEn,
            denomination = denom,
            denominationText = denomText,
            displayLabelAr = labelAr,
            displayLabelEn = labelEn,
            editionNoteAr = "معدنية",
            editionNoteEn = "Metal Coin",
            confidence = confidence,
            source = RecognitionSource.HYBRID_OCR_COLOR,
            runnerUp = null,
            egpEquivalent = null
        )
    }
}
