package com.basira.app.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

data class CameraBindInfo(
    val cameraCount: Int,
    val hasTorch: Boolean,
    val minZoom: Float = 1.0f,
    val maxZoom: Float = 4.0f
)

/**
 * Deepened CameraX 1.7 adapter (v2.3):
 * - High-quality ImageCapture (CAPTURE_MODE_MAXIMIZE_QUALITY, 1920x1080 preferred)
 * - Sharp live ImageAnalysis (1280x720 preferred) for fast OCR & metal coin reading
 * - Smooth manual & automatic optical/digital Zoom control (setZoomRatio / getCurrentZoomRatio)
 * - Center & tap-to-focus metering via FocusMeteringAction
 */
class CameraFrameSource(private val context: Context) {
    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null

    private val liveScanEnabled = AtomicBoolean(true)
    private val processingFrame = AtomicBoolean(false)
    private val lastFrameTimeMs = AtomicLong(0L)

    fun setLiveScanEnabled(enabled: Boolean) {
        liveScanEnabled.set(enabled)
    }

    fun markProcessingDone() {
        processingFrame.set(false)
    }

    suspend fun bind(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        lensFacing: Int,
        liveIntervalMs: Long = 550L,
        onLiveFrame: (Bitmap) -> Unit
    ): CameraBindInfo {
        val camProvider = withContext(Dispatchers.IO) {
            ProcessCameraProvider.getInstance(context).get()
        }
        provider = camProvider
        val count = camProvider.availableCameraInfos.size
        val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()

        val previewRes = ResolutionSelector.Builder()
            .setResolutionStrategy(
                ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
            )
            .build()
        val preview = Preview.Builder()
            .setResolutionSelector(previewRes)
            .build()
        preview.setSurfaceProvider(previewView.surfaceProvider)

        val captureRes = ResolutionSelector.Builder()
            .setResolutionStrategy(
                ResolutionStrategy(Size(1920, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
            )
            .build()
        val capture = ImageCapture.Builder()
            .setResolutionSelector(captureRes)
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .build()
        imageCapture = capture

        val analysisRes = ResolutionSelector.Builder()
            .setResolutionStrategy(
                ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
            )
            .build()
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(analysisRes)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()

        analysis.setAnalyzer(cameraExecutor) { proxy ->
            handleLiveProxy(proxy, liveIntervalMs, onLiveFrame)
        }

        camProvider.unbindAll()
        val boundCam = camProvider.bindToLifecycle(lifecycleOwner, selector, preview, capture, analysis)
        camera = boundCam

        val zoomState = boundCam.cameraInfo.zoomState.value
        return CameraBindInfo(
            cameraCount = count,
            hasTorch = boundCam.cameraInfo.hasFlashUnit(),
            minZoom = zoomState?.minZoomRatio ?: 1.0f,
            maxZoom = (zoomState?.maxZoomRatio ?: 4.0f).coerceAtLeast(1.0f)
        )
    }

    fun setZoomRatio(ratio: Float): Float {
        val cam = camera ?: return 1.0f
        val state = cam.cameraInfo.zoomState.value
        val minZ = state?.minZoomRatio ?: 1.0f
        val maxZ = (state?.maxZoomRatio ?: 4.0f).coerceAtLeast(minZ)
        val clamped = ratio.coerceIn(minZ, maxZ)
        try {
            cam.cameraControl.setZoomRatio(clamped)
        } catch (_: Exception) {
        }
        return clamped
    }

    fun getCurrentZoomRatio(): Float {
        return camera?.cameraInfo?.zoomState?.value?.zoomRatio ?: 1.0f
    }

    fun focusCenter(previewView: PreviewView) {
        focusAtNormalizedPoint(previewView, 0.5f, 0.5f)
    }

    fun focusAtNormalizedPoint(previewView: PreviewView, normX: Float, normY: Float) {
        val cam = camera ?: return
        try {
            val w = previewView.width.toFloat()
            val h = previewView.height.toFloat()
            if (w <= 0f || h <= 0f) return
            val x = (normX.coerceIn(0.1f, 0.9f)) * w
            val y = (normY.coerceIn(0.1f, 0.9f)) * h
            val point = previewView.meteringPointFactory.createPoint(x, y)
            val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                .setAutoCancelDuration(3, TimeUnit.SECONDS)
                .build()
            cam.cameraControl.startFocusAndMetering(action)
        } catch (_: Exception) {
        }
    }

    private fun handleLiveProxy(
        proxy: ImageProxy,
        intervalMs: Long,
        onLiveFrame: (Bitmap) -> Unit
    ) {
        try {
            if (!liveScanEnabled.get()) return
            val now = System.currentTimeMillis()
            if (now - lastFrameTimeMs.get() < intervalMs) return
            if (!processingFrame.compareAndSet(false, true)) return
            lastFrameTimeMs.set(now)

            val raw = proxy.toBitmap()
            val rotated = rotateBitmapIfNeeded(raw, proxy.imageInfo.rotationDegrees)
            if (rotated !== raw) raw.recycle()
            onLiveFrame(rotated)
        } catch (_: Exception) {
            processingFrame.set(false)
        } finally {
            proxy.close()
        }
    }

    fun capturePhoto(
        onBitmap: (Bitmap) -> Unit,
        onError: () -> Unit
    ) {
        val cap = imageCapture
        if (cap == null) {
            onError()
            return
        }
        val file = File(context.cacheDir, "basira_cap_${System.currentTimeMillis()}.jpg")
        val opts = ImageCapture.OutputFileOptions.Builder(file).build()
        cap.takePicture(
            opts,
            cameraExecutor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    val bmp = decodeSampledFile(file.absolutePath, 1600)
                    file.delete()
                    if (bmp != null) onBitmap(bmp) else onError()
                }

                override fun onError(exception: ImageCaptureException) {
                    file.delete()
                    onError()
                }
            }
        )
    }

    fun setTorch(enabled: Boolean): Boolean {
        return try {
            camera?.cameraControl?.enableTorch(enabled)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun unbind() {
        try {
            provider?.unbindAll()
        } catch (_: Exception) {
        }
        camera = null
        imageCapture = null
    }

    fun shutdown() {
        unbind()
        try {
            cameraExecutor.shutdown()
        } catch (_: Exception) {
        }
    }

    private fun decodeSampledFile(path: String, maxEdge: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            while (longest / sample > maxEdge) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(path, opts)
        } catch (_: Throwable) {
            null
        }
    }

    private fun rotateBitmapIfNeeded(bitmap: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return bitmap
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
