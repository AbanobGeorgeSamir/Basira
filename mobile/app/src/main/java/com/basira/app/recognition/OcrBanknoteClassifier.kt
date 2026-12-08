package com.basira.app.recognition

import com.basira.app.catalog.Currency
import com.basira.app.catalog.CurrencyCatalog
import com.basira.app.catalog.TextNormalizer
import kotlin.math.abs

/**
 * Pure-Kotlin offline hybrid banknote & coin classifier (v2.6 — Egypt-First Accuracy Overhaul).
 * Root-cause fixes:
 * - NEVER emits a banknote result with null denomination (fixes announcing bare "جنيه مصري" on 5 EGP!).
 * - Protects 1 EGP from stray "1" tokens on 5/10/20/50/100/200 EGP notes using size + Central Bank of Egypt HSV verification.
 * - Heavy Central Bank of Egypt HSV color cross-verification (2x weight) when resolving EGP denominations.
 * - Full Latin diacritic normalization + Arabic/European spelled-out denominations.
 * - Zero EGP -> GBP ("استرليني") misreads across all 168 world currencies.
 */
class OcrBanknoteClassifier(private val catalog: CurrencyCatalog) {

    private data class CurrencyScore(val currency: Currency, val score: Int)
    private data class DenomCandidate(
        val value: Double,
        val score: Int,
        val maxHeightRatio: Float,
        val tokenHits: Int,
        val fromExactPhrase: Boolean = false
    )

    private val piastreIndicatorRegex = Regex(
        "\\b(PIASTRES?|PT\\.?|QUARTER POUND|HALF POUND)\\b|قرش|قروش|ربع جنيه|نصف جنيه|نص جنيه",
        RegexOption.IGNORE_CASE
    )

    private val poundWordRegex = Regex("\\bPOUNDS?\\b", RegexOption.IGNORE_CASE)

    private val egyptCueRegex = Regex(
        "\\b(EGYPT|EGYPTIAN|PIASTRES?|CAIRO)\\b|مصر|المصري|جنيه|قرش|قروش",
        RegexOption.IGNORE_CASE
    )

    private val foreignPoundCueRegex = Regex(
        "\\b(ENGLAND|STERLING|SCOTLAND|BRITAIN|UNITED KINGDOM|SUDAN|SYRIA|LEBANON|LIBAN|GIBRALTAR|FALKLAND|GUERNSEY|JERSEY|ISLE OF MAN|HELENA)\\b|£|السودان|سوريا|لبنان",
        RegexOption.IGNORE_CASE
    )

