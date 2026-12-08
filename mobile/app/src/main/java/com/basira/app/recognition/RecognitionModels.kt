package com.basira.app.recognition

import com.basira.app.catalog.CurrencyCatalog

enum class RecognitionSource(val labelAr: String, val labelEn: String) {
    ORB_TAUGHT("خزنتي", "My Vault"),
    HYBRID_OCR_COLOR("ذكي (نص + لون)", "Hybrid (OCR + Color)"),
    OCR_TEXT("قراءة نص", "On-Device OCR"),
    COLOR_SIGNATURE("بصمة لونية", "Color Signature")
}

/**
 * Structured OCR token preserving text and relative bounding-box height so large
 * corner denomination numerals outrank tiny serial numbers or legal microprint.
 */
data class OcrToken(
    val text: String,
    val heightRatio: Float = 0.05f
)

data class OcrFrameOutput(
    val fullText: String,
    val tokens: List<OcrToken> = emptyList()
)

data class ColorProfile(
    val dominantHue: Float,      // 0..360
    val secondaryHue: Float,     // 0..360
    val medianSaturation: Float, // 0..1
    val medianValue: Float,      // 0..1
    val isLowSaturation: Boolean
)

data class RecognitionResult(
    val currencyCode: String,
    val currencyNameAr: String,
    val currencyNameEn: String,
    val countryAr: String,
    val countryEn: String,
    val denomination: Double?,
    val denominationText: String,
    val displayLabelAr: String? = null,
    val displayLabelEn: String? = null,
    val editionNoteAr: String? = null,
    val editionNoteEn: String? = null,
    val confidence: Int,
    val source: RecognitionSource,
    val runnerUp: String? = null,
    val egpEquivalent: Double? = null
)

/**
 * Result of analyzing a single live camera frame.
 */
sealed class LiveScanOutcome {
    data class Confirmed(val result: RecognitionResult) : LiveScanOutcome()
    data class Locking(val candidate: RecognitionResult) : LiveScanOutcome()
    data object FlipHint : LiveScanOutcome()
    data object Idle : LiveScanOutcome()
}

/**
 * Temporal consensus stabilizer for hands-free live auto-detection.
 * Prevents single-frame OCR misreads by requiring 2 consistent readings within
 * a short window (or 1 ultra-high-confidence reading >= 88%) before announcing.
 */
class AutoScanStabilizer(
    private val windowMs: Long = 2600L,
    private val sameNoteCooldownMs: Long = 3500L,
    private val instantLockConfidence: Int = 88
) {
    private var pendingKey: String? = null
    private var pendingCount: Int = 0
    private var pendingSinceMs: Long = 0L

    private var lastConfirmedKey: String? = null
    private var lastConfirmedMs: Long = 0L

    fun onFrameResult(result: RecognitionResult?, hasBanknoteLikeColor: Boolean, nowMs: Long): LiveScanOutcome {
        if (result == null || result.denomination == null || result.confidence < 56) {
            if (nowMs - pendingSinceMs > windowMs) {
                pendingKey = null
                pendingCount = 0
            }
            return if (hasBanknoteLikeColor) LiveScanOutcome.FlipHint else LiveScanOutcome.Idle
        }

        val key = "${result.currencyCode}|${result.denominationText}"

        // If same bill was just announced, hold quiet during cooldown
        if (key == lastConfirmedKey && nowMs - lastConfirmedMs < sameNoteCooldownMs) {
            return LiveScanOutcome.Idle
        }

        // Instant lock if ultra-high confidence (bank name + large denomination + color agreement)
        if (result.confidence >= instantLockConfidence) {
            lastConfirmedKey = key
            lastConfirmedMs = nowMs
            pendingKey = null
            pendingCount = 0
            return LiveScanOutcome.Confirmed(result)
        }

        // Otherwise require 2 consistent frames within windowMs
        if (key == pendingKey && nowMs - pendingSinceMs <= windowMs) {
            pendingCount++
            if (pendingCount >= 2) {
                lastConfirmedKey = key
                lastConfirmedMs = nowMs
                pendingKey = null
                pendingCount = 0
                return LiveScanOutcome.Confirmed(result)
            }
            return LiveScanOutcome.Locking(result)
        } else {
            pendingKey = key
            pendingCount = 1
            pendingSinceMs = nowMs
            return LiveScanOutcome.Locking(result)
        }
    }

    fun reset() {
        pendingKey = null
        pendingCount = 0
        pendingSinceMs = 0L
        lastConfirmedKey = null
        lastConfirmedMs = 0L
    }
}

sealed class TeachResult {
    data class Success(val label: String, val sampleCount: Int, val savedToDisk: Boolean) : TeachResult()
    data object LowDetail : TeachResult()
    data class InvalidInput(val reasonAr: String, val reasonEn: String) : TeachResult()
}

data class CashCounterEntry(
    val currencyCode: String,
    val currencyNameAr: String,
    val currencyNameEn: String,
    val denomination: Double,
    val egpValue: Double?
)

/**
 * Running cash counter ("عدّاد النقود") that sums multiple scanned bills across
 * Egyptian (including 0.25 & 0.50 EGP piastres) and foreign currencies.
 */
class CashCounter(private val catalog: CurrencyCatalog) {
    private val entries = mutableListOf<CashCounterEntry>()

    fun add(result: RecognitionResult): CashCounterEntry? {
        val denom = result.denomination ?: return null
        if (denom <= 0.0) return null
        val egpVal = catalog.egpEquivalent(denom, result.currencyCode)
        val entry = CashCounterEntry(
            currencyCode = result.currencyCode,
            currencyNameAr = result.currencyNameAr,
            currencyNameEn = result.currencyNameEn,
            denomination = denom,
            egpValue = egpVal
        )
        entries.add(entry)
        return entry
    }

    fun undoLast(): CashCounterEntry? {
        if (entries.isEmpty()) return null
        return entries.removeAt(entries.lastIndex)
    }

    fun clear() {
        entries.clear()
    }

    fun count(): Int = entries.size

    fun items(): List<CashCounterEntry> = entries.toList()

    fun totalsByCurrency(): Map<String, Double> {
        val map = linkedMapOf<String, Double>()
        for (e in entries) {
            map[e.currencyCode] = (map[e.currencyCode] ?: 0.0) + e.denomination
        }
        return map
    }

    fun totalEgpEquivalent(): Double {
        return entries.sumOf { it.egpValue ?: 0.0 }
    }

    fun isSingleCurrency(): Boolean = totalsByCurrency().size == 1
}
