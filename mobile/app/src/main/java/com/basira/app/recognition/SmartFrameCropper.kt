package com.basira.app.recognition

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Detected bounding box (normalized 0..1) of a banknote or metal coin in the camera frame,
 * driving Samsung-style live animated tracking brackets, smooth auto-zoom, and smart auto-crop.
 */
data class SubjectRoi(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val areaFraction: Float,
    val shouldAutoCrop: Boolean,
    val shouldAutoZoom: Boolean,
    val suggestedZoomMultiplier: Float,
    val isBanknoteShaped: Boolean = true
) {
    val widthFraction: Float get() = (right - left).coerceAtLeast(0f)
    val heightFraction: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
}

/**
 * Pure-Kotlin smart subject locator, auto-cropper, Samsung-style auto-zoom advisor,
 * and capture preview enhancer (v2.4).
 */
object SmartFrameCropper {

    private const val GRID_W = 80
    private const val GRID_H = 60

    fun detectRoi(bitmap: Bitmap): SubjectRoi? {
        val scaled = Bitmap.createScaledBitmap(bitmap, GRID_W, GRID_H, true)
        val px = IntArray(GRID_W * GRID_H)
        scaled.getPixels(px, 0, GRID_W, 0, 0, GRID_W, GRID_H)
        if (scaled !== bitmap) scaled.recycle()
        return detectRoiFromPixels(px, GRID_W, GRID_H)
    }