    // Exact spelled-out denomination phrases (Arabic + English + European) — highest precision (+65 weight)
    private val exactPhraseDenominations: List<Pair<Regex, Double>> = listOf(
        Regex("\\bTWENTY[\\s-]*FIVE\\s+PIASTRES?\\b|25\\s*قرش|ربع\\s+جنيه", RegexOption.IGNORE_CASE) to 0.25,
        Regex("\\bFIFTY\\s+PIASTRES?\\b|50\\s*قرش|نصف\\s+جنيه|نص\\s+جنيه", RegexOption.IGNORE_CASE) to 0.50,
        Regex("\\bTWO\\s+HUNDRED\\b|\\bIKI\\s+YUZ\\b|\\bDEUX\\s+CENTS?\\b|\\bDOSCIENTOS\\b|\\bZWEIHUNDERT\\b|مائتان|مائتا|مئتان|مئتا|ميتين|مائتي", RegexOption.IGNORE_CASE) to 200.0,
        Regex("\\bFIVE\\s+HUNDRED\\b|\\bCINQ\\s+CENTS?\\b|\\bQUINIENTOS\\b|\\bFUNFHUNDERT\\b|خمسمائه|خمسميه|خمس\\s+مائه|خمس\\s+مئه", RegexOption.IGNORE_CASE) to 500.0,
        Regex("\\bONE\\s+HUNDRED\\b|مائه\\s+(جنيه|ريال|درهم|دينار|ليره)|مئه\\s+(جنيه|ريال|درهم|دينار|ليره)|\\bمائه\\b|\\bمئه\\b", RegexOption.IGNORE_CASE) to 100.0,
        Regex("\\bONE\\s+THOUSAND\\b|الف\\s+(جنيه|ريال|درهم|دينار|ليره|ين)", RegexOption.IGNORE_CASE) to 1000.0,
        Regex("\\bFIFTY\\s+(POUNDS?|DOLLARS?|RIYALS?|DIRHAMS?|DINARS?|EUROS?)\\b|\\bCINQUANTE\\b|\\bCINCUENTA\\b|\\bFUNFZIG\\b|خمسون|خمسين", RegexOption.IGNORE_CASE) to 50.0,
        Regex("\\bTWENTY\\s+(POUNDS?|DOLLARS?|RIYALS?|DIRHAMS?|DINARS?|EUROS?)\\b|\\bVINGT\\b|\\bVEINTE\\b|\\bZWANZIG\\b|\\bYIRMI\\b|عشرون|عشرين", RegexOption.IGNORE_CASE) to 20.0,
        Regex("\\bTEN\\s+(POUNDS?|DOLLARS?|RIYALS?|DIRHAMS?|DINARS?|EUROS?)\\b|عشره\\s+(جنيهات|جنيها|جنيه|ريالات|ريال|دراهم|درهم|دنانير|دينار)|عشر\\s+(جنيهات|ريالات|دراهم|دنانير)", RegexOption.IGNORE_CASE) to 10.0,
        Regex("\\bFIVE\\s+(POUNDS?|DOLLARS?|RIYALS?|DIRHAMS?|DINARS?|EUROS?)\\b|خمسه\\s+(جنيهات|جنيها|جنيه|ريالات|ريال|دراهم|درهم|دنانير|دينار)|خمس\\s+(جنيهات|ريالات|دراهم|دنانير)", RegexOption.IGNORE_CASE) to 5.0,
        Regex("\\bTWO\\s+(POUNDS?|DOLLARS?|EUROS?)\\b|جنيهان|جنيهين|2\\s*جنيه", RegexOption.IGNORE_CASE) to 2.0,
        Regex("\\bONE\\s+(POUND|DOLLAR|RIYAL|DINAR|DIRHAM)\\b|جنيه\\s+مصري\\s+واحد|جنيه\\s+واحد|ريال\\s+واحد|دينار\\s+واحد|1\\s*جنيه", RegexOption.IGNORE_CASE) to 1.0
    )

    private val standaloneWordDenoms: List<Pair<Regex, Double>> = listOf(
        Regex("\\b(FIFTY|ELLI)\\b", RegexOption.IGNORE_CASE) to 50.0,
        Regex("\\bTWENTY\\b", RegexOption.IGNORE_CASE) to 20.0,
        Regex("\\b(TEN|ZEHN|DIX|DIEZ)\\b", RegexOption.IGNORE_CASE) to 10.0,
        Regex("\\b(FIVE|BES|CINQ|CINCO|FUNF)\\b", RegexOption.IGNORE_CASE) to 5.0,
        Regex("\\bTWO\\b", RegexOption.IGNORE_CASE) to 2.0,
        Regex("\\b(HUNDRED|YUZ|CENT|CIEN|HUNDERT)\\b", RegexOption.IGNORE_CASE) to 100.0,
        Regex("\\b(THOUSAND|MILLE|MIL|TAUSEND)\\b", RegexOption.IGNORE_CASE) to 1000.0
    )

    private val serialTokenRegex = Regex("^(?:[A-Z]{1,4}\\d{4,}|\\d{2,4}[/-]\\d{4,}|\\d{4,}[A-Z]{1,3}|\\d{7,})$")

    fun classify(rawOcrText: String, colorProfile: ColorProfile? = null): RecognitionResult? {
        val tokens = rawOcrText.split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .map { OcrToken(it, heightRatio = 0.08f) }
        return classifyFrame(OcrFrameOutput(rawOcrText, tokens), colorProfile)
    }

