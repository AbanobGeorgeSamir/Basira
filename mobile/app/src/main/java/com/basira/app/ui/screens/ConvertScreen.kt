package com.basira.app.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.basira.app.accessibility.AccessibilityFeedback
import com.basira.app.accessibility.HapticPatternGenerator
import com.basira.app.accessibility.VoiceLanguage
import com.basira.app.catalog.Currency
import com.basira.app.catalog.CurrencyCatalog
import com.basira.app.catalog.TextNormalizer
import com.basira.app.ui.components.CurrencyPickerDialog
import com.basira.app.ui.components.EditRateDialog

@Composable
fun ConvertScreen(
    catalog: CurrencyCatalog,
    feedback: AccessibilityFeedback,
    voiceLanguage: VoiceLanguage,
    initialFromCode: String = "USD",
    initialToCode: String = "EGP"
) {
    val isAr = voiceLanguage == VoiceLanguage.ARABIC
    var amountText by remember { mutableStateOf("100") }
    var fromCode by remember(initialFromCode) { mutableStateOf(initialFromCode) }
    var toCode by remember(initialToCode) { mutableStateOf(initialToCode) }
    var pickingTarget by remember { mutableStateOf<String?>(null) } // "from" or "to"
    var editingCurrency by remember { mutableStateOf<Currency?>(null) }
    var rateVersion by remember { mutableIntStateOf(0) }

    @Suppress("UNUSED_EXPRESSION")
    rateVersion
    val fromCur = catalog.byCode(fromCode) ?: catalog.byCode("USD")!!
    val toCur = catalog.byCode(toCode) ?: catalog.byCode("EGP")!!
    val parsedAmount = TextNormalizer.normalizeDigits(amountText.trim()).toDoubleOrNull()
    val conversion = if (parsedAmount != null && parsedAmount >= 0.0) {
        catalog.convert(parsedAmount, fromCur.code, toCur.code)
    } else null

    fun speakResult() {
        val conv = conversion
        if (conv == null) {
            feedback.sayBilingual("اكتب مبلغ صحيح أولاً", "Enter a valid amount first")
            return
        }
        val formatted = HapticPatternGenerator.formatAmount(conv.converted)
        val amtStr = HapticPatternGenerator.formatAmount(conv.amount)
        feedback.sayBilingual(
            "$amtStr ${conv.from.nameAr} تساوي تقريباً $formatted ${conv.to.nameAr}",
            "$amtStr ${conv.from.nameEn} equals approximately $formatted ${conv.to.nameEn}"
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp)
    ) {
        Text(
            text = if (isAr) "تحويل العملات بدون إنترنت" else "Offline Currency Converter",
            style = MaterialTheme.typography.headlineMedium
        )
        Text(
            text = if (isAr) "يدعم ${catalog.convertible().size} عملة مع إمكانية تعديل أسعار الصرف"
            else "Supports ${catalog.convertible().size} currencies with editable offline rates",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(14.dp))

        OutlinedTextField(
            value = amountText,
            onValueChange = { amountText = it },
            label = { Text(if (isAr) "المبلغ" else "Amount") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Quick Amount Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for (preset in listOf("10", "50", "100", "200", "500", "1000")) {
                AssistChip(
                    onClick = { amountText = preset },
                    label = { Text(preset, fontWeight = FontWeight.Bold) }
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // From Currency Row
        CurrencySelectorRow(
            label = if (isAr) "من عملة" else "From",
            currency = fromCur,
            isCustomRate = catalog.hasCustomRate(fromCur.code),
            isAr = isAr,
            onPick = { pickingTarget = "from" },
            onEditRate = { editingCurrency = fromCur }
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Swap Button
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            FilledTonalButton(
                onClick = {
                    val tmp = fromCode
                    fromCode = toCode
                    toCode = tmp
                    feedback.sayBilingual("تم عكس العملتين", "Swapped currencies")
                },
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Icon(Icons.Rounded.SwapVert, contentDescription = null)
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (isAr) "اعكس العملتين" else "Swap", fontWeight = FontWeight.Bold)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // To Currency Row
        CurrencySelectorRow(
            label = if (isAr) "إلى عملة" else "To",
            currency = toCur,
            isCustomRate = catalog.hasCustomRate(toCur.code),
            isAr = isAr,
            onPick = { pickingTarget = "to" },
            onEditRate = { editingCurrency = toCur }
        )

        Spacer(modifier = Modifier.height(16.dp))

        // High-Contrast Result Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        if (conversion != null) {
                            val formatted = HapticPatternGenerator.formatAmount(conversion.converted)
                            Text(
                                text = "$formatted ${toCur.symbol}",
                                style = MaterialTheme.typography.displaySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = if (isAr)
                                    "${HapticPatternGenerator.formatAmount(conversion.amount)} ${fromCur.nameAr} = $formatted ${toCur.nameAr}"
                                else
                                    "${HapticPatternGenerator.formatAmount(conversion.amount)} ${fromCur.nameEn} = $formatted ${toCur.nameEn}",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        } else {
                            Text(
                                text = if (isAr) "أدخل مبلغاً صحيحاً" else "Enter a valid amount",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    IconButton(
                        onClick = { speakResult() },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = if (isAr) "انطق النتيجة" else "Speak result",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                if (conversion?.usedCustomRate == true) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = if (isAr) "يستخدم سعر صرف مخصص محفوظ على جهازك" else "Using your custom offline rate",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = if (isAr) "الأسعار الافتراضية تقريبية للعمل بدون إنترنت — يمكنك تعديل سعر أي عملة بالضغط على أيقونة التعديل."
            else "Default rates are approximate offline references — tap the edit icon on any currency to set today's rate.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    if (pickingTarget != null) {
        CurrencyPickerDialog(
            catalog = catalog,
            convertibleOnly = true,
            language = voiceLanguage,
            onSelect = { selected ->
                if (pickingTarget == "from") fromCode = selected.code else toCode = selected.code
                pickingTarget = null
            },
            onDismiss = { pickingTarget = null }
        )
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

@Composable
private fun CurrencySelectorRow(
    label: String,
    currency: Currency,
    isCustomRate: Boolean,
    isAr: Boolean,
    onPick: () -> Unit,
    onEditRate: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onPick,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f).heightIn(min = 54.dp)
            ) {
                Text(
                    text = if (isAr) "${currency.nameAr} (${currency.code}) — ${currency.countryAr}"
                    else "${currency.nameEn} (${currency.code}) — ${currency.countryEn}",
                    modifier = Modifier.weight(1f),
                    maxLines = 1
                )
                Icon(Icons.Rounded.ExpandMore, contentDescription = null)
            }
            if (currency.code != "USD") {
                FilledTonalButton(
                    onClick = onEditRate,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.heightIn(min = 54.dp)
                ) {
                    Icon(
                        Icons.Rounded.Edit,
                        contentDescription = if (isAr) "تعديل السعر" else "Edit rate",
                        modifier = Modifier.size(18.dp)
                    )
                    if (isCustomRate) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isAr) "مخصص" else "Custom")
                    }
                }
            }
        }
    }
}
