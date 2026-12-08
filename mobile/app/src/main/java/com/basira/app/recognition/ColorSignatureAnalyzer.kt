package com.basira.app.recognition

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class BanknoteColorMatch(
    val currencyCode: String,
    val denomination: Double,
    val editionAr: String?,
    val editionEn: String?,
    val score: Int
)

/**
 * Pure-Kotlin HSV banknote color signature analyzer.
 * Covers ALL circulating Egyptian banknotes:
 * 25 Piastres (0.25), 50 Piastres (0.50), 1, 5, 10 (paper & polymer),
 * 20 (paper & polymer), 50, 100, and 200 EGP — plus Euro & Saudi Riyal color cues.
 */
object ColorSignatureAnalyzer {

    data class HueSignature(
        val currencyCode: String,
        val denomination: Double,
        val hueMin: Float,
        val hueMax: Float, // if hueMin > hueMax, wraps around 360
        val satMin: Float,
        val satMax: Float,
        val valMin: Float,
        val valMax: Float,
        val editionAr: String? = null,
        val editionEn: String? = null
    )

    private val EGP_SIGNATURES = listOf(
        // 200 EGP: olive-gold / ochre-brown
        HueSignature("EGP", 200.0, 32f, 56f, 0.18f, 0.72f, 0.28f, 0.88f, "ورقية", "Paper"),
        // 100 EGP: dusty rose / mauve-pink-purple
        HueSignature("EGP", 100.0, 315f, 12f, 0.14f, 0.65f, 0.28f, 0.88f, "ورقية", "Paper"),
        // 50 EGP: warm terracotta / reddish-brown / peach
        HueSignature("EGP", 50.0, 8f, 28f, 0.20f, 0.75f, 0.28f, 0.88f, "ورقية", "Paper"),
        // 20 EGP Polymer: mint-teal / emerald green
        HueSignature("EGP", 20.0, 145f, 185f, 0.18f, 0.78f, 0.28f, 0.90f, "بوليمر", "Polymer"),
        // 20 EGP Paper: sage / olive green
        HueSignature("EGP", 20.0, 85f, 144f, 0.15f, 0.68f, 0.28f, 0.88f, "ورقية", "Paper"),
        // 10 EGP Polymer: warm amber / burnt orange
        HueSignature("EGP", 10.0, 18f, 36f, 0.25f, 0.85f, 0.32f, 0.92f, "بوليمر", "Polymer"),
        // 10 EGP Paper: muted pink / crimson-rose
        HueSignature("EGP", 10.0, 340f, 16f, 0.18f, 0.72f, 0.28f, 0.85f, "ورقية", "Paper"),
        // 5 EGP: cyan-teal / blue-green
        HueSignature("EGP", 5.0, 175f, 215f, 0.18f, 0.78f, 0.26f, 0.88f, "ورقية", "Paper"),
        // 1 EGP: warm tan / light beige-yellow
        HueSignature("EGP", 1.0, 36f, 58f, 0.12f, 0.45f, 0.42f, 0.92f, "ورقية", "Paper"),
        // 50 Piastres (0.50 EGP): warm olive-brown / golden tan
        HueSignature("EGP", 0.50, 24f, 48f, 0.16f, 0.62f, 0.30f, 0.86f, "ورقية", "Paper"),
        // 25 Piastres (0.25 EGP): slate blue-green / muted teal-grey
        HueSignature("EGP", 0.25, 170f, 225f, 0.10f, 0.48f, 0.32f, 0.86f, "ورقية", "Paper")
    )

