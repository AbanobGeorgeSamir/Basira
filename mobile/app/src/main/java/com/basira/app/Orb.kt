package com.basira.app

import android.graphics.Bitmap
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * ORB recognition engine, faithful port of the JavaScript engine in the
 * original PWA (index.html). Same constants, same FAST-9 + BRIEF pipeline,
 * same seeded PAT pattern, same Hamming + ratio test + RANSAC similarity.
 *
 * Differences from the web version (documented, not silent):
 * - The web version re-extracts up to 3 video frames per scan. Here a scan
 *   uses one captured photo (a still image re-extracted 3 times would give
 *   the same result), so the 3-frame loop is a single extraction.
 * - The web crop for live video was 4:3 then 84% width. A captured photo is
 *   a still image, so the image branch (centre crop to 2:1) is used.
 */
data class Extracted(val n: Int, val pts: FloatArray, val des: IntArray)
data class Sample(val label: String, val n: Int, val pts: FloatArray, val des: IntArray)

object Orb {
    const val W = 400
    const val H = 200
    val PYR = doubleArrayOf(1.0, 1.0 / 1.4, 1.0 / 1.96)
    val KEEP = intArrayOf(260, 160, 100)
    const val BORDER = 18
    const val MIN_KP = 60
    const val MIN_INL = 12

    private val RX = intArrayOf(0, 1, 2, 3, 3, 3, 2, 1, 0, -1, -2, -3, -3, -3, -2, -1)
    private val RY = intArrayOf(-3, -3, -2, -1, 0, 1, 2, 3, 3, 3, 2, 1, 0, -1, -2, -3)

    /** PAT: 256 x [x1,y1,x2,y2], seeded exactly like the JS (seed 1234567, mulberry32). */
    val PAT: List<IntArray> = run {
        var a = 1234567
        fun r(): Double {
            a = a + 0x6D2B79F5
            var t = (a xor (a ushr 15)) * (1 or a)
            t = t + ((t xor (t ushr 7)) * (61 or t)) xor t
            return (t xor (t ushr 14)).toUInt().toDouble() / 4294967296.0
        }
        fun gs(): Int = ((r() + r() + r() + r() - 2.0) * 10.4).roundToInt()
        val p = mutableListOf<IntArray>()
        while (p.size < 256) {
            val q = intArrayOf(gs(), gs(), gs(), gs())
            if (q[0] * q[0] + q[1] * q[1] <= 225 && q[2] * q[2] + q[3] * q[3] <= 225 &&
                (q[0] != q[2] || q[1] != q[3])
            ) p.add(q)
        }
        p
    }

    /** Centre-crop to 2:1, resize to 400x200, grayscale, histogram equalisation. */
    fun grabGray(src: Bitmap): IntArray {
        val iw = src.width
        val ih = src.height
        val sw: Int
        val sh: Int
        if (iw.toDouble() / ih > 2.0) {
            sh = ih; sw = 2 * ih
        } else {
            sw = iw; sh = iw / 2
        }
        val cropped = Bitmap.createBitmap(src, (iw - sw) / 2, (ih - sh) / 2, sw, sh)
        val scaled = Bitmap.createScaledBitmap(cropped, W, H, true)
        if (cropped !== src) cropped.recycle()
        if (scaled !== cropped) cropped.recycle()
        val px = IntArray(W * H)
        scaled.getPixels(px, 0, W, 0, 0, W, H)
        if (scaled !== src) scaled.recycle()
        val g = IntArray(W * H)
        for (i in g.indices) {
            val c = px[i]
            val r = (c shr 16) and 0xFF
            val gg = (c shr 8) and 0xFF
            val b = c and 0xFF
            g[i] = (r * 299 + gg * 587 + b * 114) / 1000
        }
        // Histogram equalisation (same as JS).
        val hist = IntArray(256)
        for (v in g) hist[v]++
        var min = 0
        while (min < 255 && hist[min] == 0) min++
        val cmin = hist[min]
        val tot = (g.size - cmin).coerceAtLeast(1)
        val map = IntArray(256)
        var c = 0
        for (i in 0 until 256) {
            c += hist[i]
            map[i] = if (c <= cmin) 0 else ((c - cmin).toDouble() / tot * 255).roundToInt()
        }
        for (i in g.indices) g[i] = map[g[i]]
        return g
    }

