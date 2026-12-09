package com.basira.app.recognition

import android.graphics.Bitmap
import kotlin.math.abs

/**
 * Real-time frame quality and orientation analyzer designed specifically for blind
 * and low-vision users who cannot visually verify lighting, focus, or paper alignment.
 */
enum class LightingStatus {
    TOO_DARK,
    GOOD,
    OVEREXPOSED
}

data class FrameQuality(
    val meanLuma: Float,
    val sharpnessScore: Float,
    val lighting: LightingStatus,
    val isBlurry: Boolean,
    val isPortraitSubject: Boolean,
    val guidanceAr: String?,
    val guidanceEn: String?
)

object FrameQualityAnalyzer {

    private const val SAMPLE_W = 96
    private const val SAMPLE_H = 72
    private const val LOW_LUMA_THRESHOLD = 48f
    private const val HIGH_LUMA_THRESHOLD = 238f
    private const val BLUR_SHARPNESS_THRESHOLD = 14f

    fun analyze(bitmap: Bitmap, roi: SubjectRoi? = null): FrameQuality {
        val scaled = if (bitmap.width != SAMPLE_W || bitmap.height != SAMPLE_H) {
            Bitmap.createScaledBitmap(bitmap, SAMPLE_W, SAMPLE_H, false)
        } else {
            bitmap
        }
        val pixels = IntArray(SAMPLE_W * SAMPLE_H)
        scaled.getPixels(pixels, 0, SAMPLE_W, 0, 0, SAMPLE_W, SAMPLE_H)
        if (scaled !== bitmap) {
            try { scaled.recycle() } catch (_: Exception) {}
        }

        val luma = FloatArray(pixels.size)
        var lumaSum = 0.0
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val y = 0.299f * r + 0.587f * g + 0.114f * b
            luma[i] = y
            lumaSum += y
        }
        val meanLuma = (lumaSum / pixels.size).toFloat()

        // Discrete Laplacian variance on interior pixels for motion-blur detection
        var lapSum = 0.0
        var lapSqSum = 0.0
        var count = 0
        for (y in 1 until SAMPLE_H - 1) {
            val row = y * SAMPLE_W
            for (x in 1 until SAMPLE_W - 1) {
                val idx = row + x
                val lap = 4f * luma[idx] -
                    luma[idx - 1] - luma[idx + 1] -
                    luma[idx - SAMPLE_W] - luma[idx + SAMPLE_W]
                val a = abs(lap)
                lapSum += a
                lapSqSum += (a * a)
                count++
            }
        }
        val meanLap = if (count > 0) (lapSum / count) else 0.0
        val variance = if (count > 0) (lapSqSum / count - meanLap * meanLap).coerceAtLeast(0.0) else 0.0
        val sharpness = kotlin.math.sqrt(variance).toFloat()

        val lighting = when {
            meanLuma < LOW_LUMA_THRESHOLD -> LightingStatus.TOO_DARK
            meanLuma > HIGH_LUMA_THRESHOLD -> LightingStatus.OVEREXPOSED
            else -> LightingStatus.GOOD
        }
        val isBlurry = sharpness < BLUR_SHARPNESS_THRESHOLD
        val isPortraitSubject = roi != null && (roi.heightFraction > roi.widthFraction * 1.15f)

        val (ar, en) = when {
            lighting == LightingStatus.TOO_DARK ->
                "الإضاءة ضعيفة — شغّل الفلاش أو قرّب من الضوء" to "Lighting is dim — turn on flash or move to light"
            lighting == LightingStatus.OVEREXPOSED ->
                "الضوء شديد جداً — أبعد الورقة قليلاً عن اللمبة" to "Too bright — tilt the note slightly away from glare"
            isBlurry ->
                "ثبّت يدك لحظة للتعرف الدقيق" to "Hold steady for a moment"
            else -> null to null
        }

        return FrameQuality(
            meanLuma = meanLuma,
            sharpnessScore = sharpness,
            lighting = lighting,
            isBlurry = isBlurry,
            isPortraitSubject = isPortraitSubject,
            guidanceAr = ar,
            guidanceEn = en
        )
    }
}
