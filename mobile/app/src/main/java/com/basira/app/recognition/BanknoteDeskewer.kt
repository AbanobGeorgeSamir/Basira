package com.basira.app.recognition

import android.graphics.Bitmap
import android.graphics.Matrix
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

data class DeskewResult(
    val bitmap: Bitmap,
    val angleDegrees: Float,
    val wasDeskewed: Boolean
)

/**
 * Orientation-invariant PCA (2nd-order central image moments) banknote auto-deskewer.
 * Estimates the principal axis angle of a banknote foreground against the border background
 * and straightens any diagonal, sideways, or tilted bill (-90°..+90°) so blind users never
 * need to manually align the paper or camera.
 */
object BanknoteDeskewer {

    private const val SAMPLE_W = 80
    private const val SAMPLE_H = 60
    private const val MIN_ROTATE_DEG = 6f

    fun estimateAngleDegrees(bitmap: Bitmap): Float {
        val scaled = if (bitmap.width != SAMPLE_W || bitmap.height != SAMPLE_H) {
            Bitmap.createScaledBitmap(bitmap, SAMPLE_W, SAMPLE_H, true)
        } else {
            bitmap
        }
        val px = IntArray(SAMPLE_W * SAMPLE_H)
        scaled.getPixels(px, 0, SAMPLE_W, 0, 0, SAMPLE_W, SAMPLE_H)
        if (scaled !== bitmap) {
            try { scaled.recycle() } catch (_: Exception) {}
        }

        // Estimate border background RGB
        var bgR = 0.0
        var bgG = 0.0
        var bgB = 0.0
        var bgN = 0
        for (y in 0 until SAMPLE_H) {
            for (x in 0 until SAMPLE_W) {
                if (x < 2 || x >= SAMPLE_W - 2 || y < 2 || y >= SAMPLE_H - 2) {
                    val c = px[y * SAMPLE_W + x]
                    bgR += (c shr 16) and 0xFF
                    bgG += (c shr 8) and 0xFF
                    bgB += c and 0xFF
                    bgN++
                }
            }
        }
        if (bgN == 0) return 0f
        bgR /= bgN
        bgG /= bgN
        bgB /= bgN

        // Compute foreground centroid (m00, m10, m01)
        var m00 = 0.0
        var m10 = 0.0
        var m01 = 0.0
        val mask = BooleanArray(SAMPLE_W * SAMPLE_H)
        for (y in 2 until SAMPLE_H - 2) {
            val row = y * SAMPLE_W
            for (x in 2 until SAMPLE_W - 2) {
                val c = px[row + x]
                val dr = ((c shr 16) and 0xFF) - bgR
                val dg = ((c shr 8) and 0xFF) - bgG
                val db = (c and 0xFF) - bgB
                val dist = hypot(hypot(dr, dg), db)
                if (dist > 34.0) {
                    mask[row + x] = true
                    m00 += 1.0
                    m10 += x.toDouble()
                    m01 += y.toDouble()
                }
            }
        }
        // Require a meaningful foreground region (between 6% and 88% of interior)
        val totalInterior = (SAMPLE_W - 4) * (SAMPLE_H - 4)
        if (m00 < totalInterior * 0.06 || m00 > totalInterior * 0.88) return 0f

        val cx = m10 / m00
        val cy = m01 / m00

        // 2nd-order central moments
        var mu20 = 0.0
        var mu02 = 0.0
        var mu11 = 0.0
        for (y in 2 until SAMPLE_H - 2) {
            val row = y * SAMPLE_W
            val dy = y - cy
            for (x in 2 until SAMPLE_W - 2) {
                if (mask[row + x]) {
                    val dx = x - cx
                    mu20 += dx * dx
                    mu02 += dy * dy
                    mu11 += dx * dy
                }
            }
        }

        // Check eccentricity so we only deskew elongated banknotes (not round coins)
        val trace = mu20 + mu02
        val diff = mu20 - mu02
        val disc = hypot(diff, 2.0 * mu11)
        val lambda1 = (trace + disc) * 0.5
        val lambda2 = ((trace - disc) * 0.5).coerceAtLeast(1e-6)
        val axisRatio = kotlin.math.sqrt(lambda1 / lambda2)
        if (axisRatio < 1.32) return 0f

        val rad = 0.5 * atan2(2.0 * mu11, diff)
        var deg = Math.toDegrees(rad).toFloat()
        while (deg > 90f) deg -= 180f
        while (deg < -90f) deg += 180f
        return deg
    }

    fun deskewIfNeeded(bitmap: Bitmap): DeskewResult {
        val angle = try { estimateAngleDegrees(bitmap) } catch (_: Throwable) { 0f }
        if (abs(angle) < MIN_ROTATE_DEG) {
            return DeskewResult(bitmap, 0f, false)
        }
        return try {
            val matrix = Matrix().apply { postRotate(-angle) }
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            DeskewResult(rotated, angle, true)
        } catch (_: Throwable) {
            DeskewResult(bitmap, 0f, false)
        }
    }
}
