package com.basira.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.basira.app.accessibility.AccessibilityFeedback
import com.basira.app.accessibility.HapticPatternGenerator
import com.basira.app.accessibility.VoiceLanguage
import com.basira.app.camera.CameraFrameSource
import com.basira.app.recognition.AutoScanStabilizer
import com.basira.app.recognition.BanknoteVault
import com.basira.app.recognition.LightingStatus
import com.basira.app.recognition.CashCounter
import com.basira.app.recognition.LiveScanOutcome
import com.basira.app.recognition.RecognitionResult
import com.basira.app.recognition.SubjectRoi
import com.basira.app.ui.components.SamsungBanknoteTrackerOverlay
import com.basira.app.ui.components.TactilePrimaryButton
import com.basira.app.ui.theme.SovereignPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun ScanScreen(
    vault: BanknoteVault,
    cameraSource: CameraFrameSource,
    feedback: AccessibilityFeedback,
    cashCounter: CashCounter,
    voiceLanguage: VoiceLanguage,
    onToggleLanguage: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val isAr = voiceLanguage == VoiceLanguage.ARABIC

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var cameraOn by remember { mutableStateOf(hasPermission) }
    var liveScanOn by remember { mutableStateOf(feedback.autoLiveScanEnabled) }
    var autoZoomOn by remember { mutableStateOf(false) }
    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var torchOn by remember { mutableStateOf(false) }
    var hasTorch by remember { mutableStateOf(false) }
    var cameraCount by remember { mutableIntStateOf(1) }
    var zoomRatio by remember { mutableFloatStateOf(1.0f) }
    var minZoom by remember { mutableFloatStateOf(1.0f) }
    var maxZoom by remember { mutableFloatStateOf(4.0f) }
    var lastAutoZoomMs by remember { mutableLongStateOf(0L) }
    var lastSubjectSeenMs by remember { mutableLongStateOf(0L) }
    var lastGuidanceMs by remember { mutableLongStateOf(0L) }
    var autoZoomedActive by remember { mutableStateOf(false) }
    var zoomAnimJob by remember { mutableStateOf<Job?>(null) }

    var trackedRoi by remember { mutableStateOf<SubjectRoi?>(null) }
    var wasAutoCropped by remember { mutableStateOf(false) }
    var croppedPreview by remember { mutableStateOf<Bitmap?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var lockingState by remember { mutableStateOf(false) }
    var lockedHighlightUntilMs by remember { mutableLongStateOf(0L) }
    var lastBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var lastResult by remember { mutableStateOf<RecognitionResult?>(null) }
    var statusText by remember {
        mutableStateOf(
            if (isAr) "وجّه الكاميرا نحو وش أو ظهر أي عملة مصرية أو عالمية"
            else "Point camera at front or back of any Egyptian or world currency"
        )
    }
    var isErrorStatus by remember { mutableStateOf(false) }
    var counterVersion by remember { mutableIntStateOf(0) }
    var showCounter by remember { mutableStateOf(false) }
    var autoAddCounter by remember { mutableStateOf(false) }

    val stabilizer = remember { AutoScanStabilizer() }
    val previewView = remember { PreviewView(context) }

    fun applyZoomImmediate(target: Float, isAuto: Boolean = false) {
        if (!isAuto) {
            zoomAnimJob?.cancel()
            autoZoomedActive = false
        }
        val clamped = cameraSource.setZoomRatio(target.coerceIn(minZoom, maxZoom))
        zoomRatio = clamped
    }

    /**
     * Samsung Camera Wi-Fi QR-style smooth animated optical/digital zoom transition.
     */
    fun animateZoomSmoothly(target: Float, markAuto: Boolean) {
        val clampedTarget = target.coerceIn(minZoom, maxZoom)
        if (kotlin.math.abs(clampedTarget - zoomRatio) < 0.08f) return
        zoomAnimJob?.cancel()
        val start = zoomRatio
        autoZoomedActive = markAuto && clampedTarget > 1.05f
        zoomAnimJob = scope.launch(Dispatchers.Main) {
            val steps = 8
            for (s in 1..steps) {
                val frac = s.toFloat() / steps
                // Smooth ease-out curve
                val eased = 1f - (1f - frac) * (1f - frac)
                val stepVal = start + (clampedTarget - start) * eased
                zoomRatio = cameraSource.setZoomRatio(stepVal)
                delay(28L)
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
        if (granted) {
            cameraOn = true
        } else {
            statusText = if (isAr) "إذن الكاميرا غير مفعّل — يمكنك اختيار صورة من المعرض" else "Camera permission denied — pick an image from Gallery"
            isErrorStatus = true
            feedback.announceFailure(
                "الكاميرا غير مفعلة. يمكنك اختيار صورة من المعرض",
                "Camera permission denied. You can choose an image from Gallery."
            )
        }
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(liveScanOn) {
        cameraSource.setLiveScanEnabled(liveScanOn)
        stabilizer.reset()
        lockingState = false
    }

    fun onConfirmedRecognition(result: RecognitionResult, cropped: Boolean, previewBmp: Bitmap?) {
        lastResult = result
        wasAutoCropped = cropped
        if (previewBmp != null && !previewBmp.isRecycled) {
            croppedPreview = previewBmp
        }
        lockingState = false
        lockedHighlightUntilMs = System.currentTimeMillis() + 1800L
        isErrorStatus = false
        statusText = if (isAr) "تم التعرف على العملة بدقة" else "Currency identified"
        feedback.announceRecognition(result)
        if (autoAddCounter && result.denomination != null && result.denomination > 0.0) {
            cashCounter.add(result)
            counterVersion++
            showCounter = true
        }
    }

    fun runManualScan(bitmap: Bitmap) {
        if (scanning) return
        scanning = true
        lockingState = false
        isErrorStatus = false
        statusText = if (isAr) "جارٍ قراءة العملة (وش وظهر)..." else "Reading currency (front & back)..."
        scope.launch(Dispatchers.Default) {
            val analysis = vault.analyzeFrame(bitmap, tryMultiRotation = true)
            withContext(Dispatchers.Main) {
                scanning = false
                trackedRoi = analysis.detectedRoi
                wasAutoCropped = analysis.wasAutoCropped
                if (analysis.result == null) {
                    
                    isErrorStatus = true
                    val qAr = analysis.quality?.guidanceAr
                        ?: "لم أتأكد — ثبّت الورقة قليلاً أمام الكاميرا"
                    val qEn = analysis.quality?.guidanceEn
                        ?: "Not sure — hold the banknote steady in front of the camera"
                    statusText = if (isAr) qAr else qEn
                    feedback.announceFailure(qAr, qEn)
                } else {
                    onConfirmedRecognition(analysis.result, analysis.wasAutoCropped, analysis.croppedPreview)
                }
            }
        }
    }

    // Bind / unbind CameraX 1.6.2 with 420ms live tracking + Samsung QR-style smooth Auto-Zoom & Crop
    LaunchedEffect(cameraOn, lensFacing) {
        if (!cameraOn || !hasPermission) {
            cameraSource.unbind()
            torchOn = false
            return@LaunchedEffect
        }
        try {
            val info = cameraSource.bind(
                lifecycleOwner = lifecycleOwner,
                previewView = previewView,
                lensFacing = lensFacing,
                liveIntervalMs = 650L
            ) { liveBitmap ->
                scope.launch(Dispatchers.Default) {
                    try {
                        val analysis = vault.analyzeFrame(liveBitmap, tryMultiRotation = false)
                        val now = System.currentTimeMillis()
                        val outcome = stabilizer.onFrameResult(
                            result = analysis.result,
                            hasBanknoteLikeColor = analysis.hasBanknoteLikeColor,
                            nowMs = now
                        )
                        withContext(Dispatchers.Main) {
                            val roi = analysis.detectedRoi
                            trackedRoi = roi
                            wasAutoCropped = analysis.wasAutoCropped

                            if (roi != null) {
                                if (now - lastSubjectSeenMs > 1600L) {
                                    cameraSource.focusAtNormalizedPoint(previewView, roi.centerX, roi.centerY)
                                }
                                lastSubjectSeenMs = now
                            }

                            when (outcome) {
                                is LiveScanOutcome.Confirmed -> {
                                    onConfirmedRecognition(outcome.result, analysis.wasAutoCropped, analysis.croppedPreview)
                                }
                                is LiveScanOutcome.Locking -> {
                                    
                                    lockingState = true
                                    isErrorStatus = false
                                    statusText = if (isAr) "جارٍ تأكيد العملة..." else "Confirming currency..."
                                }
                                LiveScanOutcome.FlipHint -> {
                                    
                                    lockingState = false
                                }
                                LiveScanOutcome.Idle -> {
                                    lockingState = false
                                    val q = analysis.quality
                                    if (q != null) {
                                        if (q.lighting == LightingStatus.TOO_DARK && !torchOn) {
                                            if (cameraSource.setTorch(true)) {
                                                torchOn = true
                                                feedback.sayBilingual(
                                                    "تم تشغيل الفلاش تلقائياً لتحسين الإضاءة",
                                                    "Flash turned on automatically for better lighting"
                                                )
                                            }
                                        } else if (q.guidanceAr != null && q.guidanceEn != null &&
                                            (roi != null || analysis.hasBanknoteLikeColor) &&
                                            (now - lastGuidanceMs > 5500L)
                                        ) {
                                            lastGuidanceMs = now
                                            statusText = if (isAr) q.guidanceAr else q.guidanceEn
                                            feedback.sayBilingual(q.guidanceAr, q.guidanceEn)
                                        }
                                    }
                                }
                            }
                        }
                    } catch (_: Throwable) {
                        // Never allow a single camera frame error to crash the app
                    } finally {
                        try {
                            if (!liveBitmap.isRecycled) liveBitmap.recycle()
                        } catch (_: Exception) {}
                        cameraSource.markProcessingDone()
                    }
                }
            }
            cameraCount = info.cameraCount
            hasTorch = info.hasTorch
            minZoom = info.minZoom
            maxZoom = info.maxZoom
            zoomRatio = cameraSource.getCurrentZoomRatio()
            isErrorStatus = false
            statusText = if (isAr) {
                if (liveScanOn) "كشف تلقائي (وش وظهر) للعملات المصرية والعالمية"
                else "اضغط في أي مكان على الصورة للتعرف على العملة"
            } else {
                if (liveScanOn) "Auto-detect (front & back) for Egyptian & world currencies"
                else "Tap anywhere on the camera to scan currency"
            }
        } catch (_: Exception) {
            cameraOn = false
            isErrorStatus = true
            statusText = if (isAr) "تعذر تشغيل الكاميرا — استخدم المعرض" else "Camera unavailable — use Gallery"
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            zoomAnimJob?.cancel()
            cameraSource.unbind()
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                val longest = maxOf(bounds.outWidth, bounds.outHeight)
                while (longest / sample > 1600) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                if (bmp != null) {
                    withContext(Dispatchers.Main) {
                        lastBitmap = bmp
                        runManualScan(bmp)
                    }
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    isErrorStatus = true
                    statusText = if (isAr) "تعذر قراءة الصورة" else "Could not read image"
                }
            }
        }
    }

    fun triggerScanNow() {
        stabilizer.reset()
        if (cameraOn) {
            val r = trackedRoi
            if (r != null) {
                cameraSource.focusAtNormalizedPoint(previewView, r.centerX, r.centerY)
            } else {
                cameraSource.focusCenter(previewView)
            }
            cameraSource.capturePhoto(
                onBitmap = { bmp ->
                    scope.launch(Dispatchers.Main) {
                        lastBitmap = bmp
                        runManualScan(bmp)
                    }
                },
                onError = {
                    scope.launch(Dispatchers.Main) {
                        isErrorStatus = true
                        statusText = if (isAr) "تعذر التقاط الصورة، جرب مرة أخرى" else "Capture failed, try again"
                    }
                }
            )
        } else if (lastBitmap != null) {
            runManualScan(lastBitmap!!)
        } else {
            galleryLauncher.launch("image/*")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isAr) "بصيرة للعملات" else "Basira Currency",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = if (isAr) "وش وظهر تلقائي • عربي وعالمي • ورق ومعدن"
                    else "Auto front & back • Arabic & Global OCR • Notes & coins",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AssistChip(
                    onClick = onToggleLanguage,
                    label = { Text(if (isAr) "EN" else "عربي", fontWeight = FontWeight.Bold) },
                    leadingIcon = { Icon(Icons.Rounded.Translate, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
                FilledTonalIconButton(
                    onClick = { showCounter = !showCounter },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        Icons.Rounded.Calculate,
                        contentDescription = if (isAr) "عدّاد النقود" else "Cash Counter"
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        val isLockedNow = lastResult != null && System.currentTimeMillis() < lockedHighlightUntilMs
        val viewfinderDesc = if (isAr) "إطار الكاميرا. يقرأ وش وظهر ويقرّب تلقائياً، أو اضغط في أي مكان للمسح فوراً"
        else "Camera viewfinder. Auto-zooms and reads front and back, or tap anywhere to scan"
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF07130F))
                .border(
                    width = if (isLockedNow || lockingState) 3.5.dp else 2.5.dp,
                    color = when {
                        isLockedNow -> SovereignPalette.SuccessEmerald
                        lockingState || trackedRoi != null -> SovereignPalette.ViewfinderGold
                        else -> MaterialTheme.colorScheme.primary
                    },
                    shape = RoundedCornerShape(22.dp)
                )
                .semantics { contentDescription = viewfinderDesc }

                .clickable { triggerScanNow() }
        ) {
            if (cameraOn && hasPermission) {
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize()
                )
                // Samsung Wi-Fi QR-style animated live tracking brackets
                SamsungBanknoteTrackerOverlay(
                    roi = trackedRoi,
                    isLocked = isLockedNow,
                    isScanning = scanning || lockingState,
                    modifier = Modifier.fillMaxSize()
                )



                // Top-end Live Scan status pill
                val badgeBg = when {
                    isLockedNow -> SovereignPalette.SuccessEmerald.copy(alpha = 0.94f)
                    lockingState -> SovereignPalette.ViewfinderGold.copy(alpha = 0.92f)
                    liveScanOn -> SovereignPalette.LiveBadgeRed.copy(alpha = 0.90f)
                    else -> Color.Black.copy(alpha = 0.72f)
                }
                val badgeText = when {
                    isLockedNow -> if (isAr) "تم القراءة ✓" else "LOCKED ✓"
                    lockingState -> if (isAr) "تأكيد العملة..." else "LOCKING..."
                    liveScanOn -> if (isAr) "كشف تلقائي" else "AUTO DETECT"
                    else -> if (isAr) "المس للمسح" else "TAP TO SCAN"
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(badgeBg)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = badgeText,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else if (lastBitmap != null) {
                Image(
                    bitmap = lastBitmap!!.asImageBitmap(),
                    contentDescription = if (isAr) "الصورة الملتقطة" else "Captured currency",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        Icons.Rounded.VideocamOff,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.75f),
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = if (isAr) "الكاميرا متوقفة — اضغط لتشغيلها أو اختر صورة"
                        else "Camera paused — tap to start or pick an image",
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }



        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalButton(
                onClick = {
                    liveScanOn = !liveScanOn
                    feedback.setAutoLiveScanEnabled(liveScanOn)
                    feedback.sayBilingual(
                        if (liveScanOn) "تم تفعيل الكشف التلقائي" else "تم التحويل للمسح اليدوي باللمس",
                        if (liveScanOn) "Auto detection enabled" else "Manual tap scan enabled"
                    )
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 10.dp)
            ) {
                Icon(
                    if (liveScanOn) Icons.Rounded.AutoAwesome else Icons.Rounded.TouchApp,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    if (liveScanOn) (if (isAr) "تلقائي" else "Auto")
                    else (if (isAr) "يدوي" else "Manual"),
                    fontWeight = FontWeight.Bold
                )
            }

            FilledTonalIconButton(
                onClick = {
                    if (cameraOn) {
                        cameraOn = false
                        feedback.sayBilingual("تم إيقاف الكاميرا", "Camera paused")
                    } else if (hasPermission) {
                        cameraOn = true
                    } else {
                        permissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                },
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    if (cameraOn) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
                    contentDescription = if (isAr) "تشغيل أو إيقاف الكاميرا" else "Toggle camera"
                )
            }

            if (hasTorch && cameraOn) {
                FilledTonalIconButton(
                    onClick = {
                        torchOn = !torchOn
                        if (!cameraSource.setTorch(torchOn)) torchOn = false
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        if (torchOn) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                        contentDescription = if (isAr) "الكشاف" else "Flashlight"
                    )
                }
            }

            if (cameraCount > 1 && cameraOn) {
                FilledTonalIconButton(
                    onClick = {
                        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
                            CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        Icons.Rounded.Cameraswitch,
                        contentDescription = if (isAr) "تبديل الكاميرا" else "Switch camera"
                    )
                }
            }

            FilledTonalIconButton(
                onClick = { galleryLauncher.launch("image/*") },
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    Icons.Rounded.PhotoLibrary,
                    contentDescription = if (isAr) "اختر صورة من المعرض" else "Pick image from Gallery"
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        TactilePrimaryButton(
            text = if (scanning) {
                if (isAr) "جارٍ التعرف..." else "Scanning..."
            } else {
                if (isAr) "اعرف العملة الآن" else "Identify Currency Now"
            },
            icon = Icons.Rounded.CenterFocusStrong,
            enabled = !scanning,
            onClick = { triggerScanNow() }
        )

        Spacer(modifier = Modifier.height(10.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                val res = lastResult
                if (res != null) {
                    // Samsung-style auto-cropped & zoomed banknote/coin reveal thumbnail
                    AnimatedVisibility(
                        visible = croppedPreview != null,
                        enter = fadeIn() + scaleIn(initialScale = 0.88f)
                    ) {
                        croppedPreview?.let { thumb ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(110.dp)
                                    .padding(bottom = 10.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF0A1612))
                                    .border(2.dp, SovereignPalette.ViewfinderGold, RoundedCornerShape(14.dp))
                            ) {
                                Image(
                                    bitmap = thumb.asImageBitmap(),
                                    contentDescription = if (isAr) "العملة المقصوصة والمقربة" else "Cropped & zoomed currency",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize().padding(4.dp)
                                )
                                Surface(
                                    color = SovereignPalette.SuccessEmerald.copy(alpha = 0.90f),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                                ) {
                                    Text(
                                        text = if (isAr) "تم القص والتقريب ✓" else "Cropped & Zoomed ✓",
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            val title = if (isAr) {
                                res.displayLabelAr ?: "${res.denominationText} ${res.currencyNameAr}".trim()
                            } else {
                                res.displayLabelEn ?: "${res.denominationText} ${res.currencyNameEn}".trim()
                            }
                            Text(
                                text = title,
                                style = MaterialTheme.typography.displaySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = buildString {
                                    append(if (isAr) res.countryAr else res.countryEn)
                                    append(" • ")
                                    append(res.currencyCode)
                                    val ed = if (isAr) res.editionNoteAr else res.editionNoteEn
                                    if (!ed.isNullOrBlank()) {
                                        append(" • ")
                                        append(ed)
                                    }
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(
                            onClick = { feedback.announceRecognition(res) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = if (isAr) "كرر النطق" else "Repeat voice",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    if (res.egpEquivalent != null && res.currencyCode != "EGP") {
                        Spacer(modifier = Modifier.height(6.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = if (isAr) "≈ ${HapticPatternGenerator.formatAmount(res.egpEquivalent)} جنيه مصري"
                                else "≈ ${HapticPatternGenerator.formatAmount(res.egpEquivalent)} EGP",
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (isAr) "${res.source.labelAr} • دقة ${res.confidence}%"
                            else "${res.source.labelEn} • ${res.confidence}% confidence",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (res.denomination != null && res.denomination > 0.0) {
                            FilledTonalButton(
                                onClick = {
                                    cashCounter.add(res)
                                    counterVersion++
                                    showCounter = true
                                    val total = HapticPatternGenerator.formatAmount(cashCounter.totalEgpEquivalent())
                                    feedback.announceCounterAdded(
                                        "أضيف للعداد. الإجمالي ${cashCounter.count()} عملات بقيمة $total جنيه تقريباً",
                                        "Added to counter. Total ${cashCounter.count()} items, approximately $total EGP"
                                    )
                                },
                                modifier = Modifier.heightIn(min = 44.dp)
                            ) {
                                Icon(Icons.Rounded.AddCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (isAr) "أضف للعدّاد" else "Add to Counter")
                            }
                        }
                    }
                } else {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (isErrorStatus) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (showCounter || counterVersion > 0) {
            Spacer(modifier = Modifier.height(10.dp))
            @Suppress("UNUSED_EXPRESSION")
            counterVersion
            val billCount = cashCounter.count()
            val byCurrency = cashCounter.totalsByCurrency()
            val totalEgp = cashCounter.totalEgpEquivalent()

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.Calculate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isAr) "عدّاد النقود ($billCount)" else "Cash Counter ($billCount)",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Row {
                            IconButton(
                                onClick = {
                                    val totalText = HapticPatternGenerator.formatAmount(totalEgp)
                                    feedback.sayBilingual(
                                        "إجمالي العداد $billCount عملات بقيمة $totalText جنيه مصري",
                                        "Counter total is $billCount items, $totalText Egyptian Pounds"
                                    )
                                },
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.VolumeUp,
                                    contentDescription = if (isAr) "اسمع الإجمالي" else "Speak total",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            IconButton(
                                onClick = {
                                    if (cashCounter.undoLast() != null) {
                                        counterVersion++
                                        feedback.sayBilingual("تم التراجع عن آخر عملة", "Removed last item")
                                    }
                                },
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.Undo,
                                    contentDescription = if (isAr) "تراجع" else "Undo",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            IconButton(
                                onClick = {
                                    cashCounter.clear()
                                    counterVersion++
                                    feedback.sayBilingual("تم تصفير العداد", "Counter cleared")
                                },
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.DeleteSweep,
                                    contentDescription = if (isAr) "تصفير العدّاد" else "Clear counter",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }

                    FilterChip(
                        selected = autoAddCounter,
                        onClick = { autoAddCounter = !autoAddCounter },
                        label = {
                            Text(
                                if (isAr) "إضافة تلقائية لكل عملة يتم كشفها" else "Auto-add every detected note/coin"
                            )
                        }
                    )

                    if (billCount == 0) {
                        Text(
                            text = if (isAr) "اضغط «أضف للعدّاد» أو فعّل الإضافة التلقائية لجمع النقود"
                            else "Tap 'Add to Counter' or enable Auto-add to sum cash hands-free",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                        )
                    } else {
                        val headlineTotal = if (byCurrency.size == 1) {
                            val (code, sum) = byCurrency.entries.first()
                            "${HapticPatternGenerator.formatAmount(sum)} $code"
                        } else {
                            "≈ ${HapticPatternGenerator.formatAmount(totalEgp)} EGP"
                        }
                        Text(
                            text = headlineTotal,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        if (byCurrency.size > 1) {
                            Text(
                                text = byCurrency.entries.joinToString("  •  ") { (code, sum) ->
                                    "${HapticPatternGenerator.formatAmount(sum)} $code"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }
        }
    }
}
