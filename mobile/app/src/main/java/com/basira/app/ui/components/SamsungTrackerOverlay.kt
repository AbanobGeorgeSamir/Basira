package com.basira.app.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.basira.app.recognition.SubjectRoi
import com.basira.app.ui.theme.SovereignPalette

/**
 * Samsung Camera Wi-Fi QR-style animated live tracking overlay.
 * Smoothly glides 4 glowing corner brackets directly onto the detected banknote or coin
 * with spring physics, dims the surrounding area slightly so the currency pops,
 * and pulses Emerald Green on lock or Warm Gold while auto-zooming.
 */
@Composable
fun SamsungBanknoteTrackerOverlay(
    roi: SubjectRoi?,
    isLocked: Boolean,
    isScanning: Boolean,
    modifier: Modifier = Modifier
) {
    val targetLeft = roi?.left?.coerceIn(0.04f, 0.72f) ?: 0.08f
    val targetTop = roi?.top?.coerceIn(0.06f, 0.72f) ?: 0.16f
    val targetRight = roi?.right?.coerceIn(targetLeft + 0.16f, 0.96f) ?: 0.92f
    val targetBottom = roi?.bottom?.coerceIn(targetTop + 0.16f, 0.94f) ?: 0.84f

    val spec = spring<Float>(
        dampingRatio = 0.72f,
        stiffness = Spring.StiffnessMediumLow
    )
    val left by animateFloatAsState(targetLeft, animationSpec = spec, label = "roiLeft")
    val top by animateFloatAsState(targetTop, animationSpec = spec, label = "roiTop")
    val right by animateFloatAsState(targetRight, animationSpec = spec, label = "roiRight")
    val bottom by animateFloatAsState(targetBottom, animationSpec = spec, label = "roiBottom")

    val bracketColor = when {
        isLocked -> SovereignPalette.SuccessEmerald
        roi != null || isScanning -> SovereignPalette.ViewfinderGold
        else -> Color.White.copy(alpha = 0.82f)
    }
    val scrimAlpha = if (roi != null) 0.34f else 0.12f

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val l = left * w
        val t = top * h
        val r = right * w
        val b = bottom * h
        val bw = (r - l).coerceAtLeast(24f)
        val bh = (b - t).coerceAtLeast(24f)

        // Subtle spotlight dimming around the tracked banknote/coin (Samsung QR style)
        val scrim = Color.Black.copy(alpha = scrimAlpha)
        drawRect(scrim, topLeft = Offset(0f, 0f), size = Size(w, t))
        drawRect(scrim, topLeft = Offset(0f, b), size = Size(w, (h - b).coerceAtLeast(0f)))
        drawRect(scrim, topLeft = Offset(0f, t), size = Size(l, bh))
        drawRect(scrim, topLeft = Offset(r, t), size = Size((w - r).coerceAtLeast(0f), bh))

        // Soft glowing inner border when actively tracking
        if (roi != null || isLocked) {
            drawRoundRect(
                color = bracketColor.copy(alpha = 0.35f),
                topLeft = Offset(l, t),
                size = Size(bw, bh),
                cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                style = Stroke(width = 1.5.dp.toPx())
            )
        }

        // Bold animated L-corner brackets
        val stroke = (if (isLocked || roi != null) 4.2.dp else 3.0.dp).toPx()
        val cornerLen = minOf(bw, bh) * 0.24f
        val cap = StrokeCap.Round

        // Top-left
        drawLine(bracketColor, Offset(l, t + cornerLen), Offset(l, t), stroke, cap)
        drawLine(bracketColor, Offset(l, t), Offset(l + cornerLen, t), stroke, cap)
        // Top-right
        drawLine(bracketColor, Offset(r - cornerLen, t), Offset(r, t), stroke, cap)
        drawLine(bracketColor, Offset(r, t), Offset(r, t + cornerLen), stroke, cap)
        // Bottom-left
        drawLine(bracketColor, Offset(l, b - cornerLen), Offset(l, b), stroke, cap)
        drawLine(bracketColor, Offset(l, b), Offset(l + cornerLen, b), stroke, cap)
        // Bottom-right
        drawLine(bracketColor, Offset(r - cornerLen, b), Offset(r, b), stroke, cap)
        drawLine(bracketColor, Offset(r, b - cornerLen), Offset(r, b), stroke, cap)
    }
}
