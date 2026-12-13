package com.example.jarvis

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp

@Composable
fun JarvisRing(status: Status, level: Float, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "ring")
    val rot by t.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(7000, easing = LinearEasing)),
        label = "rot"
    )
    val fast by t.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(2000, easing = LinearEasing)),
        label = "fast"
    )
    val pulse by t.animateFloat(
        initialValue = 0.96f, targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(1200), RepeatMode.Reverse),
        label = "pulse"
    )

    val color = when (status) {
        Status.IDLE -> Color(0xFF2B6F8A)
        Status.LISTENING -> Color(0xFF00E5FF)
        Status.THINKING -> Color(0xFFFFB300)
        Status.SPEAKING -> Color(0xFF69F0AE)
    }
    val spin = if (status == Status.THINKING) fast else rot

    Canvas(modifier) {
        val c = center
        val r = size.minDimension / 2f * 0.5f * (1f + level * 0.25f) * pulse

        drawCircle(color.copy(alpha = 0.10f), radius = r * 1.7f, center = c)
        drawCircle(color.copy(alpha = 0.35f), radius = r * 0.45f, center = c)
        drawCircle(color, radius = r * 0.25f, center = c)
        drawCircle(color.copy(alpha = 0.6f), radius = r, center = c, style = Stroke(2.dp.toPx()))

        rotate(spin, c) {
            for (i in 0 until 4) {
                drawArc(
                    color = color, startAngle = i * 90f + 10f, sweepAngle = 60f, useCenter = false,
                    topLeft = Offset(c.x - r * 1.3f, c.y - r * 1.3f),
                    size = Size(r * 2.6f, r * 2.6f),
                    style = Stroke(5.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }
        rotate(-spin * 1.4f, c) {
            for (i in 0 until 6) {
                drawArc(
                    color = color.copy(alpha = 0.7f), startAngle = i * 60f, sweepAngle = 25f,
                    useCenter = false,
                    topLeft = Offset(c.x - r * 1.6f, c.y - r * 1.6f),
                    size = Size(r * 3.2f, r * 3.2f),
                    style = Stroke(2.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }
    }
}
