package com.basira.app.catalog

import android.content.Context
import org.json.JSONObject

interface RateStore {
    fun loadCustomRates(): Map<String, Double>
    fun saveCustomRate(code: String, usdRate: Double)
    fun removeCustomRate(code: String)
    fun clearAll()
}

class InMemoryRateStore(initial: Map<String, Double> = emptyMap()) : RateStore {
    private val map = initial.toMutableMap()
    override fun loadCustomRates(): Map<String, Double> = map.toMap()
    override fun saveCustomRate(code: String, usdRate: Double) {
        map[code.uppercase()] = usdRate
    }
    override fun removeCustomRate(code: String) {
        map.remove(code.uppercase())
    }
    override fun clearAll() {
        map.clear()
    }
}

class SharedPrefsRateStore(context: Context) : RateStore {
    private val prefs = context.getSharedPreferences("basira_rates_v2", Context.MODE_PRIVATE)

    override fun loadCustomRates(): Map<String, Double> {
        val raw = prefs.getString(KEY_RATES, "{}") ?: "{}"
        val out = mutableMapOf<String, Double>()
        try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optDouble(k, Double.NaN)
                if (!v.isNaN() && v > 0.0) {
                    out[k.uppercase()] = v
                }
            }
        } catch (_: Exception) {
        }
        return out
    }

    override fun saveCustomRate(code: String, usdRate: Double) {
        if (!usdRate.isFinite() || usdRate <= 0.0) return
        val current = loadCustomRates().toMutableMap()
        current[code.uppercase()] = usdRate
        persist(current)
    }

    override fun removeCustomRate(code: String) {
        val current = loadCustomRates().toMutableMap()
        current.remove(code.uppercase())
        persist(current)
    }

    override fun clearAll() {
        prefs.edit().remove(KEY_RATES).apply()
    }

    private fun persist(map: Map<String, Double>) {
        val obj = JSONObject()
        for ((k, v) in map) obj.put(k, v)
        prefs.edit().putString(KEY_RATES, obj.toString()).apply()
    }

    companion object {
        private const val KEY_RATES = "custom_usd_rates"
    }
}

/**
 * Deepened World Currency Catalog supporting 165+ currencies, Arabic & English search,
 * region filtering, offline currency conversion, and user-editable custom offline rates.
 */
class CurrencyCatalog(
    private val rateStore: RateStore,
    private val currencies: List<Currency> = WORLD_CURRENCIES
) {
    private val byCodeMap: Map<String, Currency> = currencies.associateBy { it.code.uppercase() }
    private val byIdMap: Map<String, Currency> = currencies.associateBy { it.id.lowercase() }
    private val customRates: MutableMap<String, Double> = rateStore.loadCustomRates()
        .filterValues { it.isFinite() && it > 0.0 }
        .toMutableMap()

    fun all(): List<Currency> = currencies

    fun convertible(): List<Currency> = currencies.filter { effectiveUsdRate(it.code) != null }

    fun count(): Int = currencies.size

    fun byCode(code: String): Currency? = byCodeMap[code.trim().uppercase()]

    fun byId(id: String): Currency? = byIdMap[id.trim().lowercase()]

    fun effectiveUsdRate(code: String): Double? {
        val upper = code.trim().uppercase()
        return customRates[upper]
            ?: byCodeMap[upper]?.defaultUsdRate?.takeIf { it.isFinite() && it > 0.0 }
    }

    fun hasCustomRate(code: String): Boolean = customRates.containsKey(code.trim().uppercase())

    fun setCustomUsdRate(code: String, usdRate: Double): Boolean {
        val upper = code.trim().uppercase()
        if (!usdRate.isFinite() || usdRate <= 0.0 || !byCodeMap.containsKey(upper)) return false
        customRates[upper] = usdRate
        rateStore.saveCustomRate(upper, usdRate)
        return true
    }

    /**
     * Convenience setter for users thinking in EGP per 1 unit of foreign currency
     * (e.g., 1 USD = 50.0 EGP, or 1 EUR = 54.0 EGP).
     */
    fun setCustomEgpPerUnit(code: String, egpPerUnit: Double): Boolean {
        val upper = code.trim().uppercase()
        if (!egpPerUnit.isFinite() || egpPerUnit <= 0.0 || !byCodeMap.containsKey(upper)) return false
        if (upper == "EGP") return false
        val egpRate = effectiveUsdRate("EGP") ?: 50.0
        val derivedUsdRate = egpRate / egpPerUnit
        return setCustomUsdRate(upper, derivedUsdRate)
    }

    fun resetCustomRate(code: String) {
        val upper = code.trim().uppercase()
        customRates.remove(upper)
        rateStore.removeCustomRate(upper)
    }

    fun resetAllCustomRates() {
        customRates.clear()
        rateStore.clearAll()
    }

    fun search(query: String, region: CurrencyRegion = CurrencyRegion.ALL): List<Currency> {
        val base = if (region == CurrencyRegion.ALL) currencies else currencies.filter { it.region == region }
        val q = TextNormalizer.normalizeArabic(query.trim())
        if (q.isEmpty()) return base
        return base.filter { c ->
            val haystack = TextNormalizer.normalizeArabic(
                "${c.code} ${c.countryAr} ${c.countryEn} ${c.nameAr} ${c.nameEn} ${c.symbol} ${c.bankKeywords.joinToString(" ")}"
            )
            haystack.contains(q)
        }.sortedByDescending { c ->
            val codeMatch = c.code.equals(q, ignoreCase = true)
            val startsWith = TextNormalizer.normalizeArabic(c.countryAr).startsWith(q) ||
                TextNormalizer.normalizeArabic(c.nameAr).startsWith(q) ||
                c.countryEn.lowercase().startsWith(q) ||
                c.nameEn.lowercase().startsWith(q)
            when {
                codeMatch -> 3
                startsWith -> 2
                else -> 1
            }
        }
    }

    fun convert(amount: Double, fromCode: String, toCode: String): ConversionResult? {
        if (amount < 0.0 || amount.isNaN() || amount.isInfinite()) return null
        val from = byCode(fromCode) ?: return null
        val to = byCode(toCode) ?: return null
        val fromRate = effectiveUsdRate(from.code) ?: return null
        val toRate = effectiveUsdRate(to.code) ?: return null
        val converted = (amount / fromRate) * toRate
        if (!converted.isFinite()) return null
        return ConversionResult(
            amount = amount,
            from = from,
            to = to,
            converted = converted,
            usedCustomRate = hasCustomRate(from.code) || hasCustomRate(to.code)
        )
    }

    fun egpEquivalent(amount: Double, fromCode: String): Double? {
        if (fromCode.equals("EGP", ignoreCase = true)) return amount
        return convert(amount, fromCode, "EGP")?.converted
    }
}