    fun classifyFrame(ocr: OcrFrameOutput, colorProfile: ColorProfile? = null): RecognitionResult? {
        val cleaned = TextNormalizer.normalizeDigits(ocr.fullText).trim()
        if (cleaned.isEmpty()) return null

        val upper = TextNormalizer.normalizeLatinUpper(cleaned)
        val normAr = TextNormalizer.normalizeArabic(cleaned)
        val isPiastreNote = piastreIndicatorRegex.containsMatchIn(upper) || piastreIndicatorRegex.containsMatchIn(normAr)
        val hasEgyptCue = egyptCueRegex.containsMatchIn(upper) || egyptCueRegex.containsMatchIn(normAr)
        val hasForeignPoundCue = foreignPoundCueRegex.containsMatchIn(upper) || foreignPoundCueRegex.containsMatchIn(normAr)

        val candidates = extractWeightedDenominations(upper, normAr, ocr.tokens, isPiastreNote)
        val currencyScores = scoreCurrencies(upper, normAr, hasEgyptCue)

        val topCurrency = currencyScores.firstOrNull()
        val secondCurrency = currencyScores.getOrNull(1)

        // Case 1: Clear currency identified from unambiguous OCR text (any of the 168 world currencies)
        if (topCurrency != null && topCurrency.score >= 28) {
            val cur = topCurrency.currency
            val bestDenom = pickBestDenomination(cur, candidates, colorProfile, isPiastreNote)
            // NEVER announce a banknote without a verified denomination (prevents bare "جنيه مصري" sounding like 1 EGP!)
            if (bestDenom == null) return null

            val colorBonus = ColorSignatureAnalyzer.colorBonus(cur.code, bestDenom.value, colorProfile)
            val (edAr, edEn) = if (cur.code == "EGP") {
                if (abs(bestDenom.value - 2.0) < 0.001) "معدنية" to "Metal Coin"
                else ColorSignatureAnalyzer.editionHintForEgp(bestDenom.value, colorProfile)
            } else null to null

            val denomBoost = when {
                bestDenom.score >= 55 -> 24
                bestDenom.maxHeightRatio >= 0.08f -> 18
                else -> 12
            }
            val baseConf = (48 + topCurrency.score / 2 + denomBoost + colorBonus / 2).coerceIn(58, 98)
            val source = if (colorBonus > 0) RecognitionSource.HYBRID_OCR_COLOR else RecognitionSource.OCR_TEXT
            val runnerUp = if (secondCurrency != null && secondCurrency.score >= topCurrency.score * 0.78 && secondCurrency.score >= 30) {
                secondCurrency.currency.nameAr
            } else null

            return buildResult(
                currency = cur,
                denom = bestDenom.value,
                editionAr = edAr,
                editionEn = edEn,
                confidence = baseConf,
                source = source,
                runnerUp = runnerUp
            )
        }

        // Case 2: Smart Egyptian Pound Disambiguation (bare "POUND"/"POUNDS" without foreign cues -> EGP, NEVER GBP!)
        val egp = catalog.byCode("EGP")
        if (egp != null && poundWordRegex.containsMatchIn(upper) && !hasForeignPoundCue) {
            val bestDenom = pickBestDenomination(egp, candidates, colorProfile, isPiastreNote)
            if (bestDenom != null && isValidEgpDenomination(bestDenom.value)) {
                val colorBonus = ColorSignatureAnalyzer.colorBonus("EGP", bestDenom.value, colorProfile)
                val (edAr, edEn) = if (abs(bestDenom.value - 2.0) < 0.001) {
                    "معدنية" to "Metal Coin"
                } else {
                    ColorSignatureAnalyzer.editionHintForEgp(bestDenom.value, colorProfile)
                }
                val conf = (68 + colorBonus / 2 + (if (bestDenom.score >= 55) 10 else 0)).coerceIn(66, 94)
                return buildResult(
                    currency = egp,
                    denom = bestDenom.value,
                    editionAr = edAr,
                    editionEn = edEn,
                    confidence = conf,
                    source = if (colorBonus > 0) RecognitionSource.HYBRID_OCR_COLOR else RecognitionSource.OCR_TEXT,
                    runnerUp = null
                )
            }
        }

        // Case 3 (Strict Anti-False-Positive): Only infer EGP from numerals + HSV color when:
        // - Explicit Egypt cue is present, OR
        // - At least 2 distinct large occurrences of a multi-digit EGP denom (10, 20, 50, 100, 200) + strong HSV match (>=24).
        if (egp != null && colorProfile != null) {
            val egpCandidates = candidates.filter { cand ->
                isValidEgpDenomination(cand.value) && (hasEgyptCue || cand.value >= 10.0)
            }
            if (egpCandidates.isNotEmpty()) {
                val colorMatch = ColorSignatureAnalyzer.matchEgpSignature(
                    colorProfile,
                    egpCandidates.map { it.value }
                )
                val matchedCandidate = egpCandidates.firstOrNull { cand ->
                    colorMatch != null && abs(cand.value - colorMatch.denomination) < 0.001
                }
                if (colorMatch != null && matchedCandidate != null) {
                    val strongEvidence = if (hasEgyptCue) {
                        colorMatch.score >= 18 && (matchedCandidate.maxHeightRatio >= 0.065f || matchedCandidate.score >= 35)
                    } else {
                        colorMatch.score >= 24 && matchedCandidate.tokenHits >= 2 && matchedCandidate.maxHeightRatio >= 0.075f
                    }
                    if (strongEvidence) {
                        val conf = (62 + colorMatch.score + (if (matchedCandidate.maxHeightRatio >= 0.10f) 6 else 0)).coerceIn(66, 92)
                        return buildResult(
                            currency = egp,
                            denom = colorMatch.denomination,
                            editionAr = colorMatch.editionAr,
                            editionEn = colorMatch.editionEn,
                            confidence = conf,
                            source = RecognitionSource.HYBRID_OCR_COLOR,
                            runnerUp = null
                        )
                    }
                }
            }
        }

        // Case 4: Moderate currency mention + valid denomination
        if (topCurrency != null && topCurrency.score >= 18) {
            val cur = topCurrency.currency
            val bestDenom = pickBestDenomination(cur, candidates, colorProfile, isPiastreNote)
            if (bestDenom != null) {
                return buildResult(
                    currency = cur,
                    denom = bestDenom.value,
                    editionAr = null,
                    editionEn = null,
                    confidence = (54 + topCurrency.score).coerceIn(54, 80),
                    source = RecognitionSource.OCR_TEXT,
                    runnerUp = null
                )
            }
        }

        return null
    }

