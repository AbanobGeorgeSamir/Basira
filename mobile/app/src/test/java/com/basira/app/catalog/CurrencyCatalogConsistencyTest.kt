package com.basira.app.catalog

import com.basira.app.recognition.OcrBanknoteClassifier
import com.basira.app.recognition.EnsembleBanknoteFusion
import com.basira.app.recognition.ModelVote
import com.basira.app.recognition.RecognitionResult
import com.basira.app.recognition.RecognitionSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CurrencyCatalogConsistencyTest {
    private val catalog = CurrencyCatalog(InMemoryRateStore())

    @Test
    fun worldCatalogHasUniqueCodesAndCompleteEgyptianMaterials() {
        assertEquals(168, catalog.count())
        assertEquals(catalog.count(), catalog.all().map { it.code }.distinct().size)

        val egp = requireNotNull(catalog.byCode("EGP"))
        assertEquals(
            listOf(0.25, 0.5, 1.0, 5.0, 10.0, 20.0, 50.0, 100.0, 200.0),
            egp.denominations
        )
        assertEquals(listOf(0.25, 0.5, 1.0), CurrencyDenominationCatalog.coinsFor("EGP"))
        assertEquals(listOf(10.0, 20.0), CurrencyDenominationCatalog.polymersFor("EGP"))
        assertEquals(egp.denominations, CurrencyDenominationCatalog.paperFor(egp))
        assertFalse(egp.denominations.contains(2.0))
    }

    @Test
    fun mobileBanknoteListsMatchWebCatalogValues() {
        val expected = mapOf(
            "KWD" to listOf(0.25, 0.5, 1.0, 5.0, 10.0, 20.0),
            "BHD" to listOf(0.5, 1.0, 5.0, 10.0, 20.0),
            "OMR" to listOf(0.1, 0.5, 1.0, 5.0, 10.0, 20.0, 50.0),
            "IRR" to listOf(10_000.0, 20_000.0, 50_000.0, 100_000.0, 500_000.0, 1_000_000.0, 2_000_000.0, 5_000_000.0, 10_000_000.0),
            "PKR" to listOf(10.0, 20.0, 50.0, 100.0, 500.0, 1_000.0, 5_000.0)
        )
        expected.forEach { (code, values) ->
            assertEquals("wrong note values for $code", values, catalog.byCode(code)?.denominations)
        }
    }

    @Test
    fun recognizesEgyptianPhotoDenominationsAndRejectsUnsupportedTwoPoundValue() {
        val classifier = OcrBanknoteClassifier(catalog)
        val examples = listOf(
            "CENTRAL BANK OF EGYPT FIVE POUNDS" to 5.0,
            "CENTRAL BANK OF EGYPT TEN POUNDS" to 10.0,
            "CENTRAL BANK OF EGYPT TWENTY POUNDS" to 20.0,
            "CENTRAL BANK OF EGYPT FIFTY POUNDS" to 50.0,
            "CENTRAL BANK OF EGYPT FIFTY PIASTRES" to 0.5,
            "CENTRAL BANK OF EGYPT TWENTY FIVE PIASTRES" to 0.25,
            "CENTRAL BANK OF EGYPT ONE POUND" to 1.0
        )
        examples.forEach { (text, value) ->
            assertEquals(text, value, classifier.classify(text)?.denomination)
        }
        assertNull(classifier.classify("CENTRAL BANK OF EGYPT TWO POUNDS"))
    }

    @Test
    fun recognizesBothSidesFromCurrencyTextAndRejectsGenericMoneyLikeText() {
        val classifier = OcrBanknoteClassifier(catalog)
        assertEquals(20.0, classifier.classify("CENTRAL BANK OF EGYPT TWENTY POUNDS")?.denomination)
        assertEquals(20.0, classifier.classify("ARAB REPUBLIC OF EGYPT 20")?.denomination)
        assertNull(classifier.classify("20 NOTES ON A 2000 BUDGET"))
        assertNull(classifier.classify("POUNDS 20"))
    }

    @Test
    fun parsesCatalogValidatedLargeDenominationsAndGroupedDigits() {
        val classifier = OcrBanknoteClassifier(catalog)
        assertEquals(2_000_000.0, classifier.classify("IRR 2,000,000")?.denomination)
        assertEquals(2_000_000.0, classifier.classify("IRR 2000000")?.denomination)
    }

    @Test
    fun visualOnlyVotesCannotIdentifyAnObjectAsCurrency() {
        val visualGuess = RecognitionResult(
            currencyCode = "EGP", currencyNameAr = "جنيه مصري", currencyNameEn = "Egyptian Pound",
            countryAr = "مصر", countryEn = "Egypt", denomination = 50.0, denominationText = "50",
            confidence = 96, source = RecognitionSource.COLOR_SIGNATURE
        )
        assertNull(EnsembleBanknoteFusion.fuse(listOf(ModelVote("COLOR_SIGNATURE", 0.8f, visualGuess))))

        val textMatch = visualGuess.copy(source = RecognitionSource.OCR_TEXT)
        assertEquals(
            "EGP",
            EnsembleBanknoteFusion.fuse(listOf(ModelVote("MLKIT_OCR_4WAY", 0.42f, textMatch)))?.currencyCode
        )
    }

    @Test
    fun rejectsInvalidRatesAndOverflowingConversions() {
        assertFalse(catalog.setCustomUsdRate("EUR", Double.NaN))
        assertFalse(catalog.setCustomUsdRate("EUR", Double.POSITIVE_INFINITY))
        assertFalse(catalog.setCustomEgpPerUnit("EUR", Double.NEGATIVE_INFINITY))
        assertNull(catalog.convert(Double.MAX_VALUE, "USD", "EGP"))
        assertTrue(catalog.setCustomUsdRate("EUR", 1.1))
    }
}
