package com.basira.app.accessibility

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import com.basira.app.recognition.RecognitionResult
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

enum class VoiceLanguage(val code: String, val labelAr: String, val labelEn: String) {
    ARABIC("ar", "العربية", "Arabic"),
    ENGLISH("en", "English", "English")
}

object HapticPatternGenerator {
    fun patternForDenomination(denomination: Double?): LongArray {
        if (denomination == null) return longArrayOf(0, 110)
        if (denomination <= 0.30) return longArrayOf(0, 40)                    // 25 Piastres
        if (denomination <= 0.60) return longArrayOf(0, 45, 70, 45)            // 50 Piastres
        val d = denomination.roundToLong()
        return when {
            d <= 1L -> longArrayOf(0, 75)                                      // 1 short
            d <= 2L -> longArrayOf(0, 65, 65, 65)                              // 2 crisp pulses (2 EGP coin)
            d <= 5L -> longArrayOf(0, 150)                                     // 1 medium
            d <= 10L -> longArrayOf(0, 75, 90, 75)                             // 2 short
            d <= 20L -> longArrayOf(0, 150, 100, 150)                          // 2 medium
            d <= 50L -> longArrayOf(0, 260, 100, 75)                           // 1 long + 1 short
            d <= 100L -> longArrayOf(0, 260, 90, 75, 90, 75)                   // 1 long + 2 short
            d <= 200L -> longArrayOf(0, 260, 120, 260)                         // 2 long
            else -> longArrayOf(0, 260, 100, 260, 100, 260)                    // 3 long (500+)
        }
    }

    fun errorPattern(): LongArray = longArrayOf(0, 80, 60, 80)
    fun counterAddPattern(): LongArray = longArrayOf(0, 50, 60, 95)
    fun teachSuccessPattern(): LongArray = longArrayOf(0, 90, 70, 140)

    fun formatRecognitionSpeech(result: RecognitionResult, language: VoiceLanguage): String {
        return when (language) {
            VoiceLanguage.ARABIC -> {
                val mainAr = result.displayLabelAr ?: run {
                    val denomPart = if (result.denominationText.isNotBlank()) "${result.denominationText} " else ""
                    "$denomPart${result.currencyNameAr}"
                }
                val editionPart = if (!result.editionNoteAr.isNullOrBlank()) "، ${result.editionNoteAr}" else ""
                val egpPart = if (result.egpEquivalent != null && result.currencyCode != "EGP") {
                    val eq = formatAmount(result.egpEquivalent)
                    ". تساوي تقريباً $eq جنيه مصري"
                } else ""
                val runnerPart = if (!result.runnerUp.isNullOrBlank()) ". وممكن تكون ${result.runnerUp}" else ""
                "$mainAr$editionPart، ${result.countryAr}$egpPart$runnerPart"
            }
            VoiceLanguage.ENGLISH -> {
                val mainEn = result.displayLabelEn ?: run {
                    val denomPart = if (result.denominationText.isNotBlank()) "${result.denominationText} " else ""
                    "$denomPart${result.currencyNameEn}"
                }
                val editionPart = if (!result.editionNoteEn.isNullOrBlank()) ", ${result.editionNoteEn}" else ""
                val egpPart = if (result.egpEquivalent != null && result.currencyCode != "EGP") {
                    val eq = formatAmount(result.egpEquivalent)
                    ". Approximately $eq Egyptian Pounds"
                } else ""
                "$mainEn$editionPart, ${result.countryEn}$egpPart"
            }
        }
    }

    fun formatAmount(v: Double): String {
        return if (v >= 100.0) {
            "%,.0f".format(Locale.US, v)
        } else {
            "%,.2f".format(Locale.US, v)
        }
    }
}