    fun resize(g: IntArray, w: Int, h: Int, nw: Int, nh: Int): IntArray {
        val o = IntArray(nw * nh)
        val xr = (w - 1).toDouble() / (nw - 1).coerceAtLeast(1)
        val yr = (h - 1).toDouble() / (nh - 1).coerceAtLeast(1)
        for (y in 0 until nh) {
            val fy = y * yr
            val y0 = fy.toInt()
            val y1 = minOf(h - 1, y0 + 1)
            val wy = fy - y0
            for (x in 0 until nw) {
                val fx = x * xr
                val x0 = fx.toInt()
                val x1 = minOf(w - 1, x0 + 1)
                val wx = fx - x0
                o[y * nw + x] = (
                    g[y0 * w + x0] * (1 - wx) * (1 - wy) +
                        g[y0 * w + x1] * wx * (1 - wy) +
                        g[y1 * w + x0] * (1 - wx) * wy +
                        g[y1 * w + x1] * wx * wy
                    ).toInt()
            }
        }
        return o
    }

    fun blur3(g: IntArray, w: Int, h: Int): IntArray {
        val o = IntArray(g.size)
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            o[i] = (g[i - w - 1] + g[i - w] + g[i - w + 1] + g[i - 1] + g[i] + g[i + 1] +
                g[i + w - 1] + g[i + w] + g[i + w + 1]) / 9
        }
        return o
    }

    /** FAST-9 + non-maximum suppression. Returns (score, x, y) sorted by score desc. */
    fun detect(g: IntArray, w: Int, h: Int, t: Int = 18): List<Triple<Int, Int, Int>> {
        val off = IntArray(16) { RX[it] + RY[it] * w }
        val score = FloatArray(w * h)
        val out = mutableListOf<Triple<Int, Int, Int>>()
        for (y in BORDER until h - BORDER) for (x in BORDER until w - BORDER) {
            val i = y * w + x
            val p = g[i]
            val hi = p + t
            val lo = p - t
            var b = 0
            var d = 0
            for (k in 0 until 16 step 4) {
                val v = g[i + off[k]]
                if (v > hi) b++ else if (v < lo) d++
            }
            if (b < 3 && d < 3) continue
            var ok = false
            for (sg in 0 until 2) {
                if (ok) break
                var run = 0
                for (k in 0 until 32) {
                    val v = g[i + off[k and 15]]
                    val cond = if (sg == 0) v > hi else v < lo
                    if (cond) {
                        if (++run >= 9) { ok = true; break }
                    } else run = 0
                }
            }
            if (!ok) continue
            var sc = 0
            for (k in 0 until 16) sc += maxOf(0, kotlin.math.abs(g[i + off[k]] - p) - t)
            score[i] = (sc.takeIf { it != 0 } ?: 1).toFloat()
        }
        for (y in BORDER until h - BORDER) for (x in BORDER until w - BORDER) {
            val i = y * w + x
            val s = score[i]
            if (s == 0f) continue
            if (s < score[i - 1] || s < score[i + 1] || s < score[i - w] || s < score[i + w] ||
                s < score[i - w - 1] || s < score[i - w + 1] || s < score[i + w - 1] || s < score[i + w + 1]
            ) continue
            out.add(Triple(s.toInt(), x, y))
        }
        return out.sortedByDescending { it.first }
    }

    /** Orientation from moments + 256-bit BRIEF descriptor. */
    fun describe(sm: IntArray, w: Int, x: Int, y: Int): IntArray {
        var m10 = 0
        var m01 = 0
        for (dy in -15..15) for (dx in -15..15) {
            if (dx * dx + dy * dy > 225) continue
            val v = sm[(y + dy) * w + x + dx]
            m10 += dx * v
            m01 += dy * v
        }
        val th = atan2(m01.toDouble(), m10.toDouble())
        val c = cos(th)
        val s = sin(th)
        val d = IntArray(8)
        for (k in 0 until 256) {
            val q = PAT[k]
            val x1 = (c * q[0] - s * q[1]).roundToInt()
            val y1 = (s * q[0] + c * q[1]).roundToInt()
            val x2 = (c * q[2] - s * q[3]).roundToInt()
            val y2 = (s * q[2] + c * q[3]).roundToInt()
            if (sm[(y + y1) * w + x + x1] < sm[(y + y2) * w + x + x2]) d[k shr 5] = d[k shr 5] or (1 shl (k and 31))
        }
        return d
    }

    fun extract(g0: IntArray): Extracted {
        val pts = mutableListOf<Float>()
        val des = mutableListOf<Int>()
        for (level in 0 until 3) {
            val w = (W * PYR[level]).roundToInt()
            val h = (H * PYR[level]).roundToInt()
            val g = if (level == 0) g0 else resize(g0, W, H, w, h)
            val det = blur3(g, w, h)
            val sm = blur3(det, w, h)
            for ((_, x, y) in detect(det, w, h).take(KEEP[level])) {
                pts.add((x / PYR[level]).toFloat())
                pts.add((y / PYR[level]).toFloat())
                val d = describe(sm, w, x, y)
                for (k in 0 until 8) des.add(d[k])
            }
        }
        return Extracted(pts.size / 2, pts.toFloatArray(), des.toIntArray())
    }

    fun popc(v: Int): Int = Integer.bitCount(v)

    /** Hamming matching + ratio test + RANSAC similarity. Returns inlier count. */
    fun matchInliers(q: Extracted, s: Sample): Int {
        val pairs = mutableListOf<FloatArray>()
        for (i in 0 until q.n) {
            var b1 = 999
            var b2 = 999
            var bj = -1
            val qi = i * 8
            for (j in 0 until s.n) {
                val sj = j * 8
                var d = 0
                for (k in 0 until 8) d += popc(q.des[qi + k] xor s.des[sj + k])
                if (d < b1) { b2 = b1; b1 = d; bj = j } else if (d < b2) b2 = d
            }
            if (b1 <= 72 && b1 < 0.8 * b2) {
                pairs.add(
                    floatArrayOf(
                        q.pts[2 * i], q.pts[2 * i + 1],
                        s.pts[2 * bj], s.pts[2 * bj + 1]
                    )
                )
            }
        }
        if (pairs.size < 8) return 0
        var best = 0
        val n = pairs.size
        val rng = Random.Default
        for (it in 0 until 200) {
            val a = pairs[rng.nextInt(n)]
            val b = pairs[rng.nextInt(n)]
            val qx = b[0] - a[0]
            val qy = b[1] - a[1]
            val sx = b[2] - a[2]
            val sy = b[3] - a[3]
            val ql = qx * qx + qy * qy
            val sl = sx * sx + sy * sy
            if (ql < 400 || sl < 400) continue
            val sc = sqrt((sl / ql).toDouble())
            if (sc < 0.5 || sc > 2.0) continue
            val th = atan2(sy.toDouble(), sx.toDouble()) - atan2(qy.toDouble(), qx.toDouble())
            val c = cos(th) * sc
            val sn = sin(th) * sc
            var cnt = 0
            for (p in pairs) {
                val dx = p[0] - a[0]
                val dy = p[1] - a[1]
                val ex = a[2] + c * dx - sn * dy - p[2]
                val ey = a[3] + sn * dx + c * dy - p[3]
                if (ex * ex + ey * ey < 100) cnt++
            }
            if (cnt > best) best = cnt
        }
        return best
    }

    /** Best inlier count per label, sorted desc. */
    fun rank(e: Extracted, samples: List<Sample>): List<Pair<String, Int>> {
        val best = mutableMapOf<String, Int>()
        for (s in samples) {
            val n = matchInliers(e, s)
            if (n > (best[s.label] ?: 0)) best[s.label] = n
        }
        return best.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }

    fun confidence(inliers: Int): Int = minOf(99, (inliers / 45.0 * 100).roundToInt())
}