    internal fun repairBanknoteNumberToken(rawToken: String): Int? {
        val clean = TextNormalizer.normalizeLatinUpper(rawToken)
            .trim { !it.isLetterOrDigit() && it != '/' && it != '-' }
        if (clean.isEmpty() || clean.length > 7) return null
        if (serialTokenRegex.matches(clean)) return null
        if (clean.contains('/') || clean.contains('-')) return null

        clean.toIntOrNull()?.let { num ->
            return if (num in 1900..2035) null else num
        }

        if (clean.length !in 2..5) return null
        val digitCount = clean.count { it in '0'..'9' }
        if (digitCount == 0 && clean !in setOf("IOO", "LOO", "ZOO", "SO")) return null

        val repaired = buildString(clean.length) {
            for (ch in clean) {
                when (ch) {
                    in '0'..'9' -> append(ch)
                    'O', 'D', 'Q' -> append('0')
                    'I', 'L', '|' -> append('1')
                    'Z' -> append('2')
                    'S' -> append('5')
                    else -> return null
                }
            }
        }
        val num = repaired.toIntOrNull() ?: return null
        if (num in 1900..2035) return null
        return if (num in VALID_INTEGER_DENOMS) num else null
    }

    private fun extractWeightedDenominations(
        upper: String,
        normAr: String,
        tokens: List<OcrToken>,
        isPiastreNote: Boolean
    ): List<DenomCandidate> {
        val scoreMap = linkedMapOf<Double, Int>()
        val heightMap = linkedMapOf<Double, Float>()
        val hitsMap = linkedMapOf<Double, Int>()
        val phraseSet = mutableSetOf<Double>()

        fun addScore(value: Double, pts: Int, heightRatio: Float, isTokenHit: Boolean = false, isExactPhrase: Boolean = false) {
            scoreMap[value] = (scoreMap[value] ?: 0) + pts
            val prevH = heightMap[value] ?: 0f
            if (heightRatio > prevH) heightMap[value] = heightRatio
            if (isTokenHit) hitsMap[value] = (hitsMap[value] ?: 0) + 1
            if (isExactPhrase) phraseSet.add(value)
        }

        for ((regex, value) in exactPhraseDenominations) {
            if (regex.containsMatchIn(upper) || regex.containsMatchIn(normAr)) {
                addScore(value, 65, 0.12f, isTokenHit = true, isExactPhrase = true)
            }
        }

        for ((regex, value) in standaloneWordDenoms) {
            if (regex.containsMatchIn(upper)) {
                val mapped = if (isPiastreNote && value == 50.0) 0.50 else value
                addScore(mapped, 35, 0.09f)
            }
        }

        for (tok in tokens) {
            val num = repairBanknoteNumberToken(tok.text) ?: continue
            if (num !in VALID_INTEGER_DENOMS) continue

            val value: Double = when {
                isPiastreNote && num == 25 -> 0.25
                isPiastreNote && num == 50 -> 0.50
                else -> num.toDouble()
            }

            val sizePoints = when {
                tok.heightRatio >= 0.12f -> 42
                tok.heightRatio >= 0.08f -> 28
                tok.heightRatio >= 0.05f -> 16
                else -> 6
            }
            addScore(value, sizePoints, tok.heightRatio, isTokenHit = true)
        }

        if (isPiastreNote) {
            if (scoreMap.containsKey(0.50)) scoreMap.remove(50.0)
            if (scoreMap.containsKey(0.25)) scoreMap.remove(25.0)
        }

        return scoreMap.entries
            .map {
                DenomCandidate(
                    value = it.key,
                    score = it.value,
                    maxHeightRatio = heightMap[it.key] ?: 0.05f,
                    tokenHits = hitsMap[it.key] ?: 0,
                    fromExactPhrase = it.key in phraseSet
                )
            }
            .sortedWith(compareByDescending<DenomCandidate> { it.score }.thenByDescending { it.maxHeightRatio })
    }