/**
 * Deepened AccessibilityFeedback (v2.3):
 * - Plays 32 bundled studio-recorded NATURAL HUMAN VOICE audio clips (res/raw/voice_*.m4a)
 *   for ALL Egyptian banknotes (paper & polymer) AND Egyptian metal coins (25pt, 50pt, 1 & 2 EGP).
 * - For foreign currencies & custom converter amounts, selects the highest-quality offline
 *   human/neural voice installed on the device.
 */
class AccessibilityFeedback(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("basira_a11y_v2", Context.MODE_PRIVATE)
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var mediaPlayer: MediaPlayer? = null
    private val tone: ToneGenerator? = try {
        ToneGenerator(AudioManager.STREAM_MUSIC, 60)
    } catch (_: Exception) {
        null
    }

    var language: VoiceLanguage = loadLanguage()
        private set

    var hapticsEnabled: Boolean = prefs.getBoolean(KEY_HAPTICS, true)
        private set

    var autoLiveScanEnabled: Boolean = prefs.getBoolean(KEY_AUTO_LIVE_SCAN, true)
        private set

    init {
        try {
            tts = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    applyBestHumanVoice(language)
                    tts?.setSpeechRate(0.98f)
                    tts?.setPitch(1.0f)
                    ttsReady = true
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun loadLanguage(): VoiceLanguage {
        val code = prefs.getString(KEY_LANG, VoiceLanguage.ARABIC.code)
        return if (code == VoiceLanguage.ENGLISH.code) VoiceLanguage.ENGLISH else VoiceLanguage.ARABIC
    }

    private fun applyBestHumanVoice(lang: VoiceLanguage) {
        val engine = tts ?: return
        val targetLocale = when (lang) {
            VoiceLanguage.ARABIC -> Locale.forLanguageTag("ar-EG")
            VoiceLanguage.ENGLISH -> Locale.US
        }
        try {
            val voices = engine.voices
            if (voices != null && voices.isNotEmpty()) {
                val langPrefix = targetLocale.language
                val bestOffline = voices
                    .filter { v ->
                        v.locale?.language.equals(langPrefix, ignoreCase = true) &&
                            !v.isNetworkConnectionRequired &&
                            (v.features == null || !v.features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))
                    }
                    .sortedWith(
                        compareByDescending<Voice> { it.quality }
                            .thenByDescending { it.locale?.country.equals(targetLocale.country, ignoreCase = true) }
                            .thenByDescending { it.name.contains("local", ignoreCase = true) || it.name.contains("neural", ignoreCase = true) || it.name.contains("wavenet", ignoreCase = true) }
                    )
                    .firstOrNull()
                if (bestOffline != null) {
                    engine.voice = bestOffline
                    return
                }
            }
        } catch (_: Exception) {
        }
        val r = engine.setLanguage(targetLocale)
        if (lang == VoiceLanguage.ARABIC && (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED)) {
            engine.setLanguage(Locale.forLanguageTag("ar"))
        }
    }

    private fun playHumanClip(rawResId: Int): Boolean {
        return try {
            stopCurrentAudio()
            val mp = MediaPlayer()
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            val afd = appContext.resources.openRawResourceFd(rawResId) ?: return false
            mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            afd.close()
            mp.setOnCompletionListener { player ->
                try { player.release() } catch (_: Exception) {}
                if (mediaPlayer === player) mediaPlayer = null
            }
            mp.prepare()
            mp.start()
            mediaPlayer = mp
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun stopCurrentAudio() {
        try { tts?.stop() } catch (_: Exception) {}
        try {
            mediaPlayer?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
            mediaPlayer = null
        } catch (_: Exception) {
        }
    }

    private fun rawId(name: String): Int? {
        val id = appContext.resources.getIdentifier(name, "raw", appContext.packageName)
        return if (id != 0) id else null
    }

    private fun humanClipForRecognition(result: RecognitionResult): Int? {
        if (result.currencyCode != "EGP") return null
        val d = result.denomination ?: return null
        val isPolymer = (result.editionNoteEn?.contains("Polymer", ignoreCase = true) == true) ||
            (result.editionNoteAr?.contains("بوليمر") == true)
        val isMetalCoin = (result.editionNoteEn?.contains("Metal Coin", ignoreCase = true) == true) ||
            (result.editionNoteAr?.contains("معدنية") == true)

        val clipName = if (isMetalCoin) {
            when (language) {
                VoiceLanguage.ARABIC -> when {
                    abs(d - 0.25) < 0.001 -> "voice_ar_egp_coin_025"
                    abs(d - 0.50) < 0.001 -> "voice_ar_egp_coin_050"
                    abs(d - 1.0) < 0.001 -> "voice_ar_egp_coin_1"
                    abs(d - 2.0) < 0.001 -> "voice_ar_egp_coin_2"
                    else -> null
                }
                VoiceLanguage.ENGLISH -> when {
                    abs(d - 0.25) < 0.001 -> "voice_en_egp_coin_025"
                    abs(d - 0.50) < 0.001 -> "voice_en_egp_coin_050"
                    abs(d - 1.0) < 0.001 -> "voice_en_egp_coin_1"
                    abs(d - 2.0) < 0.001 -> "voice_en_egp_coin_2"
                    else -> null
                }
            }
        } else {
            when (language) {
                VoiceLanguage.ARABIC -> when {
                    abs(d - 0.25) < 0.001 -> "voice_ar_egp_025"
                    abs(d - 0.50) < 0.001 -> "voice_ar_egp_050"
                    abs(d - 1.0) < 0.001 -> "voice_ar_egp_1"
                    abs(d - 2.0) < 0.001 -> "voice_ar_egp_coin_2"
                    abs(d - 5.0) < 0.001 -> "voice_ar_egp_5"
                    abs(d - 10.0) < 0.001 -> if (isPolymer) "voice_ar_egp_10_polymer" else "voice_ar_egp_10_paper"
                    abs(d - 20.0) < 0.001 -> if (isPolymer) "voice_ar_egp_20_polymer" else "voice_ar_egp_20_paper"
                    abs(d - 50.0) < 0.001 -> "voice_ar_egp_50"
                    abs(d - 100.0) < 0.001 -> "voice_ar_egp_100"
                    abs(d - 200.0) < 0.001 -> "voice_ar_egp_200"
                    else -> null
                }
                VoiceLanguage.ENGLISH -> when {
                    abs(d - 0.25) < 0.001 -> "voice_en_egp_025"
                    abs(d - 0.50) < 0.001 -> "voice_en_egp_050"
                    abs(d - 1.0) < 0.001 -> "voice_en_egp_1"
                    abs(d - 2.0) < 0.001 -> "voice_en_egp_coin_2"
                    abs(d - 5.0) < 0.001 -> "voice_en_egp_5"
                    abs(d - 10.0) < 0.001 -> "voice_en_egp_10"
                    abs(d - 20.0) < 0.001 -> "voice_en_egp_20"
                    abs(d - 50.0) < 0.001 -> "voice_en_egp_50"
                    abs(d - 100.0) < 0.001 -> "voice_en_egp_100"
                    abs(d - 200.0) < 0.001 -> "voice_en_egp_200"
                    else -> null
                }
            }
        }
        return clipName?.let { rawId(it) }
    }

    fun setLanguage(lang: VoiceLanguage) {
        language = lang
        prefs.edit().putString(KEY_LANG, lang.code).apply()
        if (ttsReady) applyBestHumanVoice(lang)
    }

    fun setHapticsEnabled(enabled: Boolean) {
        hapticsEnabled = enabled
        prefs.edit().putBoolean(KEY_HAPTICS, enabled).apply()
    }

    fun setAutoLiveScanEnabled(enabled: Boolean) {
        autoLiveScanEnabled = enabled
        prefs.edit().putBoolean(KEY_AUTO_LIVE_SCAN, enabled).apply()
    }

    fun say(text: String) {
        try {
            stopCurrentAudio()
            if (ttsReady && text.isNotBlank()) {
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "basira_${System.currentTimeMillis()}")
            }
        } catch (_: Exception) {
        }
    }

    fun sayBilingual(ar: String, en: String) {
        say(if (language == VoiceLanguage.ARABIC) ar else en)
    }

    fun announceRecognition(result: RecognitionResult) {
        val clipId = humanClipForRecognition(result)
        val playedHuman = if (clipId != null) playHumanClip(clipId) else false
        if (!playedHuman) {
            say(HapticPatternGenerator.formatRecognitionSpeech(result, language))
        }
        beepSuccess()
        if (hapticsEnabled) {
            vibrateWaveform(HapticPatternGenerator.patternForDenomination(result.denomination))
        }
    }

    fun announceFailure(ar: String, en: String) {
        val clipId = if (language == VoiceLanguage.ARABIC) rawId("voice_ar_retry") else rawId("voice_en_retry")
        val played = if (clipId != null) playHumanClip(clipId) else false
        if (!played) sayBilingual(ar, en)
        beepFail()
        if (hapticsEnabled) {
            vibrateWaveform(HapticPatternGenerator.errorPattern())
        }
    }

    fun announceCounterAdded(ar: String, en: String) {
        val clipId = if (language == VoiceLanguage.ARABIC) rawId("voice_ar_added_counter") else null
        val played = if (clipId != null) playHumanClip(clipId) else false
        if (!played) sayBilingual(ar, en)
        beepCounter()
        if (hapticsEnabled) {
            vibrateWaveform(HapticPatternGenerator.counterAddPattern())
        }
    }

    fun announceTeachSuccess(ar: String, en: String) {
        sayBilingual(ar, en)
        beepSuccess()
        if (hapticsEnabled) {
            vibrateWaveform(HapticPatternGenerator.teachSuccessPattern())
        }
    }

    fun testDenominationHaptic(denomination: Double) {
        if (hapticsEnabled) {
            vibrateWaveform(HapticPatternGenerator.patternForDenomination(denomination))
        }
        val clipName = when (denomination.roundToLong()) {
            10L -> if (language == VoiceLanguage.ARABIC) "voice_ar_egp_10_polymer" else "voice_en_egp_10"
            50L -> if (language == VoiceLanguage.ARABIC) "voice_ar_egp_50" else "voice_en_egp_50"
            100L -> if (language == VoiceLanguage.ARABIC) "voice_ar_egp_100" else "voice_en_egp_100"
            200L -> if (language == VoiceLanguage.ARABIC) "voice_ar_egp_200" else "voice_en_egp_200"
            else -> null
        }
        val clip = clipName?.let { rawId(it) }
        if (clip == null || !playHumanClip(clip)) {
            sayBilingual("نبضة فئة ${denomination.toLong()} جنيه", "Haptic pulse for ${denomination.toLong()}")
        }
    }

    fun beepSuccess() {
        try { tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 110) } catch (_: Exception) {}
    }

    fun beepCounter() {
        try { tone?.startTone(ToneGenerator.TONE_PROP_ACK, 90) } catch (_: Exception) {}
    }

    fun beepFail() {
        try { tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 220) } catch (_: Exception) {}
    }

    fun vibrateWaveform(pattern: LongArray) {
        try {
            val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
                (appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (Build.VERSION.SDK_INT >= 26) {
                v?.vibrate(VibrationEffect.createWaveform(pattern, -1))
            } else {
                @Suppress("DEPRECATION")
                v?.vibrate(pattern, -1)
            }
        } catch (_: Exception) {
        }
    }

    fun shutdown() {
        stopCurrentAudio()
        try { tts?.shutdown() } catch (_: Exception) {}
        try { tone?.release() } catch (_: Exception) {}
    }

    companion object {
        private const val KEY_LANG = "voice_language"
        private const val KEY_HAPTICS = "haptics_enabled"
        private const val KEY_AUTO_LIVE_SCAN = "auto_live_scan"
    }
}
