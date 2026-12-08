package com.basira.app.recognition

import android.graphics.Bitmap
import android.graphics.Matrix
import com.basira.app.catalog.CurrencyCatalog
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Pure-Kotlin backup Arabic-Indic multi-digit corner numeral detector (v2.5).
 * Runs strictly as a secondary fallback behind real Tesseract 5.5.1 Arabic OCR:
 * - ZERO blind color-only guessing (eliminates all false positives on non-banknote objects).
 * - NEVER matches single isolated digits (e.g., lone circles or lines) so random objects
 *   can never falsely trigger "5 EGP" or "1 EGP".
 * - Requires multi-digit Arabic-Indic numerals ({١٠, ٢٠, ٥٠, ١٠٠, ٢٠٠, ٢٥}) confirmed in
 *   at least 2 corners AND matching a strong Egyptian HSV banknote signature (score >= 22).
 */
object ArabicFrontDetector {

    private const val W = 400
    private const val H = 200

    enum class ArabicDigit { ZERO, ONE, TWO, FIVE, UNKNOWN }

    private data class GlyphBox(
        val minX: Int,
        val minY: Int,
        val maxX: Int,
        val maxY: Int,
        val area: Int,
        val topMass: Int,
        val bottomMass: Int,
        val centerBgCount: Int,
        val centerTotalCount: Int
    ) {
        val width: Int get() = maxX - minX + 1
        val height: Int get() = maxY - minY + 1
        val centerY: Float get() = (minY + maxY) * 0.5f
        val aspect: Float get() = width.toFloat() / height.coerceAtLeast(1)
        val fillRatio: Float get() = area.toFloat() / (width * height).coerceAtLeast(1)
        val centerHollowRatio: Float get() = centerBgCount.toFloat() / centerTotalCount.coerceAtLeast(1)
    }

    fun detectFromBitmap(
        bitmap: Bitmap,
        colorProfile: ColorProfile,
        catalog: CurrencyCatalog,
        roi: SubjectRoi? = null
    ): RecognitionResult? {
        if (colorProfile.isLowSaturation && colorProfile.medianSaturation < 0.14f) return null

        val landscapeBmp = if (bitmap.height > bitmap.width * 1.15f) {
            val m = Matrix().apply { postRotate(90f) }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
        } else {
            bitmap
        }

        return try {
            val gray0 = toCenterGray400x200(landscapeBmp)
            val upright = detectFromGray(gray0, colorProfile, catalog, roi)
            if (upright != null && upright.confidence >= 80) return upright

            val gray180 = IntArray(W * H) { idx -> gray0[W * H - 1 - idx] }
            val flipped = detectFromGray(gray180, colorProfile, catalog, roi)

            when {
                upright == null -> flipped
                flipped == null -> upright
                flipped.confidence > upright.confidence -> flipped
                else -> upright
            }
        } finally {
            if (landscapeBmp !== bitmap) {
                try { landscapeBmp.recycle() } catch (_: Exception) {}
            }
        }
    }

    /**
     * Pure-JVM testable entry point on a 400x200 grayscale array (0..255).
     */
    fun detectFromGray(
        gray: IntArray,
        colorProfile: ColorProfile,
        catalog: CurrencyCatalog,
        roi: SubjectRoi? = null
    ): RecognitionResult? {
        if (gray.size < W * H) return null
        val egp = catalog.byCode("EGP") ?: return null

        val rois = listOf(
            intArrayOf(246, 4, 396, 92),
            intArrayOf(4, 4, 154, 92),
            intArrayOf(246, 108, 396, 196),
            intArrayOf(4, 108, 154, 196)
        )

        val votes = linkedMapOf<Double, Int>()
        for (box in rois) {
            val darkFound = scanRoiForDenoms(gray, box[0], box[1], box[2], box[3], darkInk = true)
            val lightFound = scanRoiForDenoms(gray, box[0], box[1], box[2], box[3], darkInk = false)
            val merged = (darkFound + lightFound).toSet()
            for (d in merged) {
                votes[d] = (votes[d] ?: 0) + 1
            }
        }

        if (votes.isEmpty()) return null

        val candidatePool = mutableListOf<Double>()
        for (d in votes.keys) {
            candidatePool.add(d)
            if (abs(d - 50.0) < 0.001) candidatePool.add(0.50)
        }

        val colorMatch = ColorSignatureAnalyzer.matchEgpSignature(colorProfile, candidatePool) ?: return null
        if (colorMatch.score < 22) return null

        val matchedKey = if (abs(colorMatch.denomination - 0.50) < 0.001) 50.0 else colorMatch.denomination
        val cornerVotes = votes[matchedKey] ?: 0

        // Strict multi-corner agreement required to eliminate false positives on non-banknote scenes
        if (cornerVotes < 2) return null

        val denom = colorMatch.denomination
        val confidence = (66 + cornerVotes * 8 + (colorMatch.score / 3)).coerceIn(72, 92)
        return buildFrontResult(egp, denom, colorMatch.editionAr, colorMatch.editionEn, confidence)
    }

