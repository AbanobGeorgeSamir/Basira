package com.basira.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.basira.app.accessibility.AccessibilityFeedback
import com.basira.app.accessibility.HapticPatternGenerator
import com.basira.app.accessibility.VoiceLanguage
import com.basira.app.catalog.Currency
import com.basira.app.catalog.CurrencyCatalog
import com.basira.app.catalog.CurrencyDenominationCatalog
import com.basira.app.catalog.CurrencyRegion
import com.basira.app.ui.components.EditRateDialog
import com.basira.app.ui.components.NoteDrawing

/**
 * Unified 168+ Currency Directory replacing the old redundant Search and List screens.
 * Supports Arabic & English search, region chips, voice readout, quick convert, and rate editing.
 */
@Composable
fun CurrencyDirectoryScreen(
    catalog: CurrencyCatalog,
    feedback: AccessibilityFeedback,
    voiceLanguage: VoiceLanguage,
    onQuickConvert: (Currency) -> Unit
) {
    val isAr = voiceLanguage == VoiceLanguage.ARABIC
    var query by remember { mutableStateOf("") }
    var selectedRegion by remember { mutableStateOf(CurrencyRegion.ALL) }
    var expandedCode by remember { mutableStateOf<String?>(null) }
    var editingCurrency by remember { mutableStateOf<Currency?>(null) }
    var rateVersion by remember { mutableIntStateOf(0) }

    val filtered = remember(query, selectedRegion, rateVersion) {
        catalog.search(query, selectedRegion)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(
            text = if (isAr) "دليل العملات العالمية (${filtered.size})" else "World Currencies (${filtered.size})",
            style = MaterialTheme.typography.headlineMedium
        )
        Spacer(modifier = Modifier.height(8.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = if (isAr) "مسح البحث" else "Clear search"
                        )
                    }
                }
            },
            placeholder = {
                Text(
                    if (isAr) "ابحث بالدولة أو العملة أو الرمز (مصر، يورو، SAR)"
                    else "Search country, currency, or code (Egypt, EUR, SAR)"
                )
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Region Filter Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for (region in CurrencyRegion.entries) {
                FilterChip(
                    selected = selectedRegion == region,
                    onClick = { selectedRegion = region },
                    label = {
                        Text(
                            text = if (isAr) region.labelAr else region.labelEn,
                            fontWeight = if (selectedRegion == region) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (filtered.isEmpty()) {
            Text(
                text = if (isAr) "لا توجد نتائج مطابقة لبحثك" else "No matching currencies found",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 20.dp)
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filtered, key = { it.code }) { currency ->
                    val expanded = expandedCode == currency.code
                    val usdRate = catalog.effectiveUsdRate(currency.code)
                    val egpVal = catalog.egpEquivalent(1.0, currency.code)
                    val isCustom = catalog.hasCustomRate(currency.code)

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expandedCode = if (expanded) null else currency.code },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            NoteDrawing(currency = currency, compact = !expanded)
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (isAr) "${currency.nameAr} (${currency.code})"
                                        else "${currency.nameEn} (${currency.code})",
                                        style = MaterialTheme.typography.titleLarge
                                    )
                                    Text(
                                        text = if (isAr) "${currency.countryAr} • أول إصدار ${currency.firstIssue}"
                                        else "${currency.countryEn} • First issue ${currency.firstIssue}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val ratePartAr = if (egpVal != null && currency.code != "EGP")
                                            " كل 1 ${currency.nameAr} يساوي تقريباً ${HapticPatternGenerator.formatAmount(egpVal)} جنيه مصري."
                                        else ""
                                        val ratePartEn = if (egpVal != null && currency.code != "EGP")
                                            " 1 ${currency.nameEn} is approximately ${HapticPatternGenerator.formatAmount(egpVal)} EGP."
                                        else ""
                                        feedback.sayBilingual(
                                            "${currency.nameAr}، ${currency.countryAr}.$ratePartAr ${currency.rarityAr}",
                                            "${currency.nameEn}, ${currency.countryEn}.$ratePartEn ${currency.rarityEn}"
                                        )
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Rounded.VolumeUp,
                                        contentDescription = if (isAr) "اسمع تفاصيل العملة" else "Speak currency details",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }

                            if (usdRate != null) {
                                val rateLine = buildString {
                                    append("1 USD = ${HapticPatternGenerator.formatAmount(usdRate)} ${currency.code}")
                                    if (egpVal != null && currency.code != "EGP") {
                                        append("  •  1 ${currency.code} ≈ ${HapticPatternGenerator.formatAmount(egpVal)} EGP")
                                    }
                                    if (isCustom) {
                                        append(if (isAr) " (مخصص)" else " (Custom)")
                                    }
                                }
                                Text(
                                    text = rateLine,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }

                            if (expanded) {
                                Spacer(modifier = Modifier.height(8.dp))
                                val paperDenominations = CurrencyDenominationCatalog.paperFor(currency)
                                val polymerDenominations = CurrencyDenominationCatalog.polymersFor(currency.code)
                                val coinDenominations = CurrencyDenominationCatalog.coinsFor(currency.code)
                                Text(
                                    text = buildList {
                                        if (paperDenominations.isNotEmpty()) {
                                            add("${if (isAr) "الأوراق الورقية" else "Paper notes"}: ${paperDenominations.joinToString(if (isAr) "، " else ", ") { formatDenomination(currency.code, it, isAr) }}")
                                        }
                                        if (polymerDenominations.isNotEmpty()) {
                                            add("${if (isAr) "أوراق البوليمر" else "Polymer notes"}: ${polymerDenominations.joinToString(if (isAr) "، " else ", ") { formatDenomination(currency.code, it, isAr) }}")
                                        }
                                        if (coinDenominations.isNotEmpty()) {
                                            add("${if (isAr) "العملات المعدنية" else "Coins"}: ${coinDenominations.joinToString(if (isAr) "، " else ", ") { formatDenomination(currency.code, it, isAr) }}")
                                        }
                                        if (isEmpty()) add(if (isAr) "لا توجد فئات متداولة مدرجة" else "No circulating denominations listed")
                                    }.joinToString("\n"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (isAr) currency.rarityAr else currency.rarityEn,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (usdRate != null) {
                                        FilledTonalButton(
                                            onClick = { onQuickConvert(currency) },
                                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Rounded.CurrencyExchange, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(if (isAr) "تحويل" else "Convert")
                                        }
                                        if (currency.code != "USD") {
                                            OutlinedButton(
                                                onClick = { editingCurrency = currency },
                                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                            ) {
                                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                                Spacer(modifier = Modifier.width(6.dp))
                                                Text(if (isAr) "تعديل السعر" else "Edit Rate")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (editingCurrency != null) {
        EditRateDialog(
            currency = editingCurrency!!,
            catalog = catalog,
            language = voiceLanguage,
            onSaved = {
                rateVersion++
                editingCurrency = null
                feedback.sayBilingual("تم حفظ سعر الصرف المخصص", "Custom offline rate saved")
            },
            onDismiss = { editingCurrency = null }
        )
    }
}

private fun formatDenomination(code: String, amount: Double, isAr: Boolean): String {
    if (code == "EGP") {
        if (amount == 0.25) return if (isAr) "25 قرش" else "25 piastres"
        if (amount == 0.5) return if (isAr) "50 قرش" else "50 piastres"
    }
    return HapticPatternGenerator.formatAmount(amount)
}
