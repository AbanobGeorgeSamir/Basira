package com.basira.app.recognition

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.FloatBuffer
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

data class NeuralDetection(
    val denomination: Double,
    val confidence: Float,
    val roi: SubjectRoi
)

interface EgyptianNeuralDetector {
    suspend fun detect(bitmap: Bitmap): NeuralDetection?
    fun close() {}
}

/**
 * 100% Offline On-Device Deep-Learning Egyptian Banknote Detector (v3.0 — Noteify-inspired neural pipeline).
 * Runs a real trained YOLOv8s INT8 ONNX model (`assets/models/egp_yolov8_int8.onnx`) trained on
 * 12 classes covering BOTH front ("وش") and back ("ظهر") of circulating Egyptian Pounds:
 * 5, 10, 20, 50, 100, and 200 EGP — with exact bounding-box localization and near-zero false positives.
 */
class EgyptianYoloOnnxDetector(context: Context) : EgyptianNeuralDetector {

    private val appContext = context.applicationContext
    private val lock = Any()
    private val isClosed = AtomicBoolean(false)
    @Volatile
    private var env: OrtEnvironment? = null
    @Volatile
    private var session: OrtSession? = null
    @Volatile
    private var inputName: String = "images"
    @Volatile
    private var initFailed = false

    private fun ensureSessionLocked(): OrtSession? {
        if (isClosed.get() || initFailed) return null
        session?.let { return it }
        return try {
            val ortEnv = OrtEnvironment.getEnvironment()
            env = ortEnv
            val modelBytes = appContext.assets.open(MODEL_ASSET_PATH).use { it.readBytes() }
            val opts = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(2)
                setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            }
            val s = ortEnv.createSession(modelBytes, opts)
            inputName = s.inputNames.firstOrNull() ?: "images"
            session = s
            s
        } catch (_: Throwable) {
            initFailed = true
            null
        }
    }

    override suspend fun detect(bitmap: Bitmap): NeuralDetection? = withContext(Dispatchers.Default) {
        if (isClosed.get() || initFailed || bitmap.isRecycled) return@withContext null
        val srcW = bitmap.width
        val srcH = bitmap.height
        if (srcW < 32 || srcH < 32) return@withContext null

        // Letterbox to 416x416 (exact YOLOv8 aspect-preserving preprocessing with 114 gray padding)
        val scale = min(INPUT_SIZE.toFloat() / srcW, INPUT_SIZE.toFloat() / srcH)
        val newW = (srcW * scale).toInt().coerceIn(1, INPUT_SIZE)
        val newH = (srcH * scale).toInt().coerceIn(1, INPUT_SIZE)
        val padX = (INPUT_SIZE - newW) / 2
        val padY = (INPUT_SIZE - newH) / 2

        val letterboxed = try {
            val scaled = Bitmap.createScaledBitmap(bitmap, newW, newH, true)
            val canvasBmp = Bitmap.createBitmap(INPUT_SIZE, INPUT_SIZE, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(canvasBmp)
            canvas.drawColor(Color.rgb(114, 114, 114))
            canvas.drawBitmap(scaled, padX.toFloat(), padY.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG))
            if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle()
            canvasBmp
        } catch (_: Throwable) {
            return@withContext null
        }

        val floatData = FloatArray(3 * INPUT_SIZE * INPUT_SIZE)
        try {
            val px = IntArray(INPUT_SIZE * INPUT_SIZE)
            letterboxed.getPixels(px, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
            val plane = INPUT_SIZE * INPUT_SIZE
            for (i in 0 until plane) {
                val c = px[i]
                floatData[i] = ((c shr 16) and 0xFF) / 255f
                floatData[plane + i] = ((c shr 8) and 0xFF) / 255f
                floatData[2 * plane + i] = (c and 0xFF) / 255f
            }
        } catch (_: Throwable) {
            return@withContext null
        } finally {
            if (!letterboxed.isRecycled) {
                try { letterboxed.recycle() } catch (_: Exception) {}
            }
        }

        synchronized(lock) {
            if (isClosed.get()) return@synchronized null
            val s = ensureSessionLocked() ?: return@synchronized null
            val ortEnv = env ?: return@synchronized null
            try {
                val shape = longArrayOf(1L, 3L, INPUT_SIZE.toLong(), INPUT_SIZE.toLong())
                OnnxTensor.createTensor(ortEnv, FloatBuffer.wrap(floatData), shape).use { inputTensor ->
                    s.run(Collections.singletonMap(inputName, inputTensor)).use { result ->
                        @Suppress("UNCHECKED_CAST")
                        val raw = result[0].value as? Array<Array<FloatArray>> ?: return@synchronized null
                        if (raw.isEmpty()) return@synchronized null
                        decodeYoloOutput(
                            output = raw[0],
                            srcW = srcW,
                            srcH = srcH,
                            scale = scale,
                            padX = padX,
                            padY = padY
                        )
                    }
                }
            } catch (_: Throwable) {
                null
            }
        }
    }

    override fun close() {
        isClosed.set(true)
        synchronized(lock) {
            try { session?.close() } catch (_: Throwable) {}
            session = null
        }
    }

    companion object {
        const val INPUT_SIZE = 416
        const val CONF_THRESHOLD = 0.48f
        private const val MODEL_ASSET_PATH = "models/egp_yolov8_int8.onnx"

        /**
         * Verified 12-class mapping for trained Egyptian Currency YOLOv8 model (front & back):
         * 0,3 -> 10 EGP | 1,10 -> 5 EGP | 2,8 -> 50 EGP | 4,11 -> 100 EGP | 5,9 -> 20 EGP | 6,7 -> 200 EGP
         */
        val CLASS_TO_DENOM: DoubleArray = doubleArrayOf(
            10.0,  // 0: 10 EGP
            5.0,   // 1: 5 EGP
            50.0,  // 2: 50 EGP
            10.0,  // 3: 10 EGP
            100.0, // 4: 100 EGP
            20.0,  // 5: 20 EGP
            200.0, // 6: 200 EGP
            200.0, // 7: 200 EGP
            50.0,  // 8: 50 EGP
            20.0,  // 9: 20 EGP
            5.0,   // 10: 5 EGP
            100.0  // 11: 100 EGP
        )

        /**
         * Pure-JVM testable YOLOv8 [16, N] decoder.
         */
        fun decodeYoloOutput(
            output: Array<FloatArray>,
            srcW: Int,
            srcH: Int,
            scale: Float,
            padX: Int,
            padY: Int,
            threshold: Float = CONF_THRESHOLD
        ): NeuralDetection? {
            if (output.size < 4 + CLASS_TO_DENOM.size) return null
            val anchors = output[0].size
            if (anchors == 0) return null

            var bestConf = threshold
            var bestClass = -1
            var bestAnchor = -1

            for (a in 0 until anchors) {
                for (c in CLASS_TO_DENOM.indices) {
                    val score = output[4 + c][a]
                    if (score > bestConf) {
                        bestConf = score
                        bestClass = c
                        bestAnchor = a
                    }
                }
            }

            if (bestClass < 0 || bestAnchor < 0) return null

            val cx = output[0][bestAnchor]
            val cy = output[1][bestAnchor]
            val bw = output[2][bestAnchor]
            val bh = output[3][bestAnchor]

            val x0 = (((cx - bw * 0.5f) - padX) / scale / srcW).coerceIn(0f, 1f)
            val y0 = (((cy - bh * 0.5f) - padY) / scale / srcH).coerceIn(0f, 1f)
            val x1 = (((cx + bw * 0.5f) - padX) / scale / srcW).coerceIn(0f, 1f)
            val y1 = (((cy + bh * 0.5f) - padY) / scale / srcH).coerceIn(0f, 1f)

            val rw = x1 - x0
            val rh = y1 - y0
            if (rw < 0.08f || rh < 0.08f) return null
            val aspect = (rw * srcW) / (rh * srcH)
            val area = rw * rh
            if (aspect !in 1.25f..3.1f || area !in 0.02f..0.92f) return null

            val roi = SubjectRoi(
                left = x0,
                top = y0,
                right = (x0 + rw).coerceAtMost(1f),
                bottom = (y0 + rh).coerceAtMost(1f),
                areaFraction = area,
                shouldAutoCrop = area < 0.85f,
                shouldAutoZoom = false,
                suggestedZoomMultiplier = 1.0f,
                isBanknoteShaped = true
            )

            return NeuralDetection(
                denomination = CLASS_TO_DENOM[bestClass],
                confidence = bestConf.coerceIn(0f, 1f),
                roi = roi
            )
        }
    }
}