    private fun scoreCurrencies(upper: String, normAr: String, hasEgyptCue: Boolean): List<CurrencyScore> {
        if (upper.isBlank() && normAr.isBlank()) return emptyList()
        val scores = mutableListOf<CurrencyScore>()

        for (c in catalog.all()) {
            var score = 0

            for (kw in c.bankKeywords) {
                val kwUp = TextNormalizer.normalizeLatinUpper(kw)
                val kwAr = TextNormalizer.normalizeArabic(kw)
                val matched = if (kwUp.any { it in 'A'..'Z' }) {
                    if (kwUp.length <= 5) Regex("\\b${Regex.escape(kwUp)}\\b").containsMatchIn(upper)
                    else upper.contains(kwUp)
                } else {
                    normAr.contains(kwAr)
                }
                if (matched) {
                    score += when {
                        kw.length >= 14 -> 65
                        kw.length >= 8 -> 46
                        kw.length >= 5 -> 32
                        else -> 28
                    }
                }
            }

            if (Regex("\\b${Regex.escape(c.code)}\\b").containsMatchIn(upper)) {
                score += 44
            }

            if (c.symbol.length >= 2) {
                val symUp = TextNormalizer.normalizeLatinUpper(c.symbol)
                val isLatinLettersOnly = symUp.all { it in 'A'..'Z' }
                val matched = if (isLatinLettersOnly) {
                    Regex("\\b${Regex.escape(symUp)}\\b").containsMatchIn(upper)
                } else {
                    upper.contains(symUp) || normAr.contains(TextNormalizer.normalizeArabic(c.symbol))
                }
                if (matched) score += 34
            } else if (c.symbol in UNIQUE_SINGLE_SYMBOLS && upper.contains(c.symbol)) {
                if (c.symbol == "£") {
                    if (c.code == "GBP" && !hasEgyptCue) score += 36
                } else {
                    score += 36
                }
            }

            val normCountryEn = TextNormalizer.normalizeLatinUpper(c.countryEn)
            if (normCountryEn.length >= 4 && upper.contains(normCountryEn)) {
                score += 28
            }
            val normNameEn = TextNormalizer.normalizeLatinUpper(c.nameEn)
            if (normNameEn.length >= 5 && upper.contains(normNameEn)) {
                score += 32
            }
            val normCountryAr = TextNormalizer.normalizeArabic(c.countryAr)
            if (normCountryAr.length >= 3 && normAr.contains(normCountryAr)) {
                score += 30
            }
            val normNameAr = TextNormalizer.normalizeArabic(c.nameAr)
            if (normNameAr.length >= 4 && normAr.contains(normNameAr)) {
                score += 35
            }

            if (score > 0) {
                scores.add(CurrencyScore(c, score))
            }
        }

        return scores.sortedByDescending { it.score }
    }