    private val FOREIGN_SIGNATURES = listOf(
        // Euro standard series colors
        HueSignature("EUR", 5.0, 0f, 360f, 0.0f, 0.18f, 0.35f, 0.85f),
        HueSignature("EUR", 10.0, 345f, 18f, 0.22f, 0.85f, 0.35f, 0.90f),
        HueSignature("EUR", 20.0, 195f, 240f, 0.22f, 0.85f, 0.35f, 0.90f),
        HueSignature("EUR", 50.0, 18f, 42f, 0.25f, 0.88f, 0.35f, 0.92f),
        HueSignature("EUR", 100.0, 95f, 155f, 0.22f, 0.82f, 0.32f, 0.88f),
        HueSignature("EUR", 200.0, 42f, 68f, 0.28f, 0.90f, 0.40f, 0.95f),
        HueSignature("EUR", 500.0, 270f, 325f, 0.20f, 0.80f, 0.30f, 0.88f),
        // Saudi Riyal series colors
        HueSignature("SAR", 5.0, 265f, 315f, 0.18f, 0.75f, 0.30f, 0.88f),
        HueSignature("SAR", 10.0, 15f, 40f, 0.18f, 0.70f, 0.28f, 0.85f),
        HueSignature("SAR", 50.0, 100f, 165f, 0.20f, 0.78f, 0.30f, 0.88f),
        HueSignature("SAR", 100.0, 345f, 18f, 0.22f, 0.82f, 0.32f, 0.90f),
        HueSignature("SAR", 500.0, 195f, 240f, 0.20f, 0.80f, 0.30f, 0.88f)
    )

    fun analyzeBitmap(bitmap: Bitmap): ColorProfile {
        val w = bitmap.width
        val h = bitmap.height
        val x0 = (w * 0.20f).toInt().coerceAtLeast(0)
        val y0 = (h * 0.20f).toInt().coerceAtLeast(0)
        val cw = (w * 0.60f).toInt().coerceAtLeast(1).coerceAtMost(w - x0)
        val ch = (h * 0.60f).toInt().coerceAtLeast(1).coerceAtMost(h - y0)

        val stepX = max(1, cw / 48)
        val stepY = max(1, ch / 24)
        val sampled = IntArray(((cw + stepX - 1) / stepX) * ((ch + stepY - 1) / stepY))
        var idx = 0
        var y = y0
        while (y < y0 + ch && idx < sampled.size) {
            var x = x0
            while (x < x0 + cw && idx < sampled.size) {
                sampled[idx++] = bitmap.getPixel(x, y)
                x += stepX
            }
            y += stepY
        }
        return analyzePixels(sampled, idx)
    }

    fun analyzePixels(argbPixels: IntArray, count: Int = argbPixels.size): ColorProfile {
        val bins = IntArray(36)
        val sats = FloatArray(count)
        val vals = FloatArray(count)
        var satCount = 0
        val hsv = FloatArray(3)

        for (i in 0 until count) {
            val c = argbPixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            rgbToHsv(r, g, b, hsv)
            sats[i] = hsv[1]
            vals[i] = hsv[2]
            if (hsv[1] >= 0.12f && hsv[2] in 0.15f..0.95f) {
                val bin = ((hsv[0] / 10f).toInt()).coerceIn(0, 35)
                bins[bin]++
                satCount++
            }
        }

        sats.sort()
        vals.sort()
        val medSat = if (count > 0) sats[count / 2] else 0f
        val medVal = if (count > 0) vals[count / 2] else 0f

        var bestBin = 0
        var secondBin = 0
        for (i in bins.indices) {
            if (bins[i] > bins[bestBin]) {
                secondBin = bestBin
                bestBin = i
            } else if (i != bestBin && bins[i] > bins[secondBin]) {
                secondBin = i
            }
        }

        val dominantHue = bestBin * 10f + 5f
        val secondaryHue = secondBin * 10f + 5f
        val isLowSat = medSat < 0.14f || satCount < (count * 0.15f)
        return ColorProfile(
            dominantHue = dominantHue,
            secondaryHue = secondaryHue,
            medianSaturation = medSat,
            medianValue = medVal,
            isLowSaturation = isLowSat
        )
    }

    /**
     * Heuristic indicating whether the center frame has banknote-like colored paper
     * saturation/brightness (useful to prompt user to flip an Arabic-front bill).
     */
    fun looksLikeBanknoteColor(profile: ColorProfile): Boolean {
        return !profile.isLowSaturation &&
            profile.medianSaturation in 0.16f..0.78f &&
            profile.medianValue in 0.28f..0.90f
    }

