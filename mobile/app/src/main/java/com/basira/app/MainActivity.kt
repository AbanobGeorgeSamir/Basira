package com.basira.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import com.basira.app.accessibility.AccessibilityFeedback
import com.basira.app.accessibility.VoiceLanguage
import com.basira.app.camera.CameraFrameSource
import com.basira.app.catalog.CurrencyCatalog
import com.basira.app.catalog.SharedPrefsRateStore
import com.basira.app.recognition.BanknoteVault
import com.basira.app.recognition.CashCounter
import com.basira.app.recognition.EgyptianYoloOnnxDetector
import com.basira.app.recognition.MlKitOnDeviceOcrEngine
import com.basira.app.recognition.SharedPrefsSampleRepository
import com.basira.app.ui.screens.ConvertScreen
import com.basira.app.ui.screens.CurrencyDirectoryScreen
import com.basira.app.ui.screens.ScanScreen
import com.basira.app.ui.screens.VaultScreen
import com.basira.app.ui.theme.TactileSovereignTheme

private enum class AppTab(
    val labelAr: String,
    val labelEn: String,
    val speechAr: String,
    val speechEn: String,
    val icon: ImageVector
) {
    SCAN("مسح", "Scan", "شاشة المسح المباشر", "Live scan screen", Icons.Rounded.CenterFocusStrong),
    CONVERT("تحويل", "Convert", "شاشة تحويل العملات", "Currency converter", Icons.Rounded.CurrencyExchange),
    DIRECTORY("العملات", "Currencies", "دليل العملات العالمية", "World currency directory", Icons.Rounded.Public),
    VAULT("خزنتي", "Vault", "خزنتي والإعدادات", "My Vault and settings", Icons.Rounded.AccountBalanceWallet)
}

/**
 * MainActivity — launches straight into the 100% offline live banknote scanner
 * with zero login friction, Tactile Sovereign high-contrast UI, and 4 streamlined tabs.
 */
class MainActivity : ComponentActivity() {
    private lateinit var feedback: AccessibilityFeedback
    private lateinit var catalog: CurrencyCatalog
    private lateinit var vault: BanknoteVault
    private lateinit var cameraSource: CameraFrameSource
    private lateinit var cashCounter: CashCounter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        feedback = AccessibilityFeedback(this)
        catalog = CurrencyCatalog(SharedPrefsRateStore(this))
        vault = BanknoteVault(
            catalog = catalog,
            sampleRepo = SharedPrefsSampleRepository(SampleStore(this)),
            ocrEngine = MlKitOnDeviceOcrEngine(),
            egyptianNeuralDetector = EgyptianYoloOnnxDetector(this)
        )
        cameraSource = CameraFrameSource(this)
        cashCounter = CashCounter(catalog)

        setContent {
            var voiceLanguage by remember { mutableStateOf(feedback.language) }
            val layoutDir = if (voiceLanguage == VoiceLanguage.ARABIC) LayoutDirection.Rtl else LayoutDirection.Ltr

            CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
                TactileSovereignTheme {
                    BasiraRoot(
                        voiceLanguage = voiceLanguage,
                        onSetLanguage = { lang ->
                            voiceLanguage = lang
                            feedback.setLanguage(lang)
                            feedback.sayBilingual(
                                "تم تفعيل الصوت العربي",
                                "English voice activated"
                            )
                        }
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        cameraSource.shutdown()
        vault.close()
        feedback.shutdown()
        super.onDestroy()
    }

    @Composable
    private fun BasiraRoot(
        voiceLanguage: VoiceLanguage,
        onSetLanguage: (VoiceLanguage) -> Unit
    ) {
        val isAr = voiceLanguage == VoiceLanguage.ARABIC
        var activeTab by remember { mutableStateOf(AppTab.SCAN) }
        var convertFromCode by remember { mutableStateOf("USD") }
        var convertToCode by remember { mutableStateOf("EGP") }

        Scaffold(
            bottomBar = {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    for (tab in AppTab.entries) {
                        val selected = activeTab == tab
                        val label = if (isAr) tab.labelAr else tab.labelEn
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                if (activeTab != tab) {
                                    activeTab = tab
                                    feedback.sayBilingual(tab.speechAr, tab.speechEn)
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = label) },
                            label = {
                                Text(
                                    text = label,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        )
                    }
                }
            }
        ) { innerPadding ->
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                color = MaterialTheme.colorScheme.background
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    when (activeTab) {
                        AppTab.SCAN -> ScanScreen(
                            vault = vault,
                            cameraSource = cameraSource,
                            feedback = feedback,
                            cashCounter = cashCounter,
                            voiceLanguage = voiceLanguage,
                            onToggleLanguage = {
                                val next = if (voiceLanguage == VoiceLanguage.ARABIC) VoiceLanguage.ENGLISH else VoiceLanguage.ARABIC
                                onSetLanguage(next)
                            }
                        )
                        AppTab.CONVERT -> ConvertScreen(
                            catalog = catalog,
                            feedback = feedback,
                            voiceLanguage = voiceLanguage,
                            initialFromCode = convertFromCode,
                            initialToCode = convertToCode
                        )
                        AppTab.DIRECTORY -> CurrencyDirectoryScreen(
                            catalog = catalog,
                            feedback = feedback,
                            voiceLanguage = voiceLanguage,
                            onQuickConvert = { cur ->
                                convertFromCode = cur.code
                                convertToCode = if (cur.code == "EGP") "USD" else "EGP"
                                activeTab = AppTab.CONVERT
                                feedback.sayBilingual(
                                    "تحويل ${cur.nameAr}",
                                    "Convert ${cur.nameEn}"
                                )
                            }
                        )
                        AppTab.VAULT -> VaultScreen(
                            catalog = catalog,
                            vault = vault,
                            feedback = feedback,
                            voiceLanguage = voiceLanguage,
                            onSetLanguage = onSetLanguage
                        )
                    }
                }
            }
        }
    }
}
