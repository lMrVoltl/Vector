package com.voltage.vector.ui.components

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

fun Modifier.bounceClick(
    enabled: Boolean = true,
    haptic: Boolean = true,
    scaleDown: Float = 0.95f,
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