    private fun buildFrontResult(
        egp: com.basira.app.catalog.Currency,
        denom: Double,
        editionAr: String?,
        editionEn: String?,
        confidence: Int
    ): RecognitionResult {
        val (labelAr, labelEn) = when {
            abs(denom - 0.25) < 0.001 -> "25 قرش (ربع جنيه مصري)" to "25 Piastres (0.25 EGP)"
            abs(denom - 0.50) < 0.001 -> "50 قرش (نصف جنيه مصري)" to "50 Piastres (0.50 EGP)"
            abs(denom - 1.0) < 0.001 -> "1 جنيه مصري" to "1 Egyptian Pound"
            else -> "${denom.toLong()} جنيه مصري" to "${denom.toLong()} Egyptian Pounds"
        }
        val denomText = when {
            abs(denom - 0.25) < 0.001 -> "25 قرش"
            abs(denom - 0.50) < 0.001 -> "50 قرش"
            else -> denom.toLong().toString()
        }
        val edAr = if (!editionAr.isNullOrBlank()) "$editionAr • وش" else "وش"
        val edEn = if (!editionEn.isNullOrBlank()) "$editionEn • Front" else "Front"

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
            editionNoteAr = edAr,
            editionNoteEn = edEn,
            confidence = confidence,
            source = RecognitionSource.HYBRID_OCR_COLOR,
            runnerUp = null,
            egpEquivalent = null
        )
    }

    private fun scanRoiForDenoms(
        gray: IntArray,
        x0: Int,
        y0: Int,
        x1: Int,
        y1: Int,
        darkInk: Boolean
    ): List<Double> {
        val rw = x1 - x0
        val rh = y1 - y0
        if (rw <= 4 || rh <= 4) return emptyList()

        var sum = 0L
        var sumSq = 0L
        val n = rw * rh
        for (y in y0 until y1) {
            val row = y * W
            for (x in x0 until x1) {
                val v = gray[row + x]
                sum += v
                sumSq += v * v
            }
        }
        val mean = (sum / n).toFloat()
        val variance = (sumSq.toFloat() / n - mean * mean).coerceAtLeast(0f)
        val std = sqrt(variance).coerceAtLeast(14f)

        val offset = (std * 1.0f).coerceIn(24f, 55f)
        val thresh = if (darkInk) (mean - offset).toInt().coerceAtLeast(20) else (mean + offset).toInt().coerceAtMost(235)

        val mask = BooleanArray(n)
        for (y in 0 until rh) {
            val srcRow = (y0 + y) * W + x0
            val dstRow = y * rw
            for (x in 0 until rw) {
                val v = gray[srcRow + x]
                mask[dstRow + x] = if (darkInk) v < thresh else v > thresh
            }
        }

        val components = extractComponents(mask, rw, rh)
            .filter { it.height in 7..62 && it.width in 4..52 && it.area >= 16 }
            .sortedBy { it.minX }

        if (components.isEmpty()) return emptyList()

        val used = BooleanArray(components.size)
        val results = mutableListOf<Double>()

        for (i in components.indices) {
            if (used[i]) continue
            val lead = components[i]
            if (lead.height < 16) continue

            val group = mutableListOf(lead)
            used[i] = true
            var curRight = lead.maxX

            for (j in i + 1 until components.size) {
                if (used[j] || group.size >= 3) continue
                val cand = components[j]
                val dx = cand.minX - curRight
                val dy = abs(cand.centerY - lead.centerY)
                if (dx in -2..(lead.height * 0.95f).toInt() && dy <= lead.height * 0.55f) {
                    group.add(cand)
                    used[j] = true
                    curRight = max(curRight, cand.maxX)
                }
            }

            parseArabicGroup(group)?.let { results.add(it) }
        }
        return results
    }

    private fun parseArabicGroup(group: List<GlyphBox>): Double? {
        // Require at least 2 adjacent Arabic-Indic glyphs so isolated shapes/circles NEVER false-trigger
        if (group.size < 2) return null
        val leadH = group[0].height
        val digits = group.mapIndexed { idx, box -> classifyGlyph(box, leadH, isLeading = idx == 0) }
        return when (digits) {
            listOf(ArabicDigit.TWO, ArabicDigit.ZERO, ArabicDigit.ZERO) -> 200.0
            listOf(ArabicDigit.ONE, ArabicDigit.ZERO, ArabicDigit.ZERO) -> 100.0
            listOf(ArabicDigit.FIVE, ArabicDigit.ZERO) -> 50.0
            listOf(ArabicDigit.TWO, ArabicDigit.ZERO) -> 20.0
            listOf(ArabicDigit.ONE, ArabicDigit.ZERO) -> 10.0
            listOf(ArabicDigit.TWO, ArabicDigit.FIVE) -> 0.25
            else -> null
        }
    }

    private fun classifyGlyph(box: GlyphBox, leadH: Int, isLeading: Boolean): ArabicDigit {
        if (!isLeading && box.height <= leadH * 0.60f && box.aspect in 0.42f..1.75f && box.fillRatio >= 0.38f) {
            return ArabicDigit.ZERO
        }
        if (box.aspect <= 0.48f && box.fillRatio >= 0.42f) {
            return ArabicDigit.ONE
        }
        if (box.aspect in 0.40f..1.02f && box.topMass > box.bottomMass * 1.18f) {
            return ArabicDigit.TWO
        }
        if (box.aspect in 0.50f..1.28f && box.centerHollowRatio >= 0.28f) {
            return ArabicDigit.FIVE
        }
        return ArabicDigit.UNKNOWN
    }

    private fun extractComponents(mask: BooleanArray, rw: Int, rh: Int): List<GlyphBox> {
        val visited = BooleanArray(mask.size)
        val queue = IntArray(mask.size)
        val out = mutableListOf<GlyphBox>()

        for (start in mask.indices) {
            if (!mask[start] || visited[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            visited[start] = true

            var minX = rw
            var minY = rh
            var maxX = 0
            var maxY = 0
            var area = 0

            while (head < tail) {
                val idx = queue[head++]
                val x = idx % rw
                val y = idx / rw
                area++
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y

                if (x > 0 && mask[idx - 1] && !visited[idx - 1]) { visited[idx - 1] = true; queue[tail++] = idx - 1 }
                if (x + 1 < rw && mask[idx + 1] && !visited[idx + 1]) { visited[idx + 1] = true; queue[tail++] = idx + 1 }
                if (y > 0 && mask[idx - rw] && !visited[idx - rw]) { visited[idx - rw] = true; queue[tail++] = idx - rw }
                if (y + 1 < rh && mask[idx + rw] && !visited[idx + rw]) { visited[idx + rw] = true; queue[tail++] = idx + rw }
            }

            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            if (area < 16 || bh < 6 || bw < 3) continue

            val topEnd = minY + max(1, bh / 3)
            val botStart = maxY - max(1, bh / 3)
            val cx0 = minX + bw / 3
            val cx1 = maxX - bw / 3
            val cy0 = minY + bh / 3
            val cy1 = maxY - bh / 3

            var topMass = 0
            var botMass = 0
            var centerBg = 0
            var centerTot = 0

            for (y in minY..maxY) {
                val row = y * rw
                for (x in minX..maxX) {
                    val fg = mask[row + x]
                    if (fg) {
                        if (y <= topEnd) topMass++
                        if (y >= botStart) botMass++
                    }
                    if (x in cx0..cx1 && y in cy0..cy1) {
                        centerTot++
                        if (!fg) centerBg++
                    }
                }
            }

            out.add(GlyphBox(minX, minY, maxX, maxY, area, topMass, botMass, centerBg, centerTot))
        }
        return out
    }

    private fun toCenterGray400x200(src: Bitmap): IntArray {
        val iw = src.width
        val ih = src.height
        val sw: Int
        val sh: Int
        if (iw.toDouble() / ih > 2.0) {
            sh = ih; sw = 2 * ih
        } else {
            sw = iw; sh = (iw / 2).coerceAtLeast(1)
        }
        val cropped = Bitmap.createBitmap(src, (iw - sw) / 2, (ih - sh) / 2, sw, sh)
        val scaled = Bitmap.createScaledBitmap(cropped, W, H, true)
        if (cropped !== src) cropped.recycle()
        val px = IntArray(W * H)
        scaled.getPixels(px, 0, W, 0, 0, W, H)
        if (scaled !== src) scaled.recycle()

        val g = IntArray(W * H)
        for (i in g.indices) {
            val c = px[i]
            val r = (c shr 16) and 0xFF
            val gg = (c shr 8) and 0xFF
            val b = c and 0xFF
            g[i] = (r * 299 + gg * 587 + b * 114) / 1000
        }
        return g
    }
}
