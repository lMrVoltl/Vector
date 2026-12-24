package com.voltage.vector.ui.components

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

fun <T> vectorSpring() = spring<T>(
    dampingRatio = 0.78f,
    stiffness = Spring.StiffnessMediumLow
)

fun <T> vectorSnappySpring() = spring<T>(
    dampingRatio = Spring.DampingRatioMediumBouncy,
    stiffness = Spring.StiffnessMedium
)

fun Modifier.bounceClick(
    enabled: Boolean = true,
    haptic: Boolean = true,
    scaleDown: Float = 0.94f,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val hapticFeedback = LocalHapticFeedback.current

    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) scaleDown else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "bounceScale"
    )

    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = null
        ) {
            if (haptic) {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            onClick()
        }
}

fun hyperOsTabTransition(direction: Int): ContentTransform {
    val enter = slideInHorizontally(
        animationSpec = spring(
            dampingRatio = 0.84f,
            stiffness = 380f
        ),
        initialOffsetX = { fullWidth -> (fullWidth * 0.14f * direction).toInt() }
    ) + scaleIn(
        initialScale = 0.96f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 380f)
    ) + fadeIn(animationSpec = tween(220))

    val exit = slideOutHorizontally(
        animationSpec = spring(
            dampingRatio = 0.88f,
            stiffness = 420f
        ),
        targetOffsetX = { fullWidth -> (-fullWidth * 0.12f * direction).toInt() }
    ) + scaleOut(
        targetScale = 0.97f,
        animationSpec = tween(180)
    ) + fadeOut(animationSpec = tween(160))

    return enter togetherWith exit
}

/**
 * Концентрические дышащие кольца и вращающаяся дуга для кнопки подключения.
 */
@Composable
fun PulsingHaloRing(
    isActive: Boolean,
    isConnecting: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "heroHalo")
    val wave1 by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (isConnecting) 1200 else 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave1"
    )
    val wave2 by infinite.animateFloat(
        initialValue = 0.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (isConnecting) 1200 else 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave2"
    )
    val rotation by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "spinArc"
    )

    val ringVisibility by animateFloatAsState(
        targetValue = if (isActive || isConnecting) 1f else 0f,
        animationSpec = tween(320),
        label = "haloAlpha"
    )

    Canvas(modifier = modifier) {
        if (ringVisibility <= 0.01f) return@Canvas
        val center = Offset(size.width / 2f, size.height / 2f)
        val minRadius = size.minDimension * 0.34f
        val maxRadius = size.minDimension * 0.5f

        listOf(wave1, wave2 % 1f).forEach { progress ->
            val r = minRadius + (maxRadius - minRadius) * progress
            val a = (1f - progress) * (if (isConnecting) 0.38f else 0.24f) * ringVisibility
            drawCircle(
                color = accentColor.copy(alpha = a.coerceIn(0f, 1f)),
                radius = r,
                center = center,
                style = Stroke(width = 2.5.dp.toPx())
            )
        }

        if (isConnecting) {
            val arcRadius = size.minDimension * 0.415f
            drawArc(
                color = accentColor.copy(alpha = 0.9f),
                startAngle = rotation,
                sweepAngle = 92f,
                useCenter = false,
                topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
                size = Size(arcRadius * 2f, arcRadius * 2f),
                style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
fun AnimatedStatusDot(
    isActive: Boolean,
    isConnecting: Boolean,
    activeColor: Color,
    connectingColor: Color,
    idleColor: Color,
    size: Dp = 8.dp
) {
    val infinite = rememberInfiniteTransition(label = "statusDot")
    val pulse by infinite.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (isConnecting) 550 else 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dotPulse"
    )
    val color = when {
        isConnecting -> connectingColor
        isActive -> activeColor
        else -> idleColor
    }
    Box(
        modifier = Modifier
            .size(size)
            .graphicsLayer {
                val s = if (isActive || isConnecting) 0.85f + 0.25f * pulse else 1f
                scaleX = s
                scaleY = s
                alpha = if (isActive || isConnecting) pulse else 0.65f
            }
            .clip(CircleShape)
            .background(color)
    )
}
