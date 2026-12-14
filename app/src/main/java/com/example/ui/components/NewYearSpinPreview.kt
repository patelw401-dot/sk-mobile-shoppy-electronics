package com.example.ui.components

import android.graphics.Paint
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

private val segmentColors = listOf(
    Color(0xFFAA7317), Color(0xFF184D93), Color(0xFF197342), Color(0xFF983957),
    Color(0xFF6446A4), Color(0xFF156E83), Color(0xFF9B4A25)
)
private const val SegmentDegrees = 360f / 7f

internal fun spinPreviewTarget(index: Int): Float {
    require(index in 0..6)
    return 5 * 360f + 360f - (index + 0.5f) * SegmentDegrees
}

/** Visual demonstration only. Never awards a product or determines an actual winner. */
@Composable
internal fun NewYearSpinPreview(prizeNames: List<String>, enabled: Boolean = true) {
    require(prizeNames.size == 7)
    val rotation = remember { Animatable(0f) }
    var spinning by remember { mutableStateOf(false) }
    var shownResult by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // Fixed example, not a random draw and not a redeemable result.
    val demoIndex = 2
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Spin animation preview", fontWeight = FontWeight.Bold)
        Text("DEMO ONLY • Fixed example result • No prize awarded")
        Canvas(Modifier.size(260.dp).testTag("new_year_spin_preview_wheel")) {
            val radius = size.minDimension * 0.46f
            val c = center
            val origin = Offset(c.x - radius, c.y - radius)
            val diameter = Size(radius * 2, radius * 2)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textAlign = Paint.Align.CENTER
                textSize = radius * 0.16f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            drawCircle(Color(0xFFE3BA5A), radius + 4.dp.toPx(), c)
            rotate(rotation.value, c) {
                repeat(7) { i ->
                    drawArc(segmentColors[i], -90f + i * SegmentDegrees, SegmentDegrees,
                        useCenter = true, topLeft = origin, size = diameter)
                    val edgeAngle = Math.toRadians((-90f + i * SegmentDegrees).toDouble())
                    drawLine(Color(0xFFFFE8B0), c,
                        Offset(c.x + radius * cos(edgeAngle).toFloat(), c.y + radius * sin(edgeAngle).toFloat()),
                        strokeWidth = 1.5.dp.toPx())
                    val angle = Math.toRadians((-90f + (i + 0.5f) * SegmentDegrees).toDouble())
                    val x = c.x + radius * 0.68f * cos(angle).toFloat()
                    val y = c.y + radius * 0.68f * sin(angle).toFloat()
                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawText(if (i == 0) "VIP" else (i + 1).toString(),
                            x, y - (paint.ascent() + paint.descent()) / 2, paint)
                    }
                }
            }
            drawCircle(Color(0xFFFFE8B0), radius * 0.22f, c)
            drawCircle(Color(0xFF5B3B0C), radius * 0.13f, c)
            val pointer = Path().apply {
                moveTo(c.x - 11.dp.toPx(), c.y - radius - 7.dp.toPx())
                lineTo(c.x + 11.dp.toPx(), c.y - radius - 7.dp.toPx())
                lineTo(c.x, c.y - radius + 19.dp.toPx())
                close()
            }
            drawPath(pointer, Color(0xFFFFD36A))
        }
        Button(enabled = enabled && !spinning, onClick = {
            spinning = true
            shownResult = false
            scope.launch {
                try {
                    rotation.snapTo(0f)
                    rotation.animateTo(spinPreviewTarget(demoIndex),
                        tween(3200, easing = CubicBezierEasing(0.12f, 0.65f, 0.12f, 1f)))
                    shownResult = true
                } finally {
                    spinning = false
                }
            }
        }, modifier = Modifier.testTag("new_year_demo_spin_button")) {
            Text(if (spinning) "Preview spinning…" else "Preview spin")
        }
        if (shownResult) Text("Example result: ${prizeNames[demoIndex]} — no reward awarded.")
        Text("Wheel products", fontWeight = FontWeight.SemiBold)
        prizeNames.forEachIndexed { i, name ->
            Text(if (i == 0) "VIP: $name (premium)" else "${i + 1}: $name")
        }
        Text("Equal-sized segments are visual only; they do not represent prize odds.")
    }
}
