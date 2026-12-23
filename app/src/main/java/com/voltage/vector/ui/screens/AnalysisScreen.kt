package com.voltage.vector.ui.screens

import android.net.TrafficStats
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.voltage.vector.data.LogLevel
import com.voltage.vector.data.ServerNode
import com.voltage.vector.data.VectorLogger
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun AnalysisScreen(
    isConnected: Boolean,
    nodes: List<ServerNode>
) {
    val logs by VectorLogger.logs.collectAsState()
    val clipboard = LocalClipboardManager.current
    var logFilter by remember { mutableStateOf<LogLevel?>(null) }

    var rxSpeed by remember { mutableLongStateOf(0L) }
    var txSpeed by remember { mutableLongStateOf(0L) }
    val rxHistory = remember { mutableStateListOf<Float>().apply { repeat(28) { add(0f) } } }
    val txHistory = remember { mutableStateListOf<Float>().apply { repeat(28) { add(0f) } } }

    LaunchedEffect(Unit) {
        var prevRx = TrafficStats.getTotalRxBytes().coerceAtLeast(0L)
        var prevTx = TrafficStats.getTotalTxBytes().coerceAtLeast(0L)
        while (true) {
            delay(1000L)
            val nowRx = TrafficStats.getTotalRxBytes().coerceAtLeast(0L)
            val nowTx = TrafficStats.getTotalTxBytes().coerceAtLeast(0L)
            rxSpeed = (nowRx - prevRx).coerceAtLeast(0L)
            txSpeed = (nowTx - prevTx).coerceAtLeast(0L)
            prevRx = nowRx
            prevTx = nowTx

            rxHistory.removeAt(0)
            rxHistory.add(rxSpeed.toFloat())
            txHistory.removeAt(0)
            txHistory.add(txSpeed.toFloat())
        }
    }

    val aliveCount = nodes.count { it.pingMs > 0 }
    val bestPing = nodes.mapNotNull { it.pingMs.takeIf { p -> p > 0 } }.minOrNull()
    val filteredLogs = remember(logs, logFilter) {
        if (logFilter == null) logs.reversed() else logs.filter { it.level == logFilter }.reversed()
    }

    val rxColor = MaterialTheme.colorScheme.primary
    val txColor = MaterialTheme.colorScheme.secondary

    Column(modifier = Modifier.fillMaxSize()) {
        // Карточка скорости и графика
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
            )
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.ArrowDownward, null, tint = rxColor, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Column {
                            Text("Загрузка", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(formatSpeed(rxSpeed), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.ArrowUpward, null, tint = txColor, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Column {
                            Text("Отдача", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(formatSpeed(txSpeed), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(74.dp)
                ) {
                    val maxVal = maxOf(
                        rxHistory.maxOrNull() ?: 1f,
                        txHistory.maxOrNull() ?: 1f,
                        10240f
                    )
                    val stepX = size.width / (rxHistory.size - 1).coerceAtLeast(1)

                    fun drawLineChart(points: List<Float>, color: androidx.compose.ui.graphics.Color) {
                        val path = Path()
                        points.forEachIndexed { idx, value ->
                            val x = idx * stepX
                            val y = size.height - (value / maxVal) * (size.height - 8.dp.toPx()) - 4.dp.toPx()
                            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(path, color = color, style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round))
                    }

                    drawLine(
                        color = rxColor.copy(alpha = 0.15f),
                        start = Offset(0f, size.height - 2f),
                        end = Offset(size.width, size.height - 2f),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawLineChart(txHistory, txColor.copy(alpha = 0.7f))
                    drawLineChart(rxHistory, rxColor)
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Статус: ${if (isConnected) "Туннель активен" else "Отключено"} • Живых узлов: $aliveCount/${nodes.size} • Лучший пинг: ${bestPing?.let { "$it мс" } ?: "--"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Заголовок логов
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Terminal, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Журнал и ошибки", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            Row {
                IconButton(onClick = {
                    val allText = filteredLogs.joinToString("\n") { "[${it.timestamp}] ${it.level.label}/${it.tag}: ${it.message}" }
                    clipboard.setText(AnnotatedString(allText))
                }) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Копировать", modifier = Modifier.size(19.dp))
                }
                IconButton(onClick = { VectorLogger.clear() }) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = "Очистить", modifier = Modifier.size(20.dp))
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = logFilter == null, onClick = { logFilter = null }, label = { Text("Все") })
            FilterChip(selected = logFilter == LogLevel.INFO, onClick = { logFilter = LogLevel.INFO }, label = { Text("Инфо") })
            FilterChip(selected = logFilter == LogLevel.ERROR, onClick = { logFilter = LogLevel.ERROR }, label = { Text("Ошибки") })
        }

        Spacer(modifier = Modifier.height(6.dp))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (filteredLogs.isEmpty()) {
                item {
                    Text(
                        text = "Событий пока нет. Подключи туннель или обнови подписку.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                items(filteredLogs, key = { it.id }) { entry ->
                    val badgeColor = when (entry.level) {
                        LogLevel.ERROR -> MaterialTheme.colorScheme.error
                        LogLevel.WARN -> MaterialTheme.colorScheme.secondary
                        LogLevel.INFO -> MaterialTheme.colorScheme.tertiary
                    }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        )
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${entry.level.label} • ${entry.tag}",
                                    color = badgeColor,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                                Text(
                                    text = entry.timestamp,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = entry.message,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatSpeed(bytesPerSec: Long): String {
    return when {
        bytesPerSec >= 1024 * 1024 -> String.format(Locale.US, "%.2f МБ/с", bytesPerSec / (1024.0 * 1024.0))
        bytesPerSec >= 1024 -> String.format(Locale.US, "%.1f КБ/с", bytesPerSec / 1024.0)
        else -> "$bytesPerSec Б/с"
    }
}
