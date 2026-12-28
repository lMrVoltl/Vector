package com.voltage.vector.ui.screens

import android.net.TrafficStats
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.voltage.vector.data.AppSettings
import com.voltage.vector.data.DEFAULT_CHECK_SERVICES
import com.voltage.vector.data.LogLevel
import com.voltage.vector.data.ServerNode
import com.voltage.vector.data.ServiceCheckItem
import com.voltage.vector.data.VectorLogger
import com.voltage.vector.ui.components.AnimatedStatusDot
import com.voltage.vector.ui.components.bounceClick
import com.voltage.vector.ui.components.vectorSnappySpring
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.Locale
import java.util.UUID
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

private data class IpCheckResult(
    val ip: String,
    val subtitle: String,
    val latencyMs: Int,
    val isError: Boolean = false
)

private enum class ServiceCheckStatus { IDLE, CHECKING, OK, FAIL }

private data class ServiceCheckState(
    val status: ServiceCheckStatus = ServiceCheckStatus.IDLE,
    val latencyMs: Int = -1,
    val detail: String = ""
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnalysisScreen(
    isConnected: Boolean,
    activeSocksPort: Int,
    nodes: List<ServerNode>,
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit
) {
    val logs by VectorLogger.logs.collectAsState()
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var logFilter by remember { mutableStateOf<LogLevel?>(null) }
    var copiedFeedback by remember { mutableStateOf(false) }

    val effectiveProxyPort = if (isConnected && activeSocksPort > 0) activeSocksPort else 0
    var cachedExitCountry by remember(effectiveProxyPort) { mutableStateOf<String?>(null) }

    val allServices = remember(settings.customServices) {
        DEFAULT_CHECK_SERVICES + settings.customServices
    }
    val serviceStates = remember { mutableStateMapOf<String, ServiceCheckState>() }
    var isCheckingServices by remember { mutableStateOf(false) }
    var showAddServiceDialog by remember { mutableStateOf(false) }
    var selectedService by remember { mutableStateOf<ServiceCheckItem?>(null) }

    fun checkSingleService(item: ServiceCheckItem) = scope.launch {
        val portSnapshot = effectiveProxyPort
        serviceStates[item.id] = ServiceCheckState(status = ServiceCheckStatus.CHECKING)
        val country = if (item.id == "antigravity" || item.id == "gemini") {
            cachedExitCountry ?: fetchExitCountryCode(portSnapshot)?.also { cachedExitCountry = it }
        } else {
            cachedExitCountry
        }
        serviceStates[item.id] = performServiceCheck(item.id, item.url, portSnapshot, country)
    }

    fun checkAllServices() {
        if (isCheckingServices) return
        scope.launch {
            isCheckingServices = true
            val portSnapshot = effectiveProxyPort
            allServices.forEach { item ->
                serviceStates[item.id] = ServiceCheckState(status = ServiceCheckStatus.CHECKING)
            }
            val country = cachedExitCountry ?: fetchExitCountryCode(portSnapshot)?.also { cachedExitCountry = it }
            allServices.map { item ->
                launch {
                    serviceStates[item.id] = performServiceCheck(item.id, item.url, portSnapshot, country)
                }
            }.joinAll()
            isCheckingServices = false
        }
    }

    var rxSpeed by remember { mutableLongStateOf(0L) }
    var txSpeed by remember { mutableLongStateOf(0L) }
    var peakRxSpeed by remember { mutableLongStateOf(0L) }
    var sessionRxBytes by remember { mutableLongStateOf(0L) }
    var sessionTxBytes by remember { mutableLongStateOf(0L) }
    val rxHistory = remember { mutableStateListOf<Float>().apply { repeat(28) { add(0f) } } }
    val txHistory = remember { mutableStateListOf<Float>().apply { repeat(28) { add(0f) } } }

    var isCheckingIp by remember { mutableStateOf(false) }
    var ipResult by remember { mutableStateOf<IpCheckResult?>(null) }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(1400L)
            copiedFeedback = false
        }
    }

    LaunchedEffect(isConnected) {
        sessionRxBytes = 0L
        sessionTxBytes = 0L
        peakRxSpeed = 0L
    }

    LaunchedEffect(Unit) {
        var prevRx = TrafficStats.getTotalRxBytes().coerceAtLeast(0L)
        var prevTx = TrafficStats.getTotalTxBytes().coerceAtLeast(0L)
        while (true) {
            delay(1000L)
            val nowRx = TrafficStats.getTotalRxBytes().coerceAtLeast(0L)
            val nowTx = TrafficStats.getTotalTxBytes().coerceAtLeast(0L)
            val dRx = (nowRx - prevRx).coerceAtLeast(0L)
            val dTx = (nowTx - prevTx).coerceAtLeast(0L)
            rxSpeed = dRx
            txSpeed = dTx
            if (dRx > peakRxSpeed) peakRxSpeed = dRx
            sessionRxBytes += dRx
            sessionTxBytes += dTx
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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // График скорости
        item(key = "speed_chart") {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(rxColor.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.ArrowDownward, null, tint = rxColor, modifier = Modifier.size(18.dp))
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text("Загрузка", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(formatSpeed(rxSpeed), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Отдача", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(formatSpeed(txSpeed), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(txColor.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.ArrowUpward, null, tint = txColor, modifier = Modifier.size(18.dp))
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
                    val bottomY = size.height - 4.dp.toPx()

                    fun buildSmoothPath(points: List<Float>, closeForFill: Boolean): Path {
                        val path = Path()
                        if (points.isEmpty()) return path
                        val coords = points.mapIndexed { idx, value ->
                            Offset(
                                x = idx * stepX,
                                y = bottomY - (value / maxVal) * (bottomY - 6.dp.toPx())
                            )
                        }
                        path.moveTo(coords.first().x, coords.first().y)
                        for (i in 1 until coords.size) {
                            val prev = coords[i - 1]
                            val cur = coords[i]
                            val cx = (prev.x + cur.x) / 2f
                            path.cubicTo(cx, prev.y, cx, cur.y, cur.x, cur.y)
                        }
                        if (closeForFill) {
                            path.lineTo(coords.last().x, bottomY)
                            path.lineTo(coords.first().x, bottomY)
                            path.close()
                        }
                        return path
                    }

                    drawLine(
                        color = rxColor.copy(alpha = 0.14f),
                        start = Offset(0f, bottomY),
                        end = Offset(size.width, bottomY),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawLine(
                        color = rxColor.copy(alpha = 0.08f),
                        start = Offset(0f, bottomY * 0.5f),
                        end = Offset(size.width, bottomY * 0.5f),
                        strokeWidth = 1.dp.toPx()
                    )

                    drawPath(
                        path = buildSmoothPath(txHistory, closeForFill = true),
                        brush = Brush.verticalGradient(
                            colors = listOf(txColor.copy(alpha = 0.18f), Color.Transparent),
                            startY = 0f,
                            endY = bottomY
                        )
                    )
                    drawPath(
                        path = buildSmoothPath(txHistory, closeForFill = false),
                        color = txColor.copy(alpha = 0.72f),
                        style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                    )

                    drawPath(
                        path = buildSmoothPath(rxHistory, closeForFill = true),
                        brush = Brush.verticalGradient(
                            colors = listOf(rxColor.copy(alpha = 0.28f), Color.Transparent),
                            startY = 0f,
                            endY = bottomY
                        )
                    )
                    drawPath(
                        path = buildSmoothPath(rxHistory, closeForFill = false),
                        color = rxColor,
                        style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnimatedStatusDot(
                        isActive = isConnected,
                        isConnecting = false,
                        activeColor = MaterialTheme.colorScheme.tertiary,
                        connectingColor = MaterialTheme.colorScheme.primary,
                        idleColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${if (isConnected) "Активен" else "Отключён"} • Живых: $aliveCount/${nodes.size} • Лучший: ${bestPing?.let { "$it мс" } ?: "--"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        }

        // Bento Grid: Трафик сессии + Проверка внешнего IP
        item(key = "bento_grid") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Card(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.DataUsage,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            "Сессия",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = formatBytesShort(sessionRxBytes + sessionTxBytes),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Пик: ${formatSpeed(peakRxSpeed)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Card(
                modifier = Modifier
                    .weight(1f)
                    .bounceClick(enabled = !isCheckingIp, scaleDown = 0.96f) {
                        scope.launch {
                            isCheckingIp = true
                            ipResult = fetchPublicIpInfo(effectiveProxyPort)
                            isCheckingIp = false
                        }
                    },
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (ipResult?.isError == true) {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
                    }
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.Public,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                "Внешний IP",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isCheckingIp) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    AnimatedContent(
                        targetState = ipResult,
                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                        label = "ipCardState"
                    ) { res ->
                        Column {
                            Text(
                                text = when {
                                    isCheckingIp -> "Проверка..."
                                    res == null -> "Нажми, чтобы проверить"
                                    else -> res.ip
                                },
                                style = if (res != null && !res.isError) MaterialTheme.typography.titleSmall else MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = when {
                                    res == null -> "Узнать страну и задержку"
                                    res.isError -> res.subtitle
                                    else -> "${res.subtitle} • ${res.latencyMs} мс"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
        }

        // Карточка проверки сервисов (как на скриншоте + добавление своих + Antigravity)
        item(key = "services_card") {
            val okCount = allServices.count { serviceStates[it.id]?.status == ServiceCheckStatus.OK }
            val checkedCount = allServices.count {
                val st = serviceStates[it.id]?.status
                st == ServiceCheckStatus.OK || st == ServiceCheckStatus.FAIL
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Сервисы",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (checkedCount > 0) "$okCount из ${allServices.size}" else "${allServices.size} шт.",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (effectiveProxyPort > 0) "• VPN" else "• напрямую",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (effectiveProxyPort > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = { checkAllServices() },
                            enabled = !isCheckingServices,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            if (isCheckingServices) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Проверка...", style = MaterialTheme.typography.labelLarge)
                            } else {
                                Text(
                                    text = "Проверить",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        allServices.forEach { item ->
                            val state = serviceStates[item.id] ?: ServiceCheckState()
                            val chipBg by animateColorAsState(
                                targetValue = when (state.status) {
                                    ServiceCheckStatus.OK -> MaterialTheme.colorScheme.surfaceContainerHigh
                                    ServiceCheckStatus.FAIL -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                                    else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
                                },
                                animationSpec = tween(180),
                                label = "svcBg_${item.id}"
                            )
                            Surface(
                                shape = CircleShape,
                                color = chipBg,
                                border = if (state.status == ServiceCheckStatus.FAIL) {
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f))
                                } else {
                                    null
                                },
                                modifier = Modifier.bounceClick(scaleDown = 0.95f) {
                                    selectedService = item
                                }
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 10.dp, end = 12.dp, top = 7.dp, bottom = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(modifier = Modifier.size(22.dp)) {
                                        Icon(
                                            imageVector = serviceIconFor(item.id),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier
                                                .size(18.dp)
                                                .align(Alignment.CenterStart)
                                        )
                                        when (state.status) {
                                            ServiceCheckStatus.CHECKING -> {
                                                CircularProgressIndicator(
                                                    modifier = Modifier
                                                        .size(11.dp)
                                                        .align(Alignment.BottomEnd),
                                                    strokeWidth = 1.6.dp
                                                )
                                            }
                                            ServiceCheckStatus.OK -> {
                                                Box(
                                                    modifier = Modifier
                                                        .size(12.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.onSurface)
                                                        .align(Alignment.BottomEnd),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Check,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.surface,
                                                        modifier = Modifier.size(8.dp)
                                                    )
                                                }
                                            }
                                            ServiceCheckStatus.FAIL -> {
                                                Box(
                                                    modifier = Modifier
                                                        .size(12.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.error)
                                                        .align(Alignment.BottomEnd),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Close,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onError,
                                                        modifier = Modifier.size(8.dp)
                                                    )
                                                }
                                            }
                                            ServiceCheckStatus.IDLE -> Unit
                                        }
                                    }
                                    Text(
                                        text = item.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        // Кнопка добавления своего сервиса
                        Surface(
                            shape = CircleShape,
                            color = Color.Transparent,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.bounceClick(scaleDown = 0.95f) {
                                showAddServiceDialog = true
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Добавить сервис",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Добавить",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "logs_header") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                            copiedFeedback = true
                        }) {
                            AnimatedContent(
                                targetState = copiedFeedback,
                                transitionSpec = {
                                    (scaleIn(vectorSnappySpring()) + fadeIn(tween(120))) togetherWith
                                        (scaleOut(tween(100)) + fadeOut(tween(100)))
                                },
                                label = "copyIcon"
                            ) { done ->
                                Icon(
                                    imageVector = if (done) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                    contentDescription = "Копировать",
                                    tint = if (done) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                        IconButton(onClick = { VectorLogger.clear() }) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "Очистить", modifier = Modifier.size(20.dp))
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = logFilter == null, onClick = { logFilter = null }, label = { Text("Все (${logs.size})") })
                    FilterChip(selected = logFilter == LogLevel.INFO, onClick = { logFilter = LogLevel.INFO }, label = { Text("Инфо") })
                    FilterChip(selected = logFilter == LogLevel.ERROR, onClick = { logFilter = LogLevel.ERROR }, label = { Text("Ошибки") })
                }
            }
        }

        if (filteredLogs.isEmpty()) {
            item(key = "logs_empty") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Событий пока нет. Подключи туннель или обнови подписку.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(filteredLogs, key = { it.id }) { entry ->
                val badgeColor by animateColorAsState(
                    targetValue = when (entry.level) {
                        LogLevel.ERROR -> MaterialTheme.colorScheme.error
                        LogLevel.WARN -> MaterialTheme.colorScheme.secondary
                        LogLevel.INFO -> MaterialTheme.colorScheme.tertiary
                    },
                    animationSpec = tween(160),
                    label = "logBadgeColor"
                )
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateItem(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    border = BorderStroke(
                        0.7.dp,
                        if (entry.level == LogLevel.ERROR) badgeColor.copy(alpha = 0.35f)
                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
                    )
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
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
                        Spacer(modifier = Modifier.height(3.dp))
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

    // Диалог добавления своего сервиса
    if (showAddServiceDialog) {
        var name by remember { mutableStateOf("") }
        var rawUrl by remember { mutableStateOf("") }
        var errorText by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showAddServiceDialog = false },
            title = { Text("Добавить сервис") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = {
                            name = it
                            errorText = null
                        },
                        label = { Text("Название (напр. Discord)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = rawUrl,
                        onValueChange = {
                            rawUrl = it
                            errorText = null
                        },
                        label = { Text("Домен или URL") },
                        placeholder = { Text("example.com") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (errorText != null) {
                        Text(
                            text = errorText!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val cleanName = name.trim()
                    val normalizedUrl = normalizeServiceUrl(rawUrl)
                    when {
                        cleanName.isBlank() -> errorText = "Введите название сервиса"
                        normalizedUrl == null -> errorText = "Введите корректный домен или URL"
                        else -> {
                            val newItem = ServiceCheckItem(
                                id = "custom_${UUID.randomUUID()}",
                                name = cleanName,
                                url = normalizedUrl,
                                isCustom = true
                            )
                            onUpdateSettings(settings.copy(customServices = settings.customServices + newItem))
                            showAddServiceDialog = false
                            checkSingleService(newItem)
                        }
                    }
                }) { Text("Добавить") }
            },
            dismissButton = {
                TextButton(onClick = { showAddServiceDialog = false }) { Text("Отмена") }
            }
        )
    }

    // Диалог деталей сервиса (повторная проверка / удаление своего сервиса)
    selectedService?.let { svc ->
        val state = serviceStates[svc.id] ?: ServiceCheckState()
        AlertDialog(
            onDismissRequest = { selectedService = null },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(serviceIconFor(svc.id), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(svc.name)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = svc.url,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val statusLine = when (state.status) {
                        ServiceCheckStatus.IDLE -> "Ещё не проверялся"
                        ServiceCheckStatus.CHECKING -> "Идёт проверка..."
                        ServiceCheckStatus.OK -> "Доступен • ${state.detail} • ${state.latencyMs} мс"
                        ServiceCheckStatus.FAIL -> "Недоступен • ${state.detail}"
                    }
                    Text(
                        text = statusLine,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = when (state.status) {
                            ServiceCheckStatus.OK -> MaterialTheme.colorScheme.tertiary
                            ServiceCheckStatus.FAIL -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                    )
                    if (svc.id == "antigravity" || svc.id == "gemini") {
                        Text(
                            text = "Дополнительно учитывается регион выходного IP. Реальный доступ после входа также зависит от страны аккаунта Google и репутации IP (датацентры иногда ограничиваются).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    checkSingleService(svc)
                    selectedService = null
                }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Проверить")
                }
            },
            dismissButton = {
                if (svc.isCustom) {
                    TextButton(onClick = {
                        serviceStates.remove(svc.id)
                        onUpdateSettings(
                            settings.copy(customServices = settings.customServices.filterNot { it.id == svc.id })
                        )
                        selectedService = null
                    }) {
                        Icon(
                            Icons.Rounded.Delete,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Удалить", color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    TextButton(onClick = { selectedService = null }) { Text("Закрыть") }
                }
            }
        )
    }
}

private data class SimpleHttpResponse(
    val code: Int,
    val location: String,
    val body: String,
    val elapsedMs: Int
)

private fun readExact(input: InputStream, count: Int): ByteArray {
    val buf = ByteArray(count)
    var offset = 0
    while (offset < count) {
        val read = input.read(buf, offset, count - offset)
        if (read <= 0) error("Соединение закрыто при чтении ответа")
        offset += read
    }
    return buf
}

private fun decodeChunkedIfNeeded(raw: String, isChunked: Boolean): String {
    if (!isChunked) return raw
    val out = StringBuilder()
    var pos = 0
    while (pos < raw.length) {
        val crlf = raw.indexOf("\r\n", pos)
        if (crlf < 0) break
        val sizeStr = raw.substring(pos, crlf).substringBefore(";").trim()
        val size = sizeStr.toIntOrNull(16) ?: break
        if (size <= 0) break
        val dataStart = crlf + 2
        val dataEnd = (dataStart + size).coerceAtMost(raw.length)
        out.append(raw.substring(dataStart, dataEnd))
        pos = dataEnd + 2
    }
    return if (out.isNotEmpty()) out.toString() else raw
}

private fun httpViaSocks5(
    urlStr: String,
    method: String,
    socksPort: Int,
    readBody: Boolean,
    timeoutMs: Int = 6000
): SimpleHttpResponse {
    val start = System.currentTimeMillis()
    val parsed = URL(urlStr)
    val isHttps = parsed.protocol.equals("https", ignoreCase = true)
    val host = parsed.host
    val port = if (parsed.port > 0) parsed.port else if (isHttps) 443 else 80
    val path = buildString {
        append(parsed.path.ifBlank { "/" })
        if (!parsed.query.isNullOrBlank()) append("?").append(parsed.query)
    }

    val rawSock = Socket()
    var tlsSock: SSLSocket? = null
    try {
        rawSock.soTimeout = timeoutMs
        rawSock.connect(InetSocketAddress("127.0.0.1", socksPort), timeoutMs)

        val rawOut = rawSock.getOutputStream()
        val rawIn = rawSock.getInputStream()

        // SOCKS5 приветствие: no-auth
        rawOut.write(byteArrayOf(0x05, 0x01, 0x00))
        rawOut.flush()
        val greet = readExact(rawIn, 2)
        if (greet[0].toInt() != 0x05 || greet[1].toInt() != 0x00) {
            error("SOCKS5 отклонён")
        }

        // SOCKS5 CONNECT с ATYP=DOMAINNAME (0x03) — DNS резолвится внутри sing-box!
        val hostBytes = host.toByteArray(Charsets.UTF_8)
        require(hostBytes.size in 1..255) { "Некорректный хост" }
        val req = ByteArrayOutputStream().apply {
            write(0x05) // VER
            write(0x01) // CMD CONNECT
            write(0x00) // RSV
            write(0x03) // ATYP DOMAINNAME
            write(hostBytes.size)
            write(hostBytes)
            write((port ushr 8) and 0xFF)
            write(port and 0xFF)
        }
        rawOut.write(req.toByteArray())
        rawOut.flush()

        val respHead = readExact(rawIn, 4)
        if (respHead[0].toInt() != 0x05 || respHead[1].toInt() != 0x00) {
            error("SOCKS5 ошибка #${respHead[1].toInt() and 0xFF}")
        }
        when (respHead[3].toInt() and 0xFF) {
            0x01 -> readExact(rawIn, 4 + 2)
            0x04 -> readExact(rawIn, 16 + 2)
            0x03 -> {
                val len = readExact(rawIn, 1)[0].toInt() and 0xFF
                readExact(rawIn, len + 2)
            }
            else -> error("Неизвестный ATYP")
        }

        val ioSock: Socket = if (isHttps) {
            val s = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                .createSocket(rawSock, host, port, true) as SSLSocket
            s.soTimeout = timeoutMs
            s.startHandshake()
            tlsSock = s
            s
        } else {
            rawSock
        }

        val reqText = buildString {
            append("$method $path HTTP/1.1\r\n")
            append("Host: $host\r\n")
            append("User-Agent: Mozilla/5.0 (Android) VoltVector\r\n")
            append("Accept: */*\r\n")
            append("Connection: close\r\n\r\n")
        }
        val out = ioSock.getOutputStream()
        out.write(reqText.toByteArray(Charsets.ISO_8859_1))
        out.flush()

        val input = ioSock.getInputStream()
        val headerBuf = ByteArrayOutputStream()
        var matched = 0
        val target = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte(), '\r'.code.toByte(), '\n'.code.toByte())
        while (matched < 4 && headerBuf.size() < 16384) {
            val b = input.read()
            if (b < 0) break
            headerBuf.write(b)
            if (b.toByte() == target[matched]) {
                matched++
            } else {
                matched = if (b.toByte() == target[0]) 1 else 0
            }
        }
        val headersRaw = headerBuf.toString(Charsets.ISO_8859_1.name())
        val lines = headersRaw.split("\r\n")
        val statusCode = lines.firstOrNull()?.split(" ")?.getOrNull(1)?.toIntOrNull()
            ?: error("Пустой HTTP-ответ")
        var location = ""
        var isChunked = false
        for (ln in lines.drop(1)) {
            if (ln.startsWith("location:", ignoreCase = true)) {
                location = ln.substringAfter(":").trim()
            } else if (ln.startsWith("transfer-encoding:", ignoreCase = true) &&
                ln.contains("chunked", ignoreCase = true)
            ) {
                isChunked = true
            }
        }

        val body = if (readBody && method != "HEAD") {
            val rawBody = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
            decodeChunkedIfNeeded(rawBody, isChunked)
        } else {
            ""
        }
        val elapsed = (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
        return SimpleHttpResponse(code = statusCode, location = location, body = body, elapsedMs = elapsed)
    } finally {
        runCatching { tlsSock?.close() }
        runCatching { rawSock.close() }
    }
}

private suspend fun fetchPublicIpInfo(socksPort: Int): IpCheckResult = withContext(Dispatchers.IO) {
    val suffix = if (socksPort > 0) "VPN" else "без VPN"

    fun fetchJson(url: String): Pair<String, Int> {
        return if (socksPort > 0) {
            val res = httpViaSocks5(url, "GET", socksPort, readBody = true, timeoutMs = 7000)
            if (res.code !in 200..299) error("HTTP ${res.code}")
            res.body to res.elapsedMs
        } else {
            val start = System.currentTimeMillis()
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 6000
                setRequestProperty("User-Agent", "VoltVector")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val elapsed = (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
            body to elapsed
        }
    }

    runCatching {
        val (body, elapsed) = fetchJson("https://ipwho.is/")
        val jsonStart = body.indexOf('{')
        val jsonEnd = body.lastIndexOf('}')
        val json = JSONObject(if (jsonStart >= 0 && jsonEnd > jsonStart) body.substring(jsonStart, jsonEnd + 1) else body)
        val ip = json.optString("ip")
        val country = json.optString("country_code").ifBlank { json.optString("country") }
        val city = json.optString("city")
        val loc = listOf(country, city).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { "OK" }
        if (ip.isBlank()) error("Пустой ответ")
        IpCheckResult(ip = ip, subtitle = "$loc ($suffix)", latencyMs = elapsed)
    }.getOrElse {
        runCatching {
            val (body, elapsed) = fetchJson("https://api.ipify.org?format=json")
            val jsonStart = body.indexOf('{')
            val jsonEnd = body.lastIndexOf('}')
            val ip = JSONObject(
                if (jsonStart >= 0 && jsonEnd > jsonStart) body.substring(jsonStart, jsonEnd + 1) else body
            ).optString("ip")
            if (ip.isBlank()) error("Пустой ответ")
            IpCheckResult(ip = ip, subtitle = suffix, latencyMs = elapsed)
        }.getOrElse { err ->
            IpCheckResult(
                ip = "Нет ответа",
                subtitle = err.localizedMessage?.take(36) ?: "Ошибка сети",
                latencyMs = -1,
                isError = true
            )
        }
    }
}

private fun serviceIconFor(id: String): ImageVector = when (id) {
    "chatgpt" -> Icons.Rounded.Psychology
    "claude" -> Icons.Rounded.WbSunny
    "gemini" -> Icons.Rounded.AutoAwesome
    "antigravity" -> Icons.Rounded.RocketLaunch
    "telegram" -> Icons.Rounded.Send
    "youtube" -> Icons.Rounded.PlayCircle
    "github" -> Icons.Rounded.Code
    "tiktok" -> Icons.Rounded.MusicNote
    "whatsapp" -> Icons.Rounded.Chat
    else -> Icons.Rounded.Language
}

private fun normalizeServiceUrl(raw: String): String? {
    val trimmed = raw.trim().removeSuffix("/")
    if (trimmed.isBlank() || trimmed.contains(" ")) return null
    val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("https://", ignoreCase = true)
    ) {
        trimmed
    } else {
        "https://$trimmed"
    }
    return runCatching {
        val parsed = URL(withScheme)
        val host = parsed.host.orEmpty()
        if (host.isBlank() || !host.contains(".")) null else withScheme
    }.getOrNull()
}

private val GOOGLE_AI_BLOCKED_COUNTRIES = setOf("RU", "BY", "CN", "HK", "MO", "IR", "KP", "CU", "SY", "VE")

private suspend fun fetchExitCountryCode(socksPort: Int): String? = withContext(Dispatchers.IO) {
    runCatching {
        val body = if (socksPort > 0) {
            val res = httpViaSocks5("https://ipwho.is/", "GET", socksPort, readBody = true, timeoutMs = 5000)
            if (res.code !in 200..299) return@runCatching null
            res.body
        } else {
            val conn = (URL("https://ipwho.is/").openConnection() as HttpURLConnection).apply {
                connectTimeout = 4500
                readTimeout = 4500
                setRequestProperty("User-Agent", "VoltVector")
            }
            conn.inputStream.bufferedReader().use { it.readText() }
        }
        val jsonStart = body.indexOf('{')
        val jsonEnd = body.lastIndexOf('}')
        val json = JSONObject(
            if (jsonStart >= 0 && jsonEnd > jsonStart) body.substring(jsonStart, jsonEnd + 1) else body
        )
        json.optString("country_code").uppercase(Locale.US).takeIf { it.length == 2 }
    }.getOrNull()
}

private suspend fun performServiceCheck(
    serviceId: String,
    url: String,
    socksPort: Int,
    exitCountry: String?
): ServiceCheckState = withContext(Dispatchers.IO) {
    fun request(method: String): SimpleHttpResponse {
        return if (socksPort > 0) {
            httpViaSocks5(url, method, socksPort, readBody = false, timeoutMs = 6000)
        } else {
            val start = System.currentTimeMillis()
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                instanceFollowRedirects = false
                connectTimeout = 5000
                readTimeout = 5000
                useCaches = false
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android) VoltVector")
            }
            try {
                val code = conn.responseCode
                val location = conn.getHeaderField("Location").orEmpty()
                val elapsed = (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
                SimpleHttpResponse(code = code, location = location, body = "", elapsedMs = elapsed)
            } finally {
                conn.disconnect()
            }
        }
    }

    runCatching {
        var res = request("HEAD")
        if (res.code == 405 || res.code == 403 || res.code == 400) {
            val retry = runCatching { request("GET") }.getOrNull()
            if (retry != null) res = retry
        }
        val isGoogleAi = serviceId == "antigravity" || serviceId == "gemini"
        val blockedByCountry = isGoogleAi && exitCountry != null && exitCountry in GOOGLE_AI_BLOCKED_COUNTRIES
        val locLower = res.location.lowercase()
        val geoBlockedRedirect = locLower.contains("unsupported") ||
            locLower.contains("support.google.com/gemini") ||
            locLower.contains("google.com/sorry")
        val ok = res.code in 200..399 && !geoBlockedRedirect && !blockedByCountry
        val modeLabel = if (socksPort > 0) "VPN" else "без VPN"
        val detail = when {
            blockedByCountry -> "Регион $exitCountry не поддерживается ($modeLabel)"
            geoBlockedRedirect -> "Регион не поддерживается ($modeLabel)"
            else -> "HTTP ${res.code}${exitCountry?.let { " • $it" } ?: ""} • $modeLabel"
        }
        ServiceCheckState(
            status = if (ok) ServiceCheckStatus.OK else ServiceCheckStatus.FAIL,
            latencyMs = res.elapsedMs,
            detail = detail
        )
    }.getOrElse { err ->
        ServiceCheckState(
            status = ServiceCheckStatus.FAIL,
            latencyMs = -1,
            detail = err.localizedMessage?.take(48) ?: err.javaClass.simpleName
        )
    }
}

private fun formatSpeed(bytesPerSec: Long): String {
    return when {
        bytesPerSec >= 1024 * 1024 -> String.format(Locale.US, "%.2f МБ/с", bytesPerSec / (1024.0 * 1024.0))
        bytesPerSec >= 1024 -> String.format(Locale.US, "%.1f КБ/с", bytesPerSec / 1024.0)
        else -> "$bytesPerSec Б/с"
    }
}

private fun formatBytesShort(bytes: Long): String {
    return when {
        bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f ГБ", bytes / (1024.0 * 1024.0 * 1024.0))
        bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f МБ", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.US, "%.0f КБ", bytes / 1024.0)
        else -> "$bytes Б"
    }
}
