package com.basira.app.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.basira.app.accessibility.AccessibilityFeedback
import com.basira.app.accessibility.VoiceLanguage
import com.basira.app.catalog.CurrencyCatalog
import com.basira.app.recognition.BanknoteVault
import com.basira.app.recognition.TeachResult
import com.basira.app.ui.components.CurrencyPickerDialog
import com.basira.app.ui.components.TactilePrimaryButton
import com.basira.app.ui.components.TactileSecondaryButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Dedicated "My Vault" (خزنتي) screen:
 * - Moved custom ORB banknote teaching off the Scan screen for zero camera clutter.
 * - Houses Accessibility settings (Arabic/English voice, distinct denomination haptic pulses, test pulses).
 */
@Composable
fun VaultScreen(
    catalog: CurrencyCatalog,
    vault: BanknoteVault,
    feedback: AccessibilityFeedback,
    voiceLanguage: VoiceLanguage,
    onSetLanguage: (VoiceLanguage) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isAr = voiceLanguage == VoiceLanguage.ARABIC

    var selectedCode by remember { mutableStateOf("EGP") }
    var denomination by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    var showPicker by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf("") }
    var isStatusError by remember { mutableStateOf(false) }
    var vaultVersion by remember { mutableIntStateOf(0) }
    var clearArmUntil by remember { mutableLongStateOf(0L) }
    var hapticsOn by remember { mutableStateOf(feedback.hapticsEnabled) }
    var autoLiveOn by remember { mutableStateOf(feedback.autoLiveScanEnabled) }

    val selectedCur = catalog.byCode(selectedCode) ?: catalog.byCode("EGP")!!

    fun processTeachBitmap(bmp: Bitmap) {
        scope.launch(Dispatchers.Default) {
            val res = vault.teach(bmp, selectedCode, denomination, year)
            withContext(Dispatchers.Main) {
                when (res) {
                    is TeachResult.Success -> {
                        vaultVersion++
                        isStatusError = false
                        statusMsg = if (isAr)
                            "تم حفظ عينة ${denomination.trim()} ${selectedCur.nameAr} (${res.sampleCount}/3)"
                        else
                            "Saved ${denomination.trim()} ${selectedCur.nameEn} (${res.sampleCount}/3)"
                        feedback.announceTeachSuccess(
                            "تم الحفظ. هذه الصورة رقم ${res.sampleCount} لهذه الفئة",
                            "Saved. Sample ${res.sampleCount} recorded for this note."
                        )
                    }
                    TeachResult.LowDetail -> {
                        isStatusError = true
                        statusMsg = if (isAr) "تفاصيل الصورة قليلة — قرّب الورقة وحسّن الإضاءة"
                        else "Low image detail — move closer with better lighting"
                        feedback.announceFailure(
                            "تفاصيل الصورة قليلة. قرب الورقة وحسن الإضاءة وجرب مرة أخرى",
                            "Image detail too low. Move closer with better lighting."
                        )
                    }
                    is TeachResult.InvalidInput -> {
                        isStatusError = true
                        statusMsg = if (isAr) res.reasonAr else res.reasonEn
                        feedback.announceFailure(res.reasonAr, res.reasonEn)
                    }
                }
            }
        }
    }

    val cameraPreviewLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicturePreview()
    ) { bmp: Bitmap? ->
        if (bmp != null) processTeachBitmap(bmp)
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            try {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val bmp = BitmapFactory.decodeStream(stream)
                    if (bmp != null) {
                        withContext(Dispatchers.Main) { processTeachBitmap(bmp) }
                    }
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    isStatusError = true
                    statusMsg = if (isAr) "تعذر قراءة الصورة" else "Could not read image"
                }
            }
        }
    }

    @Suppress("UNUSED_EXPRESSION")
    vaultVersion
    val groups = vault.groups()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = if (isAr) "خزنتي وإعدادات الوصول" else "My Vault & Accessibility",
            style = MaterialTheme.typography.headlineMedium
        )
        Text(
            text = if (isAr)
                "التطبيق يتعرف تلقائياً على العملات المصرية و168 عملة عالمية بدون تعليم مسبق. يمكنك هنا إضافة عينات مخصصة لعملات نادرة أو إصدارات قديمة."
            else
                "Egyptian & 168 world currencies work out of the box. Optionally teach custom/vintage banknotes here for instant ORB matching.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Custom Banknote Teaching Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (isAr) "علّم التطبيق عملة مخصصة (اختياري)" else "Teach Custom Banknote (Optional)",
                    style = MaterialTheme.typography.titleLarge
                )

                OutlinedButton(
                    onClick = { showPicker = true },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                ) {
                    Text(
                        text = if (isAr) "${selectedCur.nameAr} (${selectedCur.code}) — ${selectedCur.countryAr}"
                        else "${selectedCur.nameEn} (${selectedCur.code}) — ${selectedCur.countryEn}",
                        modifier = Modifier.weight(1f)
                    )
                    Icon(Icons.Rounded.ExpandMore, contentDescription = null)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = denomination,
                        onValueChange = { denomination = it },
                        label = { Text(if (isAr) "الفئة (مثل 200)" else "Value (e.g. 200)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = year,
                        onValueChange = { year = it },
                        label = { Text(if (isAr) "السنة / الإصدار" else "Year / Edition") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TactilePrimaryButton(
                        text = if (isAr) "صوّر وعلّم" else "Camera Teach",
                        icon = Icons.Rounded.CameraAlt,
                        modifier = Modifier.weight(1f)
                    ) {
                        if (denomination.trim().isEmpty()) {
                            isStatusError = true
                            statusMsg = if (isAr) "اكتب الفئة الأول" else "Enter denomination first"
                            feedback.announceFailure("اكتب الفئة الأول", "Enter denomination first")
                        } else {
                            cameraPreviewLauncher.launch(null)
                        }
                    }
                    TactileSecondaryButton(
                        text = if (isAr) "من المعرض" else "From Gallery",
                        icon = Icons.Rounded.PhotoLibrary,
                        modifier = Modifier.weight(1f)
                    ) {
                        if (denomination.trim().isEmpty()) {
                            isStatusError = true
                            statusMsg = if (isAr) "اكتب الفئة الأول" else "Enter denomination first"
                            feedback.announceFailure("اكتب الفئة الأول", "Enter denomination first")
                        } else {
                            galleryLauncher.launch("image/*")
                        }
                    }
                }

                if (statusMsg.isNotEmpty()) {
                    Text(
                        text = statusMsg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isStatusError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Saved Custom Samples List
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (isAr) "العينات المحفوظة (${vault.sampleCount()})" else "Saved Samples (${vault.sampleCount()})",
                        style = MaterialTheme.typography.titleLarge
                    )
                    if (groups.isNotEmpty()) {
                        val armed = System.currentTimeMillis() - clearArmUntil <= 4000L
                        TextButton(
                            onClick = {
                                val now = System.currentTimeMillis()
                                if (now - clearArmUntil > 4000L) {
                                    clearArmUntil = now
                                    feedback.sayBilingual("اضغط مرة أخرى لتأكيد مسح الكل", "Tap again to confirm clearing all")
                                } else {
                                    clearArmUntil = 0L
                                    vault.clearAll()
                                    vaultVersion++
                                    feedback.sayBilingual("تم مسح جميع العينات", "All custom samples cleared")
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (armed) (if (isAr) "تأكيد المسح؟" else "Confirm?") else (if (isAr) "مسح الكل" else "Clear All"),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                if (groups.isEmpty()) {
                    Text(
                        text = if (isAr) "لا توجد عينات مخصصة بعد — المحرك المدمج جاهز للعمل فوراً."
                        else "No custom samples yet — built-in offline engine is ready immediately.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                } else {
                    for ((label, count) in groups) {
                        val parts = label.split("|")
                        val title = parts.getOrElse(0) { label }
                        val country = parts.getOrElse(1) { "" }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = title, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = if (isAr) "$country • $count صور ${if (count < 3) "(يفضل 3)" else ""}"
                                    else "$country • $count samples ${if (count < 3) "(3 recommended)" else ""}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = {
                                    vault.deleteGroup(label)
                                    vaultVersion++
                                    feedback.sayBilingual("تم حذف العينة", "Sample group deleted")
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = if (isAr) "حذف" else "Delete",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.16f))
                    }
                }
            }
        }

        // Assistive Audio & Haptic Settings Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (isAr) "إعدادات الصوت والاهتزاز" else "Voice & Tactile Settings",
                    style = MaterialTheme.typography.titleLarge
                )

                // Voice Language Switcher (Arabic default / English option)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Translate, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = if (isAr) "لغة النطق والواجهة" else "Voice & UI Language",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AssistChip(
                            onClick = { onSetLanguage(VoiceLanguage.ARABIC) },
                            label = {
                                Text(
                                    "العربية",
                                    fontWeight = if (voiceLanguage == VoiceLanguage.ARABIC) FontWeight.ExtraBold else FontWeight.Normal
                                )
                            }
                        )
                        AssistChip(
                            onClick = { onSetLanguage(VoiceLanguage.ENGLISH) },
                            label = {
                                Text(
                                    "English",
                                    fontWeight = if (voiceLanguage == VoiceLanguage.ENGLISH) FontWeight.ExtraBold else FontWeight.Normal
                                )
                            }
                        )
                    }
                }

                // Haptic Denomination Pulses Switch
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isAr) "نبضات اهتزاز مميزة لكل فئة" else "Distinct Denomination Haptics",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (isAr) "نبضة مختلفة لكل فئة (10، 20، 50، 100، 200)"
                            else "Unique tactile pulse pattern per bill value",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = hapticsOn,
                        onCheckedChange = {
                            hapticsOn = it
                            feedback.setHapticsEnabled(it)
                        }
                    )
                }

                // Test Haptic Pulse Chips
                if (hapticsOn) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        for (valTest in listOf(10.0, 50.0, 100.0, 200.0)) {
                            AssistChip(
                                onClick = { feedback.testDenominationHaptic(valTest) },
                                leadingIcon = { Icon(Icons.Rounded.Vibration, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text("${valTest.toLong()}") }
                            )
                        }
                    }
                }

                // Auto Live Scan on Launch Switch
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isAr) "تشغيل المسح التلقائي فور الفتح" else "Auto Live Scan on Launch",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (isAr) "يتعرف على العملات تلقائياً من الكاميرا المباشرة"
                            else "Recognize banknotes automatically from live feed",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoLiveOn,
                        onCheckedChange = {
                            autoLiveOn = it
                            feedback.setAutoLiveScanEnabled(it)
                        }
                    )
                }
            }
        }
    }

    if (showPicker) {
        CurrencyPickerDialog(
            catalog = catalog,
            convertibleOnly = false,
            language = voiceLanguage,
            onSelect = { cur ->
                selectedCode = cur.code
                showPicker = false
            },
            onDismiss = { showPicker = false }
        )
    }
}
