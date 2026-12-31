package com.nxmatrix.standby.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import com.nxmatrix.standby.live.AiEyeState

/** Animated background eye. It breathes when idle and reacts to voice loudness. */
@Composable
fun AiEye(state: AiEyeState, level: Float, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "eye")
    val breath by transition.animateFloat(
        initialValue = 0.95f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(tween(1800), RepeatMode.Reverse),
        label = "breath",
    )
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(4000, easing = LinearEasing)),
        label = "rotation",
    )
    val voice by animateFloatAsState(level, tween(100), label = "voice")

    val accent = when (state) {
        AiEyeState.IDLE -> Color(0xFF3B82F6)
        AiEyeState.LISTENING -> Color(0xFF22D3EE)
        AiEyeState.THINKING -> Color(0xFFA855F7)
        AiEyeState.SPEAKING -> Color(0xFF60A5FA)
    }

    Canvas(modifier) {
        val radius = size.minDimension * 0.28f * (breath + voice * 0.35f)
        val glow = radius * 1.6f
        drawCircle(
            brush = Brush.radialGradient(
                listOf(accent.copy(alpha = 0.33f), Color(0x33A855F7), Color.Transparent),
                center = center,
                radius = glow,
            ),
            radius = glow,
        )
        val ring = radius * 0.75f
        drawCircle(accent.copy(alpha = 0.35f), radius = ring, style = Stroke(6f))
        drawArc(
            color = accent,
            startAngle = rotation,
            sweepAngle = 110f,
            useCenter = false,
            topLeft = Offset(center.x - ring, center.y - ring),
            size = Size(ring * 2, ring * 2),
            style = Stroke(8f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFF1D4ED8), Color(0xFF090D16)),
                center = center,
                radius = radius * 0.45f,
            ),
            radius = radius * 0.45f,
        )
    }
}
