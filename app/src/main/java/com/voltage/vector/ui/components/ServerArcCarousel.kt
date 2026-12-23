package com.voltage.vector.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val itemSpacingPx = with(density) { 68.dp.toPx() }

    LaunchedEffect(selectedIndex, items.size) {
        val target = selectedIndex.coerceIn(0, items.lastIndex).toFloat()
        if (abs(scrollPosition.value - target) > 0.01f) {
            scrollPosition.animateTo(
                targetValue = target,
                animationSpec = spring(
                    dampingRatio = 0.78f,
                    stiffness = 340f
                )
            )
        }
    }

    val arcLineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val activeAccent = MaterialTheme.colorScheme.primary
    val secondaryAccent = MaterialTheme.colorScheme.secondary
    val currentDisplayIndex = scrollPosition.value.roundToInt().coerceIn(0, items.lastIndex)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .height(250.dp),
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(items) {
                    detectVerticalDragGestures(
                        onDragEnd = {
                            scope.launch {
                                val snapped = scrollPosition.value
                                    .roundToInt()
                                    .coerceIn(0, items.lastIndex)
                                scrollPosition.animateTo(
                                    targetValue = snapped.toFloat(),
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioLowBouncy,
                                        stiffness = 360f
                                    )
                                )
                                onSelect(items[snapped])
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                val snapped = scrollPosition.value
                                    .roundToInt()
                                    .coerceIn(0, items.lastIndex)
                                scrollPosition.animateTo(snapped.toFloat())
                                onSelect(items[snapped])
                            }
                        }
                    ) { change, dragAmount ->
                        change.consume()
                        scope.launch {
                            val deltaIndex = -dragAmount / itemSpacingPx
                            val nextVal = (scrollPosition.value + deltaIndex)
                                .coerceIn(-0.35f, items.lastIndex + 0.35f)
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
            // Фоновая дуга как на видео
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = size.height * 1.15f
                val left = -radius * 1.48f
                val top = (size.height - radius * 2f) / 2f
                drawArc(
                    color = arcLineColor,
                    startAngle = -38f,
                    sweepAngle = 76f,
                    useCenter = false,
                    topLeft = Offset(left, top),
                    size = Size(radius * 2f, radius * 2f),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // Элементы на дуге
            items.forEachIndexed { index, item ->
                val delta = index - scrollPosition.value
                if (abs(delta) <= 2.4f) {
                    val isCentered = abs(delta) < 0.45f
                    val yOffset = delta * itemSpacingPx
                    val xOffset = with(density) { (16f - (delta * delta) * 14f).dp.toPx() }
                    val rotation = delta * 6.5f
                    val scale = (1f - abs(delta) * 0.11f).coerceIn(0.78f, 1.02f)
                    val alpha = (1f - abs(delta) * 0.44f).coerceIn(0.16f, 1f)

                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .fillMaxWidth(0.86f)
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
                                    scope.launch {
                                        if (hapticsEnabled) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        scrollPosition.animateTo(
                                            targetValue = index.toFloat(),
                                            animationSpec = spring(
                                                dampingRatio = 0.75f,
                                                stiffness = 340f
                                            )
                                        )
                                        onSelect(item)
                                    }
                                },
                            shape = RoundedCornerShape(18.dp),
                            color = if (isCentered) {
                                MaterialTheme.colorScheme.surface
                            } else {
                                Color.Transparent
                            },
                            border = if (isCentered) {
                                BorderStroke(1.2.dp, activeAccent.copy(alpha = 0.6f))
                            } else {
                                null
                            }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = if (item.isAuto) Icons.Rounded.AutoAwesome else Icons.Rounded.Public,
                                        contentDescription = null,
                                        tint = if (isCentered) activeAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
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
                                        Text(
                                            text = "${item.pingMs} мс",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = when {
                                                item.pingMs < 120 -> MaterialTheme.colorScheme.tertiary
                                                item.pingMs < 260 -> secondaryAccent
                                                else -> MaterialTheme.colorScheme.error
                                            },
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                    }
                                    if (isCentered) {
                                        Box(
                                            modifier = Modifier
                                                .size(9.dp)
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

            // Счётчик сверху справа
            Text(
                text = "${currentDisplayIndex + 1} / ${items.size}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 12.dp, end = 16.dp)
            )

            // Подсказка снизу справа
            Text(
                text = "Прокрути дугу",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(bottom = 12.dp, end = 16.dp)
            )
        }
    }
}