    fun rgbToHsv(r: Int, g: Int, b: Int, out: FloatArray) {
        val rf = r / 255f
        val gf = g / 255f
        val bf = b / 255f
        val maxC = max(rf, max(gf, bf))
        val minC = min(rf, min(gf, bf))
        val delta = maxC - minC

        val h = when {
            delta == 0f -> 0f
            maxC == rf -> 60f * (((gf - bf) / delta) % 6f)
            maxC == gf -> 60f * (((bf - rf) / delta) + 2f)
            else -> 60f * (((rf - gf) / delta) + 4f)
        }
        out[0] = if (h < 0f) h + 360f else h
        out[1] = if (maxC == 0f) 0f else delta / maxC
        out[2] = maxC
    }

    fun hueInRange(hue: Float, minH: Float, maxH: Float): Boolean {
        return if (minH <= maxH) hue in minH..maxH else (hue >= minH || hue <= maxH)
    }

    private fun scoreSignature(sig: HueSignature, profile: ColorProfile): Int {
        if (profile.medianValue !in sig.valMin..sig.valMax) return 0
        if (profile.medianSaturation !in (sig.satMin - 0.08f)..(sig.satMax + 0.10f)) return 0
        var score = 0
        if (hueInRange(profile.dominantHue, sig.hueMin, sig.hueMax)) {
            score += 22
            val span = if (sig.hueMin <= sig.hueMax) sig.hueMax - sig.hueMin else (360f - sig.hueMin) + sig.hueMax
            val halfSpan = (span * 0.5f).coerceAtLeast(1f)
            val center = (sig.hueMin + halfSpan) % 360f
            val rawDist = abs(profile.dominantHue - center)
            val circDist = min(rawDist, 360f - rawDist)
            val closeness = (1f - (circDist / halfSpan)).coerceIn(0f, 1f)
            score += (closeness * 4f).toInt()
        } else if (hueInRange(profile.secondaryHue, sig.hueMin, sig.hueMax)) {
            score += 12
        } else {
            return 0
        }
        if (profile.medianSaturation in sig.satMin..sig.satMax) score += 6
        return score
    }

    fun matchEgpSignature(profile: ColorProfile, candidateDenoms: List<Double> = emptyList()): BanknoteColorMatch? {
        if (profile.isLowSaturation) return null
        val pool = if (candidateDenoms.isEmpty()) {
            EGP_SIGNATURES
        } else {
            EGP_SIGNATURES.filter { sig -> candidateDenoms.any { abs(it - sig.denomination) < 0.001 } }
        }
        var best: BanknoteColorMatch? = null
        for (sig in pool) {
            val sc = scoreSignature(sig, profile)
            if (sc > (best?.score ?: 0)) {
                best = BanknoteColorMatch(
                    currencyCode = "EGP",
                    denomination = sig.denomination,
                    editionAr = sig.editionAr,
                    editionEn = sig.editionEn,
                    score = sc
                )
            }
        }
        return best
    }

    fun colorBonus(currencyCode: String, denomination: Double, profile: ColorProfile?): Int {
        if (profile == null) return 0
        val upper = currencyCode.uppercase()
        val sigs = if (upper == "EGP") EGP_SIGNATURES else FOREIGN_SIGNATURES
        var best = 0
        for (sig in sigs) {
            if (sig.currencyCode == upper && abs(sig.denomination - denomination) < 0.001) {
                val sc = scoreSignature(sig, profile)
                if (sc > best) best = sc
            }
        }
        return best
    }

    fun editionHintForEgp(denomination: Double, profile: ColorProfile?): Pair<String?, String?> {
        if (profile == null) return null to null
        val match = matchEgpSignature(profile, listOf(denomination)) ?: return null to null
        return match.editionAr to match.editionEn
    }
}
