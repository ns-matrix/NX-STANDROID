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
import androidx.compose.foundation.layout.fillMaxSize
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

    val accent by androidx.compose.animation.animateColorAsState(when (state) {
        AiEyeState.IDLE -> EYE_THEMES[theme % EYE_THEMES.size]
        AiEyeState.LISTENING -> Color(0xFF22D3EE)
        AiEyeState.THINKING -> Color(0xFFA855F7)
        AiEyeState.SPEAKING -> Color(0xFF60A5FA)
    }, tween(220), label = "mood")
    val lift by animateFloatAsState(when {
        happy -> -0.24f
        state == AiEyeState.LISTENING -> -0.16f
        state == AiEyeState.THINKING -> 0.10f
        else -> 0f
    }, spring(0.48f, 240f), label = "bounce")

    Canvas(modifier) {
        val radius = size.minDimension * 0.19f * (breath + voice * 0.3f)
        val spacing = size.minDimension * 0.3f
        val look = Offset(lookX.value * radius * 0.35f, lookY.value * radius * 0.3f)
        val phase = rotation * kotlin.math.PI.toFloat() / 180f
        val origin = center + Offset(0f, radius * (lift - 0.26f))
        val mouth = origin + Offset(0f, 1.12f * radius)
        when (state) {
            AiEyeState.THINKING, AiEyeState.SPEAKING -> {
                val dots = state == AiEyeState.THINKING
                val count = if (dots) 1 else 3
                for (i in -count..count) {
                    val wave = kotlin.math.sin(phase * (if (dots) 4 else 9) + i * 1.1f)
                    val x = mouth + Offset(i * radius * 0.17f, 0f)
                    if (dots) {
                        drawCircle(accent, radius * 0.055f, x + Offset(0f, wave * radius * 0.075f))
                    } else {
                        val bar = Offset(0f, radius * (0.10f + 0.07f * wave + voice * 0.08f))
                        drawLine(accent, x - bar, x + bar, radius * 0.09f, StrokeCap.Round)
                    }
                }
            }
            AiEyeState.LISTENING -> {
                val pulse = (rotation % 90f) / 90f
                drawCircle(accent.copy(alpha = 1f - pulse), radius * (0.09f + pulse * 0.24f),
                    mouth, style = Stroke(radius * 0.035f))
                drawCircle(accent, radius * 0.08f, mouth)
            }
            else -> drawArc(accent, 25f, 130f, false,
                mouth - Offset(radius * 0.28f, radius * 0.25f),
                Size(radius * 0.56f, radius * 0.35f),
                style = Stroke(radius * 0.065f, cap = StrokeCap.Round))
        }
        for (side in listOf(-1f, 1f)) {
            val eye = origin + Offset(side * spacing + look.x * 0.4f, look.y * 0.4f)
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(accent.copy(alpha = 0.3f), Color.Transparent),
                    center = eye,
                    radius = radius * 1.6f,
                ),
                radius = radius * 1.6f,
                center = eye,
            )
            if (happy || joy > 0.72f) {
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
            scale(scaleX = 1f, scaleY = lid.value, pivot = eye) {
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

@Composable
fun Sparkles(event: Int) {
    val burst = remember(event) { Animatable(0f) }
    LaunchedEffect(event) { burst.animateTo(1f, tween(1300, easing = LinearEasing)) }
    Canvas(Modifier.fillMaxSize()) {
        val t = burst.value
        val unit = size.minDimension
        for (i in 0 until 24) {
            val theta = i * 2.4f
            val speed = unit * (0.38f + (i % 5) * 0.12f)
            val point = center + Offset(kotlin.math.cos(theta) * speed * t * 1.6f,
                kotlin.math.sin(theta) * speed * t + unit * (t * t - 0.7f * t))
            val color = EYE_THEMES[i % EYE_THEMES.size].copy(alpha = 1f - t)
            val arm = unit * 0.024f * (1f - t)
            val dx = Offset(arm, 0f)
            val dy = Offset(0f, arm)
            drawLine(color, point - dx, point + dx, unit * 0.008f, StrokeCap.Round)
            drawLine(color, point - dy, point + dy, unit * 0.008f, StrokeCap.Round)
        }
    }
}
