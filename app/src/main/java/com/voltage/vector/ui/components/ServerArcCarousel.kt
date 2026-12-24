package com.voltage.vector.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

data class ArcServerItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val pingMs: Int,
    val isAuto: Boolean = false
)

@Composable
fun ServerArcCarousel(
    items: List<ArcServerItem>,
    selectedId: String,
    hapticsEnabled: Boolean,
    onSelect: (ArcServerItem) -> Unit,
    modifier: Modifier = Modifier
) {
    if (items.isEmpty()) return

    val selectedIndex = items.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
    val scrollPosition = remember { Animatable(selectedIndex.toFloat()) }
    var lastHapticIndex by remember { mutableIntStateOf(selectedIndex) }
    var flingJob by remember { mutableStateOf<Job?>(null) }

    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val itemSpacingPx = with(density) { 56.dp.toPx() }
    val decaySpec = remember { exponentialDecay<Float>(frictionMultiplier = 1.35f) }

    LaunchedEffect(items.size) {
        scrollPosition.updateBounds(0f, items.lastIndex.toFloat())
    }

    LaunchedEffect(selectedIndex, items.size) {
        val target = selectedIndex.coerceIn(0, items.lastIndex).toFloat()
        if (abs(scrollPosition.value - target) > 0.01f && flingJob?.isActive != true) {
            scrollPosition.animateTo(
                targetValue = target,
                animationSpec = spring(dampingRatio = 0.78f, stiffness = 340f)
            )
        }
    }

    val containerBg = MaterialTheme.colorScheme.surfaceContainerLow
    val arcLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val activeAccent = MaterialTheme.colorScheme.primary
    val secondaryAccent = MaterialTheme.colorScheme.secondary
    val currentDisplayIndex = scrollPosition.value.roundToInt().coerceIn(0, items.lastIndex)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 280.dp),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = containerBg),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(items) {
                    val velocityTracker = VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = {
                            flingJob?.cancel()
                            velocityTracker.resetTracking()
                            scrollPosition.updateBounds(-0.45f, items.lastIndex + 0.45f)
                        },
                        onDragEnd = {
                            val velY = velocityTracker.calculateVelocity().y
                            val indexVelocity = (-velY / itemSpacingPx).coerceIn(-40f, 40f)

                            flingJob = scope.launch {
                                scrollPosition.updateBounds(0f, items.lastIndex.toFloat())
                                if (abs(indexVelocity) > 0.55f) {
                                    scrollPosition.animateDecay(
                                        initialVelocity = indexVelocity,
                                        animationSpec = decaySpec
                                    ) {
                                        val nearest = value.roundToInt().coerceIn(0, items.lastIndex)
                                        if (nearest != lastHapticIndex) {
                                            lastHapticIndex = nearest
                                            if (hapticsEnabled) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }
                                    }
                                }
                                val snapped = scrollPosition.value.roundToInt().coerceIn(0, items.lastIndex)
                                scrollPosition.animateTo(
                                    targetValue = snapped.toFloat(),
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioLowBouncy,
                                        stiffness = 380f
                                    )
                                )
                                onSelect(items[snapped])
                            }
                        },
                        onDragCancel = {
                            flingJob = scope.launch {
                                scrollPosition.updateBounds(0f, items.lastIndex.toFloat())
                                val snapped = scrollPosition.value.roundToInt().coerceIn(0, items.lastIndex)
                                scrollPosition.animateTo(
                                    targetValue = snapped.toFloat(),
                                    animationSpec = vectorSpring()
                                )
                                onSelect(items[snapped])
                            }
                        }
                    ) { change, dragAmount ->
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        scope.launch {
                            val deltaIndex = -dragAmount / (itemSpacingPx * 0.85f)
                            val nextVal = (scrollPosition.value + deltaIndex)
                                .coerceIn(-0.45f, items.lastIndex + 0.45f)
                            scrollPosition.snapTo(nextVal)
                            val nearest = nextVal.roundToInt().coerceIn(0, items.lastIndex)
                            if (nearest != lastHapticIndex) {
                                lastHapticIndex = nearest
                                if (hapticsEnabled) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = size.height * 1.15f
                val left = -radius * 1.52f
                val top = (size.height - radius * 2f) / 2f
                drawArc(
                    color = arcLineColor,
                    startAngle = -42f,
                    sweepAngle = 84f,
                    useCenter = false,
                    topLeft = Offset(left, top),
                    size = Size(radius * 2f, radius * 2f),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                )
                drawArc(
                    color = activeAccent.copy(alpha = 0.72f),
                    startAngle = -10f,
                    sweepAngle = 20f,
                    useCenter = false,
                    topLeft = Offset(left, top),
                    size = Size(radius * 2f, radius * 2f),
                    style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // Показываем до 7 элементов в видимой зоне дуги
            items.forEachIndexed { index, item ->
                val delta = index - scrollPosition.value
                if (abs(delta) <= 3.5f) {
                    val isCentered = abs(delta) < 0.45f
                    val yOffset = delta * itemSpacingPx
                    val xOffset = with(density) { (16f - (delta * delta) * 9.5f).dp.toPx() }
                    val rotation = delta * 4.2f
                    val scale = (1f - abs(delta) * 0.08f).coerceIn(0.76f, 1.02f)
                    val alpha = (1f - abs(delta) * 0.28f).coerceIn(0.16f, 1f)

                    val cardColor by animateColorAsState(
                        targetValue = if (isCentered) MaterialTheme.colorScheme.surface else Color.Transparent,
                        animationSpec = tween(180),
                        label = "arcCardBg"
                    )
                    val borderColor by animateColorAsState(
                        targetValue = if (isCentered) activeAccent.copy(alpha = 0.65f) else Color.Transparent,
                        animationSpec = tween(180),
                        label = "arcCardBorder"
                    )
                    val elevation by animateDpAsState(
                        targetValue = if (isCentered) 3.dp else 0.dp,
                        animationSpec = vectorSpring(),
                        label = "arcCardElev"
                    )

                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .fillMaxWidth(0.88f)
                            .graphicsLayer {
                                translationX = xOffset
                                translationY = yOffset
                                rotationZ = rotation
                                scaleX = scale
                                scaleY = scale
                                this.alpha = alpha
                            }
                    ) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .clickable {
                                    flingJob?.cancel()
                                    flingJob = scope.launch {
                                        scrollPosition.updateBounds(0f, items.lastIndex.toFloat())
                                        if (hapticsEnabled) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        scrollPosition.animateTo(
                                            targetValue = index.toFloat(),
                                            animationSpec = spring(dampingRatio = 0.76f, stiffness = 360f)
                                        )
                                        onSelect(item)
                                    }
                                },
                            shape = RoundedCornerShape(18.dp),
                            color = cardColor,
                            tonalElevation = elevation,
                            shadowElevation = elevation,
                            border = if (isCentered) BorderStroke(1.2.dp, borderColor) else null
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 13.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(
                                                if (isCentered) activeAccent.copy(alpha = 0.14f)
                                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (item.isAuto) Icons.Rounded.AutoAwesome else Icons.Rounded.Public,
                                            contentDescription = null,
                                            tint = if (isCentered) activeAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = if (isCentered) FontWeight.SemiBold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = item.subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (item.pingMs > 0) {
                                        val pingColor = when {
                                            item.pingMs < 120 -> MaterialTheme.colorScheme.tertiary
                                            item.pingMs < 260 -> secondaryAccent
                                            else -> MaterialTheme.colorScheme.error
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = pingColor.copy(alpha = 0.12f)
                                        ) {
                                            Text(
                                                text = "${item.pingMs} мс",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = pingColor,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    if (isCentered) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(activeAccent)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Мягкое затухание сверху и снизу карточки для плавного ухода элементов
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(28.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(containerBg, Color.Transparent)
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(28.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, containerBg)
                        )
                    )
            )

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 12.dp, end = 14.dp)
            ) {
                AnimatedContent(
                    targetState = currentDisplayIndex + 1,
                    transitionSpec = {
                        (slideInVertically { it / 2 } + fadeIn(tween(120))) togetherWith
                            (slideOutVertically { -it / 2 } + fadeOut(tween(120)))
                    },
                    label = "arcCounter"
                ) { num ->
                    Text(
                        text = "$num / ${items.size}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}
