package com.basira.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.basira.app.accessibility.HapticPatternGenerator
import com.basira.app.accessibility.VoiceLanguage
import com.basira.app.catalog.Currency
import com.basira.app.catalog.CurrencyCatalog
import com.basira.app.catalog.TextNormalizer
import com.basira.app.ui.theme.SovereignPalette

fun colorFromHex(hex: String): Color = Color(TextNormalizer.parseHexColor(hex))

@Composable
fun NoteDrawing(
    currency: Currency,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val c1 = colorFromHex(currency.color1)
    val c2 = colorFromHex(currency.color2)
    val height = if (compact) 68.dp else 96.dp
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(c1, c2)))
            .border(1.5.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
    ) {
        // Dark contrast scrim on the text side so white text always meets WCAG contrast
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.Black.copy(alpha = 0.42f), Color.Black.copy(alpha = 0.22f))
                    )
                )
        )
        Canvas(modifier = Modifier.matchParentSize()) {
            drawCircle(
                color = Color.White.copy(alpha = 0.14f),
                radius = size.height * 0.62f,
                center = Offset(size.width * 0.20f, size.height * 0.5f)
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.10f),
                radius = size.height * 0.42f,
                center = Offset(size.width * 0.85f, size.height * 0.5f)
            )
        }
        Row(
            modifier = Modifier
                .matchParentSize()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = currency.code,
                    color = Color.White,
                    fontSize = if (compact) 20.sp else 24.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = currency.countryAr,
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = if (compact) 13.sp else 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = currency.symbol,
                color = Color.White,
                fontSize = if (compact) 22.sp else 28.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/**
 * Tactile gold corner-bracket viewfinder guide (2:1 banknote aspect ratio).
 */
@Composable
fun BanknoteGuideFrame(
    isScanning: Boolean,
    modifier: Modifier = Modifier
) {
    val bracketColor = if (isScanning) SovereignPalette.DarkPrimary else SovereignPalette.ViewfinderGold
    Canvas(modifier = modifier) {
        val stroke = 5.dp.toPx()
        val len = 28.dp.toPx()
        val w = size.width
        val h = size.height

        // Top-left
        drawLine(bracketColor, Offset(0f, 0f), Offset(len, 0f), stroke, StrokeCap.Round)
        drawLine(bracketColor, Offset(0f, 0f), Offset(0f, len), stroke, StrokeCap.Round)
        // Top-right
        drawLine(bracketColor, Offset(w, 0f), Offset(w - len, 0f), stroke, StrokeCap.Round)
        drawLine(bracketColor, Offset(w, 0f), Offset(w, len), stroke, StrokeCap.Round)
        // Bottom-left
        drawLine(bracketColor, Offset(0f, h), Offset(len, h), stroke, StrokeCap.Round)
        drawLine(bracketColor, Offset(0f, h), Offset(0f, h - len), stroke, StrokeCap.Round)
        // Bottom-right
        drawLine(bracketColor, Offset(w, h), Offset(w - len, h), stroke, StrokeCap.Round)
        drawLine(bracketColor, Offset(w, h), Offset(w, h - len), stroke, StrokeCap.Round)
    }
}

@Composable
fun TactilePrimaryButton(
    text: String,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, fontSize = 17.sp)
    }
}

@Composable
fun TactileSecondaryButton(
    text: String,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * Fast searchable modal dialog to pick from all 168 world currencies.
 */
@Composable
fun CurrencyPickerDialog(
    catalog: CurrencyCatalog,
    convertibleOnly: Boolean = false,
    language: VoiceLanguage = VoiceLanguage.ARABIC,
    onSelect: (Currency) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val list = remember(query, convertibleOnly) {
        val base = catalog.search(query)
        if (convertibleOnly) base.filter { catalog.effectiveUsdRate(it.code) != null } else base
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 540.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (language == VoiceLanguage.ARABIC) "اختر العملة (${list.size})" else "Select Currency (${list.size})",
                        style = MaterialTheme.typography.titleLarge
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = if (language == VoiceLanguage.ARABIC) "إغلاق" else "Close"
                        )
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    placeholder = {
                        Text(
                            if (language == VoiceLanguage.ARABIC) "ابحث بالدولة أو الاسم أو الرمز (مصر، USD)"
                            else "Search country, name, or code (Egypt, USD)"
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                )
                LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                    items(list, key = { it.code }) { c ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clickable { onSelect(c) }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colorFromHex(c.color1)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = c.symbol.take(3),
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${c.nameAr} (${c.code})",
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${c.countryAr} • ${c.countryEn}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.18f))
                    }
                }
            }
        }
    }
}

/**
 * Dialog allowing the user to customize an offline exchange rate (1 USD = X units)
 * or reset back to the built-in default rate.
 */
@Composable
fun EditRateDialog(
    currency: Currency,
    catalog: CurrencyCatalog,
    language: VoiceLanguage = VoiceLanguage.ARABIC,
    onSaved: () -> Unit,
    onDismiss: () -> Unit
) {
    val currentRate = catalog.effectiveUsdRate(currency.code) ?: 1.0
    var rateText by remember { mutableStateOf(HapticPatternGenerator.formatAmount(currentRate).replace(",", "")) }
    var errorMsg by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (language == VoiceLanguage.ARABIC)
                    "تعديل سعر الصرف — ${currency.nameAr} (${currency.code})"
                else
                    "Edit Offline Rate — ${currency.nameEn} (${currency.code})"
            )
        },
        text = {
            Column {
                Text(
                    text = if (language == VoiceLanguage.ARABIC)
                        "أدخل كم يساوي 1 دولار أمريكي بهذه العملة (محفوظ على جهازك بدون إنترنت):"
                    else
                        "Enter how many ${currency.code} equal 1 USD (saved offline on your device):",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = rateText,
                    onValueChange = { rateText = it; errorMsg = "" },
                    label = { Text("1 USD = ? ${currency.code}") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMsg.isNotEmpty()) {
                    Text(
                        text = errorMsg,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                if (catalog.hasCustomRate(currency.code)) {
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(
                        onClick = {
                            catalog.resetCustomRate(currency.code)
                            onSaved()
                        }
                    ) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            if (language == VoiceLanguage.ARABIC) "استعادة السعر الافتراضي" else "Reset to default rate"
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val v = TextNormalizer.normalizeDigits(rateText.trim()).toDoubleOrNull()
                    if (v == null || v <= 0.0) {
                        errorMsg = if (language == VoiceLanguage.ARABIC) "اكتب رقم صحيح أكبر من صفر" else "Enter a valid number > 0"
                    } else {
                        catalog.setCustomUsdRate(currency.code, v)
                        onSaved()
                    }
                }
            ) {
                Text(if (language == VoiceLanguage.ARABIC) "حفظ" else "Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (language == VoiceLanguage.ARABIC) "إلغاء" else "Cancel")
            }
        }
    )
}
