package com.nxmatrix.standby.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.nxmatrix.standby.logic.Mood
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import com.nxmatrix.standby.live.AiEyeState
import com.nxmatrix.standby.logic.Gaze
import kotlin.random.Random
import kotlinx.coroutines.delay

val EYE_THEMES = listOf(Color(0xFF3B82F6), Color(0xFFEC4899), Color(0xFF10B981), Color(0xFFF59E0B))

/**
 * A pair of eyes that breathe, blink, look toward the user, react to voice and
 * smile when [happy] is true. Without a face to follow they glance around.
 */
@Composable
fun AiEye(
    state: AiEyeState,
    level: Float,
    gaze: Gaze?,
    happy: Boolean,
    theme: Int,
    mood: Mood,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "eye")
    val breath by transition.animateFloat(
        initialValue = 0.97f,
        targetValue = 1.03f,
        animationSpec = infiniteRepeatable(tween(1800), RepeatMode.Reverse),
        label = "breath",
    )
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(4000, easing = LinearEasing)),
        label = "rotation",
    )
    val joy by animateFloatAsState(gaze?.smile ?: 0f, tween(180), label = "smile")
    val voice by animateFloatAsState(level, tween(100), label = "voice")

    val lookX = remember { Animatable(0f) }
    val lookY = remember { Animatable(0f) }
    val soft = spring<Float>(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow)
    LaunchedEffect(gaze?.x) {
        if (gaze != null) {
            lookX.animateTo(gaze.x, soft)
        } else {
            while (true) {
                delay(Random.nextLong(1500, 4000))
                lookX.animateTo(Random.nextFloat() - 0.5f, soft)
            }
        }
    }
    LaunchedEffect(gaze?.y) { lookY.animateTo(gaze?.y ?: 0f, soft) }

    val lid = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(Random.nextLong(2000, 6000))
            lid.animateTo(0.08f, tween(90))
            lid.animateTo(1f, tween(140))
        }
    }

    val accent = when (state) {
        AiEyeState.IDLE -> EYE_THEMES[theme % EYE_THEMES.size]
        AiEyeState.LISTENING -> Color(0xFF22D3EE)
        AiEyeState.THINKING -> Color(0xFFA855F7)
        AiEyeState.SPEAKING -> Color(0xFF60A5FA)
    }

    Canvas(modifier) {
        val grow = if (mood == Mood.SURPRISED) 1.2f else 1f
        val radius = size.minDimension * 0.19f * grow * (breath + voice * 0.3f)
        val openness = when (mood) {
            Mood.SLEEPY -> 0.18f
            Mood.SAD -> 0.6f
            else -> 1f
        }
        val spacing = size.minDimension * 0.3f
        val look = Offset(lookX.value * radius * 0.35f, lookY.value * radius * 0.3f)
        for (side in listOf(-1f, 1f)) {
            val eye = center + Offset(side * spacing + look.x * 0.4f, look.y * 0.4f)
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(accent.copy(alpha = 0.3f), Color.Transparent),
                    center = eye,
                    radius = radius * 1.6f,
                ),
                radius = radius * 1.6f,
                center = eye,
            )
            if (mood == Mood.LOVE) {
                drawHeart(eye, radius * 0.75f * breath)
                continue
            }
            if (mood == Mood.SAD) {
                drawCircle(Color(0xFF7DD3FC), radius * 0.13f, eye + Offset(side * radius * 0.5f, radius * 0.75f))
            }
            if (happy || mood == Mood.HAPPY || (mood == Mood.NEUTRAL && joy > 0.72f)) {
                drawArc(
                    color = accent,
                    startAngle = 200f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(eye.x - radius * 0.7f, eye.y - radius * 0.35f),
                    size = Size(radius * 1.4f, radius * 1.4f),
                    style = Stroke(radius * 0.18f, cap = StrokeCap.Round),
                )
                drawCircle(
                    Color(0x66F472B6),
                    radius = radius * 0.22f,
                    center = eye + Offset(side * radius * 0.55f, radius * 0.6f),
                )
                continue
            }
            scale(scaleX = 1f, scaleY = lid.value * openness, pivot = eye) {
                val ring = radius * 0.78f
                drawCircle(accent.copy(alpha = 0.35f), ring, eye, style = Stroke(6f))
                drawArc(
                    color = accent,
                    startAngle = rotation * -side,
                    sweepAngle = 110f,
                    useCenter = false,
                    topLeft = Offset(eye.x - ring, eye.y - ring),
                    size = Size(ring * 2, ring * 2),
                    style = Stroke(8f),
                )
                val pupil = eye + look
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(accent, Color(0xFF090D16)),
                        center = pupil,
                        radius = radius * 0.48f,
                    ),
                    radius = radius * 0.48f,
                    center = pupil,
                )
                drawCircle(
                    Color.White.copy(alpha = 0.9f),
                    radius = radius * 0.1f,
                    center = pupil + Offset(radius * 0.16f, -radius * 0.16f),
                )
            }
        }
    }
}

private fun DrawScope.drawHeart(center: Offset, size: Float) {
    val path = Path().apply {
        moveTo(center.x, center.y + size * 0.8f)
        cubicTo(center.x - size * 1.6f, center.y - size * 0.2f, center.x - size * 0.6f, center.y - size * 1.2f,
            center.x, center.y - size * 0.35f)
        cubicTo(center.x + size * 0.6f, center.y - size * 1.2f, center.x + size * 1.6f, center.y - size * 0.2f,
            center.x, center.y + size * 0.8f)
        close()
    }
    drawPath(path, Color(0xFFF472B6))
}