    fun detectRoiFromPixels(argb: IntArray, w: Int, h: Int): SubjectRoi? {
        if (w < 16 || h < 16 || argb.size < w * h) return null

        var bgR = 0L
        var bgG = 0L
        var bgB = 0L
        var bgCount = 0
        for (y in 0 until h) {
            for (x in 0 until w) {
                if (x < 2 || x >= w - 2 || y < 2 || y >= h - 2) {
                    val c = argb[y * w + x]
                    bgR += (c shr 16) and 0xFF
                    bgG += (c shr 8) and 0xFF
                    bgB += c and 0xFF
                    bgCount++
                }
            }
        }
        val mR = (bgR / bgCount.coerceAtLeast(1)).toInt()
        val mG = (bgG / bgCount.coerceAtLeast(1)).toInt()
        val mB = (bgB / bgCount.coerceAtLeast(1)).toInt()

        val luma = IntArray(w * h)
        for (i in 0 until w * h) {
            val c = argb[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            luma[i] = (r * 299 + g * 587 + b * 114) / 1000
        }

        // Adaptive contrast + gradient energy map (handles wood, skin, fabric, and dim backgrounds)
        val energy = FloatArray(w * h)
        var eSum = 0.0
        var eSq = 0.0
        var eCnt = 0
        for (y in 2 until h - 2) {
            val row = y * w
            for (x in 2 until w - 2) {
                val c = argb[row + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val colorDist = abs(r - mR) + abs(g - mG) + abs(b - mB)
                val gx = abs(luma[row + x + 1] - luma[row + x - 1])
                val gy = abs(luma[row + x + w] - luma[row + x - w])
                val e = colorDist + (gx + gy) * 1.25f
                energy[row + x] = e
                eSum += e
                eSq += e * e
                eCnt++
            }
        }
        val meanE = if (eCnt > 0) (eSum / eCnt).toFloat() else 45f
        val stdE = if (eCnt > 0) kotlin.math.sqrt(((eSq / eCnt) - meanE * meanE).coerceAtLeast(0.0)).toFloat() else 20f
        val adaptiveThresh = (meanE + stdE * 0.55f).coerceIn(38f, 115f)

        val rawMask = BooleanArray(w * h)
        for (y in 2 until h - 2) {
            val row = y * w
            for (x in 2 until w - 2) {
                if (energy[row + x] >= adaptiveThresh) rawMask[row + x] = true
            }
        }
        // Light 3x3 neighbor filter to disconnect thin background noise from the banknote
        val mask = BooleanArray(w * h)
        var fgCount = 0
        for (y in 3 until h - 3) {
            val row = y * w
            for (x in 3 until w - 3) {
                if (!rawMask[row + x]) continue
                var nb = 0
                if (rawMask[row + x - 1]) nb++
                if (rawMask[row + x + 1]) nb++
                if (rawMask[row + x - w]) nb++
                if (rawMask[row + x + w]) nb++
                if (nb >= 2) {
                    mask[row + x] = true
                    fgCount++
                }
            }
        }

        if (fgCount < (w * h * 0.015f).toInt()) {
            // Smart center fallback so camera still auto-crops busy scenes cleanly
            return SubjectRoi(
                left = 0.12f, top = 0.14f, right = 0.88f, bottom = 0.86f,
                areaFraction = 0.55f, shouldAutoCrop = true, shouldAutoZoom = false,
                suggestedZoomMultiplier = 1.0f, isBanknoteShaped = false
            )
        }

        val visited = BooleanArray(w * h)
        val queue = IntArray(w * h)
        var bestArea = 0
        var bestMinX = w
        var bestMinY = h
        var bestMaxX = 0
        var bestMaxY = 0

        for (start in mask.indices) {
            if (!mask[start] || visited[start]) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            visited[start] = true

            var area = 0
            var minX = w
            var minY = h
            var maxX = 0
            var maxY = 0

            while (head < tail) {
                val idx = queue[head++]
                val x = idx % w
                val y = idx / w
                area++
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y

                if (x > 0 && mask[idx - 1] && !visited[idx - 1]) { visited[idx - 1] = true; queue[tail++] = idx - 1 }
                if (x + 1 < w && mask[idx + 1] && !visited[idx + 1]) { visited[idx + 1] = true; queue[tail++] = idx + 1 }
                if (y > 0 && mask[idx - w] && !visited[idx - w]) { visited[idx - w] = true; queue[tail++] = idx - w }
                if (y + 1 < h && mask[idx + w] && !visited[idx + w]) { visited[idx + w] = true; queue[tail++] = idx + w }
            }

            if (area > bestArea) {
                bestArea = area
                bestMinX = minX
                bestMinY = minY
                bestMaxX = maxX
                bestMaxY = maxY
            }
        }

        if (bestArea < (w * h * 0.02f).toInt()) return null

        val left = (bestMinX.toFloat() / w).coerceIn(0f, 1f)
        val top = (bestMinY.toFloat() / h).coerceIn(0f, 1f)
        val right = ((bestMaxX + 1).toFloat() / w).coerceIn(0f, 1f)
        val bottom = ((bestMaxY + 1).toFloat() / h).coerceIn(0f, 1f)

        val bw = (right - left).coerceAtLeast(0.01f)
        val bh = (bottom - top).coerceAtLeast(0.01f)
        val areaFraction = bw * bh

        // Compute real pixel aspect ratio of detected object
        val pxW = (bestMaxX - bestMinX + 1).toFloat()
        val pxH = (bestMaxY - bestMinY + 1).toFloat().coerceAtLeast(1f)
        val aspect = max(pxW, pxH) / min(pxW, pxH).coerceAtLeast(1f)
        val isBanknoteShaped = aspect in 1.25f..3.1f

        val shouldAutoCrop = areaFraction in 0.015f..0.88f && (bw < 0.94f || bh < 0.94f)

        // Samsung QR-style auto-zoom: smoothly zoom in whenever subject fills < 42% area & < 68% span
        val maxSpan = max(bw, bh)
        val shouldAutoZoom = areaFraction in 0.02f..0.42f && maxSpan < 0.68f
        val suggestedZoom = if (shouldAutoZoom) {
            val targetSpan = 0.76f
            (targetSpan / maxSpan.coerceAtLeast(0.18f)).coerceIn(1.30f, 3.4f)
        } else {
            1.0f
        }

        return SubjectRoi(
            left = left,
            top = top,
            right = right,
            bottom = bottom,
            areaFraction = areaFraction,
            shouldAutoCrop = shouldAutoCrop,
            shouldAutoZoom = shouldAutoZoom,
            suggestedZoomMultiplier = suggestedZoom,
            isBanknoteShaped = isBanknoteShaped
        )
    }

    fun cropAndEnhance(bitmap: Bitmap, roi: SubjectRoi): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val padX = (roi.widthFraction * 0.12f).coerceAtLeast(0.025f)
        val padY = (roi.heightFraction * 0.12f).coerceAtLeast(0.025f)

        val x0 = ((roi.left - padX) * w).toInt().coerceIn(0, w - 1)
        val y0 = ((roi.top - padY) * h).toInt().coerceIn(0, h - 1)
        val x1 = ((roi.right + padX) * w).toInt().coerceIn(x0 + 1, w)
        val y1 = ((roi.bottom + padY) * h).toInt().coerceIn(y0 + 1, h)

        val cw = (x1 - x0).coerceAtLeast(16)
        val ch = (y1 - y0).coerceAtLeast(16)
        val cropped = Bitmap.createBitmap(bitmap, x0, y0, cw, ch)

        val maxDim = max(cw, ch)
        val targetMax = 960
        val resized = if (maxDim < targetMax) {
            val scale = min(2.8f, targetMax.toFloat() / maxDim)
            val nw = (cw * scale).toInt().coerceAtLeast(32)
            val nh = (ch * scale).toInt().coerceAtLeast(32)
            val up = Bitmap.createScaledBitmap(cropped, nw, nh, true)
            if (cropped !== bitmap) cropped.recycle()
            up
        } else {
            cropped
        }

        val enhanced = applyAutoContrast(resized)
        if (enhanced !== resized && resized !== bitmap) {
            try { resized.recycle() } catch (_: Exception) {}
        }
        return enhanced
    }

    /**
     * Produces a crisp, memory-light thumbnail (~440px max edge) of the cropped banknote/coin
     * to display in the Samsung-style pop-up reveal card.
     */
    fun createPreviewThumbnail(bitmap: Bitmap, roi: SubjectRoi?): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val cropped = if (roi != null && roi.shouldAutoCrop) {
            val padX = (roi.widthFraction * 0.08f).coerceAtLeast(0.02f)
            val padY = (roi.heightFraction * 0.08f).coerceAtLeast(0.02f)
            val x0 = ((roi.left - padX) * w).toInt().coerceIn(0, w - 1)
            val y0 = ((roi.top - padY) * h).toInt().coerceIn(0, h - 1)
            val x1 = ((roi.right + padX) * w).toInt().coerceIn(x0 + 1, w)
            val y1 = ((roi.bottom + padY) * h).toInt().coerceIn(y0 + 1, h)
            Bitmap.createBitmap(bitmap, x0, y0, (x1 - x0).coerceAtLeast(16), (y1 - y0).coerceAtLeast(16))
        } else {
            bitmap
        }
        val maxDim = max(cropped.width, cropped.height).coerceAtLeast(1)
        val scale = min(1.0f, 440f / maxDim)
        val nw = (cropped.width * scale).toInt().coerceAtLeast(32)
        val nh = (cropped.height * scale).toInt().coerceAtLeast(32)
        val scaled = Bitmap.createScaledBitmap(cropped, nw, nh, true)
        val thumb = if (scaled === bitmap) scaled.copy(Bitmap.Config.ARGB_8888, false) else scaled
        if (cropped !== bitmap && cropped !== thumb && cropped !== scaled) cropped.recycle()
        return thumb
    }

    fun applyAutoContrast(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)

        val hist = IntArray(256)
        val step = max(1, (w * h) / 12000)
        var sampled = 0
        var i = 0
        while (i < px.size) {
            val c = px[i]
            val lum = (((c shr 16) and 0xFF) * 299 + ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
            hist[lum.coerceIn(0, 255)]++
            sampled++
            i += step
        }

        val lowTarget = (sampled * 0.02f).toInt()
        val highTarget = (sampled * 0.98f).toInt()
        var acc = 0
        var low = 0
        var high = 255
        for (v in 0..255) {
            acc += hist[v]
            if (acc >= lowTarget) { low = v; break }
        }
        acc = 0
        for (v in 0..255) {
            acc += hist[v]
            if (acc >= highTarget) { high = v; break }
        }

        val span = high - low
        if (span >= 195 || span <= 24) return src

        val lut = IntArray(256) { v ->
            (((v - low) * 255f) / span).toInt().coerceIn(0, 255)
        }
        for (k in px.indices) {
            val c = px[k]
            val r = lut[(c shr 16) and 0xFF]
            val g = lut[(c shr 8) and 0xFF]
            val b = lut[c and 0xFF]
            px[k] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }
}