    private fun pickBestDenomination(
        currency: Currency,
        candidates: List<DenomCandidate>,
        colorProfile: ColorProfile?,
        isPiastreNote: Boolean
    ): DenomCandidate? {
        if (candidates.isEmpty()) return null
        val valid = candidates.filter { cand ->
            if (currency.code == "EGP") isValidEgpDenomination(cand.value)
            else cand.value % 1.0 == 0.0 && cand.value.toInt() in currency.denominations
        }
        val pool = if (valid.isNotEmpty()) valid else candidates

        if (currency.code == "EGP" && isPiastreNote) {
            pool.firstOrNull { abs(it.value - 0.50) < 0.001 || abs(it.value - 0.25) < 0.001 }?.let { return it }
        }

        // For EGP: weight Central Bank of Egypt HSV color strongly (x2) and reject stray "1" on colored 5/10/20/50/100/200 notes!
        val filteredPool = if (currency.code == "EGP") {
            pool.filter { cand ->
                if (abs(cand.value - 1.0) < 0.001 && !cand.fromExactPhrase) {
                    // A stray "1" from serial/date/ornament must NOT classify a cyan 5 EGP / green 20 EGP / pink 100 EGP as 1 EGP!
                    val oneColor = ColorSignatureAnalyzer.colorBonus("EGP", 1.0, colorProfile)
                    val otherMajorColor = if (colorProfile != null) {
                        ColorSignatureAnalyzer.matchEgpSignature(colorProfile, listOf(5.0, 10.0, 20.0, 50.0, 100.0, 200.0))?.score ?: 0
                    } else 0
                    cand.maxHeightRatio >= 0.075f && (colorProfile == null || oneColor >= otherMajorColor)
                } else {
                    true
                }
            }
        } else {
            pool
        }

        if (filteredPool.isEmpty()) return null

        val colorWeight = if (currency.code == "EGP") 2 else 1
        return filteredPool.maxByOrNull { cand ->
            val colorBonus = ColorSignatureAnalyzer.colorBonus(currency.code, cand.value, colorProfile)
            cand.score + colorBonus * colorWeight
        }
    }

    private fun isValidEgpDenomination(v: Double): Boolean {
        return EGP_ALL_DENOMS.any { abs(it - v) < 0.001 }
    }

    private fun buildResult(
        currency: Currency,
        denom: Double?,
        editionAr: String?,
        editionEn: String?,
        confidence: Int,
        source: RecognitionSource,
        runnerUp: String?
    ): RecognitionResult {
        val denomText = when {
            denom == null -> ""
            currency.code == "EGP" && abs(denom - 0.25) < 0.001 -> "25 قرش"
            currency.code == "EGP" && abs(denom - 0.50) < 0.001 -> "50 قرش"
            denom % 1.0 == 0.0 -> denom.toLong().toString()
            else -> denom.toString()
        }
        val (labelAr, labelEn) = formatDisplayLabels(currency, denom)
        val egpEq = if (denom != null && currency.code != "EGP") {
            catalog.egpEquivalent(denom, currency.code)
        } else null

        return RecognitionResult(
            currencyCode = currency.code,
            currencyNameAr = currency.nameAr,
            currencyNameEn = currency.nameEn,
            countryAr = currency.countryAr,
            countryEn = currency.countryEn,
            denomination = denom,
            denominationText = denomText,
            displayLabelAr = labelAr,
            displayLabelEn = labelEn,
            editionNoteAr = editionAr,
            editionNoteEn = editionEn,
            confidence = confidence,
            source = source,
            runnerUp = runnerUp,
            egpEquivalent = egpEq
        )
    }

    private fun formatDisplayLabels(currency: Currency, denom: Double?): Pair<String?, String?> {
        if (denom == null) return null to null
        if (currency.code == "EGP") {
            return when {
                abs(denom - 0.25) < 0.001 -> "25 قرش (ربع جنيه مصري)" to "25 Piastres (0.25 EGP)"
                abs(denom - 0.50) < 0.001 -> "50 قرش (نصف جنيه مصري)" to "50 Piastres (0.50 EGP)"
                abs(denom - 1.0) < 0.001 -> "1 جنيه مصري" to "1 Egyptian Pound"
                abs(denom - 2.0) < 0.001 -> "2 جنيه مصري" to "2 Egyptian Pounds"
                else -> "${denom.toLong()} جنيه مصري" to "${denom.toLong()} Egyptian Pounds"
            }
        }
        val numStr = if (denom % 1.0 == 0.0) denom.toLong().toString() else denom.toString()
        return "$numStr ${currency.nameAr}" to "$numStr ${currency.nameEn}"
    }

    companion object {
        val EGP_ALL_DENOMS = listOf(0.25, 0.50, 1.0, 2.0, 5.0, 10.0, 20.0, 50.0, 100.0, 200.0)
        private val UNIQUE_SINGLE_SYMBOLS = setOf("€", "£", "₹", "₺", "₽", "₩", "₪", "฿", "₫", "₴", "₦", "₵", "₲", "₡", "₸", "₾", "֏", "₼", "₮", "﷼", "৳", "₭", "៛")
        private val VALID_INTEGER_DENOMS = setOf(
            1, 2, 3, 5, 10, 20, 25, 40, 50, 75, 100, 200, 250, 500,
            1000, 2000, 5000, 10000, 20000, 25000, 50000, 100000, 200000, 500000, 1000000
        )
    }
}
