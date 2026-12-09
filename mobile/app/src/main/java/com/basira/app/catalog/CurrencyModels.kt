package com.basira.app.catalog

import java.text.Normalizer

enum class CurrencyRegion(val labelAr: String, val labelEn: String) {
    ALL("الكل", "All"),
    ARAB_WORLD("مصر والعرب", "Egypt & Arab"),
    EUROPE("أوروبا", "Europe"),
    AMERICAS("الأمريكتان", "Americas"),
    ASIA_PACIFIC("آسيا والمحيط", "Asia & Pacific"),
    AFRICA("أفريقيا", "Africa")
}

data class Currency(
    val id: String,
    val code: String,
    val countryAr: String,
    val countryEn: String,
    val nameAr: String,
    val nameEn: String,
    val symbol: String,
    val region: CurrencyRegion,
    val defaultUsdRate: Double?,
    val color1: String,
    val color2: String,
    val firstIssue: String,
    val rarityAr: String,
    val rarityEn: String,
    val denominations: List<Double> = listOf(1.0, 5.0, 10.0, 20.0, 50.0, 100.0),
    val bankKeywords: List<String> = emptyList()
)

data class ConversionResult(
    val amount: Double,
    val from: Currency,
    val to: Currency,
    val converted: Double,
    val usedCustomRate: Boolean
)

object TextNormalizer {
    private val ALEF_REGEX = Regex("[أإآٱ]")
    private val DIACRITICS_REGEX = Regex("[\\u064B-\\u065F\\u0670\\u0640]")
    private val COMBINING_MARKS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")

    fun normalizeDigits(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                in '٠'..'٩' -> sb.append(('0'.code + (ch - '٠')).toChar())
                in '۰'..'۹' -> sb.append(('0'.code + (ch - '۰')).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun normalizeArabic(input: String): String {
        var out = normalizeDigits(input).lowercase()
        out = out.replace(ALEF_REGEX, "ا")
        out = out.replace('ة', 'ه')
        out = out.replace('ى', 'ي')
        out = out.replace(DIACRITICS_REGEX, "")
        return out
    }

    /**
     * Strips Latin accents/diacritics (e.g., TÜRKİYE -> TURKIYE, MÉXICO -> MEXICO,
     * ČESKÁ -> CESKA, ZŁOTYCH -> ZLOTYCH, ROMÂNIEI -> ROMANIEI) and uppercases so
     * foreign banknote fronts and backs match reliably regardless of OCR accent output.
     */
    fun normalizeLatinUpper(input: String): String {
        if (input.isEmpty()) return input
        val pre = buildString(input.length) {
            for (ch in normalizeDigits(input)) {
                when (ch) {
                    'İ', 'ı' -> append('I')
                    'Ł', 'ł' -> append('L')
                    'Đ', 'đ', 'Ð', 'ð' -> append('D')
                    'Ø', 'ø' -> append('O')
                    'Ə', 'ə' -> append('E')
                    'ß' -> append("SS")
                    else -> append(ch)
                }
            }
        }
        val decomposed = Normalizer.normalize(pre, Normalizer.Form.NFD)
        return COMBINING_MARKS_REGEX.replace(decomposed, "").uppercase()
    }

    fun parseHexColor(hex: String): Long {
        val clean = hex.removePrefix("#")
        return clean.toLong(16) or 0xFF000000L
    }
}
